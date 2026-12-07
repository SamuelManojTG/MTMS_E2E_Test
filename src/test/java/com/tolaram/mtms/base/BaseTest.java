package com.tolaram.mtms.base;

import com.tolaram.mtms.config.ConfigManager;
import com.tolaram.mtms.ui.wrappers.BaseDriver;
import org.testng.ITestResult;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;

/**
 * Base class for UI tests. Starts the configured browser before the class and quits it afterwards.
 * <p>
 * Lifecycle methods use {@code alwaysRun = true} so TestNG group filters (e.g. {@code -Dgroups=smoke})
 * never skip browser setup/teardown. The driver is bound to the executing thread, so classes can run in
 * parallel ({@code parallel.mode=classes}). Set {@code ui.driver.scope=method} to start one browser per
 * test method instead (required for {@code parallel.mode=methods}).
 */
public abstract class BaseTest extends BaseDriver {

    private static boolean perMethod() {
        return "method".equalsIgnoreCase(ConfigManager.get("ui.driver.scope", "class"));
    }

    /** The URL opened at start-up; override for a test class that targets a different application. */
    protected String startUrl() {
        return ConfigManager.getUiUrl();
    }

    protected String browserName() {
        return ConfigManager.getUiBrowser();
    }

    @BeforeClass(alwaysRun = true)
    public void startBrowserForClass() {
        if (!perMethod()) {
            startApp(browserName(), startUrl());
        }
    }

    @org.testng.annotations.BeforeMethod(alwaysRun = true)
    public void startBrowserForMethod() {
        if (perMethod()) {
            startApp(browserName(), startUrl());
        }
    }

    @AfterMethod(alwaysRun = true)
    public void captureFinalState(ITestResult result) {
        if (getDriver() != null) {
            attachScreenshot("Final state: " + result.getMethod().getMethodName());
        }
        if (perMethod()) {
            quitBrowser();
        }
    }

    @AfterClass(alwaysRun = true)
    public void quitBrowserForClass() {
        if (!perMethod() && getDriver() != null) {
            quitBrowser();
        }
    }
}
