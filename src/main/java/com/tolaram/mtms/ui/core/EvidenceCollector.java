package com.tolaram.mtms.ui.core;

import io.qameta.allure.Allure;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/**
 * Attaches failure evidence (screenshot, page source) to the Allure report. Every method is null-safe
 * and never throws: collecting evidence must not mask the failure being reported.
 */
public final class EvidenceCollector {

    private static final Logger LOGGER = LogManager.getLogger(EvidenceCollector.class);

    private EvidenceCollector() {
    }

    /** @return the PNG bytes that were attached, or an empty array when none could be captured */
    public static byte[] attachScreenshot(WebDriver driver, String name) {
        if (!(driver instanceof TakesScreenshot)) {
            LOGGER.debug("No screenshot-capable driver - skipping screenshot '{}'", name);
            return new byte[0];
        }
        try {
            byte[] png = ((TakesScreenshot) driver).getScreenshotAs(OutputType.BYTES);
            Allure.addAttachment(name, "image/png", new ByteArrayInputStream(png), ".png");
            return png;
        } catch (Exception e) {
            LOGGER.warn("Could not capture screenshot '{}': {}", name, e.getClass().getSimpleName());
            return new byte[0];
        }
    }

    /** @return the HTML that was attached, or null when it could not be captured */
    public static String attachPageSource(WebDriver driver, String name) {
        if (driver == null) {
            return null;
        }
        try {
            String source = driver.getPageSource();
            if (source != null) {
                Allure.addAttachment(name, "text/html", new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), ".html");
            }
            return source;
        } catch (Exception e) {
            LOGGER.warn("Could not capture page source '{}': {}", name, e.getClass().getSimpleName());
            return null;
        }
    }

    /** Screenshot plus page source under one label. */
    public static void attachAll(WebDriver driver, String label) {
        attachScreenshot(driver, label + " - screenshot");
        attachPageSource(driver, label + " - page source");
    }
}
