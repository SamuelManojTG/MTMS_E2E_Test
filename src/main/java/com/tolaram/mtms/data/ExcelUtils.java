package com.tolaram.mtms.data;

import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.ui.core.FileUtils;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Excel (.xlsx) reading and writing. Row 0 is the header row; cell values are returned as displayed in Excel. */
public final class ExcelUtils {

    private static final DataFormatter FORMATTER = new DataFormatter();

    private ExcelUtils() {
    }

    /**
     * Reads a sheet into rows of header -&gt; value. {@code path} is resolved on the classpath first,
     * then on the file system. Numeric cells keep their Excel display format (42 stays "42", not "42.0").
     */
    public static List<Map<String, String>> readExcel(String path, String sheetName) {
        List<Map<String, String>> rows = new ArrayList<>();
        try (InputStream in = FileUtils.getStream(path); Workbook workbook = new XSSFWorkbook(in)) {
            Sheet sheet = workbook.getSheet(sheetName);
            if (sheet == null) {
                throw new FrameworkException("Sheet '" + sheetName + "' not found in " + path);
            }
            Row headerRow = sheet.getRow(0);
            if (headerRow == null) {
                throw new FrameworkException("Sheet '" + sheetName + "' in " + path + " has no header row");
            }
            List<String> headers = new ArrayList<>();
            for (Cell cell : headerRow) {
                headers.add(FORMATTER.formatCellValue(cell).trim());
            }
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) {
                    continue;
                }
                Map<String, String> rowMap = new LinkedHashMap<>();
                boolean hasData = false;
                for (int j = 0; j < headers.size(); j++) {
                    Cell cell = row.getCell(j);
                    String value = cell == null ? "" : FORMATTER.formatCellValue(cell);
                    hasData |= !value.isEmpty();
                    rowMap.put(headers.get(j), value);
                }
                if (hasData) { // skip fully blank rows
                    rows.add(rowMap);
                }
            }
        } catch (IOException e) {
            throw new FrameworkException("Failed to read Excel file: " + path, e);
        }
        return rows;
    }

    /** Writes rows to a new workbook; headers are the union of all keys in encounter order. */
    public static void writeExcel(List<Map<String, String>> rows, String filePath, String sheetName) throws IOException {
        Set<String> headerSet = new LinkedHashSet<>();
        for (Map<String, String> row : rows) {
            headerSet.addAll(row.keySet());
        }
        writeExcel(rows, new ArrayList<>(headerSet), filePath, sheetName);
    }

    /** Writes rows using an explicit header order. Parent directories are created. */
    public static void writeExcel(List<Map<String, String>> rows, List<String> headers, String filePath,
                                  String sheetName) throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet(sheetName == null ? "Sheet1" : sheetName);

            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(headerFont);

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers.get(i));
                cell.setCellStyle(headerStyle);
            }
            for (int r = 0; r < rows.size(); r++) {
                Row sheetRow = sheet.createRow(r + 1);
                Map<String, String> data = rows.get(r);
                for (int c = 0; c < headers.size(); c++) {
                    sheetRow.createCell(c).setCellValue(data.getOrDefault(headers.get(c), ""));
                }
            }
            for (int i = 0; i < headers.size(); i++) {
                sheet.autoSizeColumn(i);
            }

            Path target = Path.of(filePath);
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            try (FileOutputStream out = new FileOutputStream(filePath)) {
                workbook.write(out);
            }
        }
    }
}
