package com.traceguard.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Immutable output of a directory scan, separating successfully hashed files from scan failures.
 */
public final class ScanResult {

    private final Path rootDirectory;
    private final Map<String, FileRecord> records;
    private final List<ScanFailure> failures;

    /**
     * Creates a {@code ScanResult}.
     *
     * @param rootDirectory scanned root directory
     * @param records       successfully scanned records keyed by normalized relative path
     * @param failures      scan failures encountered during traversal or hashing
     */
    public ScanResult(Path rootDirectory, Map<String, FileRecord> records, List<ScanFailure> failures) {
        this.rootDirectory = Objects.requireNonNull(rootDirectory, "rootDirectory must not be null");
        Objects.requireNonNull(records, "records must not be null");
        Objects.requireNonNull(failures, "failures must not be null");

        TreeMap<String, FileRecord> copy = new TreeMap<>();
        for (Map.Entry<String, FileRecord> entry : records.entrySet()) {
            FileRecord record = Objects.requireNonNull(entry.getValue(), "record must not be null");
            if (!record.getRelativePath().equals(entry.getKey())) {
                throw new IllegalArgumentException(
                        "Map key does not match record relativePath: " + entry.getKey());
            }
            copy.put(entry.getKey(), record);
        }
        this.records = Collections.unmodifiableMap(copy);
        this.failures = Collections.unmodifiableList(new ArrayList<>(failures));
    }

    public Path getRootDirectory() {
        return rootDirectory;
    }

    public Map<String, FileRecord> getRecords() {
        return records;
    }

    public List<FileRecord> getRecordList() {
        return List.copyOf(records.values());
    }

    public List<ScanFailure> getFailures() {
        return failures;
    }

    public boolean hasFailures() {
        return !failures.isEmpty();
    }

    /**
     * Returns {@code true} if {@code relativePath} itself failed to scan or lies inside a directory
     * that failed during traversal.
     *
     * @param relativePath normalized relative path to check
     * @return {@code true} if the path cannot be safely assumed deleted
     */
    public boolean isPathAffectedByFailure(String relativePath) {
        String normalized = FileRecord.normalizeAndValidateRelativePath(relativePath);
        for (ScanFailure failure : failures) {
            String failedPath = failure.getRelativePath();
            if (normalized.equals(failedPath) || normalized.startsWith(failedPath + "/")) {
                return true;
            }
        }
        return false;
    }
}
