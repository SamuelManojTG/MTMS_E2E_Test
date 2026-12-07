# MTMS E2E Test

Java 21 / Maven / TestNG automation framework for MTMS: **UI** (Selenium), **API** (REST Assured), Excel + JSON
test data, Allure + Extent + Surefire reporting, parallel execution, remote Selenium Grid and AWS CodeBuild.
It ships **no application tests or page objects** - add yours under `com.tolaram.mtms.ui` / `com.tolaram.mtms.api`.

## Quick start

```bash
mvn clean test                 # framework self-tests only (no network, no browser)
mvn test -Pui                  # UI suite  (every class under com.tolaram.mtms.ui.**)
mvn test -Papi                 # API suite (every class under com.tolaram.mtms.api.**)
mvn test -DsuiteXmlFile=src/test/resources/testng/<file>.xml   # any suite file
mvn test -Pui -Dgroups=smoke   # TestNG groups
```

New test classes are picked up automatically - no suite file edits. Listeners (Allure, BROKEN->FAILED conversion,
Extent, reporting, parallel) are registered through `META-INF/services/org.testng.ITestNGListener`, so they also
apply when a single class is run from the IDE.

## Configuration

Every key resolves in this order (highest first):

1. environment variable - key upper-cased, `.` -> `_` (`ui.browser` -> `UI_BROWSER`)
2. JVM system property - `-Dui.browser=firefox`
3. git-ignored `config/local.properties` (copy `config/local.properties.example`)
4. per-environment file `src/main/resources/config/env/<env>.properties` (`TEST_ENV` or `-Dtest.env`, default `qa`)
5. defaults `src/main/resources/config/config.properties`

Fill in the `TODO(mtms)` values: `api.base.url`, `ui.url`, login path/fields and token source in `config.properties`
and `config/env/*.properties`. **Never commit credentials.** Supply `api.username`, `api.password`, `ui.username`,
`ui.password` via env vars or `config/local.properties`, or let the framework read them from AWS SSM Parameter
Store by setting `<key>.ssm.parameter` (e.g. `API_PASSWORD_SSM_PARAMETER=/mtms/qa/automation/api-password`;
needs `ssm:GetParameter` + `kms:Decrypt`).

| Area | Keys |
|---|---|
| UI | `ui.url`, `ui.browser` (chrome/firefox/edge/ie), `ui.headless`, `ui.window.width`+`ui.window.height`, `ui.wait.seconds`, `ui.driver.scope` (`class`/`method`) |
| Remote Grid | `ui.grid.url` (e.g. `http://grid:4444/wd/hub`) - empty runs the browser locally |
| API | `api.base.url`, `api.login.path`, `api.login.username.field`, `api.login.password.field`, `api.auth.token.source` (cookie/body/header), `api.auth.token.name`, `api.auth.header.name`, `api.auth.header.prefix`, `api.header.<Name>` (extra default headers), `api.log.masked.headers` |
| Parallel | `parallel.mode` (none/classes/methods/tests), `parallel.thread.count` |
| Performance | `performance.threshold.response.time.ms` |
| Reports | `extent.report.dir` (default `target/extent`) |

## Writing tests

**UI** - extend `com.tolaram.mtms.base.BaseTest` (starts/quits the configured browser; driver is thread-bound).
Page objects extend `BaseDriver` and use `PageFactoryManager.getPage(MyPage.class)`. Actions that fail throw
`FrameworkException` (cause preserved, screenshot + page source attached); verifications throw `AssertionError`.

```java
public class LoginTest extends BaseTest {
    @Test(groups = "smoke")
    public void titleIsShown() { verifyPartialTitle("Login"); }
}
```

**API** - extend `com.tolaram.mtms.base.BaseApiTest`. The session is created lazily, once, thread-safely.

```java
public class HealthTest extends BaseApiTest {
    @Test(groups = "smoke")
    public void healthIsUp() {
        Response r = timed("GET /health", () -> authenticated().get("/health"));
        ResponseAssertions.requireStatus(r, 200);
    }
}
```

**Data-driven** - annotate with `@TestDataSource(file = "test-data/x.xlsx", sheet = "S")` and use
`dataProvider = "excelData", dataProviderClass = ExcelDataProvider.class` (rows arrive as `Map<String,String>`) or
`"jsonData"` / `JsonDataProvider.class` (JSON array of objects, `Map<String,Object>`). Files resolve on the classpath
(`src/test/resources`) first, then the file system.

## Reports

| Report | How |
|---|---|
| Allure | results in `target/allure-results`; `mvn allure:serve` or `mvn allure:report` |
| Extent | `target/extent/index.html` |
| Surefire / TestNG XML | `target/surefire-reports` (used by CodeBuild) |
| Performance | log summary at suite end; `target/performance/summary.csv` |

## Parallel execution

```bash
mvn test -Papi -Dparallel.mode=classes -Dparallel.thread.count=4
```

`classes` / `tests` keep one browser per class (default). `methods` requires `-Dui.driver.scope=method`.
Tests must not rely on shared mutable state.

## CI/CD (AWS CodeBuild)

See [docs/AWS_CODEBUILD.md](docs/AWS_CODEBUILD.md). `buildspec.yml` builds and pushes the image and runs one suite
(`TEST_SUITE`, default `testng-api.xml`); `buildspec-test-only.yml` reruns an existing image. UI suites in
CodeBuild should set `GRID_URL`, or build with `--build-arg INSTALL_CHROME=true`.
`buildspec-e2e.yml` runs Maven directly on the CodeBuild image (Chrome included) and is what Quality Hub's Run
Automation screen uses: see "Quality Hub runs" in the CodeBuild doc.

## Machine-specific workarounds

On some locked-down Windows machines the JDK cannot open an NIO `Selector` (`IOException: Unable to establish
loopback connection`, reproducible with a plain `Selector.open()`), which stops Selenium's default JDK HTTP client
from starting. The framework does **not** ship a workaround for that; the extension point is `ui.http.factory`
(passed to Selenium as `webdriver.http.factory`) for a custom `HttpClient.Factory` you add and register via
`META-INF/services`. Run UI suites on a machine/CI image where the JDK works, or against a Grid.
