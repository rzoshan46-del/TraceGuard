package com.traceguard.cli;

import com.traceguard.core.Baseline;
import com.traceguard.core.BaselineException;
import com.traceguard.core.BaselineManager;
import com.traceguard.core.FileScanner;
import com.traceguard.core.IntegrityChecker;
import com.traceguard.core.IntegrityFinding;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.IntegrityStatus;
import com.traceguard.core.ScanFailure;
import com.traceguard.core.ScanResult;
import com.traceguard.report.ReportExportResult;
import com.traceguard.report.ReportExporter;
import com.traceguard.report.ReportMetadata;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Command-line interface coordinating TraceGuard baseline creation and integrity verification.
 */
public final class TraceGuardCli {

    private final FileScanner fileScanner;
    private final BaselineManager baselineManager;
    private final IntegrityChecker integrityChecker;
    private final ReportExporter reportExporter;
    private final PrintStream out;
    private final PrintStream err;

    /**
     * Creates a CLI instance wired to standard core components and console streams.
     */
    public TraceGuardCli() {
        this(
                new FileScanner(),
                new BaselineManager(),
                new IntegrityChecker(),
                new ReportExporter(),
                System.out,
                System.err);
    }

    /**
     * Creates a CLI instance with explicit dependencies and output streams.
     *
     * @param fileScanner      directory scanner
     * @param baselineManager  baseline persistence manager
     * @param integrityChecker integrity comparator
     * @param out              standard output stream
     * @param err              error output stream
     */
    public TraceGuardCli(
            FileScanner fileScanner,
            BaselineManager baselineManager,
            IntegrityChecker integrityChecker,
            PrintStream out,
            PrintStream err) {
        this(fileScanner, baselineManager, integrityChecker, new ReportExporter(), out, err);
    }

    /**
     * Creates a CLI instance with explicit dependencies, report exporter, and output streams.
     *
     * @param fileScanner      directory scanner
     * @param baselineManager  baseline persistence manager
     * @param integrityChecker integrity comparator
     * @param reportExporter   report exporter
     * @param out              standard output stream
     * @param err              error output stream
     */
    public TraceGuardCli(
            FileScanner fileScanner,
            BaselineManager baselineManager,
            IntegrityChecker integrityChecker,
            ReportExporter reportExporter,
            PrintStream out,
            PrintStream err) {
        this.fileScanner = Objects.requireNonNull(fileScanner, "fileScanner must not be null");
        this.baselineManager = Objects.requireNonNull(baselineManager, "baselineManager must not be null");
        this.integrityChecker = Objects.requireNonNull(integrityChecker, "integrityChecker must not be null");
        this.reportExporter = Objects.requireNonNull(reportExporter, "reportExporter must not be null");
        this.out = Objects.requireNonNull(out, "out must not be null");
        this.err = Objects.requireNonNull(err, "err must not be null");
    }

    /**
     * Executes the CLI with the supplied arguments without terminating the host JVM.
     *
     * @param args command-line arguments
     * @return numeric exit code defined by {@link ExitCode}
     */
    public int run(String[] args) {
        try {
            if (args == null || args.length == 0) {
                err.println("Error: Missing command.");
                printConciseUsage(err);
                return ExitCode.INVALID_ARGUMENTS.code();
            }

            String command = args[0];
            if (command == null || command.isBlank()) {
                err.println("Error: Command must not be blank.");
                printConciseUsage(err);
                return ExitCode.INVALID_ARGUMENTS.code();
            }

            return switch (command) {
                case "init" -> executeInit(args);
                case "verify" -> executeVerify(args);
                case "help", "--help", "-h" -> executeHelp(args);
                default -> {
                    err.println("Error: Unknown command '" + command + "'.");
                    printConciseUsage(err);
                    yield ExitCode.INVALID_ARGUMENTS.code();
                }
            };
        } catch (RuntimeException ex) {
            String message = ex.getMessage();
            err.println("Internal error: " + (message == null || message.isBlank()
                    ? ex.getClass().getSimpleName()
                    : message));
            return ExitCode.INTERNAL_ERROR.code();
        }
    }

