package com.tolaram.mtms.ui.wrappers;

import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

/**
 * Browser lifecycle, navigation, title verification and waits.
 * Actions that cannot be performed throw {@link com.tolaram.mtms.exceptions.FrameworkException};
 * verifications throw {@link AssertionError}.
 */
public interface Browser {

    /**
     * Launches {@code browser} (chrome | firefox | edge | ie) and opens {@code url}. Headless mode,
     * window size and the optional remote Grid come from {@code ConfigManager}.
     *
     * @return true when the browser started; a launch failure throws instead of returning false
     */
    boolean startApp(String browser, String url);

    /** Locates an element by strategy: id | name | class | xpath | css | linktext | partiallinktext | tagname. */
    WebElement locateElement(String locatorType, String value);

    void verifyExactTitle(String expectedTitle);

    void verifyPartialTitle(String expectedTitle);

    /** Closes the current window/tab. */
    void closeActiveBrowser();

    /** Quits the browser session (all windows). */
    void closeAllBrowsers();

    /** Quits the browser session and releases the thread-bound driver. */
    void quitBrowser();

    void waitForElement(By locator);

    void waitForElementVisible(By locator);

    void waitForElementVisible(By locator, int timeoutSeconds);

    void waitForElementClickable(By locator);

    void waitForElementClickable(By locator, int timeoutSeconds);

    void waitForElementInvisible(By locator);

    void waitForElementInvisible(By locator, int timeoutSeconds);

    /** Non-failing existence check: an absent element is a result, not a failure. */
    boolean isPresent(By locator);

    void navigateToUrl(String url);

    void refresh();

    void back();

    void forward();

    String getCurrentUrl();

    void scrollToTop();

    void scrollToBottom();
}
