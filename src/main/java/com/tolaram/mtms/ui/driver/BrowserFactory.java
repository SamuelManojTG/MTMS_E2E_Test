package com.tolaram.mtms.ui.driver;

import com.tolaram.mtms.exceptions.FrameworkException;
import io.github.bonigarcia.wdm.WebDriverManager;
import org.openqa.selenium.MutableCapabilities;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.edge.EdgeDriver;
import org.openqa.selenium.edge.EdgeOptions;
import org.openqa.selenium.firefox.FirefoxDriver;
import org.openqa.selenium.firefox.FirefoxOptions;
import org.openqa.selenium.ie.InternetExplorerDriver;
import org.openqa.selenium.ie.InternetExplorerOptions;
import org.openqa.selenium.remote.RemoteWebDriver;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Builds browser option sets and drivers. Option building is separate from launching so the
 * configuration (headless, window size, remote Grid) can be verified without starting a browser.
 */
public final class BrowserFactory {

    private BrowserFactory() {
    }

    /**
     * Creates a driver: a {@link RemoteWebDriver} against {@code gridUrl} when it is set, otherwise a local browser.
     *
     * @param headless   TRUE = headless, FALSE/null = headed
     * @param windowSize {width, height} or null (the caller maximises)
     */
    public static RemoteWebDriver create(String browser, Boolean headless, int[] windowSize, String gridUrl) {
        String name = normalise(browser);
        MutableCapabilities options = buildOptions(name, headless, windowSize, gridUrl != null);
        try {
            if (gridUrl != null) {
                return new RemoteWebDriver(URI.create(gridUrl).toURL(), options);
            }
            return createLocal(name, options);
        } catch (MalformedURLException | IllegalArgumentException e) {
            throw new FrameworkException("ui.grid.url is not a valid URL", e);
        }
    }

    /** @param remote true when the options will be sent to a Grid (no local profile directory is created) */
    public static MutableCapabilities buildOptions(String browser, Boolean headless, int[] windowSize, boolean remote) {
        boolean runHeadless = Boolean.TRUE.equals(headless);
        switch (normalise(browser)) {
            case "chrome":
                ChromeOptions chrome = new ChromeOptions();
                if (runHeadless) {
                    chrome.addArguments("--headless=new");
                }
                if (windowSize != null) {
                    chrome.addArguments("--window-size=" + windowSize[0] + "," + windowSize[1]);
                }
                chrome.addArguments("--no-sandbox", "--disable-dev-shm-usage", "--remote-allow-origins=*");
                chrome.setAcceptInsecureCerts(true);
                if (!remote) {
                    // Isolated profile per run: avoids collisions with a running Chrome and between parallel sessions.
                    chrome.addArguments("--user-data-dir=" + tempProfileDir());
                }
                return chrome;
            case "firefox":
                FirefoxOptions firefox = new FirefoxOptions();
                if (runHeadless) {
                    firefox.addArguments("-headless");
                }
                if (windowSize != null) {
                    firefox.addArguments("--width=" + windowSize[0], "--height=" + windowSize[1]);
                }
                firefox.setAcceptInsecureCerts(true);
                return firefox;
            case "edge":
                EdgeOptions edge = new EdgeOptions();
                if (runHeadless) {
                    edge.addArguments("--headless=new");
                }
                if (windowSize != null) {
                    edge.addArguments("--window-size=" + windowSize[0] + "," + windowSize[1]);
                }
                edge.addArguments("--no-sandbox", "--disable-dev-shm-usage", "--remote-allow-origins=*");
                edge.setAcceptInsecureCerts(true);
                return edge;
            case "ie":
                return new InternetExplorerOptions();
            default:
                throw new FrameworkException("Unsupported browser '" + browser + "'. Use chrome, firefox, edge or ie.");
        }
    }

    private static RemoteWebDriver createLocal(String name, MutableCapabilities options) {
        switch (name) {
            case "chrome":
                WebDriverManager.chromedriver().setup();
                return new ChromeDriver((ChromeOptions) options);
            case "firefox":
                WebDriverManager.firefoxdriver().setup();
                return new FirefoxDriver((FirefoxOptions) options);
            case "edge":
                WebDriverManager.edgedriver().setup();
                return new EdgeDriver((EdgeOptions) options);
            case "ie":
                WebDriverManager.iedriver().setup();
                return new InternetExplorerDriver((InternetExplorerOptions) options);
            default:
                throw new FrameworkException("Unsupported browser '" + name + "'");
        }
    }

    private static String tempProfileDir() {
        try {
            return Files.createTempDirectory("chrome-profile-").toAbsolutePath().toString();
        } catch (IOException e) {
            throw new FrameworkException("Could not create a temporary browser profile directory", e);
        }
    }

    private static String normalise(String browser) {
        if (browser == null || browser.isBlank()) {
            throw new FrameworkException("Browser name must not be blank");
        }
        return browser.trim().toLowerCase(Locale.ROOT);
    }
}