    private int executeInit(String[] args) {
        if (args.length != 3) {
            err.println("Error: 'init' requires exactly 2 arguments: <directory> <baseline-file>.");
            printConciseUsage(err);
            return ExitCode.INVALID_ARGUMENTS.code();
        }

        Path monitoredDir = parseNormalizedPath(args[1], "directory");
        if (monitoredDir == null) {
            return ExitCode.INVALID_ARGUMENTS.code();
        }
        Path baselineFile = parseNormalizedPath(args[2], "baseline-file");
        if (baselineFile == null) {
            return ExitCode.INVALID_ARGUMENTS.code();
        }

        if (!validateMonitoredDirectory(monitoredDir)) {
            return ExitCode.INVALID_ARGUMENTS.code();
        }

        if (isPathInsideOrEqual(baselineFile, monitoredDir)) {
            err.println("Error: Baseline file cannot be stored inside the monitored directory.");
            err.println("  Monitored directory: " + monitoredDir);
            err.println("  Baseline file:       " + baselineFile);
            return ExitCode.INVALID_ARGUMENTS.code();
        }

        if (!validateNewBaselineTarget(baselineFile)) {
            return ExitCode.BASELINE_ERROR.code();
        }

        ScanResult scanResult;
        try {
            scanResult = fileScanner.scan(monitoredDir);
        } catch (NoSuchFileException | NotDirectoryException ex) {
            err.println("Error: Invalid monitored directory: " + ex.getMessage());
            return ExitCode.INVALID_ARGUMENTS.code();
        } catch (IOException ex) {
            err.println("Error: Failed to scan directory '" + monitoredDir + "': " + safeMessage(ex));
            return ExitCode.INCOMPLETE_SCAN.code();
        }

        if (scanResult.hasFailures()) {
            err.println("Error: Cannot create baseline because the directory scan was incomplete.");
            printScanFailures(err, scanResult.getFailures());
            err.println("Baseline was not written to '" + baselineFile + "'.");
            return ExitCode.INCOMPLETE_SCAN.code();
        }

        Baseline baseline;
        try {
            baseline = baselineManager.save(baselineFile, scanResult);
        } catch (FileAlreadyExistsException ex) {
            err.println("Error: Baseline file already exists and will not be overwritten: " + baselineFile);
            return ExitCode.BASELINE_ERROR.code();
        } catch (IOException ex) {
            err.println("Error: Could not write baseline file '" + baselineFile + "': " + safeMessage(ex));
            return ExitCode.BASELINE_ERROR.code();
        }

        out.println("Baseline created successfully.");
        out.println("  Monitored directory : " + monitoredDir);
        out.println("  Baseline file       : " + baselineFile);
        out.println("  Files included      : " + baseline.size());
        return ExitCode.SUCCESS.code();
    }

