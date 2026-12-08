package com.traceguard.report;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable context metadata included in exported TraceGuard verification reports.
 */
public final class ReportMetadata {

    private final Instant generatedAt;
    private final Path monitoredDirectory;
    private final Path baselineFile;

    /**
     * Creates report metadata.
     *
     * @param generatedAt        report generation timestamp (non-null)
     * @param monitoredDirectory monitored directory path (non-null)
     * @param baselineFile       baseline file path, or {@code null} if unavailable
     */
    public ReportMetadata(Instant generatedAt, Path monitoredDirectory, Path baselineFile) {
        this.generatedAt = Objects.requireNonNull(generatedAt, "generatedAt must not be null");
        this.monitoredDirectory = Objects.requireNonNull(monitoredDirectory, "monitoredDirectory must not be null");
        this.baselineFile = baselineFile;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public Path getMonitoredDirectory() {
        return monitoredDirectory;
    }

    public Optional<Path> getBaselineFile() {
        return Optional.ofNullable(baselineFile);
    }
}
