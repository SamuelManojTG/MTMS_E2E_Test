package com.tolaram.mtms.exceptions;

/**
 * Raised when a framework action (not a test verification) fails, e.g. a click that could not be
 * performed or a configuration value that is missing. The original cause is always preserved.
 * Test verifications throw {@link AssertionError} instead so they are reported as FAILED, not BROKEN.
 */
public class FrameworkException extends RuntimeException {

    public FrameworkException(String message) {
        super(message);
    }

    public FrameworkException(String message, Throwable cause) {
        super(message, cause);
    }
}
