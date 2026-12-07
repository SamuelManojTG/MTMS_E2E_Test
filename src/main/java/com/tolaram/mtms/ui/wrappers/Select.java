package com.tolaram.mtms.ui.wrappers;

import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

/** Native {@code <select>} and custom (div/ul based) dropdown handling. */
public interface Select {

    void selectDropDownUsingVisibleText(WebElement dropdown, String visibleText);

    void selectDropDownUsingValue(WebElement dropdown, String value);

    void selectDropDownUsingIndex(WebElement dropdown, int index);

    String getSelectedValue(WebElement dropdown);

    String getSelectedVisibleText(WebElement dropdown);

    int getSelectedIndex(WebElement dropdown);

    /** @return the number of options */
    int getAllOptions(WebElement dropdown);

    /** Opens a custom dropdown, waits for its option container, then clicks the option. */
    void selectCustomDropdownOption(WebElement trigger, By optionsContainer, By option);

    void verifyCustomDropdownValue(WebElement dropdown, String expectedValue);
}
