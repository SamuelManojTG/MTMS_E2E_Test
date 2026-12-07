package com.tolaram.mtms.selftest;

import com.tolaram.mtms.config.ConfigManager;
import com.tolaram.mtms.exceptions.FrameworkException;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;

/** UNIT/SELF-TEST: configuration precedence env &gt; -D &gt; local file &gt; env file &gt; defaults, and secrets. */
public class ConfigManagerSelfTest {

    private static final String[] TOUCHED_PROPS = {"ui.browser", "test.env", "selftest.envfile.key", "selftest.local.key",
            "api.header.X-Self", "ui.window.width", "ui.window.height", "ui.headless", "parallel.mode", "api.password",
            "api.password.ssm.parameter", "parallel.thread.count"};

    @BeforeMethod
    public void reset() {
        clean();
    }

    @AfterMethod(alwaysRun = true)
    public void clean() {
        for (String p : TOUCHED_PROPS) {
            System.clearProperty(p);
        }
        ConfigManager.setEnvLookup(null);
        ConfigManager.reload();
    }

    @Test
    public void defaultsAreLoadedFromConfigProperties() {
        assertEquals(ConfigManager.get("ui.browser"), "chrome");
        assertEquals(ConfigManager.getEnvironment(), "qa");
    }

    @Test
    public void systemPropertyOverridesDefaults() {
        System.setProperty("ui.browser", "firefox");
        assertEquals(ConfigManager.getUiBrowser(), "firefox");
    }

    @Test
    public void environmentVariableOverridesSystemProperty() {
        System.setProperty("ui.browser", "firefox");
        ConfigManager.setEnvLookup(name -> "UI_BROWSER".equals(name) ? "edge" : null);
        assertEquals(ConfigManager.getUiBrowser(), "edge");
    }

    @Test
    public void perEnvironmentFileOverridesDefaultsAndIsSelectedByTestEnv() {
        System.setProperty("test.env", "selftest");
        assertEquals(ConfigManager.getEnvironment(), "selftest");
        assertEquals(ConfigManager.get("selftest.envfile.key"), "from-env-file");
        assertEquals(ConfigManager.getUiBrowser(), "edge", "env file overrides config.properties");
    }

    @Test
    public void testEnvFromEnvironmentVariableWins() {
        System.setProperty("test.env", "uat");
        ConfigManager.setEnvLookup(name -> "TEST_ENV".equals(name) ? "SelfTest" : null);
        assertEquals(ConfigManager.getEnvironment(), "selftest");
    }

    @Test
    public void localFileSitsBetweenSystemPropertyAndEnvironmentFile() throws IOException {
        Path local = Paths.get("config", "local.properties");
        if (Files.exists(local)) {
            throw new org.testng.SkipException("A developer config/local.properties exists - not overwriting it");
        }
        Files.createDirectories(local.getParent());
        try {
            Files.writeString(local, "selftest.local.key=from-local\nui.browser=firefox\n");
            System.setProperty("test.env", "selftest");
            ConfigManager.reload();
            assertEquals(ConfigManager.get("selftest.local.key"), "from-local");
            assertEquals(ConfigManager.getUiBrowser(), "firefox", "local file beats the environment file");
            System.setProperty("ui.browser", "chrome");
            assertEquals(ConfigManager.getUiBrowser(), "chrome", "-D beats the local file");
        } finally {
            Files.deleteIfExists(local);
            ConfigManager.reload();
        }
    }

    @Test
    public void blankValuesCountAsUnsetAndRequiredFailsClearly() {
        assertNull(ConfigManager.get("api.base.url"));
        FrameworkException e = expectFramework(() -> ConfigManager.getRequired("api.base.url"));
        assertTrue(e.getMessage().contains("API_BASE_URL"), e.getMessage());
    }

    @Test
    public void typedGettersValidateTheirInput() {
        assertNull(ConfigManager.getBoolean("selftest.absent"));
        System.setProperty("ui.headless", "TRUE");
        assertEquals(ConfigManager.getUiHeadless(), Boolean.TRUE);
        System.setProperty("ui.headless", "maybe");
        expectFramework(ConfigManager::getUiHeadless);
        System.setProperty("parallel.thread.count", "x");
        expectFramework(ConfigManager::getParallelThreadCount);
    }

    @Test
    public void windowSizeMustBeConfiguredAsAPair() {
        assertNull(ConfigManager.getUiWindowSize());
        System.setProperty("ui.window.width", "1280");
        expectFramework(ConfigManager::getUiWindowSize);
        System.setProperty("ui.window.height", "720");
        assertEquals(ConfigManager.getUiWindowSize(), new int[]{1280, 720});
    }

    @Test
    public void prefixLookupMergesLayersAndHigherLayersWin() {
        System.setProperty("api.header.X-Self", "from-d");
        Map<String, String> headers = ConfigManager.getByPrefix("api.header.");
        assertEquals(headers.get("X-Self"), "from-d");
    }

    @Test
    public void secretsAreResolvedFromTheSecretStoreWhenOnlyAParameterIsConfigured() {
        assertNull(ConfigManager.getSecret("api.password"));
        System.setProperty("api.password.ssm.parameter", "/mtms/qa/password");
        String[] asked = new String[1];
        ConfigManager.setSecretResolver(name -> {
            asked[0] = name;
            return "resolved-from-store";
        });
        assertEquals(ConfigManager.getSecret("api.password"), "resolved-from-store");
        assertEquals(asked[0], "/mtms/qa/password");
    }

    @Test
    public void directlyConfiguredSecretWinsAndNeverCallsTheStore() {
        System.setProperty("api.password", "direct");
        System.setProperty("api.password.ssm.parameter", "/mtms/qa/password");
        ConfigManager.setSecretResolver(name -> {
            throw new AssertionError("store must not be called");
        });
        assertEquals(ConfigManager.getSecret("api.password"), "direct");
        assertFalse(ConfigManager.getByPrefix("selftest.").containsKey("password"));
    }

    private static FrameworkException expectFramework(org.testng.Assert.ThrowingRunnable r) {
        try {
            r.run();
        } catch (FrameworkException e) {
            return e;
        } catch (Throwable t) {
            throw new AssertionError("Expected FrameworkException but got " + t, t);
        }
        throw new AssertionError("Expected FrameworkException but nothing was thrown");
    }

    @Test
    public void secretStoreRejectsABlankParameterName() {
        assertThrows(FrameworkException.class, () -> new com.tolaram.mtms.secrets.ParameterStoreSecretResolver().resolve(" "));
    }
}
