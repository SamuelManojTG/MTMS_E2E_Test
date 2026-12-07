package com.tolaram.mtms.selftest;

import com.tolaram.mtms.api.ApiSession;
import com.tolaram.mtms.api.PerformanceRecorder;
import com.tolaram.mtms.api.ResponseAssertions;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;

/** UNIT/SELF-TEST: response assertions, masking and the performance recorder's reporting features. */
public class ApiSupportSelfTest {

    private static Response response(int status, String json, long timeMs, String contentType) {
        Response r = mock(Response.class);
        when(r.getStatusCode()).thenReturn(status);
        when(r.jsonPath()).thenReturn(JsonPath.from(json));
        when(r.getTime()).thenReturn(timeMs);
        when(r.getContentType()).thenReturn(contentType);
        return r;
    }

    @Test
    public void statusAssertions() {
        Response r = response(201, "{}", 5, "application/json");
        ResponseAssertions.requireStatus(r, 201);
        ResponseAssertions.requireStatusIn(r, 200, 201);
        ResponseAssertions.requireSuccess(r);
        assertThrows(AssertionError.class, () -> ResponseAssertions.requireStatus(r, 200));
        assertThrows(AssertionError.class, () -> ResponseAssertions.requireStatusIn(r, 400, 404));
        assertThrows(AssertionError.class, () -> ResponseAssertions.requireSuccess(response(500, "{}", 1, null)));
    }

    @Test
    public void fieldAssertions() {
        Response r = response(200, "{\"data\":{\"id\":7,\"tags\":[\"a\"],\"empty\":[]}}", 5, "application/json");
        ResponseAssertions.requireField(r, "data.id");
        ResponseAssertions.requireFieldEquals(r, "data.id", 7);
        ResponseAssertions.requireNonEmptyList(r, "data.tags");
        assertThrows(AssertionError.class, () -> ResponseAssertions.requireField(r, "data.missing"));
        assertThrows(AssertionError.class, () -> ResponseAssertions.requireFieldEquals(r, "data.id", 8));
        assertThrows(AssertionError.class, () -> ResponseAssertions.requireNonEmptyList(r, "data.empty"));
        ResponseAssertions.requireContentTypeContains(r, "json");
        assertThrows(AssertionError.class, () -> ResponseAssertions.requireContentTypeContains(r, "xml"));
    }

    @Test
    public void responseTimeThreshold() {
        ResponseAssertions.requireResponseTimeBelow(response(200, "{}", 100, null), 500);
        assertThrows(AssertionError.class, () -> ResponseAssertions.requireResponseTimeBelow(response(200, "{}", 900, null), 500));
    }

    @Test
    public void sessionToStringNeverExposesTheToken() {
        assertFalse(new ApiSession("u", "super-secret-token").toString().contains("super-secret-token"));
    }

    @Test
    public void recorderComputesPercentilesChecksThresholdsAndExportsCsv() throws IOException {
        PerformanceRecorder recorder = new PerformanceRecorder();
        for (int i = 1; i <= 100; i++) {
            recorder.record("GET /slow", i * 10L); // 10..1000 ms
            recorder.record("GET /fast", 5);
        }
        PerformanceRecorder.Stats slow = recorder.summary().get("GET /slow");
        assertEquals(slow.samples(), 100);
        assertEquals(slow.p95Ms(), 950);
        assertEquals(recorder.endpointsOverThreshold(500).size(), 1);
        assertThrows(AssertionError.class, () -> recorder.assertWithinThreshold(500));
        recorder.assertWithinThreshold(1000);

        Path csv = Files.createTempFile("perf", ".csv");
        recorder.exportCsv(csv);
        String content = Files.readString(csv);
        assertTrue(content.startsWith("endpoint,samples,avg_ms,min_ms,max_ms,p95_ms"));
        assertTrue(content.contains("GET /fast,100,5.00,5,5,5"), content);
        recorder.clear();
        assertTrue(recorder.summary().isEmpty());
    }
}
