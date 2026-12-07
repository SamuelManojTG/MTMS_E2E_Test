# Framework Migration Report - MTMS_E2E_Test

Source (capability reference): `BrandRunner_E2E_Test` (working tree at analysis time, which includes uncommitted
changes - notably the enhanced `BaseDriver`, so those capabilities were treated as part of the reference).
Target: `com.tolaram:mtms-e2e-test`, base package `com.tolaram.mtms`, Java 21 / Maven / TestNG.

## 1. Summary

A production-ready UI + API automation framework was created with no application tests, page objects, test data,
credentials or environment values carried over. All generic capabilities of the reference were retained or
refactored; every exclusion is listed in section 5 with a reason. `mvn clean compile` and `mvn clean test` pass
(86 self-tests: 85 passed, 1 skipped as ENVIRONMENT-BLOCKED). Docker and a real browser could not be exercised on
this machine (section 10).

## 2. Target Capability Selection (confirmed by the user)

| Capability | Decision |
|---|---|
| UI automation | REQUIRED |
| API automation | REQUIRED |
| Performance recording | OPTIONAL AND SELECTED |
| Mobile (Android/iOS) | OPTIONAL AND NOT SELECTED - `INTENTIONALLY EXCLUDED - NOT REQUIRED BY TARGET PROJECT` |
| Excel test data | OPTIONAL AND SELECTED |
| JSON test data | OPTIONAL AND SELECTED (new; the reference had none) |
| CI/CD | AWS CodeBuild (carried forward, generalised) |
| Reporting | Allure, Surefire XML, ExtentReports - all SELECTED |
| Parallel execution | OPTIONAL AND SELECTED |
| Remote Selenium Grid | OPTIONAL AND SELECTED (new) |
| Secret-store (SSM) resolver | OPTIONAL AND SELECTED |
| File-upload helper / AutoIT | OPTIONAL AND NOT SELECTED - `INTENTIONALLY EXCLUDED - NOT REQUIRED BY TARGET PROJECT` |
| CloudWatch Canary | `INTENTIONALLY EXCLUDED - AWS CODEBUILD IS THE STANDARD EXECUTION PLATFORM` |
| Sample tests / page objects | None |

## 3. Source architecture discovered

Single Maven module, Java 21. `ui/wrappers` (BaseDriver + Browser/Element/Select/TargetLocator interfaces),
`ui/core` (Excel/File/Common/Data/Input readers, PageFactoryManager), `config/ConfigManager`, `api/utils`
(SanitizedApiLoggingFilter), `api/client` (ApiSession + canary session client), `utils/PerformanceRecorder`,
`canary/*`, `selenium/*` (custom HTTP client workaround), 17-class `mobile/*` layer. Test scope: `testUtils`
(BaseTest, BaseApiTest, AllureEnvironment, ConvertBrokenToFailedListener, ExcelDataProvider, Onboarding bases),
~100 API test classes, UI/mobile tests, four TestNG suites. CI: Dockerfile, `buildspec.yml`,
`buildspec-test-only.yml`, `docs/AWS_CODEBUILD.md`, canary assembly. Reporting libs: Allure (used), Surefire
(used), ExtentReports (declared, no code), allure-selenide/Selenide/Cucumber (declared, unused).

## 4. Classification approach

Dimension 1 (what it is): GENERIC / GENERIC WITH PROJECT COUPLING / PROJECT-SPECIFIC / SECURITY-SENSITIVE /
OBSOLETE-DUPLICATE, per the decision hierarchy. Dimension 2 (does the target need it): REQUIRED / OPTIONAL AND
SELECTED / OPTIONAL AND NOT SELECTED / NOT APPLICABLE, decided by the user's answers in section 2.

## 5. Capability parity

