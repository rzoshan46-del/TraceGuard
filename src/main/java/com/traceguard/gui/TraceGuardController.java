package com.traceguard.gui;

import com.traceguard.core.Baseline;
import com.traceguard.core.BaselineManager;
import com.traceguard.core.FileScanner;
import com.traceguard.core.IntegrityChecker;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.ScanResult;
import com.traceguard.report.CsvReportWriter;
import com.traceguard.report.ReportMetadata;
import com.traceguard.report.TxtReportWriter;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Coordinates core TraceGuard operations on behalf of the Swing GUI without embedding UI logic.
 */
public final class TraceGuardController {

    private static final DateTimeFormatter REPORT_TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    private final FileScanner fileScanner;
    private final BaselineManager baselineManager;
    private final IntegrityChecker integrityChecker;
    private final TxtReportWriter txtReportWriter;
    private final CsvReportWriter csvReportWriter;

    public TraceGuardController() {
        this(
                new FileScanner(),
                new BaselineManager(),
                new IntegrityChecker(),
                new TxtReportWriter(),
                new CsvReportWriter());
    }

    public TraceGuardController(
            FileScanner fileScanner,
            BaselineManager baselineManager,
            IntegrityChecker integrityChecker,
            TxtReportWriter txtReportWriter,
            CsvReportWriter csvReportWriter) {
        this.fileScanner = Objects.requireNonNull(fileScanner, "fileScanner must not be null");
        this.baselineManager = Objects.requireNonNull(baselineManager, "baselineManager must not be null");
        this.integrityChecker = Objects.requireNonNull(integrityChecker, "integrityChecker must not be null");
        this.txtReportWriter = Objects.requireNonNull(txtReportWriter, "txtReportWriter must not be null");
        this.csvReportWriter = Objects.requireNonNull(csvReportWriter, "csvReportWriter must not be null");
    }

