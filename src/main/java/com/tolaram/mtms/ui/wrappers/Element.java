package com.tolaram.mtms.ui.wrappers;

import org.openqa.selenium.WebElement;

/** Element interactions, state queries and verifications. */
public interface Element {

    /** Clears the field, then types. */
    void type(WebElement element, String data);

    /** Like {@link #type} but the value is never written to logs or reports. */
    void typeSecret(WebElement element, String data);

    void typeWithoutClear(WebElement element, String data);

    void typeAndEnter(WebElement element, String data);

    /** Clears by sending backspaces, which also works for React-controlled inputs where clear() does not. */
    void clearField(WebElement element);

    void replaceText(WebElement element, String data);

    void click(WebElement element);

    /** Native click; if blocked/intercepted, retries once via JavaScript and reports the fallback as its own step. */
    void clickWithJsFallback(WebElement element);

    String getText(WebElement element);

    void verifyExactText(WebElement element, String expectedText);

    void verifyPartialText(WebElement element, String expectedText);

    void verifyExactAttribute(WebElement element, String attribute, String expectedValue);

    void verifyPartialAttribute(WebElement element, String attribute, String expectedValue);

    void verifySelected(WebElement element);

    void verifyDisplayed(WebElement element);

    /** Non-failing state queries: a missing or stale element is reported as false. */
    boolean isDisplayed(WebElement element);

    boolean isEnabled(WebElement element);

    boolean isSelected(WebElement element);

    /** Reads a DOM property/attribute. The value is masked in logs for password/token/secret/otp/cookie/authorization. */
    String getAttribute(WebElement element, String attribute);

    void scrollToElement(WebElement element);

    /** Ensures the checkbox is selected (clicks only when needed). */
    void check(WebElement element);

    void uncheck(WebElement element);

    void selectRadio(WebElement element);
}
