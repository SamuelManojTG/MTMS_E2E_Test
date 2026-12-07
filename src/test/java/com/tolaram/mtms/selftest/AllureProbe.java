package com.tolaram.mtms.selftest;

import io.qameta.allure.Allure;
import io.qameta.allure.AllureLifecycle;
import io.qameta.allure.model.Status;
import io.qameta.allure.model.TestResult;
import io.qameta.allure.FileSystemResultsWriter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Runs code inside a fake Allure test case that writes to a private temp directory, so self-tests can
 * inspect steps and attachments without ever touching the real report. The previous lifecycle is restored.
 */
final class AllureProbe {

    private AllureProbe() {
    }

    /** @return the concatenated content of every JSON file the probe wrote (results, attachments metadata) */
    static String capture(Runnable body) throws IOException {
        Path dir = Files.createTempDirectory("allure-probe-");
        AllureLifecycle original = Allure.getLifecycle();
        AllureLifecycle probe = new AllureLifecycle(new FileSystemResultsWriter(dir));
        Allure.setLifecycle(probe);
        String uuid = UUID.randomUUID().toString();
        try {
            probe.scheduleTestCase(new TestResult().setUuid(uuid).setName("probe").setStatus(Status.PASSED));
            probe.startTestCase(uuid);
            try {
                body.run();
            } catch (RuntimeException | AssertionError ignored) {
                // The probe inspects what was reported; the caller asserts on exceptions separately.
            }
            probe.stopTestCase(uuid);
            probe.writeTestCase(uuid);
        } finally {
            Allure.setLifecycle(original);
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(p -> {
                try {
                    return p.getFileName() + "\n" + Files.readString(p, StandardCharsets.UTF_8);
                } catch (IOException | RuntimeException e) {
                    return p.getFileName() + "\n<binary>";
                }
            }).collect(Collectors.joining("\n"));
        }
    }
}
