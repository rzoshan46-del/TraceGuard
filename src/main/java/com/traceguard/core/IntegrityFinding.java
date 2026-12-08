package com.traceguard.core;

import java.util.Objects;
import java.util.Optional;

/**
 * Represents the integrity comparison outcome for a single relative file path.
 */
public final class IntegrityFinding {

    private final String relativePath;
    private final IntegrityStatus status;
    private final FileRecord baselineRecord;
    private final FileRecord currentRecord;

    /**
     * Creates an {@code IntegrityFinding}.
     *
     * @param relativePath   normalized relative path
     * @param status         classified integrity status
     * @param baselineRecord baseline record if present in the original scan
     * @param currentRecord  current record if present in the current scan
     */
    public IntegrityFinding(
            String relativePath,
            IntegrityStatus status,
            FileRecord baselineRecord,
            FileRecord currentRecord) {
        this.relativePath = FileRecord.normalizeAndValidateRelativePath(relativePath);
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.baselineRecord = baselineRecord;
        this.currentRecord = currentRecord;
    }

    public String getRelativePath() {
        return relativePath;
    }

    public IntegrityStatus getStatus() {
        return status;
    }

    public Optional<FileRecord> getBaselineRecord() {
        return Optional.ofNullable(baselineRecord);
    }

    public Optional<FileRecord> getCurrentRecord() {
        return Optional.ofNullable(currentRecord);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof IntegrityFinding other)) {
            return false;
        }
        return relativePath.equals(other.relativePath)
                && status == other.status
                && Objects.equals(baselineRecord, other.baselineRecord)
                && Objects.equals(currentRecord, other.currentRecord);
    }

    @Override
    public int hashCode() {
        return Objects.hash(relativePath, status, baselineRecord, currentRecord);
    }

    @Override
    public String toString() {
        return "IntegrityFinding{"
                + "relativePath='" + relativePath + '\''
                + ", status=" + status
                + '}';
    }
}
