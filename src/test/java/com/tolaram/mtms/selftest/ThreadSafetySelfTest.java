package com.tolaram.mtms.selftest;

import com.tolaram.mtms.api.PerformanceRecorder;
import com.tolaram.mtms.ui.wrappers.BaseDriver;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.testng.annotations.Test;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.Mockito.mock;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;

/** UNIT/SELF-TEST: thread safety of the thread-bound driver and the performance recorder. No shared fixtures. */
public class ThreadSafetySelfTest {

    private static final Set<Integer> DRIVER_IDS = ConcurrentHashMap.newKeySet();
    private static final PerformanceRecorder RECORDER = new PerformanceRecorder();

    /** Each thread must see only its own driver: this is what makes parallel=classes safe. */
    @Test(threadPoolSize = 8, invocationCount = 8)
    public void driverIsBoundPerThread() throws Exception {
        RemoteWebDriver mine = mock(RemoteWebDriver.class);
        BaseDriver.setDriver(mine);
        try {
            Thread.sleep(50); // let the other threads bind theirs
            assertSame(BaseDriver.getDriver(), mine, "another thread's driver leaked into this thread");
            assertTrue(DRIVER_IDS.add(System.identityHashCode(mine)));
        } finally {
            BaseDriver.setDriver(null);
        }
        assertNull(BaseDriver.getDriver());
    }

    @Test(threadPoolSize = 8, invocationCount = 8)
    public void performanceRecorderLosesNoSamplesUnderConcurrency() {
        for (int i = 0; i < 500; i++) {
            RECORDER.record("GET /thing", i);
        }
    }

    @Test(dependsOnMethods = "performanceRecorderLosesNoSamplesUnderConcurrency", alwaysRun = true)
    public void recorderTotalsAreExact() {
        PerformanceRecorder.Stats stats = RECORDER.summary().get("GET /thing");
        assertEquals(stats.samples(), 8 * 500);
        assertEquals(stats.minMs(), 0);
        assertEquals(stats.maxMs(), 499);
        assertEquals(stats.p95Ms(), 474);
        assertTrue(RECORDER.endpointsOverThreshold(100).size() == 1);
        RECORDER.assertWithinThreshold(500);
    }
}
