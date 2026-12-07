package com.tolaram.mtms.listeners;

import com.aventstack.extentreports.ExtentTest;
import com.tolaram.mtms.reporting.ExtentManager;
import org.testng.ITestContext;
import org.testng.ITestListener;
import org.testng.ITestResult;

/** Mirrors every TestNG result into the ExtentReports HTML report (target/extent/index.html). */
public class ExtentTestNGListener implements ITestListener {

    @Override
    public void onTestStart(ITestResult result) {
        String description = result.getMethod().getDescription();
        ExtentManager.startTest(result.getTestClass().getRealClass().getSimpleName() + "." + result.getMethod().getMethodName(),
                description == null ? "" : description);
    }

    @Override
    public void onTestSuccess(ITestResult result) {
        ExtentTest test = ExtentManager.current();
        if (test != null) {
            test.pass("Passed");
        }
        ExtentManager.endTest();
    }

    @Override
    public void onTestFailure(ITestResult result) {
        ExtentTest test = ExtentManager.current();
        if (test != null) {
            test.fail(result.getThrowable());
        }
        ExtentManager.endTest();
    }

    @Override
    public void onTestSkipped(ITestResult result) {
        ExtentTest test = ExtentManager.current();
        if (test == null) { // skipped before it started (dependency / failed config)
            test = ExtentManager.startTest(result.getMethod().getMethodName(), "");
        }
        test.skip(result.getThrowable() == null ? "Skipped" : result.getThrowable().getMessage());
        ExtentManager.endTest();
    }

    @Override
    public void onFinish(ITestContext context) {
        ExtentManager.flush();
    }
}
