package com.traceguard.core;

import java.io.IOException;

/**
 * Thrown when a baseline file is malformed, corrupted, or uses an unsupported format version.
 */
public class BaselineException extends IOException {

    private static final long serialVersionUID = 1L;

    public BaselineException(String message) {
        super(message);
    }

    public BaselineException(String message, Throwable cause) {
        super(message, cause);
    }
}
