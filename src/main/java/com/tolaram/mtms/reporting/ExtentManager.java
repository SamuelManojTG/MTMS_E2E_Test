package com.tolaram.mtms.reporting;

import com.aventstack.extentreports.ExtentReports;
import com.aventstack.extentreports.ExtentTest;
import com.aventstack.extentreports.reporter.ExtentSparkReporter;
import com.tolaram.mtms.config.ConfigManager;

/**
 * Owns the single {@link ExtentReports} instance and a per-thread {@link ExtentTest}, so parallel
 * classes write to the same HTML report without sharing mutable test state. The report is written to
 * {@code target/extent/index.html} (override with {@code extent.report.dir}).
 */
public final class ExtentManager {

    private static final ThreadLocal<ExtentTest> CURRENT = new ThreadLocal<>();
    private static volatile ExtentReports reports;

    private ExtentManager() {
    }

    public static ExtentReports getReports() {
        ExtentReports local = reports;
        if (local == null) {
            synchronized (ExtentManager.class) {
                if (reports == null) {
                    String dir = ConfigManager.get("extent.report.dir", "target/extent");
                    ExtentSparkReporter spark = new ExtentSparkReporter(dir + "/index.html");
                    spark.config().setDocumentTitle(ConfigManager.getProjectName());
                    spark.config().setReportName(ConfigManager.getProjectName() + " - " + ConfigManager.getEnvironment());
                    ExtentReports created = new ExtentReports();
                    created.attachReporter(spark);
                    created.setSystemInfo("Environment", ConfigManager.getEnvironment());
                    created.setSystemInfo("Browser", ConfigManager.getUiBrowser());
                    reports = created;
                }
                local = reports;
            }
        }
        return local;
    }

    public static ExtentTest startTest(String name, String description) {
        ExtentTest test = getReports().createTest(name, description);
        CURRENT.set(test);
        return test;
    }

    /** @return this thread's current test, or null outside a test */
    public static ExtentTest current() {
        return CURRENT.get();
    }

    public static void endTest() {
        CURRENT.remove();
    }

    /** Writes the report to disk. Safe to call more than once. */
    public static void flush() {
        ExtentReports local = reports;
        if (local != null) {
            local.flush();
        }
    }
}
