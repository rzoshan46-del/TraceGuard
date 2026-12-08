package com.traceguard.core;

import java.util.Objects;

/**
 * Records an I/O or access failure encountered while scanning a file or directory.
 */
public final class ScanFailure {

    private final String relativePath;
    private final String reason;
    private final Throwable cause;

    /**
     * Creates a {@code ScanFailure}.
     *
     * @param relativePath normalized relative path of the file or directory that failed
     * @param reason       human-readable failure description
     * @param cause        underlying exception, if available
     */
    public ScanFailure(String relativePath, String reason, Throwable cause) {
        this.relativePath = FileRecord.normalizeAndValidateRelativePath(relativePath);
        this.reason = (reason == null || reason.isBlank()) ? "Scan error" : reason;
        this.cause = cause;
    }

    public String getRelativePath() {
        return relativePath;
    }

    public String getReason() {
        return reason;
    }

    public Throwable getCause() {
        return cause;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ScanFailure other)) {
            return false;
        }
        return relativePath.equals(other.relativePath) && reason.equals(other.reason);
    }

    @Override
    public int hashCode() {
        return Objects.hash(relativePath, reason);
    }

    @Override
    public String toString() {
        return "ScanFailure{"
                + "relativePath='" + relativePath + '\''
                + ", reason='" + reason + '\''
                + '}';
    }
}
