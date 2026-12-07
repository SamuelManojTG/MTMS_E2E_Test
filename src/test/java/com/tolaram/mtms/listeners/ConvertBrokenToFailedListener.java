package com.tolaram.mtms.listeners;

import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.exceptions.VerificationFailedError;
import com.tolaram.mtms.ui.core.EvidenceCollector;
import com.tolaram.mtms.ui.wrappers.BaseDriver;
import org.testng.IInvokedMethod;
import org.testng.IInvokedMethodListener;
import org.testng.ITestResult;

/**
 * Converts unexpected throwables into {@link AssertionError}s so Allure reports FAILED instead of BROKEN,
 * and attaches a screenshot and the page source from the thread's browser when the failure did not
 * already carry that evidence. The original throwable stays as the cause.
 */
public class ConvertBrokenToFailedListener implements IInvokedMethodListener {

    /**
     * Runs in {@code afterInvocation}, i.e. BEFORE the {@code onTestFailure} callbacks, so Allure's own listener
     * already sees the converted throwable (converting in onTestFailure is too late: Allure reads it first).
     */
    @Override
    public void afterInvocation(IInvokedMethod method, ITestResult result) {
        if ((method.isTestMethod() || method.isConfigurationMethod()) && result.getStatus() == ITestResult.FAILURE) {
            convert(result);
        }
    }

    private void convert(ITestResult result) {
        Throwable thrown = result.getThrowable();
        if (thrown == null) {
            return;
        }
        if (!hasEvidence(thrown)) {
            EvidenceCollector.attachAll(BaseDriver.getDriver(), "Failure evidence");
        }
        if (!(thrown instanceof AssertionError)) {
            result.setThrowable(new AssertionError(thrown.getClass().getSimpleName() + " - " + thrown.getMessage(), thrown));
        }
        result.setStatus(ITestResult.FAILURE);
    }

    /** True when the wrapper already attached evidence for this failure. */
    private static boolean hasEvidence(Throwable thrown) {
        for (Throwable t = thrown; t != null; t = t.getCause()) {
            if (t instanceof FrameworkException || t instanceof VerificationFailedError) {
                return true;
            }
        }
        return false;
    }
}
