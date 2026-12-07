package com.tolaram.mtms.selftest;

import com.tolaram.mtms.api.ApiRequestSpecs;
import com.tolaram.mtms.api.ApiSession;
import com.tolaram.mtms.api.ApiSessionManager;
import com.tolaram.mtms.api.ResponseAssertions;
import com.tolaram.mtms.config.ConfigManager;
import com.tolaram.mtms.exceptions.FrameworkException;
import io.restassured.response.Response;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;

/**
 * INTEGRATION-TEST: the API layer against a throwaway local stub (login endpoint, header checks, call counters).
 * Credentials are injected through the same configuration channel CI uses. Runs on blocking sockets only.
 */
public class ApiIntegrationSelfTest {

    private static final String USER = "stub.user@example.test";
    private static final String PASSWORD = "Pa55-w0rd-NEVER-LOG";
    private static final String TOKEN = "tok-9f8e7d6c5b4a-NEVER-LOG";
    private static final String[] PROPS = {"api.base.url", "api.username", "api.password", "api.header.X-Tenant-Id",
            "api.auth.token.source", "api.auth.token.name", "api.login.path", "api.log.masked.headers"};

    private StubHttpServer server;
    private final List<String> logLines = new CopyOnWriteArrayList<>();
    private AbstractAppender capture;
    private volatile String loginMode = "cookie";

    @BeforeClass
    public void startStub() throws IOException {
        server = new StubHttpServer(request -> {
            if (request.method().equals("POST") && request.path().equals("/auth/login")) {
                boolean ok = request.body().contains(PASSWORD) && request.body().contains(USER);
                if (!ok) {
                    return StubHttpServer.Response.json(401, "{\"error\":\"bad credentials\"}");
                }
                switch (loginMode) {
                    case "body":
                        return StubHttpServer.Response.json(200, "{\"data\":{\"accessToken\":\"" + TOKEN + "\"}}");
                    case "header":
                        return new StubHttpServer.Response(200, Map.of("X-Auth", List.of("Bearer " + TOKEN)), "{}");
                    default:
                        return new StubHttpServer.Response(200,
                                Map.of("Set-Cookie", List.of("accessToken=" + TOKEN + "; Path=/; HttpOnly"),
                                        "Content-Type", List.of("application/json")), "{\"ok\":true}");
                }
            }
            if (request.path().startsWith("/secure")) {
                boolean authorised = ("Bearer " + TOKEN).equals(request.headers().get("authorization"));
                return authorised
                        ? StubHttpServer.Response.json(200, "{\"items\":[{\"id\":1}],\"apiKey\":\"leaky-api-key-value\"}")
                        : StubHttpServer.Response.json(401, "{}");
            }
            return StubHttpServer.Response.json(404, "{}");
        });
    }

    @AfterClass(alwaysRun = true)
    public void stopStub() {
        server.close();
    }

