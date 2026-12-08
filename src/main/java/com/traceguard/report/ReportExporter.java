package com.traceguard.report;

import com.traceguard.core.IntegrityReport;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * Coordinates generating collision-safe TXT and CSV verification reports into an output directory.
 */
public final class ReportExporter {

    private static final DateTimeFormatter FILENAME_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    private final TxtReportWriter txtWriter;
    private final CsvReportWriter csvWriter;

    public ReportExporter() {
        this(new TxtReportWriter(), new CsvReportWriter());
    }

    public ReportExporter(TxtReportWriter txtWriter, CsvReportWriter csvWriter) {
        this.txtWriter = Objects.requireNonNull(txtWriter, "txtWriter must not be null");
        this.csvWriter = Objects.requireNonNull(csvWriter, "csvWriter must not be null");
    }

    /**
     * Exports both TXT and CSV reports into {@code outputDirectory} using collision-safe filenames.
     * Creates {@code outputDirectory} if it does not yet exist and never overwrites existing files.
     *
     * @param outputDirectory destination directory for report files
     * @param report          integrity report to export
     * @param metadata        report metadata
     * @return paths of the created TXT and CSV reports
     * @throws IOException if directory validation, creation, or file writing fails
     */
    public ReportExportResult export(Path outputDirectory, IntegrityReport report, ReportMetadata metadata)
            throws IOException {
        Objects.requireNonNull(outputDirectory, "outputDirectory must not be null");
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");

        Path dir = outputDirectory.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(dir)) {
            throw new IOException("Report output directory must not be a symbolic link: " + dir);
        }
        if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Report output path exists and is not a directory: " + dir);
        }
        if (dir.startsWith(metadata.getMonitoredDirectory().toAbsolutePath().normalize())) {
            throw new IOException(
                    "Report output directory cannot be inside the monitored directory: " + dir);
        }

        String baseName = "traceguard-report-" + FILENAME_TIMESTAMP.format(metadata.getGeneratedAt());
        String txtContent = txtWriter.format(report, metadata);
        String csvContent = csvWriter.format(report, metadata);

        Files.createDirectories(dir);

        for (int attempt = 0; attempt < 1000; attempt++) {
            String stem = (attempt == 0) ? baseName : baseName + "-" + attempt;
            Path txtPath = dir.resolve(stem + ".txt");
            Path csvPath = dir.resolve(stem + ".csv");

            if (Files.exists(txtPath, LinkOption.NOFOLLOW_LINKS)
                    || Files.exists(csvPath, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }

            try {
                TxtReportWriter.writeNewUtf8File(txtPath, txtContent);
                try {
                    TxtReportWriter.writeNewUtf8File(csvPath, csvContent);
                } catch (IOException csvError) {
                    Files.deleteIfExists(txtPath);
                    if (csvError instanceof FileAlreadyExistsException) {
                        continue;
                    }
                    throw csvError;
                }
                return new ReportExportResult(txtPath, csvPath);
            } catch (FileAlreadyExistsException race) {
                // Retry with next collision-safe suffix
            }
        }

        throw new IOException("Unable to allocate unique report filenames in directory: " + dir);
    }
}
