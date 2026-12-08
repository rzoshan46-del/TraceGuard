package com.traceguard.report;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Paths of the TXT and CSV reports produced by {@link ReportExporter}.
 */
public final class ReportExportResult {

    private final Path txtReportPath;
    private final Path csvReportPath;

    public ReportExportResult(Path txtReportPath, Path csvReportPath) {
        this.txtReportPath = Objects.requireNonNull(txtReportPath, "txtReportPath must not be null");
        this.csvReportPath = Objects.requireNonNull(csvReportPath, "csvReportPath must not be null");
    }

    public Path getTxtReportPath() {
        return txtReportPath;
    }

    public Path getCsvReportPath() {
        return csvReportPath;
    }
}
