package com.traceguard.core;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Immutable snapshot of baseline file records and baseline metadata.
 */
public final class Baseline {

    private final int formatVersion;
    private final Instant createdAt;
    private final Map<String, FileRecord> records;

    /**
     * Creates a validated {@code Baseline}.
     *
     * @param formatVersion baseline storage format version
     * @param createdAt     timestamp when the baseline was created
     * @param records       file records included in the baseline
     */
    public Baseline(int formatVersion, Instant createdAt, Collection<FileRecord> records) {
        if (formatVersion <= 0) {
            throw new IllegalArgumentException("formatVersion must be positive: " + formatVersion);
        }
        this.formatVersion = formatVersion;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(records, "records must not be null");

        TreeMap<String, FileRecord> indexed = new TreeMap<>();
        for (FileRecord record : records) {
            Objects.requireNonNull(record, "baseline record must not be null");
            FileRecord existing = indexed.put(record.getRelativePath(), record);
            if (existing != null) {
                throw new IllegalArgumentException(
                        "Duplicate relativePath in baseline: " + record.getRelativePath());
            }
        }
        this.records = Collections.unmodifiableMap(indexed);
    }

    public int getFormatVersion() {
        return formatVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Map<String, FileRecord> getRecords() {
        return records;
    }

    public List<FileRecord> getRecordList() {
        return List.copyOf(records.values());
    }

    public int size() {
        return records.size();
    }
}
