package com.tolaram.mtms.dataproviders;

import com.tolaram.mtms.data.ExcelUtils;
import com.tolaram.mtms.data.TestDataSource;
import com.tolaram.mtms.exceptions.FrameworkException;
import org.testng.annotations.DataProvider;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * Feeds a test one {@code Map<String,String>} per Excel row. Configure it with {@link TestDataSource}:
 * <pre>{@code
 * @Test(dataProvider = "excelData", dataProviderClass = ExcelDataProvider.class)
 * @TestDataSource(file = "test-data/login.xlsx", sheet = "Valid")
 * }</pre>
 */
public class ExcelDataProvider {

    @DataProvider(name = "excelData")
    public static Object[][] excelData(Method testMethod) {
        TestDataSource source = testMethod.getAnnotation(TestDataSource.class);
        if (source == null) {
            throw new FrameworkException("Test " + testMethod.getName() + " uses the excelData provider but has no @TestDataSource");
        }
        return toRows(ExcelUtils.readExcel(source.file(), source.sheet()));
    }

    /** Parallel variant for data-driven tests whose rows are independent. */
    @DataProvider(name = "excelDataParallel", parallel = true)
    public static Object[][] excelDataParallel(Method testMethod) {
        return excelData(testMethod);
    }

    static Object[][] toRows(List<Map<String, String>> rows) {
        Object[][] data = new Object[rows.size()][1];
        for (int i = 0; i < rows.size(); i++) {
            data[i][0] = rows.get(i);
        }
        return data;
    }
}
