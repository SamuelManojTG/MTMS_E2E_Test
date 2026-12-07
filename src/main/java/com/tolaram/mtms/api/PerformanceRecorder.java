package com.tolaram.mtms.api;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe response-time recorder (safe for parallel execution). Records samples per endpoint,
 * summarises them (avg/min/max/p95), checks them against a threshold and can export CSV.
 */
public class PerformanceRecorder {

    private static final Logger LOGGER = LogManager.getLogger(PerformanceRecorder.class);

    private final Map<String, List<Long>> metrics = new ConcurrentHashMap<>();

    public record Stats(String endpoint, int samples, double averageMs, long minMs, long maxMs, long p95Ms) {
    }

    public void record(String endpoint, long responseTimeMs) {
        metrics.computeIfAbsent(endpoint, k -> new CopyOnWriteArrayList<>()).add(responseTimeMs);
    }

    /** Per-endpoint statistics, sorted by endpoint. */
    public Map<String, Stats> summary() {
        Map<String, Stats> result = new TreeMap<>();
        metrics.forEach((endpoint, samples) -> {
            List<Long> sorted = new ArrayList<>(samples);
            if (sorted.isEmpty()) {
                return;
            }
            Collections.sort(sorted);
            double avg = sorted.stream().mapToLong(Long::longValue).average().orElse(0);
            int p95Index = (int) Math.ceil(0.95 * sorted.size()) - 1;
            result.put(endpoint, new Stats(endpoint, sorted.size(), avg, sorted.get(0),
                    sorted.get(sorted.size() - 1), sorted.get(Math.max(0, p95Index))));
        });
        return result;
    }

    /** Logs a summary table through Log4j2. */
    public void generateReport() {
        LOGGER.info("=== Performance Report ===");
        summary().values().forEach(s -> LOGGER.info("{} - Avg: {}ms, Min: {}ms, Max: {}ms, P95: {}ms, Samples: {}",
                s.endpoint(), String.format("%.2f", s.averageMs()), s.minMs(), s.maxMs(), s.p95Ms(), s.samples()));
    }

    /** @return endpoints whose p95 exceeds {@code thresholdMs} (empty when all are within the threshold) */
    public List<String> endpointsOverThreshold(long thresholdMs) {
        List<String> offenders = new ArrayList<>();
        summary().values().forEach(s -> {
            if (s.p95Ms() > thresholdMs) {
                offenders.add(s.endpoint() + " (p95 " + s.p95Ms() + "ms)");
            }
        });
        return offenders;
    }

    /** Throws AssertionError listing every endpoint whose p95 exceeds the threshold. */
    public void assertWithinThreshold(long thresholdMs) {
        List<String> offenders = endpointsOverThreshold(thresholdMs);
        if (!offenders.isEmpty()) {
            throw new AssertionError("Response-time threshold of " + thresholdMs + "ms exceeded by: " + offenders);
        }
    }

    public void exportCsv(Path file) throws IOException {
        StringBuilder csv = new StringBuilder("endpoint,samples,avg_ms,min_ms,max_ms,p95_ms\n");
        summary().values().forEach(s -> csv.append(String.join(",", s.endpoint().replace(",", ";"),
                String.valueOf(s.samples()), String.format("%.2f", s.averageMs()),
                String.valueOf(s.minMs()), String.valueOf(s.maxMs()), String.valueOf(s.p95Ms()))).append('\n'));
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Files.writeString(file, csv.toString(), StandardCharsets.UTF_8);
    }

    public void clear() {
        metrics.clear();
    }
}
