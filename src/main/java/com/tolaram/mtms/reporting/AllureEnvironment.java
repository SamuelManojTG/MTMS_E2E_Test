package com.tolaram.mtms.reporting;

import com.tolaram.mtms.config.ConfigManager;
import com.tolaram.mtms.exceptions.FrameworkException;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Writes Allure's {@code environment.properties} (shown on the report's Overview page). Contains only
 * non-secret values; URLs are written without query strings.
 */
public final class AllureEnvironment {

    private AllureEnvironment() {
    }

    public static void createEnvironmentFile() {
        createEnvironmentFile(Paths.get(System.getProperty("allure.results.directory", "target/allure-results")));
    }

    public static void createEnvironmentFile(Path resultsDir) {
        Properties env = new Properties();
        env.setProperty("Project", ConfigManager.getProjectName());
        env.setProperty("Environment", ConfigManager.getEnvironment());
        env.setProperty("Browser", ConfigManager.getUiBrowser());
        String headless = ConfigManager.get("ui.headless");
        if (headless != null) {
            env.setProperty("Headless", headless);
        }
        env.setProperty("Execution", ConfigManager.getGridUrl() != null ? "Remote Grid" : "Local");
        env.setProperty("Parallel", ConfigManager.getParallelMode());
        String apiBase = ConfigManager.get("api.base.url");
        if (apiBase != null) {
            env.setProperty("API Base URL", stripQuery(apiBase));
        }
        String uiUrl = ConfigManager.get("ui.url");
        if (uiUrl != null) {
            env.setProperty("UI URL", stripQuery(uiUrl));
        }
        env.setProperty("Java", System.getProperty("java.version"));

        try {
            Files.createDirectories(resultsDir);
            try (OutputStream out = Files.newOutputStream(resultsDir.resolve("environment.properties"))) {
                env.store(out, "Allure Environment Properties");
            }
        } catch (IOException e) {
            throw new FrameworkException("Could not write the Allure environment file to " + resultsDir, e);
        }
    }

    private static String stripQuery(String url) {
        int cut = url.length();
        for (char c : new char[]{'?', '#'}) {
            int i = url.indexOf(c);
            if (i >= 0 && i < cut) {
                cut = i;
            }
        }
        return url.substring(0, cut);
    }
}
