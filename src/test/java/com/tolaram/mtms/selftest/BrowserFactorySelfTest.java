package com.tolaram.mtms.selftest;

import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.ui.driver.BrowserFactory;
import org.openqa.selenium.MutableCapabilities;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.testng.annotations.Test;

import java.io.IOException;
import java.util.List;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;

/** UNIT/SELF-TEST + INTEGRATION (stub Grid): browser option building and the remote-Grid path. */
public class BrowserFactorySelfTest {

    @SuppressWarnings("unchecked")
    private static List<String> chromeArgs(MutableCapabilities caps) {
        return (List<String>) ((java.util.Map<String, Object>) caps.getCapability(ChromeOptions.CAPABILITY)).get("args");
    }

    @Test
    public void chromeHeadlessAndWindowSizeAreAppliedFromConfiguration() {
        List<String> args = chromeArgs(BrowserFactory.buildOptions("Chrome", true, new int[]{1280, 720}, false));
        assertTrue(args.contains("--headless=new"));
        assertTrue(args.contains("--window-size=1280,720"));
        assertTrue(args.stream().anyMatch(a -> a.startsWith("--user-data-dir=")), "isolated local profile");
    }

    @Test
    public void chromeIsHeadedWhenHeadlessIsFalseOrUnset() {
        assertFalse(chromeArgs(BrowserFactory.buildOptions("chrome", false, null, false)).contains("--headless=new"));
        assertFalse(chromeArgs(BrowserFactory.buildOptions("chrome", null, null, false)).contains("--headless=new"));
    }

    @Test
    public void remoteSessionsDoNotCreateALocalProfileDirectory() {
        assertFalse(chromeArgs(BrowserFactory.buildOptions("chrome", true, null, true))
                .stream().anyMatch(a -> a.startsWith("--user-data-dir=")));
    }

    @Test
    public void everyDocumentedBrowserBuildsOptionsAndUnknownBrowsersAreRejected() {
        for (String b : List.of("chrome", "firefox", "edge", "ie")) {
            assertEquals(BrowserFactory.buildOptions(b, true, null, true).getBrowserName().length() > 0, true, b);
        }
        assertThrows(FrameworkException.class, () -> BrowserFactory.buildOptions("netscape", true, null, false));
        assertThrows(FrameworkException.class, () -> BrowserFactory.buildOptions(" ", true, null, false));
    }

    @Test
    public void invalidGridUrlIsReportedClearly() {
        assertThrows(FrameworkException.class, () -> BrowserFactory.create("chrome", true, null, "not a url"));
    }

    /** INTEGRATION against a throwaway stub that speaks just enough of the W3C WebDriver protocol. */
    @Test
    public void remoteGridSessionIsRequestedWithTheConfiguredCapabilities() throws IOException {
        requireNioSelectors();
        try (StubHttpServer grid = new StubHttpServer(request -> StubHttpServer.Response.json(200,
                request.method().equals("DELETE") ? "{\"value\":null}"
                        : "{\"value\":{\"sessionId\":\"stub-1\",\"capabilities\":{\"browserName\":\"chrome\"}}}"))) {
            RemoteWebDriver driver = BrowserFactory.create("chrome", true, new int[]{800, 600}, grid.baseUrl());
            assertEquals(driver.getSessionId().toString(), "stub-1");
            driver.quit();
            String newSession = grid.requestsTo("POST", "/session").get(0).body();
            assertTrue(newSession.contains("--headless=new"), newSession);
            assertTrue(newSession.contains("--window-size=800,600"), newSession);
            assertFalse(newSession.contains("--user-data-dir"), "no local profile is sent to a Grid");
        }
    }

    /**
     * Selenium's default HTTP client (java.net.http) needs an NIO Selector. On a machine where the JDK cannot
     * open one, the Grid path cannot be exercised - that is the environment, not the framework.
     */
    private static void requireNioSelectors() {
        try {
            java.nio.channels.Selector.open().close();
        } catch (IOException e) {
            throw new org.testng.SkipException("ENVIRONMENT-BLOCKED: this JDK/machine cannot open an NIO Selector ("
                    + e.getMessage() + "); Selenium's default HTTP client cannot start here");
        }
    }
}
