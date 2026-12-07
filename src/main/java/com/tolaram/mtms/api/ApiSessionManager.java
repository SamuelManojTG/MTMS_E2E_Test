package com.tolaram.mtms.api;

import com.tolaram.mtms.config.ConfigManager;
import com.tolaram.mtms.exceptions.FrameworkException;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static io.restassured.RestAssured.given;

/**
 * Logs in once per (base URL, user) and shares the session between all threads, so parallel test
 * classes never trigger duplicate logins. Authentication is entirely configuration driven:
 * <pre>
 * api.login.path, api.login.username.field, api.login.password.field,
 * api.auth.token.source = cookie | body | header,  api.auth.token.name,
 * api.auth.header.name, api.auth.header.prefix,   api.header.&lt;Name&gt; (extra default headers)
 * </pre>
 * There is no static mutable auth state: the cache is a concurrent map of immutable {@link ApiSession}s.
 */
public final class ApiSessionManager {

    private static final Logger LOGGER = LogManager.getLogger(ApiSessionManager.class);
    private static final ConcurrentMap<String, ApiSession> CACHE = new ConcurrentHashMap<>();

    private ApiSessionManager() {
    }

    /** The shared session for the configured default account (api.username / api.password). */
    public static ApiSession getSession() {
        String user = ConfigManager.getApiUsername();
        String password = ConfigManager.getApiPassword();
        if (user == null || password == null) {
            throw new FrameworkException("API credentials are not configured. Set api.username and api.password "
                    + "(env API_USERNAME / API_PASSWORD, config/local.properties, or *.ssm.parameter).");
        }
        return getSession(user, password);
    }

    /** The shared session for a specific account; logs in on first use only. */
    public static ApiSession getSession(String username, String password) {
        String key = ConfigManager.getApiBaseUrl() + "|" + username;
        // computeIfAbsent runs the login at most once per key even when classes start in parallel.
        return CACHE.computeIfAbsent(key, k -> login(ConfigManager.getApiBaseUrl(), username, password));
    }

    /** Performs a login without touching the cache. */
    public static ApiSession login(String baseUrl, String username, String password) {
        String path = ConfigManager.get("api.login.path", "/auth/login");
        Map<String, String> body = new LinkedHashMap<>();
        body.put(ConfigManager.get("api.login.username.field", "username"), username);
        body.put(ConfigManager.get("api.login.password.field", "password"), password);

        RequestSpecification request = given()
                .baseUri(baseUrl)
                .filter(new SanitizedApiLoggingFilter())
                .contentType(ContentType.JSON)
                .headers(ApiRequestSpecs.defaultHeaders())
                .body(body);
        Response response = request.post(path);

        int status = response.getStatusCode();
        if (status < 200 || status >= 300) {
            throw new FrameworkException("API login failed for user '" + username + "' with HTTP " + status
                    + " at " + path);
        }
        String token = extractToken(response);
        LOGGER.info("API login succeeded for user '{}'", username);
        return new ApiSession(username, token);
    }

    /** Drops all cached sessions (e.g. between environments in a long-lived runner, or in tests). */
    public static void clear() {
        CACHE.clear();
    }

    static String extractToken(Response response) {
        String source = ConfigManager.get("api.auth.token.source", "cookie").toLowerCase(Locale.ROOT);
        String name = ConfigManager.getRequired("api.auth.token.name");
        String token;
        switch (source) {
            case "cookie":
                token = response.getCookie(name);
                break;
            case "body":
                token = response.jsonPath().getString(name);
                break;
            case "header":
                token = response.getHeader(name);
                if (token != null && token.regionMatches(true, 0, "Bearer ", 0, 7)) {
                    token = token.substring(7);
                }
                break;
            default:
                throw new FrameworkException("api.auth.token.source must be cookie, body or header but was '" + source + "'");
        }
        if (token == null || token.isBlank()) {
            throw new FrameworkException("Login succeeded but no token was found in the " + source
                    + " '" + name + "' (api.auth.token.source / api.auth.token.name)");
        }
        return token;
    }
}
