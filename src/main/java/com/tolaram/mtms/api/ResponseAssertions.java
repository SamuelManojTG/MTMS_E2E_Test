package com.tolaram.mtms.api;

import io.restassured.response.Response;

import java.util.Arrays;
import java.util.List;

/**
 * Reusable response assertions. Every failure is an {@link AssertionError} (reported as FAILED, not BROKEN).
 * Messages carry status codes and field paths only - never response bodies, which may hold secrets.
 */
public final class ResponseAssertions {

    private ResponseAssertions() {
    }

    public static void requireStatus(Response response, int expected) {
        if (response.getStatusCode() != expected) {
            throw new AssertionError("Expected HTTP " + expected + " but got " + response.getStatusCode());
        }
    }

    public static void requireStatusIn(Response response, int... allowed) {
        for (int status : allowed) {
            if (response.getStatusCode() == status) {
                return;
            }
        }
        throw new AssertionError("Expected HTTP status in " + Arrays.toString(allowed) + " but got " + response.getStatusCode());
    }

    public static void requireSuccess(Response response) {
        int status = response.getStatusCode();
        if (status < 200 || status >= 300) {
            throw new AssertionError("Expected a 2xx response but got HTTP " + status);
        }
    }

    /** JSON path (dot notation) must resolve to a non-null value. */
    public static void requireField(Response response, String jsonPath) {
        if (response.jsonPath().get(jsonPath) == null) {
            throw new AssertionError("Expected field '" + jsonPath + "' to be present in the response");
        }
    }

    public static void requireFieldEquals(Response response, String jsonPath, Object expected) {
        Object actual = response.jsonPath().get(jsonPath);
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Field '" + jsonPath + "' expected <" + expected + "> but was <" + actual + ">");
        }
    }

    public static void requireNonEmptyList(Response response, String jsonPath) {
        List<?> list = response.jsonPath().getList(jsonPath);
        if (list == null || list.isEmpty()) {
            throw new AssertionError("Expected '" + jsonPath + "' to be a non-empty list");
        }
    }

    public static void requireContentTypeContains(Response response, String fragment) {
        String contentType = response.getContentType();
        if (contentType == null || !contentType.toLowerCase().contains(fragment.toLowerCase())) {
            throw new AssertionError("Expected content type containing '" + fragment + "' but was '" + contentType + "'");
        }
    }

    public static void requireResponseTimeBelow(Response response, long maxMillis) {
        long actual = response.getTime();
        if (actual > maxMillis) {
            throw new AssertionError("Response time " + actual + "ms exceeded the " + maxMillis + "ms threshold");
        }
    }
}
