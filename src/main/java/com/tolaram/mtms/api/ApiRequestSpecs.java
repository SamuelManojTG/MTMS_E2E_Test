package com.tolaram.mtms.api;

import com.tolaram.mtms.config.ConfigManager;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.specification.RequestSpecification;

import java.util.Map;

import static io.restassured.RestAssured.given;

/**
 * Builds REST Assured requests from configuration. A new request is built on every call (a built
 * specification wrapped by {@code given()}, ready for {@code .get(...)} / {@code .when()}), so nothing
 * mutable is shared between threads.
 */
public final class ApiRequestSpecs {

    private ApiRequestSpecs() {
    }

    /** Extra headers configured as {@code api.header.<Header-Name>=<value>}. */
    public static Map<String, String> defaultHeaders() {
        return ConfigManager.getByPrefix("api.header.");
    }

    /** Base URI + default headers + masked logging; no authentication. */
    public static RequestSpecification unauthenticated() {
        return given().spec(base().build());
    }

    /** The default account's shared session (logs in on first use). */
    public static RequestSpecification authenticated() {
        return authenticated(ApiSessionManager.getSession());
    }

    public static RequestSpecification authenticated(ApiSession session) {
        String prefix = ConfigManager.get("api.auth.header.prefix", "Bearer");
        String value = prefix.isEmpty() ? session.authToken() : prefix + " " + session.authToken();
        return given().spec(base().addHeader(ConfigManager.get("api.auth.header.name", "Authorization"), value).build());
    }

    private static RequestSpecBuilder base() {
        RequestSpecBuilder builder = new RequestSpecBuilder()
                .setBaseUri(ConfigManager.getApiBaseUrl())
                .addFilter(new SanitizedApiLoggingFilter());
        defaultHeaders().forEach(builder::addHeader);
        return builder;
    }
}
