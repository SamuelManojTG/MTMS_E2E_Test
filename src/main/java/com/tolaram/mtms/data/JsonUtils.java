package com.tolaram.mtms.data;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.ui.core.FileUtils;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON test-data reading. Paths resolve on the classpath first, then the file system. */
public final class JsonUtils {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JsonUtils() {
    }

    /** Reads a JSON array of objects into rows; nested values stay as Map/List/primitive objects. */
    public static List<Map<String, Object>> readRecords(String path) {
        try (InputStream in = FileUtils.getStream(path)) {
            JsonNode root = MAPPER.readTree(in);
            if (root == null || !root.isArray()) {
                throw new FrameworkException("JSON test data in " + path + " must be an array of objects");
            }
            return MAPPER.convertValue(root, new TypeReference<List<Map<String, Object>>>() { });
        } catch (IOException e) {
            throw new FrameworkException("Failed to read JSON file: " + path, e);
        }
    }

    /** Same as {@link #readRecords} but every value is flattened to its text form (nested values as JSON). */
    public static List<Map<String, String>> readStringRecords(String path) {
        List<Map<String, String>> rows = new java.util.ArrayList<>();
        for (Map<String, Object> record : readRecords(path)) {
            Map<String, String> row = new LinkedHashMap<>();
            record.forEach((k, v) -> row.put(k, toText(v)));
            rows.add(row);
        }
        return rows;
    }

    /** Binds a JSON document (object or array) to a type. */
    public static <T> T read(String path, Class<T> type) {
        try (InputStream in = FileUtils.getStream(path)) {
            return MAPPER.readValue(in, type);
        } catch (IOException e) {
            throw new FrameworkException("Failed to read JSON file: " + path, e);
        }
    }

    public static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (IOException e) {
            throw new FrameworkException("Could not serialise value to JSON", e);
        }
    }

    private static String toText(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Map || value instanceof List) {
            return toJson(value);
        }
        return String.valueOf(value);
    }
}
