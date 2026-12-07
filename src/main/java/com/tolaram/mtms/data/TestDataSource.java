package com.tolaram.mtms.data;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares where a data-driven test gets its rows, for use with the {@code excelData} / {@code jsonData}
 * data providers:
 * <pre>{@code
 * @Test(dataProvider = "excelData", dataProviderClass = ExcelDataProvider.class)
 * @TestDataSource(file = "test-data/login.xlsx", sheet = "Valid")
 * public void login(Map<String, String> row) { ... }
 * }</pre>
 * {@code file} is resolved on the classpath (e.g. under src/test/resources) first, then the file system.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface TestDataSource {

    String file();

    /** Excel sheet name; ignored for JSON. */
    String sheet() default "Sheet1";
}
