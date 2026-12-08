package com.traceguard.gui;

import com.traceguard.core.FileRecord;
import com.traceguard.core.IntegrityFinding;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.ScanFailure;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Swing {@link javax.swing.table.TableModel} presenting verified findings, unverified paths,
 * and scan failures from an {@link IntegrityReport} without fabricating missing metadata.
 */
public final class ResultsTableModel extends AbstractTableModel {

    private static final long serialVersionUID = 1L;

    private static final String[] COLUMNS = {
        "Status",
        "Relative File Path",
        "Baseline SHA-256",
        "Current SHA-256",
        "Baseline Size",
        "Current Size"
    };

    private List<Row> rows = Collections.emptyList();

    /**
     * Replaces table contents from an {@link IntegrityReport}.
     *
     * @param report verification report, or {@code null} to clear the table
     */
    public void setReport(IntegrityReport report) {
        if (report == null) {
            this.rows = Collections.emptyList();
            fireTableDataChanged();
            return;
        }

        List<Row> next = new ArrayList<>();
        for (IntegrityFinding finding : report.getFindingsByPath().values()) {
            FileRecord base = finding.getBaselineRecord().orElse(null);
            FileRecord curr = finding.getCurrentRecord().orElse(null);
            next.add(new Row(
                    finding.getStatus().name(),
                    finding.getRelativePath(),
                    base != null ? base.getSha256Hash() : "",
                    curr != null ? curr.getSha256Hash() : "",
                    base != null ? Long.toString(base.getSizeBytes()) : "",
                    curr != null ? Long.toString(curr.getSizeBytes()) : "",
                    ""));
        }

        for (String unverifiedPath : report.getUnverifiedPaths()) {
            next.add(new Row(
                    "UNVERIFIED",
                    unverifiedPath,
                    "",
                    "",
                    "",
                    "",
                    "Path status uncertain due to scan failure"));
        }

        for (ScanFailure failure : report.getScanFailures()) {
            next.add(new Row(
                    "SCAN_FAILURE",
                    failure.getRelativePath(),
                    "",
                    "",
                    "",
                    "",
                    failure.getReason()));
        }

        this.rows = Collections.unmodifiableList(next);
        fireTableDataChanged();
    }

    public Row getRowAt(int modelRow) {
        return rows.get(modelRow);
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        Row row = rows.get(rowIndex);
        return switch (columnIndex) {
            case 0 -> row.status();
            case 1 -> row.relativePath();
            case 2 -> row.baselineSha256();
            case 3 -> row.currentSha256();
            case 4 -> row.baselineSize();
            case 5 -> row.currentSize();
            default -> throw new IndexOutOfBoundsException("Invalid column: " + columnIndex);
        };
    }

    /**
     * Immutable row representation for the verification results table.
     */
    public record Row(
            String status,
            String relativePath,
            String baselineSha256,
            String currentSha256,
            String baselineSize,
            String currentSize,
            String detailNote) {

        public Row {
            Objects.requireNonNull(status, "status must not be null");
            Objects.requireNonNull(relativePath, "relativePath must not be null");
        }
    }
}
