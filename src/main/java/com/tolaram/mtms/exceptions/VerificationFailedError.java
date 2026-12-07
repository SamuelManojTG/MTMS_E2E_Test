package com.tolaram.mtms.exceptions;

/**
 * An {@link AssertionError} raised by the UI wrapper's verifications. Evidence (screenshot, page source)
 * has already been attached when it is thrown, so listeners do not attach it a second time.
 */
public class VerificationFailedError extends AssertionError {

    public VerificationFailedError(String message) {
        super(message);
    }
}