    @BeforeMethod
    public void configureAndCaptureLogs() {
        System.setProperty("api.base.url", server.baseUrl());
        System.setProperty("api.username", USER);
        System.setProperty("api.password", PASSWORD);
        System.setProperty("api.header.X-Tenant-Id", "tenant-a");
        System.setProperty("api.log.masked.headers", "X-Tenant-Id");
        loginMode = "cookie";
        ApiSessionManager.clear();
        server.requests.clear();
        logLines.clear();

        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        capture = new AbstractAppender("selftest-capture", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                logLines.add(event.getMessage().getFormattedMessage());
            }
        };
        capture.start();
        ctx.getConfiguration().getRootLogger().addAppender(capture, Level.INFO, null);
        ctx.updateLoggers();
    }

    @AfterMethod(alwaysRun = true)
    public void restore() {
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        ctx.getConfiguration().getRootLogger().removeAppender("selftest-capture");
        ctx.updateLoggers();
        capture.stop();
        for (String p : PROPS) {
            System.clearProperty(p);
        }
        ConfigManager.reload();
        ApiSessionManager.clear();
    }

    @Test
    public void authenticatedSpecCarriesTheTokenAndDefaultHeaders() {
        Response response = ApiRequestSpecs.authenticated().get("/secure/ping");
        assertEquals(response.getStatusCode(), 200);
        ResponseAssertions.requireNonEmptyList(response, "items");
        StubHttpServer.Request sent = server.requestsTo("GET", "/secure/ping").get(0);
        assertEquals(sent.headers().get("authorization"), "Bearer " + TOKEN);
        assertEquals(sent.headers().get("x-tenant-id"), "tenant-a");
    }

    @Test
    public void unauthenticatedSpecSendsNoTokenButKeepsDefaultHeaders() {
        Response response = ApiRequestSpecs.unauthenticated().get("/secure/ping");
        assertEquals(response.getStatusCode(), 401);
        StubHttpServer.Request sent = server.requestsTo("GET", "/secure/ping").get(0);
        assertFalse(sent.headers().containsKey("authorization"));
        assertEquals(sent.headers().get("x-tenant-id"), "tenant-a");
        assertTrue(server.requestsTo("POST", "/auth/login").isEmpty(), "no login for an unauthenticated spec");
    }

    @Test
    public void sharedSessionLogsInExactlyOnceUnderParallelCallers() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Callable<ApiSession>> callers = new java.util.ArrayList<>();
            for (int i = 0; i < 16; i++) {
                callers.add(ApiSessionManager::getSession);
            }
            ApiSession first = null;
            for (Future<ApiSession> f : pool.invokeAll(callers)) {
                ApiSession s = f.get();
                first = first == null ? s : first;
                assertSame(s, first, "all threads share one session");
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(server.requestsTo("POST", "/auth/login").size(), 1, "login must happen once");
    }

    @Test
    public void secretsNeverReachTheLogs() {
        ApiRequestSpecs.authenticated().get("/secure/ping");
        String all = String.join("\n", logLines);
        assertFalse(all.contains(TOKEN), "token leaked into logs");
        assertFalse(all.contains(PASSWORD), "password leaked into logs");
        assertFalse(all.contains("leaky-api-key-value"), "response-body key leaked into logs");
        assertFalse(all.contains("tenant-a"), "headers named in api.log.masked.headers must be masked");
        assertTrue(all.contains("****"), "masking is visible");
        assertTrue(all.contains("--> GET"), "requests are still logged");
    }

    @Test
    public void tokenCanComeFromTheResponseBodyOrAHeader() {
        loginMode = "body";
        System.setProperty("api.auth.token.source", "body");
        System.setProperty("api.auth.token.name", "data.accessToken");
        assertEquals(ApiRequestSpecs.authenticated().get("/secure/x").getStatusCode(), 200);

        ApiSessionManager.clear();
        loginMode = "header";
        System.setProperty("api.auth.token.source", "header");
        System.setProperty("api.auth.token.name", "X-Auth");
        assertEquals(ApiRequestSpecs.authenticated().get("/secure/x").getStatusCode(), 200);
    }

    @Test
    public void failedLoginIsReportedWithoutExposingTheCredentials() {
        FrameworkException e = org.testng.Assert.expectThrows(FrameworkException.class,
                () -> ApiSessionManager.getSession(USER, "wrong-password-123"));
        assertTrue(e.getMessage().contains("401"), e.getMessage());
        assertFalse(e.getMessage().contains("wrong-password-123"));
        assertFalse(String.join("\n", logLines).contains("wrong-password-123"));
    }

    @Test
    public void missingCredentialsFailWithAClearMessage() {
        System.setProperty("api.username", " ");
        System.setProperty("api.password", " ");
        ConfigManager.reload();
        assertThrows(FrameworkException.class, ApiSessionManager::getSession);
    }

    @Test
    public void aWrongResponseIsAFailedAssertionNotABrokenTest() {
        Response response = ApiRequestSpecs.unauthenticated().get("/secure/ping");
        AssertionError e = org.testng.Assert.expectThrows(AssertionError.class,
                () -> ResponseAssertions.requireStatus(response, 200));
        assertNotNull(e.getMessage());
        assertFalse(e.getMessage().contains("{"), "no body in assertion messages");
    }
}
