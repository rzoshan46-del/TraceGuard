package com.traceguard.report;

import com.traceguard.core.FileRecord;
import com.traceguard.core.IntegrityFinding;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.IntegrityStatus;
import com.traceguard.core.ScanFailure;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Objects;

/**
 * Formats and writes human-readable UTF-8 plain-text verification reports.
 */
public final class TxtReportWriter {

    private static final String APPLICATION_NAME = "TraceGuard";

    /**
     * Formats an {@link IntegrityReport} as a structured plain-text report.
     *
     * @param report   verification report
     * @param metadata report context metadata
     * @return formatted plain-text report
     */
    public String format(IntegrityReport report, ReportMetadata metadata) {
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");

        StringBuilder sb = new StringBuilder(1024);
        sb.append("================================================================================\n");
        sb.append(APPLICATION_NAME).append(" - Integrity Verification Report\n");
        sb.append("================================================================================\n");
        sb.append("Generated At        : ").append(metadata.getGeneratedAt()).append('\n');
        sb.append("Monitored Directory : ").append(metadata.getMonitoredDirectory()).append('\n');
        sb.append("Baseline File       : ")
                .append(metadata.getBaselineFile().map(Path::toString).orElse("N/A"))
                .append('\n');
        sb.append("Overall Result      : ").append(resolveOverallResult(report)).append('\n');
        sb.append('\n');

        boolean incomplete = !report.getScanFailures().isEmpty() || !report.getUnverifiedPaths().isEmpty();
        if (incomplete) {
            sb.append("WARNING: Incomplete Scan\n");
            sb.append("------------------------\n");
            sb.append("One or more files or directories could not be scanned.\n");
            sb.append("Affected baseline paths are marked UNVERIFIED and were NOT classified as DELETED.\n\n");
        }

        sb.append("Summary Counts\n");
        sb.append("--------------\n");
        sb.append("UNCHANGED           : ").append(report.count(IntegrityStatus.UNCHANGED)).append('\n');
        sb.append("MODIFIED            : ").append(report.count(IntegrityStatus.MODIFIED)).append('\n');
        sb.append("NEW                 : ").append(report.count(IntegrityStatus.NEW)).append('\n');
        sb.append("DELETED             : ").append(report.count(IntegrityStatus.DELETED)).append('\n');
        sb.append("UNVERIFIED          : ").append(report.getUnverifiedPaths().size()).append('\n');
        sb.append("SCAN FAILURES       : ").append(report.getScanFailures().size()).append('\n');
        sb.append('\n');

        sb.append("Findings\n");
        sb.append("--------\n");
        Map<String, IntegrityFinding> findings = report.getFindingsByPath();
        if (findings.isEmpty() && report.getUnverifiedPaths().isEmpty()) {
            sb.append("(none)\n");
        } else {
            for (IntegrityFinding finding : findings.values()) {
                sb.append('[').append(finding.getStatus().name()).append("] ")
                        .append(finding.getRelativePath());
                appendFindingDetail(sb, finding);
                sb.append('\n');
            }
            for (String unverifiedPath : report.getUnverifiedPaths()) {
                sb.append("[UNVERIFIED] ").append(unverifiedPath)
                        .append(" (status uncertain due to scan failure)\n");
            }
        }
        sb.append('\n');

        sb.append("Scan Failure Details\n");
        sb.append("--------------------\n");
        if (report.getScanFailures().isEmpty()) {
            sb.append("(none)\n");
        } else {
            for (ScanFailure failure : report.getScanFailures()) {
                sb.append("[ERROR] ").append(failure.getRelativePath())
                        .append(" - ").append(failure.getReason()).append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * Writes the TXT report to {@code outputFile} in UTF-8 without overwriting an existing file.
     *
     * @param outputFile destination file path
     * @param report     verification report
     * @param metadata   report context metadata
     * @throws IOException if the target exists or writing fails
     */
    public void write(Path outputFile, IntegrityReport report, ReportMetadata metadata) throws IOException {
        Objects.requireNonNull(outputFile, "outputFile must not be null");
        String content = format(report, metadata);
        writeNewUtf8File(outputFile, content);
    }

    static void writeNewUtf8File(Path outputFile, String content) throws IOException {
        Path target = outputFile.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Refusing to write report to symbolic link: " + target);
        }
        if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Report target path is a directory: " + target);
        }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(target.toString());
        }

        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (BufferedWriter writer = Files.newBufferedWriter(
                target,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
            writer.write(content);
        }
    }

    private static void appendFindingDetail(StringBuilder sb, IntegrityFinding finding) {
        FileRecord current = finding.getCurrentRecord().orElse(null);
        FileRecord baseline = finding.getBaselineRecord().orElse(null);
        if (finding.getStatus() == IntegrityStatus.MODIFIED && baseline != null && current != null) {
            sb.append(" (baselineSize=").append(baseline.getSizeBytes())
                    .append(", currentSize=").append(current.getSizeBytes()).append(')');
        } else if (current != null) {
            sb.append(" (size=").append(current.getSizeBytes()).append(')');
        } else if (baseline != null) {
            sb.append(" (baselineSize=").append(baseline.getSizeBytes()).append(')');
        }
    }

    private static String resolveOverallResult(IntegrityReport report) {
        if (!report.getScanFailures().isEmpty() || !report.getUnverifiedPaths().isEmpty()) {
            return "INCOMPLETE_SCAN - Verification incomplete due to scan failure(s).";
        }
        if (report.hasChangesOrErrors()) {
            return "INTEGRITY_CHANGES_DETECTED - Differences found against baseline.";
        }
        return "VERIFIED_UNCHANGED - All files match the baseline.";
    }
}
