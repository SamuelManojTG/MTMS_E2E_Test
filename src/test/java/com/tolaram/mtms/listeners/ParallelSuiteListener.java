package com.tolaram.mtms.listeners;

import com.tolaram.mtms.config.ConfigManager;
import org.testng.IAlterSuiteListener;
import org.testng.xml.XmlSuite;

import java.util.List;
import java.util.Locale;

/**
 * Applies parallel execution from configuration so suites need no edits:
 * {@code parallel.mode} = none | classes | methods | tests and {@code parallel.thread.count}
 * (env PARALLEL_MODE / PARALLEL_THREAD_COUNT, -D, or config files). {@code none} leaves the suite XML as written.
 */
public class ParallelSuiteListener implements IAlterSuiteListener {

    @Override
    public void alter(List<XmlSuite> suites) {
        String mode = ConfigManager.getParallelMode();
        if ("none".equals(mode)) {
            return;
        }
        XmlSuite.ParallelMode parallel;
        try {
            parallel = XmlSuite.ParallelMode.valueOf(mode.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("parallel.mode must be none, classes, methods or tests but was '" + mode + "'");
        }
        int threads = ConfigManager.getParallelThreadCount();
        for (XmlSuite suite : suites) {
            suite.setParallel(parallel);
            suite.setThreadCount(threads);
        }
    }
}
