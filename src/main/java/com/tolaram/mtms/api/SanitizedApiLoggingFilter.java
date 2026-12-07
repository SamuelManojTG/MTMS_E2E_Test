package com.tolaram.mtms.api;

import com.tolaram.mtms.config.ConfigManager;
import io.restassured.filter.Filter;
import io.restassured.filter.FilterContext;
import io.restassured.response.Response;
import io.restassured.specification.FilterableRequestSpecification;
import io.restassured.specification.FilterableResponseSpecification;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * REST Assured logging filter that masks secrets, replacing the stock request/response logging filters
 * (which print header values verbatim even when blacklisted). Logs through Log4j2.
 * <ul>
 *   <li>Headers: authorization, cookie, set-cookie, proxy-authorization, x-api-key plus any names listed in
 *       {@code api.log.masked.headers} (comma separated) are masked.</li>
 *   <li>JSON fields whose name contains key, token, secret or password are masked in response bodies.</li>
 *   <li>By value shape: AWS access key ids (AKIA/ASIA + 16 chars) and presigned-URL credentials
 *       (X-Amz-Security-Token / Signature / Credential) are masked wherever they appear.</li>
 *   <li>Request bodies are never logged (they commonly carry login credentials); binary bodies are not logged.</li>
 * </ul>
 */
public class SanitizedApiLoggingFilter implements Filter {

    private static final Logger LOGGER = LogManager.getLogger(SanitizedApiLoggingFilter.class);
    private static final Set<String> DEFAULT_SENSITIVE_HEADERS =
            Set.of("authorization", "proxy-authorization", "cookie", "set-cookie", "x-api-key");
    private static final Pattern SENSITIVE_JSON_FIELD = Pattern.compile(
            "(\"[^\"]*(?:key|token|secret|password)[^\"]*\"\\s*:\\s*)\"[^\"]*\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern AWS_ACCESS_KEY_ID = Pattern.compile("(?:AKIA|ASIA)[0-9A-Z]{16}");
    private static final Pattern PRESIGNED_URL_CREDENTIAL = Pattern.compile(
            "(X-Amz-(?:Security-Token|Signature|Credential)=)[^&\"\\\\]+", Pattern.CASE_INSENSITIVE);
    static final String MASK = "****";

    private final Set<String> sensitiveHeaders;

    public SanitizedApiLoggingFilter() {
        Set<String> headers = new HashSet<>(DEFAULT_SENSITIVE_HEADERS);
        String extra = ConfigManager.get("api.log.masked.headers");
        if (extra != null) {
            for (String name : extra.split(",")) {
                if (!name.isBlank()) {
                    headers.add(name.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        this.sensitiveHeaders = Set.copyOf(headers);
    }

    @Override
    public Response filter(FilterableRequestSpecification requestSpec, FilterableResponseSpecification responseSpec,
                           FilterContext ctx) {
        LOGGER.info("--> {} {}", requestSpec.getMethod(), requestSpec.getURI());
        requestSpec.getHeaders().forEach(h -> LOGGER.info("    {}: {}", h.getName(), maskHeader(h.getName(), h.getValue())));

        Response response = ctx.next(requestSpec, responseSpec);

        LOGGER.info("<-- {} {} {}", response.getStatusCode(), requestSpec.getMethod(), requestSpec.getURI());
        response.getHeaders().forEach(h -> LOGGER.info("    {}: {}", h.getName(), maskHeader(h.getName(), h.getValue())));
        if (isTextual(response.getContentType())) {
            LOGGER.info("    body: {}", maskBody(response.getBody().asString()));
        } else {
            LOGGER.info("    body: [{} bytes, content-type={}, not logged]",
                    response.getBody().asByteArray().length, response.getContentType());
        }
        return response;
    }

    private static boolean isTextual(String contentType) {
        if (contentType == null) {
            return true;
        }
        String lower = contentType.toLowerCase(Locale.ROOT);
        return lower.contains("json") || lower.contains("text") || lower.contains("xml");
    }

    String maskHeader(String headerName, String value) {
        return sensitiveHeaders.contains(headerName.toLowerCase(Locale.ROOT)) ? MASK : value;
    }

    /** Package-visible for unit tests. */
    static String maskBody(String body) {
        if (body == null || body.isEmpty()) {
            return body;
        }
        String maskedByField = SENSITIVE_JSON_FIELD.matcher(body).replaceAll("$1\"" + MASK + "\"");
        String maskedKeys = AWS_ACCESS_KEY_ID.matcher(maskedByField).replaceAll(MASK);
        return PRESIGNED_URL_CREDENTIAL.matcher(maskedKeys).replaceAll("$1" + MASK);
    }
}
