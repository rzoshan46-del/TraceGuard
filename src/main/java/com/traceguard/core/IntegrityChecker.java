package com.traceguard.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Compares baseline file records against a current {@link ScanResult} and classifies integrity states.
 */
public final class IntegrityChecker {

    /**
     * Compares a {@link Baseline} against a current {@link ScanResult}.
     *
     * @param baseline    original baseline snapshot
     * @param currentScan current directory scan result
     * @return integrity report classifying all verified files and isolating scan failures
     */
    public IntegrityReport check(Baseline baseline, ScanResult currentScan) {
        Objects.requireNonNull(baseline, "baseline must not be null");
        return check(baseline.getRecords(), currentScan);
    }

    /**
     * Compares baseline records against a current {@link ScanResult}.
     *
     * @param baselineRecords original file records
     * @param currentScan     current directory scan result
     * @return integrity report classifying all verified files and isolating scan failures
     */
    public IntegrityReport check(Collection<FileRecord> baselineRecords, ScanResult currentScan) {
        Objects.requireNonNull(baselineRecords, "baselineRecords must not be null");
        TreeMap<String, FileRecord> indexed = new TreeMap<>();
        for (FileRecord record : baselineRecords) {
            Objects.requireNonNull(record, "baseline record must not be null");
            if (indexed.put(record.getRelativePath(), record) != null) {
                throw new IllegalArgumentException(
                        "Duplicate relativePath in baselineRecords: " + record.getRelativePath());
            }
        }
        return check(indexed, currentScan);
    }

    /**
     * Compares an indexed baseline map against a current {@link ScanResult}.
     * Paths affected by scan failures are recorded as unverified instead of being misclassified as deleted.
     *
     * @param baselineByPath baseline records keyed by normalized relative path
     * @param currentScan    current directory scan result
     * @return integrity report
     */
    public IntegrityReport check(Map<String, FileRecord> baselineByPath, ScanResult currentScan) {
        Objects.requireNonNull(baselineByPath, "baselineByPath must not be null");
        Objects.requireNonNull(currentScan, "currentScan must not be null");

        Map<String, FileRecord> currentByPath = currentScan.getRecords();
        List<IntegrityFinding> findings = new ArrayList<>();
        Set<String> unverifiedPaths = new TreeSet<>();

        TreeMap<String, FileRecord> sortedBaseline = new TreeMap<>(baselineByPath);
        for (Map.Entry<String, FileRecord> entry : sortedBaseline.entrySet()) {
            String path = entry.getKey();
            FileRecord baseRecord = Objects.requireNonNull(entry.getValue(), "baseline record must not be null");
            if (!baseRecord.getRelativePath().equals(path)) {
                throw new IllegalArgumentException("Map key does not match record relativePath: " + path);
            }

            FileRecord currentRecord = currentByPath.get(path);
            if (currentRecord != null) {
                IntegrityStatus status = baseRecord.getSha256Hash().equals(currentRecord.getSha256Hash())
                        ? IntegrityStatus.UNCHANGED
                        : IntegrityStatus.MODIFIED;
                findings.add(new IntegrityFinding(path, status, baseRecord, currentRecord));
            } else if (currentScan.isPathAffectedByFailure(path)) {
                unverifiedPaths.add(path);
            } else {
                findings.add(new IntegrityFinding(path, IntegrityStatus.DELETED, baseRecord, null));
            }
        }

        for (Map.Entry<String, FileRecord> entry : currentByPath.entrySet()) {
            String path = entry.getKey();
            if (!sortedBaseline.containsKey(path)) {
                findings.add(new IntegrityFinding(path, IntegrityStatus.NEW, null, entry.getValue()));
            }
        }

        return new IntegrityReport(findings, unverifiedPaths, currentScan.getFailures());
    }
}