    /**
     * Scans {@code monitoredDir} and saves a new baseline to {@code baselineFile}, refusing
     * incomplete scans, paths inside {@code monitoredDir}, or overwriting existing baselines.
     */
    public BaselineCreationOutcome createBaseline(Path monitoredDir, Path baselineFile) throws IOException {
        Path normalizedDir = validateMonitoredDirectory(monitoredDir);
        Path normalizedBaseline = Objects.requireNonNull(baselineFile, "baselineFile must not be null")
                .toAbsolutePath().normalize();

        if (isPathInsideOrEqual(normalizedBaseline, normalizedDir)) {
            throw new IOException(
                    "Baseline file cannot be stored inside the monitored directory: " + normalizedBaseline);
        }
        if (Files.isSymbolicLink(normalizedBaseline)) {
            throw new IOException("Baseline path must not be a symbolic link: " + normalizedBaseline);
        }
        if (Files.isDirectory(normalizedBaseline, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Baseline path points to a directory: " + normalizedBaseline);
        }
        if (Files.exists(normalizedBaseline, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(
                    "Baseline file already exists and will not be overwritten: " + normalizedBaseline);
        }

        ScanResult scanResult = fileScanner.scan(normalizedDir);
        if (scanResult.hasFailures()) {
            return new BaselineCreationOutcome(null, scanResult);
        }

        Baseline baseline = baselineManager.save(normalizedBaseline, scanResult);
        return new BaselineCreationOutcome(baseline, scanResult);
    }

    /**
     * Loads and validates an existing baseline file.
     */
    public Baseline loadBaseline(Path baselineFile) throws IOException {
        Objects.requireNonNull(baselineFile, "baselineFile must not be null");
        return baselineManager.load(baselineFile);
    }

    /**
     * Loads the baseline, scans {@code monitoredDir}, and compares integrity without modifying files.
     */
    public VerificationOutcome verifyIntegrity(Path monitoredDir, Path baselineFile) throws IOException {
        Path normalizedDir = validateMonitoredDirectory(monitoredDir);
        Path normalizedBaseline = Objects.requireNonNull(baselineFile, "baselineFile must not be null")
                .toAbsolutePath().normalize();

        Baseline baseline = baselineManager.load(normalizedBaseline);
        ScanResult currentScan = fileScanner.scan(normalizedDir);
        IntegrityReport report = integrityChecker.check(baseline, currentScan);
        ReportMetadata metadata = new ReportMetadata(Instant.now(), normalizedDir, normalizedBaseline);
        return new VerificationOutcome(baseline, currentScan, report, metadata);
    }

    /**
     * Exports a TXT report into {@code outputDirectory} using a collision-safe filename.
     */
    public Path exportTxtReport(Path outputDirectory, IntegrityReport report, ReportMetadata metadata)
            throws IOException {
        return exportSingleReport(outputDirectory, report, metadata, ".txt", true);
    }

    /**
     * Exports a CSV report into {@code outputDirectory} using a collision-safe filename.
     */
    public Path exportCsvReport(Path outputDirectory, IntegrityReport report, ReportMetadata metadata)
            throws IOException {
        return exportSingleReport(outputDirectory, report, metadata, ".csv", false);
    }

    private Path exportSingleReport(
            Path outputDirectory,
            IntegrityReport report,
            ReportMetadata metadata,
            String extension,
            boolean txt) throws IOException {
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
        if (isPathInsideOrEqual(dir, metadata.getMonitoredDirectory())) {
            throw new IOException("Report output directory cannot be inside the monitored directory: " + dir);
        }

        // Format before creating directories so invalid inputs never leave empty directories behind.
        if (txt) {
            txtReportWriter.format(report, metadata);
        } else {
            csvReportWriter.format(report, metadata);
        }

        Files.createDirectories(dir);
        String baseName = "traceguard-report-" + REPORT_TIMESTAMP_FORMAT.format(metadata.getGeneratedAt());
        for (int attempt = 0; attempt < 1000; attempt++) {
            String stem = (attempt == 0) ? baseName : baseName + "-" + attempt;
            Path target = dir.resolve(stem + extension);
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            try {
                if (txt) {
                    txtReportWriter.write(target, report, metadata);
                } else {
                    csvReportWriter.write(target, report, metadata);
                }
                return target;
            } catch (FileAlreadyExistsException race) {
                // Retry next collision-safe suffix
            }
        }
        throw new IOException("Unable to allocate unique report filename in directory: " + dir);
    }

    static Path validateMonitoredDirectory(Path dir) throws IOException {
        Objects.requireNonNull(dir, "monitoredDirectory must not be null");
        Path normalized = dir.toAbsolutePath().normalize();
        if (!Files.exists(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Monitored directory does not exist: " + normalized);
        }
        if (Files.isSymbolicLink(normalized)) {
            throw new IOException("Monitored directory must not be a symbolic link: " + normalized);
        }
        if (!Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Monitored path is not a directory: " + normalized);
        }
        return normalized;
    }

    static boolean isPathInsideOrEqual(Path candidate, Path monitoredDir) {
        Path normCandidate = candidate.toAbsolutePath().normalize();
        Path normMonitored = monitoredDir.toAbsolutePath().normalize();
        if (normCandidate.startsWith(normMonitored)) {
            return true;
        }
        try {
            Path realMonitored = normMonitored.toRealPath(LinkOption.NOFOLLOW_LINKS);
            Path realCandidate = resolveWithExistingAncestor(normCandidate);
            return realCandidate.startsWith(realMonitored);
        } catch (IOException ex) {
            return false;
        }
    }

    private static Path resolveWithExistingAncestor(Path normalized) throws IOException {
        Deque<Path> missingSegments = new ArrayDeque<>();
        Path cursor = normalized;
        while (cursor != null && !Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) {
            missingSegments.push(cursor.getFileName());
            cursor = cursor.getParent();
        }
        if (cursor == null) {
            return normalized;
        }
        Path resolved = cursor.toRealPath();
        while (!missingSegments.isEmpty()) {
            resolved = resolved.resolve(missingSegments.pop());
        }
        return resolved.normalize();
    }

    public record BaselineCreationOutcome(Baseline baseline, ScanResult scanResult) {
        public boolean isCreated() {
            return baseline != null;
        }
    }

    public record VerificationOutcome(
            Baseline baseline,
            ScanResult scanResult,
            IntegrityReport report,
            ReportMetadata metadata) {
    }
}
