package com.tolaram.mtms.selftest;

import com.tolaram.mtms.config.ConfigManager;
import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.exceptions.VerificationFailedError;
import com.tolaram.mtms.listeners.ConvertBrokenToFailedListener;
import com.tolaram.mtms.listeners.ParallelSuiteListener;
import com.tolaram.mtms.reporting.AllureEnvironment;
import com.tolaram.mtms.reporting.ExtentManager;
import com.tolaram.mtms.ui.wrappers.BaseDriver;
import io.qameta.allure.model.Status;
import io.qameta.allure.util.ResultsUtils;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.testng.ITestResult;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;
import org.testng.xml.XmlSuite;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Properties;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;

/** UNIT/SELF-TEST: Allure environment file, Extent output, failure conversion and the parallel-mode listener. */
public class ReportingSelfTest {

    @AfterMethod(alwaysRun = true)
    public void reset() {
        System.clearProperty("parallel.mode");
        System.clearProperty("parallel.thread.count");
        System.clearProperty("api.base.url");
        BaseDriver.setDriver(null);
        ConfigManager.reload();
    }

    @Test
    public void allureEnvironmentFileHasNoSecretsOrQueryStrings() throws IOException {
        System.setProperty("api.base.url", "https://api.example.test/v1?token=SHOULD-NOT-APPEAR");
        System.setProperty("api.password", "do-not-write-this");
        try {
            Path dir = Files.createTempDirectory("allure-env");
            AllureEnvironment.createEnvironmentFile(dir);
            String text = Files.readString(dir.resolve("environment.properties"));
            Properties props = new Properties();
            try (InputStream in = Files.newInputStream(dir.resolve("environment.properties"))) {
                props.load(in);
            }
            assertEquals(props.getProperty("API Base URL"), "https://api.example.test/v1");
            assertEquals(props.getProperty("Environment"), "qa");
            assertTrue(props.containsKey("Browser"));
            assertFalse(text.contains("SHOULD-NOT-APPEAR"));
            assertFalse(text.contains("do-not-write-this"));
        } finally {
            System.clearProperty("api.password");
        }
    }

    @Test
    public void extentReportIsWrittenToDisk() {
        ExtentManager.startTest("selftest.extent", "writes the report").pass("ok");
        ExtentManager.endTest();
        ExtentManager.flush();
        Path report = Paths.get("target", "extent", "index.html");
        assertTrue(Files.isRegularFile(report), "Extent report missing at " + report.toAbsolutePath());
    }

    private static void fire(ITestResult result) {
        when(result.getStatus()).thenReturn(ITestResult.FAILURE);
        org.testng.IInvokedMethod method = mock(org.testng.IInvokedMethod.class);
        when(method.isTestMethod()).thenReturn(true);
        new ConvertBrokenToFailedListener().afterInvocation(method, result);
    }

    @Test
    public void unexpectedExceptionsBecomeFailuresNotBrokenTestsAndKeepTheirCause() {
        IllegalStateException boom = new IllegalStateException("unexpected");
        // Allure maps non-assertion throwables to BROKEN and AssertionErrors to FAILED.
        assertEquals(ResultsUtils.getStatus(boom).orElseThrow(), Status.BROKEN);

        ITestResult result = mock(ITestResult.class);
        when(result.getThrowable()).thenReturn(boom);
        fire(result);

        org.mockito.ArgumentCaptor<Throwable> captor = org.mockito.ArgumentCaptor.forClass(Throwable.class);
        verify(result).setThrowable(captor.capture());
        assertTrue(captor.getValue() instanceof AssertionError);
        assertSame(captor.getValue().getCause(), boom);
        assertEquals(ResultsUtils.getStatus(captor.getValue()).orElseThrow(), Status.FAILED);
        verify(result).setStatus(ITestResult.FAILURE);
    }

    @Test
    public void assertionErrorsAreLeftUntouched() {
        ITestResult result = mock(ITestResult.class);
        when(result.getThrowable()).thenReturn(new AssertionError("x"));
        fire(result);
        verify(result, never()).setThrowable(any());
    }

    @Test
    public void evidenceIsAttachedOnceForUnexpectedFailuresButNotForWrapperFailures() throws IOException {
        RemoteWebDriver driver = mock(RemoteWebDriver.class);
        when(driver.getScreenshotAs(OutputType.BYTES)).thenReturn(new byte[]{1});
        when(driver.getPageSource()).thenReturn("<html/>");
        BaseDriver.setDriver(driver);

        ITestResult plain = mock(ITestResult.class);
        when(plain.getThrowable()).thenReturn(new NullPointerException("npe"));
        String report = AllureProbe.capture(() -> fire(plain));
        assertTrue(report.contains("Failure evidence - screenshot"), report);
        assertTrue(report.contains("Failure evidence - page source"), report);

        for (Throwable alreadyDocumented : List.of(new VerificationFailedError("v"), new FrameworkException("f"))) {
            ITestResult wrapped = mock(ITestResult.class);
            when(wrapped.getThrowable()).thenReturn(alreadyDocumented);
            String wrappedReport = AllureProbe.capture(() -> fire(wrapped));
            assertFalse(wrappedReport.contains("Failure evidence"), "evidence duplicated for " + alreadyDocumented);
        }
    }

    @Test
    public void parallelModeIsAppliedFromConfigurationAndNoneLeavesSuitesAlone() {
        XmlSuite suite = new XmlSuite();
        new ParallelSuiteListener().alter(List.of(suite));
        assertEquals(suite.getParallel(), XmlSuite.ParallelMode.NONE);

        System.setProperty("parallel.mode", "classes");
        System.setProperty("parallel.thread.count", "3");
        new ParallelSuiteListener().alter(List.of(suite));
        assertEquals(suite.getParallel(), XmlSuite.ParallelMode.CLASSES);
        assertEquals(suite.getThreadCount(), 3);

        System.setProperty("parallel.mode", "sideways");
        assertThrows(IllegalArgumentException.class, () -> new ParallelSuiteListener().alter(List.of(new XmlSuite())));
    }
}