    private int executeVerify(String[] args) {
        if (args.length != 3 && args.length != 5) {
            err.println("Error: 'verify' requires <directory> <baseline-file> and optional --report <output-directory>.");
            printConciseUsage(err);
            return ExitCode.INVALID_ARGUMENTS.code();
        }

        Path reportDir = null;
        if (args.length == 5) {
            if (!"--report".equals(args[3])) {
                err.println("Error: Unknown option '" + args[3] + "'. Expected '--report <output-directory>'.");
                printConciseUsage(err);
                return ExitCode.INVALID_ARGUMENTS.code();
            }
            reportDir = parseNormalizedPath(args[4], "output-directory");
            if (reportDir == null) {
                return ExitCode.INVALID_ARGUMENTS.code();
            }
        }

        Path monitoredDir = parseNormalizedPath(args[1], "directory");
        if (monitoredDir == null) {
            return ExitCode.INVALID_ARGUMENTS.code();
        }
        Path baselineFile = parseNormalizedPath(args[2], "baseline-file");
        if (baselineFile == null) {
            return ExitCode.INVALID_ARGUMENTS.code();
        }

        if (!validateMonitoredDirectory(monitoredDir)) {
            return ExitCode.INVALID_ARGUMENTS.code();
        }

        if (reportDir != null) {
            if (isPathInsideOrEqual(reportDir, monitoredDir)) {
                err.println("Error: Report output directory cannot be inside the monitored directory.");
                err.println("  Monitored directory: " + monitoredDir);
                err.println("  Report directory   : " + reportDir);
                return ExitCode.INVALID_ARGUMENTS.code();
            }
            if (Files.isSymbolicLink(reportDir)) {
                err.println("Error: Report output directory must not be a symbolic link: " + reportDir);
                return ExitCode.REPORT_ERROR.code();
            }
            if (Files.exists(reportDir, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(reportDir, LinkOption.NOFOLLOW_LINKS)) {
                err.println("Error: Report output path exists and is not a directory: " + reportDir);
                return ExitCode.REPORT_ERROR.code();
            }
        }

        Baseline baseline;
        try {
            baseline = baselineManager.load(baselineFile);
        } catch (NoSuchFileException ex) {
            err.println("Error: Baseline file does not exist: " + baselineFile);
            return ExitCode.BASELINE_ERROR.code();
        } catch (BaselineException ex) {
            err.println("Error: Baseline file is invalid or corrupted: " + safeMessage(ex));
            return ExitCode.BASELINE_ERROR.code();
        } catch (IOException ex) {
            err.println("Error: Unable to read baseline file '" + baselineFile + "': " + safeMessage(ex));
            return ExitCode.BASELINE_ERROR.code();
        }

        ScanResult currentScan;
        try {
            currentScan = fileScanner.scan(monitoredDir);
        } catch (NoSuchFileException | NotDirectoryException ex) {
            err.println("Error: Invalid monitored directory: " + ex.getMessage());
            return ExitCode.INVALID_ARGUMENTS.code();
        } catch (IOException ex) {
            err.println("Error: Failed to scan directory '" + monitoredDir + "': " + safeMessage(ex));
            return ExitCode.INCOMPLETE_SCAN.code();
        }

        IntegrityReport report = integrityChecker.check(baseline, currentScan);
        printVerificationReport(monitoredDir, baselineFile, report);

        if (reportDir != null) {
            try {
                ReportExportResult exported = reportExporter.export(
                        reportDir,
                        report,
                        new ReportMetadata(Instant.now(), monitoredDir, baselineFile));
                out.println("Exported Reports:");
                out.println("  TXT : " + exported.getTxtReportPath());
                out.println("  CSV : " + exported.getCsvReportPath());
            } catch (IOException ex) {
                err.println("Error: Failed to export reports to '" + reportDir + "': " + safeMessage(ex));
                return ExitCode.REPORT_ERROR.code();
            }
        }

        if (!report.getScanFailures().isEmpty() || !report.getUnverifiedPaths().isEmpty()) {
            return ExitCode.INCOMPLETE_SCAN.code();
        }
        if (report.hasChangesOrErrors()) {
            return ExitCode.INTEGRITY_CHANGES.code();
        }
        return ExitCode.SUCCESS.code();
    }

    private int executeHelp(String[] args) {
        if (args.length > 1) {
            err.println("Error: 'help' does not accept additional arguments.");
            printConciseUsage(err);
            return ExitCode.INVALID_ARGUMENTS.code();
        }

        out.println("TraceGuard - File Integrity Verification CLI");
        out.println();
        out.println("Usage:");
        out.println("  traceguard init <directory> <baseline-file>");
        out.println("  traceguard verify <directory> <baseline-file> [--report <output-directory>]");
        out.println("  traceguard help");
        out.println();
        out.println("Commands:");
        out.println("  init     Scan <directory> and create a new baseline at <baseline-file>.");
        out.println("           Refuses to overwrite existing baselines or store inside <directory>.");
        out.println("  verify   Compare <directory> against <baseline-file> without modifying files.");
        out.println("           Optionally exports TXT and CSV reports to <output-directory> via --report.");
        out.println("  help     Display this help message.");
        out.println();
        out.println("Exit Codes:");
        for (ExitCode exitCode : ExitCode.values()) {
            out.println("  " + exitCode.code() + "  " + exitCode.name() + " - " + exitCode.description());
        }
        return ExitCode.SUCCESS.code();
    }

    private Path parseNormalizedPath(String rawPath, String label) {
        if (rawPath == null || rawPath.isBlank()) {
            err.println("Error: <" + label + "> must not be blank.");
            return null;
        }
        try {
            return Path.of(rawPath).toAbsolutePath().normalize();
        } catch (InvalidPathException ex) {
            err.println("Error: Invalid " + label + " path '" + rawPath + "': " + safeMessage(ex));
            return null;
        }
    }

    private boolean validateMonitoredDirectory(Path dir) {
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            err.println("Error: Monitored directory does not exist: " + dir);
            return false;
        }
        if (Files.isSymbolicLink(dir)) {
            err.println("Error: Monitored directory must not be a symbolic link: " + dir);
            return false;
        }
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            err.println("Error: Monitored path is not a directory: " + dir);
            return false;
        }
        return true;
    }

    private boolean validateNewBaselineTarget(Path baselineFile) {
        if (Files.isSymbolicLink(baselineFile)) {
            err.println("Error: Baseline path must not be a symbolic link: " + baselineFile);
            return false;
        }
        if (Files.isDirectory(baselineFile, LinkOption.NOFOLLOW_LINKS)) {
            err.println("Error: Baseline path points to a directory: " + baselineFile);
            return false;
        }
        if (Files.exists(baselineFile, LinkOption.NOFOLLOW_LINKS)) {
            err.println("Error: Baseline file already exists and will not be overwritten: " + baselineFile);
            return false;
        }
        return true;
    }

    private void printVerificationReport(Path monitoredDir, Path baselineFile, IntegrityReport report) {
        out.println("TraceGuard Verification Report");
        out.println("  Monitored directory : " + monitoredDir);
        out.println("  Baseline file       : " + baselineFile);
        out.println("Summary:");
        out.println("  UNCHANGED     : " + report.count(IntegrityStatus.UNCHANGED));
        out.println("  MODIFIED      : " + report.count(IntegrityStatus.MODIFIED));
        out.println("  NEW           : " + report.count(IntegrityStatus.NEW));
        out.println("  DELETED       : " + report.count(IntegrityStatus.DELETED));
        out.println("  UNVERIFIED    : " + report.getUnverifiedPaths().size());
        out.println("  SCAN FAILURES : " + report.getScanFailures().size());

        boolean hasDetails = report.count(IntegrityStatus.MODIFIED) > 0
                || report.count(IntegrityStatus.NEW) > 0
                || report.count(IntegrityStatus.DELETED) > 0
                || !report.getUnverifiedPaths().isEmpty();

        if (hasDetails) {
            out.println("Affected Paths:");
            printStatusFindings(report.getFindings(IntegrityStatus.MODIFIED), IntegrityStatus.MODIFIED);
            printStatusFindings(report.getFindings(IntegrityStatus.NEW), IntegrityStatus.NEW);
            printStatusFindings(report.getFindings(IntegrityStatus.DELETED), IntegrityStatus.DELETED);
            for (String unverified : report.getUnverifiedPaths()) {
                out.println("  [UNVERIFIED] " + unverified);
            }
        }

        if (!report.getScanFailures().isEmpty()) {
            printScanFailures(out, report.getScanFailures());
        }

        if (!report.getScanFailures().isEmpty() || !report.getUnverifiedPaths().isEmpty()) {
            out.println("Result: Verification incomplete due to scan failure(s); affected paths were marked UNVERIFIED.");
        } else if (report.hasChangesOrErrors()) {
            out.println("Result: Integrity changes detected.");
        } else {
            out.println("Result: All files match the baseline.");
        }
    }

    private void printStatusFindings(List<IntegrityFinding> findings, IntegrityStatus status) {
        for (IntegrityFinding finding : findings) {
            out.println("  [" + status.name() + "] " + finding.getRelativePath());
        }
    }

    private static void printScanFailures(PrintStream target, List<ScanFailure> failures) {
        target.println("Scan Failures (" + failures.size() + "):");
        for (ScanFailure failure : failures) {
            target.println("  [ERROR] " + failure.getRelativePath() + " - " + failure.getReason());
        }
    }

    private static void printConciseUsage(PrintStream target) {
        target.println("Usage:");
        target.println("  traceguard init <directory> <baseline-file>");
        target.println("  traceguard verify <directory> <baseline-file> [--report <output-directory>]");
        target.println("  traceguard help");
    }

    private static boolean isPathInsideOrEqual(Path candidate, Path monitoredDir) {
        if (candidate.startsWith(monitoredDir)) {
            return true;
        }
        try {
            Path realMonitored = monitoredDir.toRealPath(LinkOption.NOFOLLOW_LINKS);
            Path realCandidate = resolveWithExistingAncestor(candidate);
            return realCandidate.startsWith(realMonitored);
        } catch (IOException ex) {
            return false;
        }
    }

    private static Path resolveWithExistingAncestor(Path path) throws IOException {
        Path normalized = path.toAbsolutePath().normalize();
        java.util.Deque<Path> missingSegments = new java.util.ArrayDeque<>();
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

    private static String safeMessage(Throwable ex) {
        String message = ex.getMessage();
        return (message == null || message.isBlank()) ? ex.getClass().getSimpleName() : message;
    }
}
