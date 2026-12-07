package com.tolaram.mtms.selftest;

import com.tolaram.mtms.exceptions.FrameworkException;
import com.tolaram.mtms.exceptions.VerificationFailedError;
import com.tolaram.mtms.ui.wrappers.BaseDriver;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.Keys;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebDriver;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.IOException;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertThrows;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;

/** UNIT/SELF-TEST: the UI wrapper against a fake WebDriver / WebElement (no real browser). */
public class BaseDriverSelfTest {

    private final BaseDriver ui = new BaseDriver();
    private RemoteWebDriver driver;
    private WebElement element;

    @BeforeMethod
    public void bind() {
        driver = mock(RemoteWebDriver.class);
        when(driver.getScreenshotAs(OutputType.BYTES)).thenReturn(new byte[]{1, 2, 3});
        when(driver.getPageSource()).thenReturn("<html>page</html>");
        element = mock(WebElement.class);
        BaseDriver.setDriver(driver);
    }

    @AfterMethod(alwaysRun = true)
    public void unbind() {
        BaseDriver.setDriver(null);
    }

    @Test
    public void typeClearsThenTypes() {
        ui.type(element, "hello");
        verify(element).clear();
        verify(element).sendKeys("hello");
    }

    @Test
    public void typeAndEnterSubmits() {
        ui.typeAndEnter(element, "q");
        verify(element).sendKeys("q", Keys.ENTER);
    }

    @Test
    public void failedActionThrowsFrameworkExceptionKeepingTheCauseAndAttachesEvidence() throws IOException {
        RuntimeException boom = new IllegalStateException("boom");
        org.mockito.Mockito.doThrow(boom).when(element).click();
        String[] holder = new String[1];
        String report = AllureProbe.capture(() -> {
            try {
                ui.click(element);
                fail("expected FrameworkException");
            } catch (FrameworkException e) {
                assertSame(e.getCause(), boom, "the cause must be preserved");
                holder[0] = e.getMessage();
            }
        });
        assertTrue(holder[0].contains("could not be clicked"), holder[0]);
        assertTrue(report.contains("\"status\":\"failed\""), "failing step is reported as failed");
        assertTrue(report.contains("screenshot"), "screenshot attached");
        assertTrue(report.contains("page source"), "page source attached");
        verify(driver, times(1)).getPageSource();
    }

    @Test
    public void failedVerificationThrowsAssertionErrorNotFrameworkException() {
        when(element.getText()).thenReturn("actual");
        try {
            ui.verifyExactText(element, "expected");
            fail("expected a verification failure");
        } catch (VerificationFailedError e) {
            assertTrue(e instanceof AssertionError);
            assertTrue(e.getMessage().contains("Actual: actual"));
        }
        ui.verifyExactText(element, "actual");
        ui.verifyPartialText(element, "act");
    }

    @Test
    public void reportStepNeverThrowsEvenForFailStatusWithoutADriver() {
        BaseDriver.setDriver(null);
        ui.reportStep("no driver, fail status", "FAIL");
        ui.reportStep("info", "INFO");
        ui.reportStep("pass", "PASS");
    }

    @Test
    public void actionsWithoutAStartedBrowserFailWithAClearMessage() {
        BaseDriver.setDriver(null);
        FrameworkException e = org.testng.Assert.expectThrows(FrameworkException.class, ui::refresh);
        assertTrue(e.getMessage().contains("startApp"), e.getMessage());
    }

    @Test
    public void typeSecretNeverWritesTheValueToTheReport() throws IOException {
        String secret = "Sup3r-S3cret-Value";
        String report = AllureProbe.capture(() -> ui.typeSecret(element, secret));
        verify(element).sendKeys(secret);
        assertFalse(report.contains(secret), "secret leaked into the report");
        assertTrue(report.contains("masked value"));
    }

    @Test
    public void getAttributeMasksSensitiveAttributesAndPasswordFields() throws IOException {
        when(element.getDomProperty("value")).thenReturn("hunter2");
        when(element.getDomAttribute("type")).thenReturn("password");
        String report = AllureProbe.capture(() -> assertEquals(ui.getAttribute(element, "value"), "hunter2"));
        assertFalse(report.contains("hunter2"), "password field value leaked");
        assertTrue(report.contains("[masked]"));
    }

    @Test
    public void stateQueriesTreatMissingElementsAsFalseNotFailure() {
        when(element.isDisplayed()).thenThrow(new NoSuchElementException("gone"));
        assertFalse(ui.isDisplayed(element));
        when(element.isEnabled()).thenReturn(true);
        assertTrue(ui.isEnabled(element));
    }

