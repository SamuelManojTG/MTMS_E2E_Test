package com.tolaram.mtms.ui.wrappers;

import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

/** Window/tab, frame and alert switching. */
public interface TargetLocator {

    void switchToWindow(int index);

    /** Switches to the first window whose title contains {@code partialTitle}. */
    void switchToWindowByTitle(String partialTitle);

    int getWindowCount();

    /** Opens a new tab, switches to it and loads {@code url}. */
    void openNewTab(String url);

    void switchToFrame(WebElement frameElement);

    void switchToFrame(By frameLocator);

    void switchToDefaultContent();

    void switchToParentFrame();

    void acceptAlert();

    void dismissAlert();

    String getAlertText();
}
