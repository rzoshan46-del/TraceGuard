package com.traceguard.report;

import com.traceguard.core.FileRecord;
import com.traceguard.core.IntegrityFinding;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.ScanFailure;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Formats and writes RFC 4180-compliant UTF-8 CSV verification reports.
 */
public final class CsvReportWriter {

    private static final String HEADER =
            "record_type,status,relative_path,"
                    + "baseline_sha256,baseline_size_bytes,baseline_last_modified,"
                    + "current_sha256,current_size_bytes,current_last_modified,"
                    + "details";

    /**
     * Formats an {@link IntegrityReport} as a CSV string with consistent column ordering.
     * Unavailable metadata fields are left empty.
     *
     * @param report   verification report
     * @param metadata report context metadata
     * @return RFC 4180 CSV content
     */
    public String format(IntegrityReport report, ReportMetadata metadata) {
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");

        StringBuilder sb = new StringBuilder(1024);
        sb.append(HEADER).append("\r\n");

        for (IntegrityFinding finding : report.getFindingsByPath().values()) {
            FileRecord base = finding.getBaselineRecord().orElse(null);
            FileRecord curr = finding.getCurrentRecord().orElse(null);
            appendRow(
                    sb,
                    "FINDING",
                    finding.getStatus().name(),
                    finding.getRelativePath(),
                    base != null ? base.getSha256Hash() : "",
                    base != null ? Long.toString(base.getSizeBytes()) : "",
                    base != null ? base.getLastModified().toString() : "",
                    curr != null ? curr.getSha256Hash() : "",
                    curr != null ? Long.toString(curr.getSizeBytes()) : "",
                    curr != null ? curr.getLastModified().toString() : "",
                    "");
        }

        for (String unverifiedPath : report.getUnverifiedPaths()) {
            appendRow(
                    sb,
                    "UNVERIFIED",
                    "UNVERIFIED",
                    unverifiedPath,
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "Path status uncertain due to scan failure");
        }

        for (ScanFailure failure : report.getScanFailures()) {
            appendRow(
                    sb,
                    "SCAN_FAILURE",
                    "SCAN_FAILURE",
                    failure.getRelativePath(),
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    failure.getReason());
        }

        return sb.toString();
    }

    /**
     * Writes the CSV report to {@code outputFile} in UTF-8 without overwriting an existing file.
     *
     * @param outputFile destination file path
     * @param report     verification report
     * @param metadata   report context metadata
     * @throws IOException if the target exists or writing fails
     */
    public void write(Path outputFile, IntegrityReport report, ReportMetadata metadata) throws IOException {
        Objects.requireNonNull(outputFile, "outputFile must not be null");
        String content = format(report, metadata);
        TxtReportWriter.writeNewUtf8File(outputFile, content);
    }

    /**
     * Escapes a single CSV field per RFC 4180 (quoting fields containing commas, double quotes,
     * carriage returns, or line feeds, and doubling embedded double quotes).
     *
     * @param value raw field value (null treated as empty)
     * @return escaped CSV field
     */
    public static String escapeField(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        boolean needsQuotes = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == ',' || ch == '"' || ch == '\r' || ch == '\n') {
                needsQuotes = true;
                break;
            }
        }
        if (!needsQuotes) {
            return value;
        }

        StringBuilder escaped = new StringBuilder(value.length() + 4);
        escaped.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '"') {
                escaped.append("\"\"");
            } else {
                escaped.append(ch);
            }
        }
        escaped.append('"');
        return escaped.toString();
    }

    private static void appendRow(StringBuilder sb, String... fields) {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(escapeField(fields[i]));
        }
        sb.append("\r\n");
    }
}