| Source capability | Dim. 1 | Target equivalent | Status | Notes |
|---|---|---|---|---|
| BaseDriver: browser start/quit/close-active, thread-local driver | Generic w/ coupling | `ui/wrappers/BaseDriver`, `ui/driver/BrowserFactory` | REFACTORED | Launch split from wrapper; headless/window/Grid from config; temp profile per local run; no static HTTP-factory override |
| Element interactions (type, typeSecret, typeWithoutClear, typeAndEnter, clearField, replaceText, click, JS-click fallback, getText) | Generic | `Element` + BaseDriver | RETAINED | Failed actions now throw `FrameworkException` with cause |
| Verifications (text/attribute/selected/displayed/title, validateDisplayText, assertPopupMessage) | Generic w/ coupling | BaseDriver | REFACTORED | Throw `VerificationFailedError` (AssertionError); popup XPath no longer MUI-specific, with safe literal quoting and a locator overload |
| Dropdowns (native + custom) | Generic | `Select` + BaseDriver | RETAINED | |
| Windows/tabs, frames, alerts | Generic | `TargetLocator` + BaseDriver | RETAINED | Added by-title window switch, window count, new tab, frame-by-locator |
| Waits, isPresent, navigation, scrolling, check/uncheck/radio, state queries, attribute masking, URL redaction | Generic | Browser/Element + BaseDriver | RETAINED | Default wait now `ui.wait.seconds` |
| Allure step reporting | Generic w/ poor impl. | `reportStep` | REFACTORED | Never throws (the reference's threw `AssertionError` from the reporting helper) |
| Screenshot + page-source capture | Generic | `ui/core/EvidenceCollector` | REFACTORED | Page source now also in the wrapper; null-safe, never throws; no duplicate `@Attachment` |
| PageFactory support | Generic (legacy-coupled) | `PageFactoryManager.getPage(Class)` | REFACTORED | Reference version returned one hardcoded legacy page |
| ConfigManager | Generic w/ coupling | `config/ConfigManager` | REFACTORED | One uniform precedence (env > -D > local file > env file > defaults), multi-environment, typed getters, secrets, prefix lookup |
| Excel utils + data provider | Generic w/ coupling | `data/ExcelUtils`, `dataproviders/ExcelDataProvider` | REFACTORED | Hardcoded path replaced by `@TestDataSource`; displayed values; blank rows skipped; static provider |
| File helpers / common helpers | Generic w/ coupling | `ui/core/FileUtils`, `CommonUtils` | REFACTORED | Hardcoded image/xlsx fields removed; unique numbers are collision-free |
| SanitizedApiLoggingFilter | Generic | `api/SanitizedApiLoggingFilter` | RETAINED | Project header removed; extra masked headers via `api.log.masked.headers`; request bodies never logged |
| ApiSession + login/spec building (BaseApiTest, canary client) | Generic w/ coupling, duplicate | `ApiSession`, `ApiSessionManager`, `ApiRequestSpecs` | REFACTORED | Login path/fields/token source/headers configurable; shared thread-safe cache replaces static mutable state; duplicate canary client merged |
| Response assertions (inside canary) | Generic, hidden | `api/ResponseAssertions` | REFACTORED | Extracted without canary dependencies; `AssertionError`, no body in messages |
| PerformanceRecorder | Generic, poor impl. | `api/PerformanceRecorder` | REFACTORED | Thread-safe; logger not stdout; p95, threshold check, CSV export |
| BaseTest | Generic w/ coupling | `base/BaseTest` | REFACTORED | No static browser/url; `alwaysRun` lifecycle; per-class or per-method driver scope |
| BaseApiTest | Generic w/ coupling | `base/BaseApiTest` | REFACTORED | No login in a static initialiser; lazy session; `timed()` helper |
| ConvertBrokenToFailedListener | Generic | `listeners/ConvertBrokenToFailedListener` | REFACTORED | Runs in `afterInvocation` (Allure otherwise reads the throwable first); covers config methods; no duplicate evidence |
| AllureEnvironment | Generic w/ coupling | `reporting/AllureEnvironment` | REFACTORED | No circular dependency on BaseTest; no default text from the old project |
| Allure / Surefire reporting, log4j2 | Generic | pom + `log4j2.xml` | RETAINED | slf4j routed to Log4j2 (replaces slf4j-simple) |
| OnboardingBaseTest `alwaysRun` pattern | Generic pattern | `BaseTest` lifecycle | RETAINED | Pattern kept; class itself is project-specific |
| Dockerfile, .dockerignore, buildspecs, AWS_CODEBUILD.md | Generic w/ coupling | same paths | REFACTORED | Suite selection via `TEST_SUITE`; Parameter Store secrets; reports + exit code preserved; build-failure guard; optional Chrome |
| Maven profiles | Generic | `-Pui`, `-Papi` | REFACTORED | Suite selection; mobile/canary profiles excluded |
| ExtentReports (dependency only) | Declared, unused | `reporting/ExtentManager` + listener | RETAINED (as new integration) | Selected by the user; the reference had no code to migrate |
| Mobile layer (17 classes, profile, suite, config) | Generic | none | INTENTIONALLY EXCLUDED - NOT REQUIRED BY TARGET PROJECT | |
| AutoIT scripts + `.exe` binaries | Generic idea / obsolete code | none | INTENTIONALLY EXCLUDED - NOT REQUIRED BY TARGET PROJECT | Also: no Java code used them, scripts held another person's personal paths, binaries must not be committed |
| CloudWatch Canary (handler, config, SSM resolver, packaging, profile, README) | Project-specific | none | INTENTIONALLY EXCLUDED - AWS CODEBUILD IS THE STANDARD EXECUTION PLATFORM | Generic assertions and SSM idea extracted (above) |
| UrlConnectionHttpClient / SocketWebSocket / forced `webdriver.http.factory` | Machine-specific workaround | `ui.http.factory` extension point | INTENTIONALLY EXCLUDED | See section 11 for the consequence |
| Legacy LoginPage, `PageFactoryManager` impl, `InputReader`, `input.properties` | Obsolete / secret | generic PageFactoryManager | INTENTIONALLY EXCLUDED | Replaced by generic page factory; plaintext credentials never migrated |
| `DataReader` + `credentials.properties` | Security-sensitive | `ConfigManager.getSecret` | INTENTIONALLY EXCLUDED | Replaced by env/-D/local file/SSM |
| Onboarding portal pages, components, tests, suite | Project-specific | none | INTENTIONALLY EXCLUDED | |
| ~100 API test classes, UI tests, Excel stub test, `data.xlsx`, `Coupons_Sample.xlsx`, `image.jpg`, `test-results` | Project-specific / test data | none | INTENTIONALLY EXCLUDED | |
| `config.properties` project values, android.properties paths, mobile creds, locators | Project/machine-specific | placeholders | INTENTIONALLY EXCLUDED | |
| cucumber, selenide, allure-selenide, slf4j-simple, lombok, jetbrains-annotations, synthetics SDK | Unused / obsolete | none | INTENTIONALLY EXCLUDED | Unused in the reference or replaced (slf4j-simple -> log4j-slf4j2-impl); lombok had no use |
| Appium java-client | Mobile | none | INTENTIONALLY EXCLUDED | Mobile not selected |

**Additions beyond the reference:** layered multi-environment configuration with a git-ignored local file; SSM-backed
secrets via `<key>.ssm.parameter`; JSON utilities and data provider; `@TestDataSource`; remote Selenium Grid;
`ParallelSuiteListener` (config-driven parallelism, no suite edits); service-loaded listeners; Extent integration;
`EvidenceCollector`; response assertions library; p95/CSV performance output; per-method driver scope; wrapper
window/tab helpers; framework self-test suite (86 tests).

## 6. Target project structure

```
pom.xml  Dockerfile  .dockerignore  buildspec.yml  buildspec-test-only.yml  README.md
docs/AWS_CODEBUILD.md   config/local.properties.example
src/main/java/com/tolaram/mtms/
  config/ConfigManager            secrets/{SecretResolver, ParameterStoreSecretResolver}
  exceptions/{FrameworkException, VerificationFailedError}
  ui/wrappers/{BaseDriver, Browser, Element, Select, TargetLocator}
  ui/driver/BrowserFactory        ui/core/{EvidenceCollector, PageFactoryManager, FileUtils, CommonUtils}
  api/{ApiSession, ApiSessionManager, ApiRequestSpecs, ResponseAssertions, SanitizedApiLoggingFilter, PerformanceRecorder}
  data/{ExcelUtils, JsonUtils, TestDataSource}   reporting/{AllureEnvironment, ExtentManager}
src/main/resources/{config/config.properties, config/env/{qa,uat}.properties, log4j2.xml}
src/test/java/com/tolaram/mtms/
  base/{BaseTest, BaseApiTest}    listeners/{ConvertBrokenToFailedListener, ExtentTestNGListener, ReportingSuiteListener, ParallelSuiteListener}
  dataproviders/{ExcelDataProvider, JsonDataProvider}   ui/ api/ (your tests)   selftest/ (framework self-tests)
src/test/resources/{testng/{testng-ui,testng-api,testng-selftest}.xml, META-INF/services/org.testng.ITestNGListener, mockito-extensions/, test-data/selftest/, config/env/selftest.properties}
```

## 7. Dependencies

- **Retained** (same versions as the reference): selenium-java 4.42.0, webdrivermanager 6.3.4, testng 7.11.0 (test),
  poi + poi-ooxml 5.4.1, allure-testng 2.24.0, rest-assured 5.4.0, jackson-databind 2.17.0, log4j-api/core 2.20.0,
  extentreports 5.1.2, aws ssm 2.55.1; plugins compiler 3.11.0, surefire/surefire-testng 3.1.2, allure-maven 2.11.2,
  surefire-report 3.1.2.
- **Added:** log4j-slf4j2-impl 2.20.0 (routes slf4j to Log4j2), mockito-core 5.14.2 (test, self-tests; subclass mock
  maker configured to avoid the self-attaching agent).
- **Removed:** Appium (mobile not selected); cucumber-java/-testng, selenide, allure-selenide (unused in the reference);
  slf4j-simple (duplicate logging backend); lombok and jetbrains annotations (unused); synthetics SDK (canary excluded).

## 8. Configuration approach

Single precedence for every key: env var > `-D` > git-ignored `config/local.properties` > `config/env/<env>.properties`
> `config.properties`. Active environment: `TEST_ENV` > `-Dtest.env` > `environment`. Secrets go through
`getSecret`, which also supports SSM Parameter Store. No URLs, tenants or credentials are committed
(`api.base.url` / `ui.url` are `TODO(mtms)` placeholders).

## 9. CI/CD approach

AWS CodeBuild: `buildspec.yml` (login, build, push immutable tag + `latest`, run the suite in a container, copy
Surefire/Allure/Extent output, preserve the test exit code, skip push/run if the build phase failed) and
`buildspec-test-only.yml` (rerun an existing image). Suite selection by `TEST_SUITE`. Secrets from Parameter Store.
Container entrypoint: `mvn -B -ntp clean test -DsuiteXmlFile=src/test/resources/testng/${TEST_SUITE:-testng-api.xml}`.
All project/account/resource values are `TODO(mtms)` placeholders. Details in `docs/AWS_CODEBUILD.md`.

## 10. Validation results

| Item | Result | Label |
|---|---|---|
| `mvn clean compile`, dependency resolution, package structure | success | COMPILED |
| `mvn clean test` (default suite) | 86 run, 0 failed, 1 skipped | UNIT/SELF-TESTED |
| Config precedence (env, -D, local file, env file, defaults), typed getters, secrets | 13 tests | UNIT/SELF-TESTED |
| UI wrapper against a fake WebDriver/WebElement (actions, verifications, masking, evidence, dropdowns, windows) | 19 tests | UNIT/SELF-TESTED |
| Browser options: headless, window size, remote vs local profile, all browsers | 5 tests (the 6th, the Grid session, is listed below) | UNIT/SELF-TESTED |
| Thread safety: per-thread driver, recorder under 8 threads x 500 samples, unique numbers | passed | UNIT/SELF-TESTED |
| API layer against a local stub server: auth header, default headers, token from cookie/body/header, one login under 16 parallel callers, failed login, secrets absent from logs | 8 tests | INTEGRATION-TESTED |
| TestNG data providers: called directly AND driven by TestNG (Excel and JSON rows all received) | passed | INTEGRATION-TESTED |
| Allure: environment file; steps/attachments via a private lifecycle; deliberately failing probe reported `failed` (NPE converted), plain assertion `failed`, pass `passed`; probes then deleted | passed | INTEGRATION-TESTED |
| Extent report written to `target/extent/index.html`; Allure environment file via service-loaded listeners | passed | INTEGRATION-TESTED |
| Package-discovered suites `-Pui`, `-Papi` (probes found and run; empty suites run 0 tests successfully); parallel `classes` (two probe classes started the same millisecond on separate threads); invalid mode rejected | passed | INTEGRATION-TESTED |
| Screenshot + page-source capture | against a fake driver; attachments verified in Allure output | UNIT/SELF-TESTED |
| Container entrypoint command run locally with Maven (`TEST_SUITE=testng-selftest.xml`) | exit 0, 86 tests | INTEGRATION-TESTED |
| Buildspec YAML structure (version, phases, parameter-store, reports, artifacts) and `bash -n` of each phase | parsed and syntax-checked | UNIT/SELF-TESTED (static) |
| Real browser launch (local Chrome, headless) | Selenium's default HTTP client fails at `Selector.open()`; a plain `Selector.open()` fails identically on JDK 21 and JDK 24 on this machine while `ServerSocket` works; the framework surfaced the cause intact | ENVIRONMENT-BLOCKED |
| Remote Grid session against a stub (test skips itself when selectors are unavailable) | options verified by unit tests; the session handshake needs the same HTTP client | ENVIRONMENT-BLOCKED |
| `docker build` and the optional Chrome install | Docker Desktop daemon not running | ENVIRONMENT-BLOCKED |
| Real SSM read and real CodeBuild run | needs an AWS account and credentials (resolver and config path are self-tested with a fake store) | ENVIRONMENT-BLOCKED |
| Mobile, canary, file-upload | not selected | NOT APPLICABLE |

## 11. Remaining TODOs and known limitations

1. Fill in the `TODO(mtms)` values: `api.base.url`, `ui.url`, login path/fields, token source/name in
   `config/config.properties` and `config/env/*.properties`; all names in `buildspec*.yml` and `docs/AWS_CODEBUILD.md`
   (ECR repo, SSM paths; delete the UI_* parameter lines if only API suites run).
2. Run `docker build` and a real CodeBuild run once Docker/AWS access is available; run a real UI test on a machine
   where the JDK can open a Selector.
3. **Consequence of excluding the reference's HTTP-client workaround:** on a machine like this one (JDK cannot open an
   NIO Selector), no UI suite can start a browser. Use another machine, CI, or a Grid. To restore the workaround,
   add a Selenium `HttpClient.Factory`, register it in `META-INF/services` and set `ui.http.factory`.
