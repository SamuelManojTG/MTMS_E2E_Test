package com.tolaram.mtms.dataproviders;

import com.tolaram.mtms.data.JsonUtils;
import com.tolaram.mtms.data.TestDataSource;
import com.tolaram.mtms.exceptions.FrameworkException;
import org.testng.annotations.DataProvider;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * Feeds a test one {@code Map<String,Object>} per element of a JSON array of objects:
 * <pre>{@code
 * @Test(dataProvider = "jsonData", dataProviderClass = JsonDataProvider.class)
 * @TestDataSource(file = "test-data/users.json")
 * }</pre>
 */
public class JsonDataProvider {

    @DataProvider(name = "jsonData")
    public static Object[][] jsonData(Method testMethod) {
        TestDataSource source = testMethod.getAnnotation(TestDataSource.class);
        if (source == null) {
            throw new FrameworkException("Test " + testMethod.getName() + " uses the jsonData provider but has no @TestDataSource");
        }
        List<Map<String, Object>> records = JsonUtils.readRecords(source.file());
        Object[][] data = new Object[records.size()][1];
        for (int i = 0; i < records.size(); i++) {
            data[i][0] = records.get(i);
        }
        return data;
    }
}
