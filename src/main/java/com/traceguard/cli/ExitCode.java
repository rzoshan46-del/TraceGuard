package com.traceguard.cli;

/**
 * Centralized exit codes returned by the TraceGuard CLI.
 */
public enum ExitCode {

    SUCCESS(0, "Command completed successfully with no integrity changes."),
    INTEGRITY_CHANGES(1, "Verification completed and integrity changes were detected."),
    INVALID_ARGUMENTS(2, "Invalid command, arguments, or directory path."),
    BASELINE_ERROR(3, "Baseline read, write, overwrite, or validation failure."),
    INCOMPLETE_SCAN(4, "Scan failed or left paths unverified."),
    INTERNAL_ERROR(5, "Unexpected internal error."),
    REPORT_ERROR(6, "Report generation or export failure.");

    private final int code;
    private final String description;

    ExitCode(int code, String description) {
        this.code = code;
        this.description = description;
    }

    public int code() {
        return code;
    }

    public String description() {
        return description;
    }
}
