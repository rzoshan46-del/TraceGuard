package com.traceguard.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Immutable summary of comparing a baseline against a current {@link ScanResult}.
 */
public final class IntegrityReport {

    private final Map<String, IntegrityFinding> findingsByPath;
    private final Map<IntegrityStatus, List<IntegrityFinding>> findingsByStatus;
    private final Set<String> unverifiedPaths;
    private final List<ScanFailure> scanFailures;

    /**
     * Creates an {@code IntegrityReport}.
     *
     * @param findings        classified findings for verified paths
     * @param unverifiedPaths baseline paths affected by scan failures (not classified as deleted)
     * @param scanFailures    scan failures reported by the current scan
     */
    public IntegrityReport(
            List<IntegrityFinding> findings,
            Set<String> unverifiedPaths,
            List<ScanFailure> scanFailures) {
        Objects.requireNonNull(findings, "findings must not be null");
        Objects.requireNonNull(unverifiedPaths, "unverifiedPaths must not be null");
        Objects.requireNonNull(scanFailures, "scanFailures must not be null");

        TreeMap<String, IntegrityFinding> byPath = new TreeMap<>();
        EnumMap<IntegrityStatus, List<IntegrityFinding>> byStatus = new EnumMap<>(IntegrityStatus.class);
        for (IntegrityStatus status : IntegrityStatus.values()) {
            byStatus.put(status, new ArrayList<>());
        }

        for (IntegrityFinding finding : findings) {
            Objects.requireNonNull(finding, "finding must not be null");
            if (byPath.put(finding.getRelativePath(), finding) != null) {
                throw new IllegalArgumentException("Duplicate finding path: " + finding.getRelativePath());
            }
            byStatus.get(finding.getStatus()).add(finding);
        }

        EnumMap<IntegrityStatus, List<IntegrityFinding>> immutableByStatus = new EnumMap<>(IntegrityStatus.class);
        for (Map.Entry<IntegrityStatus, List<IntegrityFinding>> entry : byStatus.entrySet()) {
            immutableByStatus.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
        }

        this.findingsByPath = Collections.unmodifiableMap(byPath);
        this.findingsByStatus = Collections.unmodifiableMap(immutableByStatus);
        this.unverifiedPaths = Collections.unmodifiableSet(new TreeSet<>(unverifiedPaths));
        this.scanFailures = Collections.unmodifiableList(new ArrayList<>(scanFailures));
    }

    public Map<String, IntegrityFinding> getFindingsByPath() {
        return findingsByPath;
    }

    public List<IntegrityFinding> getFindings(IntegrityStatus status) {
        Objects.requireNonNull(status, "status must not be null");
        return findingsByStatus.get(status);
    }

    public Set<String> getUnverifiedPaths() {
        return unverifiedPaths;
    }

    public List<ScanFailure> getScanFailures() {
        return scanFailures;
    }

    public int count(IntegrityStatus status) {
        return getFindings(status).size();
    }

    public boolean hasChangesOrErrors() {
        return !getFindings(IntegrityStatus.MODIFIED).isEmpty()
                || !getFindings(IntegrityStatus.NEW).isEmpty()
                || !getFindings(IntegrityStatus.DELETED).isEmpty()
                || !unverifiedPaths.isEmpty()
                || !scanFailures.isEmpty();
    }
}
