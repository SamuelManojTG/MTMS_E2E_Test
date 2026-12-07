package com.tolaram.mtms.base;

import com.tolaram.mtms.api.ApiRequestSpecs;
import com.tolaram.mtms.api.PerformanceRecorder;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.util.function.Supplier;

/**
 * Base class for API tests. It holds no per-test state and performs no login in a static initialiser:
 * the shared session is created lazily (once, thread-safely) the first time {@link #authenticated()} is used.
 */
public abstract class BaseApiTest {

    /** Suite-wide, thread-safe response-time recorder; summarised by the reporting listener. */
    public static final PerformanceRecorder PERFORMANCE = new PerformanceRecorder();

    /** A fresh request specification carrying the shared session's token. */
    protected RequestSpecification authenticated() {
        return ApiRequestSpecs.authenticated();
    }

    /** A fresh request specification without authentication. */
    protected RequestSpecification unauthenticated() {
        return ApiRequestSpecs.unauthenticated();
    }

    /** Runs a call, records its wall-clock time under {@code endpoint} and returns the response. */
    protected Response timed(String endpoint, Supplier<Response> call) {
        long start = System.nanoTime();
        Response response = call.get();
        PERFORMANCE.record(endpoint, (System.nanoTime() - start) / 1_000_000);
        return response;
    }
}