    @Test
    public void isPresentReportsAbsenceWithoutFailing() {
        when(driver.findElements(any(By.class))).thenReturn(List.of());
        assertFalse(ui.isPresent(By.id("x")));
        when(driver.findElements(any(By.class))).thenReturn(List.of(element));
        assertTrue(ui.isPresent(By.id("x")));
    }

    @Test
    public void jsClickFallbackOnlyUsedWhenNativeClickIsBlocked() {
        org.mockito.Mockito.doThrow(new ElementClickInterceptedException("covered")).when(element).click();
        ui.clickWithJsFallback(element);
        verify(driver).executeScript("arguments[0].click();", element);

        WebElement ok = mock(WebElement.class);
        ui.clickWithJsFallback(ok);
        verify(ok).click();
    }

    @Test
    public void checkboxesAreOnlyClickedWhenTheirStateMustChange() {
        when(element.isSelected()).thenReturn(true);
        ui.check(element);
        verify(element, never()).click();

        WebElement unchecked = mock(WebElement.class);
        when(unchecked.isSelected()).thenReturn(false, true);
        ui.check(unchecked);
        verify(unchecked).click();

        WebElement stuck = mock(WebElement.class);
        when(stuck.isSelected()).thenReturn(false);
        assertThrows(FrameworkException.class, () -> ui.check(stuck));
    }

    @Test
    public void clearFieldUsesBackspacesAndVerifiesTheResult() {
        when(element.getDomProperty("value")).thenReturn("abc", "");
        ui.clearField(element);
        verify(element).sendKeys(Keys.END);
        verify(element).sendKeys(Keys.BACK_SPACE.toString().repeat(3));
    }

    @Test
    public void titleVerificationsThrowAssertionErrors() {
        when(driver.getTitle()).thenReturn("Dashboard - App");
        ui.verifyExactTitle("Dashboard - App");
        ui.verifyPartialTitle("Dashboard");
        assertThrows(AssertionError.class, () -> ui.verifyExactTitle("Other"));
        assertThrows(AssertionError.class, () -> ui.verifyPartialTitle("Other"));
    }

    @Test
    public void nativeDropdownIsSelectedByVisibleText() {
        WebElement select = mock(WebElement.class);
        WebElement option = mock(WebElement.class);
        when(select.getTagName()).thenReturn("select");
        when(select.getDomAttribute("multiple")).thenReturn(null);
        when(select.isEnabled()).thenReturn(true);
        when(select.getCssValue(anyString())).thenReturn("block");
        when(select.findElements(any(By.class))).thenReturn(List.of(option));
        when(option.isEnabled()).thenReturn(true);
        when(option.isSelected()).thenReturn(false);
        when(option.getCssValue(anyString())).thenReturn("block");
        ui.selectDropDownUsingVisibleText(select, "Two");
        verify(option).click();
    }

    @Test
    public void unsupportedLocatorTypeFailsAndFrameLocatorsWork() {
        assertThrows(FrameworkException.class, () -> ui.locateElement("bogus", "x"));
        when(driver.findElement(By.id("a"))).thenReturn(element);
        assertSame(ui.locateElement("id", "a"), element);
        when(driver.findElement(By.id("missing"))).thenThrow(new NoSuchElementException("none"));
        assertThrows(FrameworkException.class, () -> ui.locateElement("id", "missing"));
    }

    @Test
    public void windowsCanBeSwitchedByIndexAndTitle() {
        RemoteWebDriver.class.getName();
        org.openqa.selenium.WebDriver.TargetLocator locator = mock(org.openqa.selenium.WebDriver.TargetLocator.class);
        when(driver.switchTo()).thenReturn(locator);
        when(driver.getWindowHandles()).thenReturn(new java.util.LinkedHashSet<>(List.of("w1", "w2")));
        when(driver.getWindowHandle()).thenReturn("w1");
        when(driver.getTitle()).thenReturn("First", "Second");
        ui.switchToWindow(1);
        verify(locator).window("w2");
        assertEquals(ui.getWindowCount(), 2);
        ui.switchToWindowByTitle("Second");
        assertThrows(FrameworkException.class, () -> ui.switchToWindowByTitle("Nope"));
    }

    @Test
    public void urlsAreLoggedWithoutQueryStringsOrCredentials() throws IOException {
        when(driver.getCurrentUrl()).thenReturn("https://user:pw@host/path?token=abc#frag");
        String report = AllureProbe.capture(() -> assertEquals(ui.getCurrentUrl(), "https://user:pw@host/path?token=abc#frag"));
        assertFalse(report.contains("token=abc"));
        assertFalse(report.contains("pw@"));
        assertTrue(report.contains("https://host/path"));
    }

    @Test
    public void quitReleasesTheThreadBinding() {
        ui.quitBrowser();
        verify(driver).quit();
        assertNull(BaseDriver.getDriver());
    }
}
