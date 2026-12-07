package com.tolaram.mtms.listeners;

import com.tolaram.mtms.base.BaseApiTest;
import com.tolaram.mtms.reporting.AllureEnvironment;
import com.tolaram.mtms.reporting.ExtentManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.testng.ISuite;
import org.testng.ISuiteListener;

import java.nio.file.Paths;

/** Suite-level reporting: Allure environment file at start; Extent flush and performance summary at the end. */
public class ReportingSuiteListener implements ISuiteListener {

    private static final Logger LOGGER = LogManager.getLogger(ReportingSuiteListener.class);

    @Override
    public void onStart(ISuite suite) {
        try {
            AllureEnvironment.createEnvironmentFile();
        } catch (Exception e) {
            // Reporting problems must never stop the run.
            LOGGER.warn("Could not write the Allure environment file: {}", e.getMessage());
        }
    }

    @Override
    public void onFinish(ISuite suite) {
        ExtentManager.flush();
        if (!BaseApiTest.PERFORMANCE.summary().isEmpty()) {
            BaseApiTest.PERFORMANCE.generateReport();
            try {
                BaseApiTest.PERFORMANCE.exportCsv(Paths.get("target", "performance", "summary.csv"));
            } catch (Exception e) {
                LOGGER.warn("Could not export the performance summary: {}", e.getMessage());
            }
        }
    }
}
