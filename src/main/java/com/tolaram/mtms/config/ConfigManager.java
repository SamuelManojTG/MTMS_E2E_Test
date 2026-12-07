package com.tolaram.mtms.config;

import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.secrets.ParameterStoreSecretResolver;
import com.tolaram.mtms.secrets.SecretResolver;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Central, thread-safe configuration. Resolution order for every key (highest first):
 * <ol>
 *   <li>environment variable - key upper-cased with '.' and '-' replaced by '_' ({@code ui.browser} -> {@code UI_BROWSER})</li>
 *   <li>JVM system property - {@code -Dui.browser=firefox}</li>
 *   <li>git-ignored local file - {@code config/local.properties} in the working directory</li>
 *   <li>per-environment file - classpath {@code config/env/<environment>.properties}</li>
 *   <li>defaults - classpath {@code config/config.properties}</li>
 * </ol>
 * The active environment is {@code TEST_ENV} (env) &gt; {@code -Dtest.env} &gt; the {@code environment} key (default qa).
 * Secrets are read with {@link #getSecret(String)}, which can also resolve them from a {@link SecretResolver}
 * (AWS SSM Parameter Store by default) when {@code <key>.ssm.parameter} is configured.
 */
public final class ConfigManager {

    private static final String DEFAULTS_RESOURCE = "config/config.properties";
    private static final String ENV_RESOURCE_PATTERN = "config/env/%s.properties";
    private static final Path LOCAL_FILE = Paths.get("config", "local.properties");
    private static final String SSM_SUFFIX = ".ssm.parameter";

    private static volatile Properties defaults;
    private static volatile Properties local;
    private static volatile String loadedEnvironment;
    private static volatile Properties environmentProps;
    private static volatile Function<String, String> envLookup = System::getenv;
    private static volatile SecretResolver secretResolver;

    private ConfigManager() {
    }

    // ------------------------------------------------------------------ core lookup

    /** @return the resolved value, or null when no layer defines the key (blank values count as unset) */
    public static String get(String key) {
        String value = nonBlank(envLookup.apply(toEnvName(key)));
        if (value == null) {
            value = nonBlank(System.getProperty(key));
        }
        if (value == null) {
            value = nonBlank(localProps().getProperty(key));
        }
        if (value == null) {
            value = nonBlank(environmentProps().getProperty(key));
        }
        if (value == null) {
            value = nonBlank(defaultProps().getProperty(key));
        }
        return value;
    }

    public static String get(String key, String fallback) {
        String value = get(key);
        return value == null ? fallback : value;
    }

    public static String getRequired(String key) {
        String value = get(key);
        if (value == null) {
            throw new FrameworkException("Required configuration '" + key + "' is not set. Provide it via env var "
                    + toEnvName(key) + ", -D" + key + ", config/local.properties or config/env/"
                    + getEnvironment() + ".properties");
        }
        return value;
    }

    public static int getInt(String key, int fallback) {
        String value = get(key);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new FrameworkException("Configuration '" + key + "' must be an integer but was '" + value + "'");
        }
    }

    /** @return TRUE/FALSE, or null when the key is unset. Anything other than true/false is rejected. */
    public static Boolean getBoolean(String key) {
        String value = get(key);
        if (value == null) {
            return null;
        }
        if ("true".equalsIgnoreCase(value.trim())) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(value.trim())) {
            return Boolean.FALSE;
        }
        throw new FrameworkException("Configuration '" + key + "' must be true or false but was '" + value + "'");
    }

    /**
     * Resolves a secret. A directly configured value (env/-D/local file) wins; otherwise, if
     * {@code <key>.ssm.parameter} is configured, the value is read from the secret store.
     * Returns null when neither is configured. The value is never logged by the framework.
     */
    public static String getSecret(String key) {
        String direct = get(key);
        if (direct != null) {
            return direct;
        }
        String parameter = get(key + SSM_SUFFIX);
        if (parameter == null) {
            return null;
        }
        return secretResolver().resolve(parameter);
    }

    /**
     * All keys starting with {@code prefix} (e.g. {@code api.header.}) merged across the file and
     * system-property layers, mapped suffix -&gt; value. Higher-precedence layers win per key.
     * Environment variables are intentionally not scanned for prefixes.
     */
    public static Map<String, String> getByPrefix(String prefix) {
        Map<String, String> result = new TreeMap<>();
        collect(result, defaultProps(), prefix);
        collect(result, environmentProps(), prefix);
        collect(result, localProps(), prefix);
        collect(result, System.getProperties(), prefix);
        return result;
    }

    // ------------------------------------------------------------------ typed convenience getters

    public static String getEnvironment() {
        String fromEnv = nonBlank(envLookup.apply("TEST_ENV"));
        if (fromEnv != null) {
            return fromEnv.toLowerCase(Locale.ROOT);
        }
        String fromProp = nonBlank(System.getProperty("test.env"));
        if (fromProp != null) {
            return fromProp.toLowerCase(Locale.ROOT);
        }
        String fromLocal = nonBlank(localProps().getProperty("environment"));
        if (fromLocal != null) {
            return fromLocal.toLowerCase(Locale.ROOT);
        }
        String fromDefaults = nonBlank(defaultProps().getProperty("environment"));
        return fromDefaults == null ? "qa" : fromDefaults.toLowerCase(Locale.ROOT);
    }

    public static String getProjectName() {
        return get("projectName", "MTMS E2E Test");
    }

    public static String getApiBaseUrl() {
        return getRequired("api.base.url");
    }

    public static String getApiUsername() {
        return getSecret("api.username");
    }

    public static String getApiPassword() {
        return getSecret("api.password");
    }

    public static String getUiUrl() {
        return getRequired("ui.url");
    }

    public static String getUiBrowser() {
        return get("ui.browser", "chrome");
    }

    /** @return TRUE/FALSE, or null when not configured (the driver then runs headed) */
    public static Boolean getUiHeadless() {
        return getBoolean("ui.headless");
    }

    /** @return {width, height}, or null to maximise. Width and height must be configured together. */
    public static int[] getUiWindowSize() {
        String width = get("ui.window.width");
        String height = get("ui.window.height");
        if (width == null && height == null) {
            return null;
        }
        if (width == null || height == null) {
            throw new FrameworkException("ui.window.width and ui.window.height must be configured together");
        }
        return new int[]{getInt("ui.window.width", 0), getInt("ui.window.height", 0)};
    }

    /** @return the remote Selenium Grid URL, or null to launch the browser locally */
    public static String getGridUrl() {
        return get("ui.grid.url");
    }

    public static int getUiWaitSeconds() {
        return getInt("ui.wait.seconds", 20);
    }

    public static String getUiUsername() {
        return getSecret("ui.username");
    }

    public static String getUiPassword() {
        return getSecret("ui.password");
    }

    public static String getParallelMode() {
        return get("parallel.mode", "none").toLowerCase(Locale.ROOT);
    }

    public static int getParallelThreadCount() {
        return getInt("parallel.thread.count", 4);
    }

    public static long getPerformanceThresholdMillis() {
        return getInt("performance.threshold.response.time.ms", 500);
    }

    // ------------------------------------------------------------------ lifecycle / test hooks

    /** Discards cached files so the next lookup re-reads them (used by tests and long-lived runners). */
    public static synchronized void reload() {
        defaults = null;
        local = null;
        environmentProps = null;
        loadedEnvironment = null;
        secretResolver = null;
    }

    /** Test hook: replaces the environment-variable source. Pass null to restore the real environment. */
    public static void setEnvLookup(Function<String, String> lookup) {
        envLookup = lookup == null ? System::getenv : lookup;
    }

    /** Test hook: replaces the secret store. Pass null to restore the SSM-backed default. */
    public static void setSecretResolver(SecretResolver resolver) {
        secretResolver = resolver;
    }

    // ------------------------------------------------------------------ internals

    private static SecretResolver secretResolver() {
        SecretResolver current = secretResolver;
        if (current == null) {
            synchronized (ConfigManager.class) {
                if (secretResolver == null) {
                    secretResolver = new ParameterStoreSecretResolver();
                }
                current = secretResolver;
            }
        }
        return current;
    }

    private static Properties defaultProps() {
        Properties props = defaults;
        if (props == null) {
            synchronized (ConfigManager.class) {
                if (defaults == null) {
                    defaults = loadClasspath(DEFAULTS_RESOURCE, true);
                }
                props = defaults;
            }
        }
        return props;
    }

    private static Properties localProps() {
        Properties props = local;
        if (props == null) {
            synchronized (ConfigManager.class) {
                if (local == null) {
                    Properties loaded = new Properties();
                    if (Files.isRegularFile(LOCAL_FILE)) {
                        try (InputStream in = Files.newInputStream(LOCAL_FILE)) {
                            loaded.load(in);
                        } catch (IOException e) {
                            throw new FrameworkException("Could not read " + LOCAL_FILE, e);
                        }
                    }
                    local = loaded;
                }
                props = local;
            }
        }
        return props;
    }

    private static Properties environmentProps() {
        String environment = getEnvironment();
        Properties props = environmentProps;
        if (props == null || !environment.equals(loadedEnvironment)) {
            synchronized (ConfigManager.class) {
                if (environmentProps == null || !environment.equals(loadedEnvironment)) {
                    environmentProps = loadClasspath(String.format(ENV_RESOURCE_PATTERN, environment), false);
                    loadedEnvironment = environment;
                }
                props = environmentProps;
            }
        }
        return props;
    }

    private static Properties loadClasspath(String resource, boolean required) {
        Properties props = new Properties();
        try (InputStream in = ConfigManager.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                if (required) {
                    throw new FrameworkException(resource + " not found on the classpath");
                }
                return props;
            }
            props.load(in);
        } catch (IOException e) {
            throw new FrameworkException("Could not read " + resource, e);
        }
        return props;
    }

    private static void collect(Map<String, String> target, Properties source, String prefix) {
        for (String name : source.stringPropertyNames()) {
            if (name.startsWith(prefix) && name.length() > prefix.length()) {
                String value = nonBlank(source.getProperty(name));
                if (value != null) {
                    target.put(name.substring(prefix.length()), value);
                }
            }
        }
    }

    private static String toEnvName(String key) {
        return key.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_');
    }

    private static String nonBlank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
