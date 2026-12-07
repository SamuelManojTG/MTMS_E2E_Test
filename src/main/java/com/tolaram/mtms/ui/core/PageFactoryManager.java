package com.tolaram.mtms.ui.core;

import com.tolaram.mtms.ui.wrappers.BaseDriver;
import org.openqa.selenium.support.PageFactory;

/**
 * Generic page-object factory bound to the current thread's driver. A page class may declare a
 * constructor taking a {@code WebDriver} or a no-arg constructor; {@code @FindBy} fields are initialised.
 *
 * <pre>{@code LoginPage page = PageFactoryManager.getPage(LoginPage.class);}</pre>
 */
public final class PageFactoryManager {

    private PageFactoryManager() {
    }

    public static <T> T getPage(Class<T> pageClass) {
        if (BaseDriver.getDriver() == null) {
            throw new IllegalStateException("No browser is running on this thread; start the app before creating "
                    + pageClass.getSimpleName());
        }
        return PageFactory.initElements(BaseDriver.getDriver(), pageClass);
    }
}