4. If the ECR repository is IMMUTABLE the per-build `latest` push is rejected (documented as a `TODO(mtms)` choice in
   the CodeBuild doc); the reference had the same inconsistency.
5. `parallel.mode=methods` requires `ui.driver.scope=method`; API tests must not share mutable state.
6. The reference's git history contains plaintext credentials; they were not migrated, but rotating them is advisable.
7. No application-specific assertions or schema validation are provided; add them with the first tests.

## 12. Creating the first test

1. Set `api.base.url` / `ui.url` and the login settings; provide credentials via env vars or `config/local.properties`.
2. UI: create `src/test/java/com/tolaram/mtms/ui/...Test.java` extending `BaseTest`; API: extend `BaseApiTest` under
   `com.tolaram.mtms.api`. See the README examples.
3. Run `mvn test -Pui` or `mvn test -Papi` (add `-Dgroups=smoke`, `-Dparallel.mode=classes`).
4. View `mvn allure:serve` and `target/extent/index.html`.

## 13. Lessons learned (for the bootstrap skill)

- A listener that converts BROKEN to FAILED must run in `afterInvocation`; converting in `onTestFailure` is too late
  because Allure's own listener has already read the throwable. A unit test with a mocked result did not catch this;
  only a probe test through the real suite and the Allure JSON did, so keep that probe step.
- A `RequestSpecification` from `RequestSpecBuilder.build()` must be wrapped with `given().spec(...)` before calling
  `.get()`; otherwise REST Assured fails with an `assertionClosure` NPE.
- Test stubs should use blocking `ServerSocket` (not `com.sun.net.httpserver` / NIO) so they run on machines where the
  JDK cannot open a Selector, and Selector-dependent tests should skip with an explicit ENVIRONMENT-BLOCKED reason.
- The reference's working tree held uncommitted generic capability; inventory the working tree, not only `HEAD`.
- Environment-variable names derive from config keys (`parallel.thread.count` -> `PARALLEL_THREAD_COUNT`); CI files
  must use those names.
