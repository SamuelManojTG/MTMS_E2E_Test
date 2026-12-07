package com.tolaram.mtms.ui.wrappers;

import com.tolaram.mtms.config.ConfigManager;
import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.exceptions.VerificationFailedError;
import com.tolaram.mtms.ui.core.EvidenceCollector;
import com.tolaram.mtms.ui.driver.BrowserFactory;
import io.qameta.allure.Allure;
import io.qameta.allure.model.Status;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.ElementNotInteractableException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.WindowType;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.openqa.selenium.support.ui.ExpectedCondition;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Base wrapper for all UI interaction. Page objects and tests extend (or hold) it.
 * <p>
 * Contract:
 * <ul>
 *   <li>the driver is bound to the current thread, so classes can run in parallel;</li>
 *   <li>{@link #reportStep} only logs/reports and never throws;</li>
 *   <li>a failed <em>action</em> attaches evidence (screenshot + page source) and throws {@link FrameworkException} carrying the cause;</li>
 *   <li>a failed <em>verification</em> attaches evidence and throws {@link AssertionError}.</li>
 * </ul>
 */
public class BaseDriver implements Browser, Element, Select, TargetLocator {

    private static final ThreadLocal<RemoteWebDriver> DRIVER = new ThreadLocal<>();
    private static final Pattern SENSITIVE_ATTRIBUTE =
            Pattern.compile("(?i).*(password|passwd|token|secret|otp|cookie|authorization).*");

    protected final Logger logger;

    public BaseDriver() {
        this.logger = LogManager.getLogger(this.getClass());
        // Optional Selenium HTTP client override for machines where the default JDK client cannot be built.
        String httpFactory = ConfigManager.get("ui.http.factory");
        if (httpFactory != null && System.getProperty("webdriver.http.factory") == null) {
            System.setProperty("webdriver.http.factory", httpFactory);
        }
    }

    // ------------------------------------------------------------------ driver lifecycle

    public static RemoteWebDriver getDriver() {
        return DRIVER.get();
    }

    /** Binds an externally created driver to the current thread (custom launch flows, unit tests). */
    public static void setDriver(RemoteWebDriver driver) {
        if (driver == null) {
            DRIVER.remove();
        } else {
            DRIVER.set(driver);
        }
    }

    private RemoteWebDriver requireDriver() {
        RemoteWebDriver driver = DRIVER.get();
        if (driver == null) {
            throw new FrameworkException("No browser is running on thread '" + Thread.currentThread().getName()
                    + "'. Call startApp(...) first.");
        }
        return driver;
    }

    @Override
    public boolean startApp(String browser, String url) {
        return startApp(browser, url, ConfigManager.getUiHeadless());
    }

    /** Same as {@link #startApp(String, String)} with the headless setting supplied by the caller (null = headed). */
    public boolean startApp(String browser, String url, Boolean headless) {
        RemoteWebDriver driver;
        try {
            driver = BrowserFactory.create(browser, headless, ConfigManager.getUiWindowSize(), ConfigManager.getGridUrl());
        } catch (Exception e) {
            throw fail("The browser " + browser + " could not be launched: " + firstLine(e), e);
        }
        DRIVER.set(driver);
        try {
            driver.get(url);
            int[] size = ConfigManager.getUiWindowSize();
            if (size != null) {
                driver.manage().window().setSize(new Dimension(size[0], size[1]));
            } else {
                driver.manage().window().maximize();
            }
        } catch (Exception e) {
            throw fail("The browser " + browser + " launched but could not open " + redactUrl(url) + ": " + firstLine(e), e);
        }
        reportStep("The browser " + browser + " launched successfully"
                + (ConfigManager.getGridUrl() != null ? " (remote Grid)" : ""), "PASS");
        return true;
    }

    @Override
    public void closeActiveBrowser() {
        try {
            requireDriver().close();
            reportStep("The active browser window is closed", "PASS");
        } catch (Exception e) {
            throw fail("The active browser window could not be closed: " + firstLine(e), e);
        }
    }

    @Override
    public void closeAllBrowsers() {
        quit("All browsers are closed");
    }

    @Override
    public void quitBrowser() {
        quit("The browser is quit");
    }

    private void quit(String successMessage) {
        RemoteWebDriver driver = DRIVER.get();
        try {
            if (driver != null) {
                driver.quit();
                reportStep(successMessage, "PASS");
            }
        } catch (Exception e) {
            throw fail("The browser could not be quit: " + firstLine(e), e);
        } finally {
            DRIVER.remove(); // always release the thread binding
        }
    }

    // ------------------------------------------------------------------ reporting

    /** Logs a step and mirrors it to Allure. Status: PASS, FAIL (attaches evidence) or anything else = info. Never throws. */
    public void reportStep(String description, String status) {
        logger.info("[Test] - {}", description);
        try {
            if ("PASS".equalsIgnoreCase(status)) {
                Allure.step(description, Status.PASSED);
            } else if ("FAIL".equalsIgnoreCase(status)) {
                EvidenceCollector.attachAll(DRIVER.get(), description);
                Allure.step(description, Status.FAILED);
            } else {
                Allure.step(description);
            }
        } catch (Exception e) {
            logger.warn("Could not record step in the report: {}", e.getClass().getSimpleName());
        }
    }

    public byte[] attachScreenshot(String description) {
        return EvidenceCollector.attachScreenshot(DRIVER.get(), description);
    }

    public String attachPageSource(String description) {
        return EvidenceCollector.attachPageSource(DRIVER.get(), description);
    }

    /** Reports a failed action and returns the exception to throw. */
    private FrameworkException fail(String description, Throwable cause) {
        reportStep(description, "FAIL");
        return new FrameworkException(description, cause);
    }

    /** Reports a failed verification and returns the AssertionError to throw. */
    private AssertionError verificationFailed(String description) {
        reportStep(description, "FAIL");
        return new VerificationFailedError(description);
    }

    // ------------------------------------------------------------------ waits

    private int defaultWait() {
        return ConfigManager.getUiWaitSeconds();
    }

    private void waitUntil(ExpectedCondition<?> condition, int timeoutSeconds, String what) {
        try {
            new WebDriverWait(requireDriver(), Duration.ofSeconds(timeoutSeconds)).until(condition);
            reportStep("Waited for " + what, "PASS");
        } catch (Exception e) {
            throw fail("Could not wait for " + what + " within " + timeoutSeconds + "s: " + firstLine(e), e);
        }
    }

    @Override
    public void waitForElement(By locator) {
        waitForElementVisible(locator);
    }

    @Override
    public void waitForElementVisible(By locator) {
        waitForElementVisible(locator, defaultWait());
    }

    @Override
    public void waitForElementVisible(By locator, int timeoutSeconds) {
        waitUntil(ExpectedConditions.visibilityOfElementLocated(locator), timeoutSeconds, "the element to be visible");
    }

    @Override
    public void waitForElementClickable(By locator) {
        waitForElementClickable(locator, defaultWait());
    }

    @Override
    public void waitForElementClickable(By locator, int timeoutSeconds) {
        waitUntil(ExpectedConditions.elementToBeClickable(locator), timeoutSeconds, "the element to be clickable");
    }

    @Override
    public void waitForElementInvisible(By locator) {
        waitForElementInvisible(locator, defaultWait());
    }

    @Override
    public void waitForElementInvisible(By locator, int timeoutSeconds) {
        waitUntil(ExpectedConditions.invisibilityOfElementLocated(locator), timeoutSeconds, "the element to be invisible");
    }

    @Override
    public boolean isPresent(By locator) {
        try {
            boolean present = !requireDriver().findElements(locator).isEmpty();
            reportStep("The element is " + (present ? "present" : "not present"), "INFO");
            return present;
        } catch (Exception e) {
            throw fail("Could not check whether the element is present: " + firstLine(e), e);
        }
    }

    // ------------------------------------------------------------------ locating

    @Override
    public WebElement locateElement(String locatorType, String value) {
        By by;
        switch (locatorType.toLowerCase()) {
            case "id": by = By.id(value); break;
            case "name": by = By.name(value); break;
            case "class": by = By.className(value); break;
            case "xpath": by = By.xpath(value); break;
            case "css": by = By.cssSelector(value); break;
            case "linktext": by = By.linkText(value); break;
            case "partiallinktext": by = By.partialLinkText(value); break;
            case "tagname": by = By.tagName(value); break;
            default:
                throw fail("The locator type " + locatorType + " is not supported", null);
        }
        try {
            return requireDriver().findElement(by);
        } catch (NoSuchElementException e) {
            throw fail("The element with locator: " + locatorType + ", value: " + value + " was not found", e);
        }
    }

    // ------------------------------------------------------------------ titles / navigation

    @Override
    public void verifyExactTitle(String expectedTitle) {
        String actual = requireDriver().getTitle();
        if (expectedTitle.equals(actual)) {
            reportStep("The title " + expectedTitle + " is verified", "PASS");
        } else {
            throw verificationFailed("The title " + expectedTitle + " is not verified. Actual: " + actual);
        }
    }

    @Override
    public void verifyPartialTitle(String expectedTitle) {
        String actual = requireDriver().getTitle();
        if (actual != null && actual.contains(expectedTitle)) {
            reportStep("The title " + expectedTitle + " is verified", "PASS");
        } else {
            throw verificationFailed("The title " + expectedTitle + " is not verified. Actual: " + actual);
        }
    }

    @Override
    public void navigateToUrl(String url) {
        try {
            requireDriver().get(url);
            reportStep("Navigated to " + redactUrl(url), "PASS");
        } catch (Exception e) {
            throw fail("Could not navigate to " + redactUrl(url) + " (" + e.getClass().getSimpleName()
                    + ": " + firstLineWithoutUrls(e.getMessage()) + ")", e);
        }
    }

    @Override
    public void refresh() {
        navigate("The page is refreshed", "refresh the page", d -> d.navigate().refresh());
    }

    @Override
    public void back() {
        navigate("Navigated back", "navigate back", d -> d.navigate().back());
    }

    @Override
    public void forward() {
        navigate("Navigated forward", "navigate forward", d -> d.navigate().forward());
    }

    private void navigate(String success, String action, java.util.function.Consumer<WebDriver> op) {
        try {
            op.accept(requireDriver());
            reportStep(success, "PASS");
        } catch (Exception e) {
            throw fail("Could not " + action + ": " + firstLine(e), e);
        }
    }

    @Override
    public String getCurrentUrl() {
        try {
            String url = requireDriver().getCurrentUrl();
            reportStep("The current URL is: " + redactUrl(url), "INFO");
            return url;
        } catch (Exception e) {
            throw fail("Could not get the current URL: " + firstLine(e), e);
        }
    }

    // ------------------------------------------------------------------ scrolling

    private void runScript(String script, Object... args) {
        ((JavascriptExecutor) requireDriver()).executeScript(script, args);
    }

    @Override
    public void scrollToElement(WebElement element) {
        script("Scrolled to the element", "scroll to the element",
                "arguments[0].scrollIntoView({block: 'center', inline: 'nearest'});", element);
    }

    @Override
    public void scrollToTop() {
        script("Scrolled to the top of the page", "scroll to the top of the page", "window.scrollTo(0, 0);");
    }

    @Override
    public void scrollToBottom() {
        script("Scrolled to the bottom of the page", "scroll to the bottom of the page",
                "window.scrollTo(0, document.documentElement.scrollHeight);");
    }

    private void script(String success, String action, String js, Object... args) {
        try {
            runScript(js, args);
            reportStep(success, "PASS");
        } catch (Exception e) {
            throw fail("Could not " + action + ": " + firstLine(e), e);
        }
    }

    // ------------------------------------------------------------------ element interaction

    @Override
    public void type(WebElement element, String data) {
        try {
            element.clear();
            element.sendKeys(data);
            reportStep("The data " + data + " is entered", "PASS");
        } catch (Exception e) {
            throw fail("The data " + data + " could not be entered: " + firstLine(e), e);
        }
    }

    @Override
    public void typeSecret(WebElement element, String data) {
        try {
            element.clear();
            element.sendKeys(data);
            reportStep("A masked value is entered", "PASS");
        } catch (Exception e) {
            throw fail("A masked value could not be entered: " + firstLine(e), e);
        }
    }

    @Override
    public void typeWithoutClear(WebElement element, String data) {
        try {
            element.sendKeys(data);
            reportStep("The data " + data + " is entered", "PASS");
        } catch (Exception e) {
            throw fail("The data " + data + " could not be entered: " + firstLine(e), e);
        }
    }

    @Override
    public void typeAndEnter(WebElement element, String data) {
        try {
            element.clear();
            element.sendKeys(data, Keys.ENTER);
            reportStep("The data " + data + " is entered and submitted", "PASS");
        } catch (Exception e) {
            throw fail("The data " + data + " could not be entered and submitted: " + firstLine(e), e);
        }
    }

    @Override
    public void clearField(WebElement element) {
        String remaining;
        try {
            String current = element.getDomProperty("value");
            int length = current == null ? 0 : current.length();
            if (length > 0) {
                element.sendKeys(Keys.END);
                element.sendKeys(Keys.BACK_SPACE.toString().repeat(length));
            }
            remaining = element.getDomProperty("value");
        } catch (Exception e) {
            throw fail("The field could not be cleared: " + firstLine(e), e);
        }
        if (remaining != null && !remaining.isEmpty()) {
            throw fail("The field could not be cleared: " + remaining.length() + " character(s) remain", null);
        }
        reportStep("The field is cleared", "PASS");
    }

    @Override
    public void replaceText(WebElement element, String data) {
        clearField(element);
        typeWithoutClear(element, data);
    }

    @Override
    public void click(WebElement element) {
        try {
            element.click();
            reportStep("The element is clicked", "PASS");
        } catch (Exception e) {
            throw fail("The element could not be clicked: " + firstLine(e), e);
        }
    }

    @Override
    public void clickWithJsFallback(WebElement element) {
        try {
            element.click();
            reportStep("The element is clicked", "PASS");
            return;
        } catch (ElementNotInteractableException e) { // also covers ElementClickInterceptedException
            reportStep("Native click was blocked (" + e.getClass().getSimpleName()
                    + ") - using the JavaScript click fallback", "INFO");
        } catch (Exception e) {
            throw fail("The element could not be clicked: " + firstLine(e), e);
        }
        try {
            runScript("arguments[0].click();", element);
            reportStep("The element is clicked via the JavaScript fallback", "PASS");
        } catch (Exception e) {
            throw fail("The element could not be clicked, even via the JavaScript fallback: " + firstLine(e), e);
        }
    }

    @Override
    public String getText(WebElement element) {
        try {
            String text = element.getText();
            reportStep("The text is: " + text, "INFO");
            return text;
        } catch (Exception e) {
            throw fail("Could not get the text: " + firstLine(e), e);
        }
    }

    // ------------------------------------------------------------------ element verification

    @Override
    public void verifyExactText(WebElement element, String expectedText) {
        String actual = element.getText();
        if (expectedText.equals(actual)) {
            reportStep("The text " + expectedText + " is verified", "PASS");
        } else {
            throw verificationFailed("The text " + expectedText + " is not verified. Actual: " + actual);
        }
    }

    @Override
    public void verifyPartialText(WebElement element, String expectedText) {
        String actual = element.getText();
        if (actual != null && actual.contains(expectedText)) {
            reportStep("The text " + expectedText + " is verified", "PASS");
        } else {
            throw verificationFailed("The text " + expectedText + " is not verified. Actual: " + actual);
        }
    }

    @Override
    public void verifyExactAttribute(WebElement element, String attribute, String expectedValue) {
        String actual = element.getDomAttribute(attribute);
        if (expectedValue.equals(actual)) {
            reportStep("The attribute " + attribute + " with value " + expectedValue + " is verified", "PASS");
        } else {
            throw verificationFailed("The attribute " + attribute + " with value " + expectedValue
                    + " is not verified. Actual: " + actual);
        }
    }

    @Override
    public void verifyPartialAttribute(WebElement element, String attribute, String expectedValue) {
        String actual = element.getDomAttribute(attribute);
        if (actual != null && actual.contains(expectedValue)) {
            reportStep("The attribute " + attribute + " with value " + expectedValue + " is verified", "PASS");
        } else {
            throw verificationFailed("The attribute " + attribute + " with value " + expectedValue
                    + " is not verified. Actual: " + actual);
        }
    }

    @Override
    public void verifySelected(WebElement element) {
        if (element.isSelected()) {
            reportStep("The element is selected", "PASS");
        } else {
            throw verificationFailed("The element is not selected");
        }
    }

    @Override
    public void verifyDisplayed(WebElement element) {
        if (element.isDisplayed()) {
            reportStep("The element is displayed", "PASS");
        } else {
            throw verificationFailed("The element is not displayed");
        }
    }

    /** Verifies that a toast/popup containing exactly {@code expectedMessage} is displayed anywhere on the page. */
    public void assertPopupMessage(String expectedMessage) {
        assertPopupMessage(By.xpath("//*[normalize-space(text())=" + xpathLiteral(expectedMessage) + "]"), expectedMessage);
    }

    /** Verifies the popup using an application-specific locator. */
    public void assertPopupMessage(By popupLocator, String expectedMessage) {
        boolean displayed;
        try {
            WebElement popup = requireDriver().findElement(popupLocator);
            displayed = popup.isDisplayed();
        } catch (NoSuchElementException e) {
            throw verificationFailed("Popup message not found: " + expectedMessage);
        }
        if (displayed) {
            reportStep("Popup message is displayed: " + expectedMessage, "PASS");
        } else {
            throw verificationFailed("Popup message is not displayed: " + expectedMessage);
        }
    }

    public void validateDisplayText(String actualText, String expectedText, String stepDescription) {
        if (expectedText == null ? actualText == null : expectedText.equals(actualText)) {
            reportStep(stepDescription + ": Text matched -> " + actualText, "PASS");
        } else {
            throw verificationFailed(stepDescription + ": Expected '" + expectedText + "' but found '" + actualText + "'");
        }
    }

    // ------------------------------------------------------------------ element state queries

    private boolean queryState(WebElement element, Predicate<WebElement> state, String stateName) {
        try {
            boolean result = state.test(element);
            reportStep("The element is " + (result ? "" : "not ") + stateName, "INFO");
            return result;
        } catch (NoSuchElementException | StaleElementReferenceException e) {
            reportStep("The element is not " + stateName + " (element not found)", "INFO");
            return false;
        } catch (Exception e) {
            throw fail("Could not check whether the element is " + stateName + ": " + firstLine(e), e);
        }
    }

    @Override
    public boolean isDisplayed(WebElement element) {
        return queryState(element, WebElement::isDisplayed, "displayed");
    }

    @Override
    public boolean isEnabled(WebElement element) {
        return queryState(element, WebElement::isEnabled, "enabled");
    }

    @Override
    public boolean isSelected(WebElement element) {
        return queryState(element, WebElement::isSelected, "selected");
    }

    @Override
    public String getAttribute(WebElement element, String attribute) {
        try {
            String value = element.getDomProperty(attribute);
            if (value == null) {
                value = element.getDomAttribute(attribute);
            }
            boolean masked = SENSITIVE_ATTRIBUTE.matcher(attribute).matches()
                    || "password".equalsIgnoreCase(element.getDomAttribute("type"));
            reportStep("The attribute " + attribute + " is: " + (masked ? "[masked]" : value), "INFO");
            return value;
        } catch (Exception e) {
            throw fail("Could not get the attribute " + attribute + ": " + firstLine(e), e);
        }
    }

    // ------------------------------------------------------------------ checkbox / radio

    private void ensureSelected(WebElement element, boolean desired, String what) {
        String target = desired ? "selected" : "cleared";
        try {
            if (element.isSelected() == desired) {
                reportStep("The " + what + " is already " + target + " - no click needed", "INFO");
                return;
            }
            element.click();
            if (element.isSelected() != desired) {
                throw new IllegalStateException("its state did not change after the click");
            }
            reportStep("The " + what + " is " + target, "PASS");
        } catch (Exception e) {
            throw fail("The " + what + " could not be " + target + ": " + firstLine(e), e);
        }
    }

    @Override
    public void check(WebElement element) {
        ensureSelected(element, true, "checkbox");
    }

    @Override
    public void uncheck(WebElement element) {
        ensureSelected(element, false, "checkbox");
    }

    @Override
    public void selectRadio(WebElement element) {
        ensureSelected(element, true, "radio button");
    }

    // ------------------------------------------------------------------ dropdowns

    private org.openqa.selenium.support.ui.Select nativeSelect(WebElement element) {
        return new org.openqa.selenium.support.ui.Select(element);
    }

    @Override
    public void selectDropDownUsingVisibleText(WebElement dropdown, String visibleText) {
        try {
            nativeSelect(dropdown).selectByVisibleText(visibleText);
            reportStep("The dropdown is selected with visible text: " + visibleText, "PASS");
        } catch (Exception e) {
            throw fail("The dropdown could not be selected with visible text: " + visibleText + " (" + firstLine(e) + ")", e);
        }
    }

    @Override
    public void selectDropDownUsingValue(WebElement dropdown, String value) {
        try {
            nativeSelect(dropdown).selectByValue(value);
            reportStep("The dropdown is selected with value: " + value, "PASS");
        } catch (Exception e) {
            throw fail("The dropdown could not be selected with value: " + value + " (" + firstLine(e) + ")", e);
        }
    }

    @Override
    public void selectDropDownUsingIndex(WebElement dropdown, int index) {
        try {
            nativeSelect(dropdown).selectByIndex(index);
            reportStep("The dropdown is selected with index: " + index, "PASS");
        } catch (Exception e) {
            throw fail("The dropdown could not be selected with index: " + index + " (" + firstLine(e) + ")", e);
        }
    }

    @Override
    public String getSelectedValue(WebElement dropdown) {
        try {
            String value = nativeSelect(dropdown).getFirstSelectedOption().getDomProperty("value");
            reportStep("The selected value is: " + value, "INFO");
            return value;
        } catch (Exception e) {
            throw fail("Could not get the selected value: " + firstLine(e), e);
        }
    }

    @Override
    public String getSelectedVisibleText(WebElement dropdown) {
        try {
            String text = nativeSelect(dropdown).getFirstSelectedOption().getText();
            reportStep("The selected visible text is: " + text, "INFO");
            return text;
        } catch (Exception e) {
            throw fail("Could not get the selected visible text: " + firstLine(e), e);
        }
    }

    @Override
    public int getSelectedIndex(WebElement dropdown) {
        try {
            org.openqa.selenium.support.ui.Select select = nativeSelect(dropdown);
            int index = select.getOptions().indexOf(select.getFirstSelectedOption());
            reportStep("The selected index is: " + index, "INFO");
            return index;
        } catch (Exception e) {
            throw fail("Could not get the selected index: " + firstLine(e), e);
        }
    }

    @Override
    public int getAllOptions(WebElement dropdown) {
        try {
            int count = nativeSelect(dropdown).getOptions().size();
            reportStep("The total number of options is: " + count, "INFO");
            return count;
        } catch (Exception e) {
            throw fail("Could not get the total number of options: " + firstLine(e), e);
        }
    }

    @Override
    public void selectCustomDropdownOption(WebElement trigger, By optionsContainer, By option) {
        click(trigger);
        waitForElementVisible(optionsContainer);
        waitForElementClickable(option);
        click(requireDriver().findElement(option));
    }

    @Override
    public void verifyCustomDropdownValue(WebElement dropdown, String expectedValue) {
        String actual = dropdown.getText().trim();
        if (actual.isEmpty()) {
            String value = dropdown.getDomProperty("value");
            actual = value == null ? "" : value.trim();
        }
        if (actual.equals(expectedValue)) {
            reportStep("The dropdown value " + expectedValue + " is verified", "PASS");
        } else {
            throw verificationFailed("The dropdown value " + expectedValue + " is not verified. Actual: " + actual);
        }
    }

    // ------------------------------------------------------------------ windows / frames / alerts

    @Override
    public void switchToWindow(int index) {
        try {
            List<String> handles = new ArrayList<>(requireDriver().getWindowHandles());
            requireDriver().switchTo().window(handles.get(index));
            reportStep("The window of index " + index + " is switched to", "PASS");
        } catch (Exception e) {
            throw fail("The window of index " + index + " could not be switched to: " + firstLine(e), e);
        }
    }

    @Override
    public void switchToWindowByTitle(String partialTitle) {
        RemoteWebDriver driver = requireDriver();
        String original = driver.getWindowHandle();
        try {
            for (String handle : driver.getWindowHandles()) {
                driver.switchTo().window(handle);
                String title = driver.getTitle();
                if (title != null && title.contains(partialTitle)) {
                    reportStep("Switched to the window titled '" + title + "'", "PASS");
                    return;
                }
            }
            driver.switchTo().window(original);
        } catch (Exception e) {
            throw fail("Could not switch to the window titled '" + partialTitle + "': " + firstLine(e), e);
        }
        throw fail("No window with a title containing '" + partialTitle + "' was found", null);
    }

    @Override
    public int getWindowCount() {
        return requireDriver().getWindowHandles().size();
    }

    @Override
    public void openNewTab(String url) {
        try {
            requireDriver().switchTo().newWindow(WindowType.TAB);
            requireDriver().get(url);
            reportStep("Opened a new tab at " + redactUrl(url), "PASS");
        } catch (Exception e) {
            throw fail("Could not open a new tab: " + firstLine(e), e);
        }
    }

    @Override
    public void switchToFrame(WebElement frameElement) {
        try {
            requireDriver().switchTo().frame(frameElement);
            reportStep("Switched to the frame", "PASS");
        } catch (Exception e) {
            throw fail("Could not switch to the frame: " + firstLine(e), e);
        }
    }

    @Override
    public void switchToFrame(By frameLocator) {
        try {
            requireDriver().switchTo().frame(requireDriver().findElement(frameLocator));
            reportStep("Switched to the frame", "PASS");
        } catch (Exception e) {
            throw fail("Could not switch to the frame: " + firstLine(e), e);
        }
    }

    @Override
    public void switchToDefaultContent() {
        navigate("Switched to the default content", "switch to the default content",
                d -> d.switchTo().defaultContent());
    }

    @Override
    public void switchToParentFrame() {
        navigate("Switched to the parent frame", "switch to the parent frame", d -> d.switchTo().parentFrame());
    }

    @Override
    public void acceptAlert() {
        navigate("Alert accepted", "accept the alert", d -> d.switchTo().alert().accept());
    }

    @Override
    public void dismissAlert() {
        navigate("Alert dismissed", "dismiss the alert", d -> d.switchTo().alert().dismiss());
    }

    @Override
    public String getAlertText() {
        try {
            String text = requireDriver().switchTo().alert().getText();
            reportStep("Alert text: " + text, "INFO");
            return text;
        } catch (Exception e) {
            throw fail("Could not get the alert text: " + firstLine(e), e);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Quotes a value as an XPath string literal, handling embedded single quotes. */
    static String xpathLiteral(String value) {
        if (!value.contains("'")) {
            return "'" + value + "'";
        }
        if (!value.contains("\"")) {
            return "\"" + value + "\"";
        }
        StringBuilder concat = new StringBuilder("concat(");
        String[] parts = value.split("'", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                concat.append(", \"'\", ");
            }
            concat.append("'").append(parts[i]).append("'");
        }
        return concat.append(")").toString();
    }

    /** URLs are logged without credentials, query string or fragment: links can carry tokens. */
    static String redactUrl(String url) {
        if (url == null) {
            return "null";
        }
        String withoutUserInfo = url.replaceFirst("//[^/?#@]*@", "//");
        int cut = withoutUserInfo.length();
        for (char c : new char[]{'?', '#'}) {
            int i = withoutUserInfo.indexOf(c);
            if (i >= 0 && i < cut) {
                cut = i;
            }
        }
        return withoutUserInfo.substring(0, cut);
    }

    private static String firstLine(Throwable t) {
        String message = t.getMessage();
        if (message == null || message.isBlank()) {
            return t.getClass().getSimpleName();
        }
        return message.lines().findFirst().orElse("");
    }

    // Keeps the browser's own reason (e.g. net::ERR_NAME_NOT_RESOLVED) but never a URL, which could carry a token.
    private static String firstLineWithoutUrls(String message) {
        if (message == null || message.isBlank()) {
            return "no message";
        }
        return message.lines().findFirst().orElse("").replaceAll("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+", "<url>");
    }
}
