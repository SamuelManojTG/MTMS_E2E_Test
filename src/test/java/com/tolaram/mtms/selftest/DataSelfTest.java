package com.tolaram.mtms.selftest;

import com.tolaram.mtms.data.ExcelUtils;
import com.tolaram.mtms.data.JsonUtils;
import com.tolaram.mtms.data.TestDataSource;
import com.tolaram.mtms.dataproviders.ExcelDataProvider;
import com.tolaram.mtms.dataproviders.JsonDataProvider;
import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.ui.core.CommonUtils;
import com.tolaram.mtms.ui.core.FileUtils;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.assertThrows;

/** UNIT/SELF-TEST: Excel/JSON readers and the data providers - called directly AND driven by TestNG itself. */
public class DataSelfTest {

    private static final String XLSX = "target/selftest/users.xlsx";
    private static final List<String> EXCEL_SEEN = new CopyOnWriteArrayList<>();
    private static final List<Object> JSON_SEEN = new CopyOnWriteArrayList<>();

    @BeforeClass(alwaysRun = true) // must also run when a -Dgroups filter selects only the data-driven tests
    public void createWorkbook() throws IOException {
        Files.createDirectories(Paths.get("target/selftest"));
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Valid");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("name");
            header.createCell(1).setCellValue("age");
            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("Asha");
            r1.createCell(1).setCellValue(42); // numeric cell: must read back as "42", not "42.0"
            Row r2 = sheet.createRow(2);
            r2.createCell(0).setCellValue("Ben");
            r2.createCell(1).setCellValue(7);
            sheet.createRow(3); // blank row is skipped
            try (FileOutputStream out = new FileOutputStream(XLSX)) {
                wb.write(out);
            }
        }
    }

    // ---- driven by TestNG itself ----

    @Test(dataProvider = "excelData", dataProviderClass = ExcelDataProvider.class, groups = "driven")
    @TestDataSource(file = XLSX, sheet = "Valid")
    public void excelRowsDriveTheTest(Map<String, String> row) {
        EXCEL_SEEN.add(row.get("name") + ":" + row.get("age"));
    }

    @Test(dataProvider = "jsonData", dataProviderClass = JsonDataProvider.class, groups = "driven")
    @TestDataSource(file = "test-data/selftest/users.json")
    public void jsonRowsDriveTheTest(Map<String, Object> row) {
        JSON_SEEN.add(row.get("name") + ":" + row.get("roles"));
    }

    @Test(dependsOnGroups = "driven")
    public void testNgReallyInvokedTheProvidersWithEveryRow() {
        assertEquals(new HashSet<>(EXCEL_SEEN), Set.of("Asha:42", "Ben:7"));
        assertEquals(new HashSet<>(JSON_SEEN), Set.of("Cleo:[admin, qa]", "Dev:[viewer]"));
    }

    // ---- direct calls ----

    @Test
    public void excelReaderReturnsDisplayedValuesAndSkipsBlankRows() {
        List<Map<String, String>> rows = ExcelUtils.readExcel(XLSX, "Valid");
        assertEquals(rows.size(), 2);
        assertEquals(rows.get(0).get("age"), "42");
        assertThrows(FrameworkException.class, () -> ExcelUtils.readExcel(XLSX, "NoSuchSheet"));
        assertThrows(FrameworkException.class, () -> ExcelUtils.readExcel("target/selftest/nope.xlsx", "Valid"));
    }

    @Test
    public void excelWriterRoundTripsAndCreatesParentDirectories() throws IOException {
        Path out = Paths.get("target/selftest/out/nested/rt.xlsx");
        Files.deleteIfExists(out);
        List<Map<String, String>> rows = List.of(Map.of("a", "1", "b", "x"), Map.of("a", "2", "b", "y"));
        ExcelUtils.writeExcel(rows, List.of("a", "b"), out.toString(), "Data");
        assertEquals(ExcelUtils.readExcel(out.toString(), "Data"), rows);
    }

    @Test
    public void jsonReaderHandlesRecordsAndNestedValues() {
        List<Map<String, Object>> rows = JsonUtils.readRecords("test-data/selftest/users.json");
        assertEquals(rows.size(), 2);
        assertEquals(rows.get(0).get("roles"), List.of("admin", "qa"));
        assertEquals(JsonUtils.readStringRecords("test-data/selftest/users.json").get(1).get("roles"), "[\"viewer\"]");
        assertThrows(FrameworkException.class, () -> JsonUtils.readRecords("test-data/selftest/not-an-array.json"));
        assertThrows(FrameworkException.class, () -> JsonUtils.readRecords("test-data/selftest/missing.json"));
    }

    @Test
    public void providersExplainAMissingAnnotation() throws NoSuchMethodException {
        Method undecorated = DataSelfTest.class.getMethod("providersExplainAMissingAnnotation");
        assertThrows(FrameworkException.class, () -> ExcelDataProvider.excelData(undecorated));
        assertThrows(FrameworkException.class, () -> JsonDataProvider.jsonData(undecorated));
    }

    @Test
    public void providersCalledDirectlyReturnOneMapPerRow() throws NoSuchMethodException {
        Method m = DataSelfTest.class.getMethod("excelRowsDriveTheTest", Map.class);
        Object[][] data = ExcelDataProvider.excelData(m);
        assertEquals(data.length, 2);
        assertEquals(data[0].length, 1);
    }

    @Test
    public void fileUtilsResolvesClasspathThenFileSystem() {
        assertTrue(FileUtils.getFile("test-data/selftest/users.json").isFile());
        assertTrue(FileUtils.getAbsolutePath(XLSX).endsWith("users.xlsx"));
        assertThrows(FrameworkException.class, () -> FileUtils.getFile("no/such/file.txt"));
    }

    @Test
    public void uniqueNumbersNeverCollideAcrossThreads() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Long>> futures = new ArrayList<>();
            for (int i = 0; i < 2000; i++) {
                futures.add(pool.submit(CommonUtils::getUniqueNumber));
            }
            Set<Long> seen = new HashSet<>();
            for (Future<Long> f : futures) {
                assertTrue(seen.add(f.get()), "duplicate unique number");
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(CommonUtils.getCurrentDate().matches("\\d{2}/\\d{2}/\\d{4}"));
    }
}
