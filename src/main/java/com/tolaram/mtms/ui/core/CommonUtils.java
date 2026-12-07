package com.tolaram.mtms.ui.core;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Small helpers shared by tests. */
public final class CommonUtils {

    private static final AtomicLong LAST = new AtomicLong();

    private CommonUtils() {
    }

    /** @return today's date as dd/MM/yyyy */
    public static String getCurrentDate() {
        return LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    /** @return a number that is unique within this JVM, even for calls in the same millisecond or across threads */
    public static long getUniqueNumber() {
        long now = System.currentTimeMillis();
        return LAST.updateAndGet(prev -> Math.max(prev + 1, now));
    }

    /** @return a unique suffix such as {@code qa-3f9c1a7b}, handy for naming test records */
    public static String uniqueName(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
