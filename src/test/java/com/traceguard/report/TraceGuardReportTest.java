package com.traceguard.report;

import com.traceguard.cli.ExitCode;
import com.traceguard.cli.TraceGuardCli;
import com.traceguard.core.BaselineManager;
import com.traceguard.core.FileRecord;
import com.traceguard.core.FileScanner;
import com.traceguard.core.IntegrityChecker;
import com.traceguard.core.IntegrityFinding;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.IntegrityStatus;
import com.traceguard.core.ScanFailure;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Focused unit and CLI integration tests for Stage 5 TXT and CSV report generation.
 */
public final class TraceGuardReportTest {

    private static final String HASH_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String HASH_B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final Instant T0 = Instant.parse("2026-12-08T14:30:00Z");

    private int passed = 0;
    private int skipped = 0;

    public static void main(String[] args) throws Exception {
        new TraceGuardReportTest().runAll();
    }

    private void runAll() throws Exception {
        testTxtReportGenerationAndOptionalBaseline();
        testCsvReportGenerationAndEmptyMetadata();
        testCsvEscapingCommasQuotesAndNewlines();
        testStatusCountsUnverifiedAndScanFailures();
        testUtf8OutputAndUnicodeFilenames();
        testExistingReportFilesAreNotOverwritten();
        testReportDirectoryCreationAndSafetyRejection();
        testCliReportExportIntegrationAndExitCodes();
        testCliReportExportWithIncompleteScan();

        System.out.println("REPORT_SUMMARY: passed=" + passed + ", skipped=" + skipped + ", failed=0");
    }

    private void runTest(String name, ThrowingRunnable body) throws Exception {
        Path tempRoot = Files.createTempDirectory("traceguard-report-test-");
        try {
            body.run(tempRoot);
            passed++;
            System.out.println("[PASS] " + name);
        } finally {
            deleteRecursively(tempRoot);
        }
    }

    private void testTxtReportGenerationAndOptionalBaseline() throws Exception {
        runTest("txtReportGenerationAndOptionalBaseline", temp -> {
            FileRecord base = new FileRecord("a.txt", HASH_A, 10, T0);
            FileRecord curr = new FileRecord("a.txt", HASH_A, 10, T0);
            IntegrityReport report = new IntegrityReport(
                    List.of(new IntegrityFinding("a.txt", IntegrityStatus.UNCHANGED, base, curr)),
                    Set.of(),
                    List.of());

            Path monitored = temp.resolve("watched");
            Path baseline = temp.resolve("base.tgb");
            ReportMetadata withBaseline = new ReportMetadata(T0, monitored, baseline);

            TxtReportWriter writer = new TxtReportWriter();
            Path txtFile = temp.resolve("out/report.txt");
            writer.write(txtFile, report, withBaseline);

            String text = Files.readString(txtFile, StandardCharsets.UTF_8);
            assertContains(text, "TraceGuard", "Application name missing");
            assertContains(text, T0.toString(), "Timestamp missing");
            assertContains(text, monitored.toString(), "Monitored directory missing");
            assertContains(text, baseline.toString(), "Baseline path missing");
            assertContains(text, "VERIFIED_UNCHANGED", "Overall result missing");
            assertContains(text, "UNCHANGED           : 1", "UNCHANGED count missing");
            assertContains(text, "[UNCHANGED] a.txt", "Finding missing");

            // Also verify baseline location omitted gracefully when null
            String noBaselineText = writer.format(report, new ReportMetadata(T0, monitored, null));
            assertContains(noBaselineText, "Baseline File       : N/A", "Missing baseline should render N/A");
        });
    }

    private void testCsvReportGenerationAndEmptyMetadata() throws Exception {
        runTest("csvReportGenerationAndEmptyMetadata", temp -> {
            FileRecord same = new FileRecord("same.txt", HASH_A, 5, T0);
            FileRecord added = new FileRecord("added.txt", HASH_B, 7, T0);
            FileRecord deleted = new FileRecord("gone.txt", HASH_A, 3, T0);

            IntegrityReport report = new IntegrityReport(
                    List.of(
                            new IntegrityFinding("added.txt", IntegrityStatus.NEW, null, added),
                            new IntegrityFinding("gone.txt", IntegrityStatus.DELETED, deleted, null),
                            new IntegrityFinding("same.txt", IntegrityStatus.UNCHANGED, same, same)),
                    Set.of(),
                    List.of());

            Path csvFile = temp.resolve("report.csv");
            new CsvReportWriter().write(csvFile, report, new ReportMetadata(T0, temp, null));

            List<List<String>> rows = parseCsv(Files.readString(csvFile, StandardCharsets.UTF_8));
            assertEquals(4, rows.size(), "Header + 3 finding rows expected");
            assertEquals(10, rows.get(0).size(), "Header should have 10 columns");
            assertEquals("record_type", rows.get(0).get(0), "First column header");

            // added.txt (NEW): baseline columns must be empty
            List<String> newRow = rows.get(1);
            assertEquals("NEW", newRow.get(1), "Status NEW");
            assertEquals("added.txt", newRow.get(2), "Path added.txt");
            assertEquals("", newRow.get(3), "Baseline SHA256 must be empty for NEW");
            assertEquals("", newRow.get(4), "Baseline size must be empty for NEW");
            assertEquals("", newRow.get(5), "Baseline mtime must be empty for NEW");
            assertEquals(HASH_B, newRow.get(6), "Current SHA256");

            // gone.txt (DELETED): current columns must be empty
            List<String> delRow = rows.get(2);
            assertEquals("DELETED", delRow.get(1), "Status DELETED");
            assertEquals(HASH_A, delRow.get(3), "Baseline SHA256");
            assertEquals("", delRow.get(6), "Current SHA256 must be empty for DELETED");
            assertEquals("", delRow.get(7), "Current size must be empty for DELETED");
            assertEquals("", delRow.get(8), "Current mtime must be empty for DELETED");
        });
    }

    private void testCsvEscapingCommasQuotesAndNewlines() throws Exception {
        runTest("csvEscapingCommasQuotesAndNewlines", temp -> {
            String trickyPath = "dir,one/file \"quoted\".txt";
            FileRecord rec = new FileRecord(trickyPath, HASH_A, 12, T0);
            String trickyReason = "Access denied, line 1\n\"quoted detail\", line 2";

            IntegrityReport report = new IntegrityReport(
                    List.of(new IntegrityFinding(trickyPath, IntegrityStatus.NEW, null, rec)),
                    Set.of("locked, \"dir\"/secret.txt"),
                    List.of(new ScanFailure("locked, \"dir\"/secret.txt", trickyReason, null)));

            String csv = new CsvReportWriter().format(report, new ReportMetadata(T0, temp, null));
            List<List<String>> parsed = parseCsv(csv);
            assertEquals(4, parsed.size(), "Header + finding + unverified + scan_failure");

            assertEquals(trickyPath, parsed.get(1).get(2), "Comma and quotes in path must round-trip via RFC 4180");
            assertEquals("locked, \"dir\"/secret.txt", parsed.get(2).get(2), "Unverified path must round-trip");
            assertEquals(trickyReason, parsed.get(3).get(9), "Commas, quotes, and newlines in failure reason must round-trip");
        });
    }

    private void testStatusCountsUnverifiedAndScanFailures() throws Exception {
        runTest("statusCountsUnverifiedAndScanFailures", temp -> {
            FileRecord baseMod = new FileRecord("mod.txt", HASH_A, 10, T0);
            FileRecord currMod = new FileRecord("mod.txt", HASH_B, 11, T0);
            FileRecord same = new FileRecord("same.txt", HASH_A, 10, T0);
            FileRecord added = new FileRecord("new.txt", HASH_B, 4, T0);
            FileRecord gone = new FileRecord("del.txt", HASH_A, 2, T0);

            IntegrityReport report = new IntegrityReport(
                    List.of(
                            new IntegrityFinding("del.txt", IntegrityStatus.DELETED, gone, null),
                            new IntegrityFinding("mod.txt", IntegrityStatus.MODIFIED, baseMod, currMod),
                            new IntegrityFinding("new.txt", IntegrityStatus.NEW, null, added),
                            new IntegrityFinding("same.txt", IntegrityStatus.UNCHANGED, same, same)),
                    Set.of("secret/hidden.txt"),
                    List.of(new ScanFailure("secret", "AccessDeniedException: unreadable", null)));

            String txt = new TxtReportWriter().format(report, new ReportMetadata(T0, temp, temp.resolve("b.tgb")));
            assertContains(txt, "WARNING: Incomplete Scan", "Incomplete-scan warning missing");
            assertContains(txt, "UNCHANGED           : 1", "UNCHANGED count");
            assertContains(txt, "MODIFIED            : 1", "MODIFIED count");
            assertContains(txt, "NEW                 : 1", "NEW count");
            assertContains(txt, "DELETED             : 1", "DELETED count");
            assertContains(txt, "UNVERIFIED          : 1", "UNVERIFIED count");
            assertContains(txt, "SCAN FAILURES       : 1", "SCAN FAILURES count");
            assertContains(txt, "[UNVERIFIED] secret/hidden.txt", "UNVERIFIED finding missing");
            assertContains(txt, "[ERROR] secret - AccessDeniedException: unreadable", "Scan failure detail missing");

            String csv = new CsvReportWriter().format(report, new ReportMetadata(T0, temp, temp.resolve("b.tgb")));
            List<List<String>> rows = parseCsv(csv);
            assertEquals(7, rows.size(), "Header + 4 findings + 1 unverified + 1 scan failure");
            assertEquals("UNVERIFIED", rows.get(5).get(0), "Unverified record_type");
            assertEquals("UNVERIFIED", rows.get(5).get(1), "Unverified status");
            assertEquals("secret/hidden.txt", rows.get(5).get(2), "Unverified path");
            assertEquals("SCAN_FAILURE", rows.get(6).get(0), "Scan failure record_type");
            assertEquals("SCAN_FAILURE", rows.get(6).get(1), "Scan failure status");
            assertEquals("secret", rows.get(6).get(2), "Scan failure path");
        });
    }

    private void testUtf8OutputAndUnicodeFilenames() throws Exception {
        runTest("utf8OutputAndUnicodeFilenames", temp -> {
            String unicodeName = "résumé_日本語_αβγ.txt";
            FileRecord rec = new FileRecord(unicodeName, HASH_A, 9, T0);
            IntegrityReport report = new IntegrityReport(
                    List.of(new IntegrityFinding(unicodeName, IntegrityStatus.UNCHANGED, rec, rec)),
                    Set.of(),
                    List.of());

            ReportExportResult exported = new ReportExporter().export(
                    temp.resolve("reports"),
                    report,
                    new ReportMetadata(T0, temp.resolve("watched"), temp.resolve("b.tgb")));

            String txt = Files.readString(exported.getTxtReportPath(), StandardCharsets.UTF_8);
            String csv = Files.readString(exported.getCsvReportPath(), StandardCharsets.UTF_8);
            assertContains(txt, unicodeName, "Unicode filename must appear intact in UTF-8 TXT");
            assertContains(csv, unicodeName, "Unicode filename must appear intact in UTF-8 CSV");
        });
    }

    private void testExistingReportFilesAreNotOverwritten() throws Exception {
        runTest("existingReportFilesAreNotOverwritten", temp -> {
            FileRecord rec = new FileRecord("a.txt", HASH_A, 1, T0);
            IntegrityReport report = new IntegrityReport(
                    List.of(new IntegrityFinding("a.txt", IntegrityStatus.UNCHANGED, rec, rec)),
                    Set.of(),
                    List.of());
            ReportMetadata meta = new ReportMetadata(T0, temp.resolve("watched"), temp.resolve("b.tgb"));

            Path existingTxt = Files.writeString(temp.resolve("existing.txt"), "do-not-overwrite", StandardCharsets.UTF_8);
            Path existingCsv = Files.writeString(temp.resolve("existing.csv"), "do-not-overwrite", StandardCharsets.UTF_8);

            assertThrows(FileAlreadyExistsException.class,
                    () -> new TxtReportWriter().write(existingTxt, report, meta));
            assertThrows(FileAlreadyExistsException.class,
                    () -> new CsvReportWriter().write(existingCsv, report, meta));

            assertEquals("do-not-overwrite", Files.readString(existingTxt, StandardCharsets.UTF_8), "TXT must be untouched");
            assertEquals("do-not-overwrite", Files.readString(existingCsv, StandardCharsets.UTF_8), "CSV must be untouched");

            // ReportExporter with identical timestamp must disambiguate filenames rather than overwriting
            Path exportDir = temp.resolve("exports");
            ReportExporter exporter = new ReportExporter();
            ReportExportResult first = exporter.export(exportDir, report, meta);
            ReportExportResult second = exporter.export(exportDir, report, meta);

            assertTrue(!first.getTxtReportPath().equals(second.getTxtReportPath()), "Collision-safe TXT name expected");
            assertTrue(!first.getCsvReportPath().equals(second.getCsvReportPath()), "Collision-safe CSV name expected");
            assertTrue(Files.exists(first.getTxtReportPath()), "First TXT preserved");
            assertTrue(Files.exists(second.getTxtReportPath()), "Second TXT created");
        });
    }

    private void testReportDirectoryCreationAndSafetyRejection() throws Exception {
        runTest("reportDirectoryCreationAndSafetyRejection", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("file.txt"), "data", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");
            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init");

            // Nested non-existent report directory is NOT created when baseline fails
            Path shouldNotExist = temp.resolve("never-created/nested");
            CliInvocation badBaseline = invokeCli(
                    "verify", watched.toString(), temp.resolve("missing.tgb").toString(),
                    "--report", shouldNotExist.toString());
            assertEquals(ExitCode.BASELINE_ERROR.code(), badBaseline.exitCode(), "Missing baseline fails");
            assertTrue(!Files.exists(temp.resolve("never-created")), "Output dir must not be created on early error");

            // Report directory inside monitored directory must be rejected
            CliInvocation insideMonitored = invokeCli(
                    "verify", watched.toString(), baseline.toString(),
                    "--report", watched.resolve("reports").toString());
            assertEquals(ExitCode.INVALID_ARGUMENTS.code(), insideMonitored.exitCode(), "Report dir inside monitored dir rejected");
            assertContains(insideMonitored.stderr(), "inside the monitored directory", "Clear error explanation");
            assertTrue(!Files.exists(watched.resolve("reports")), "Rejected inside-monitored dir must not be created");

            // Valid non-existent nested report directory IS created on verify
            Path validReportDir = temp.resolve("reports/2026/run1");
            CliInvocation ok = invokeCli(
                    "verify", watched.toString(), baseline.toString(),
                    "--report", validReportDir.toString());
            assertEquals(ExitCode.SUCCESS.code(), ok.exitCode(), "Verify with report export succeeds");
            assertTrue(Files.isDirectory(validReportDir), "Report directory should be created");
        });
    }

    private void testCliReportExportIntegrationAndExitCodes() throws Exception {
        runTest("cliReportExportIntegrationAndExitCodes", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Path keep = Files.writeString(watched.resolve("keep.txt"), "same", StandardCharsets.UTF_8);
            Path mod = Files.writeString(watched.resolve("mod,file.txt"), "before", StandardCharsets.UTF_8);
            Path del = Files.writeString(watched.resolve("gone.txt"), "bye", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init");

            Files.writeString(mod, "after", StandardCharsets.UTF_8);
            Files.delete(del);
            Files.writeString(watched.resolve("added 'new', file.txt"), "extra", StandardCharsets.UTF_8);

            byte[] baselineBytesBefore = Files.readAllBytes(baseline);
            FileTime baselineMtimeBefore = Files.getLastModifiedTime(baseline);
            byte[] keepBytesBefore = Files.readAllBytes(keep);

            Path reportDir = temp.resolve("out-reports");
            CliInvocation res = invokeCli(
                    "verify", watched.toString(), baseline.toString(),
                    "--report", reportDir.toString());

            // Exit code 1 preserved when changes exist
            assertEquals(ExitCode.INTEGRITY_CHANGES.code(), res.exitCode(), "Changes must still return INTEGRITY_CHANGES (1)");
            assertContains(res.stdout(), "Exported Reports:", "Exported paths header missing");

            List<Path> exportedFiles;
            try (Stream<Path> s = Files.list(reportDir)) {
                exportedFiles = s.sorted().toList();
            }
            assertEquals(2, exportedFiles.size(), "Expected 1 TXT and 1 CSV file");

            Path csvFile = exportedFiles.stream().filter(p -> p.toString().endsWith(".csv")).findFirst().orElseThrow();
            Path txtFile = exportedFiles.stream().filter(p -> p.toString().endsWith(".txt")).findFirst().orElseThrow();

            String txt = Files.readString(txtFile, StandardCharsets.UTF_8);
            assertContains(txt, "MODIFIED            : 1", "TXT MODIFIED count");
            assertContains(txt, "NEW                 : 1", "TXT NEW count");
            assertContains(txt, "DELETED             : 1", "TXT DELETED count");
            assertContains(txt, "UNCHANGED           : 1", "TXT UNCHANGED count");

            List<List<String>> rows = parseCsv(Files.readString(csvFile, StandardCharsets.UTF_8));
            assertEquals(5, rows.size(), "Header + 4 findings");

            // Monitored files and baseline remain untouched
            assertTrue(Arrays.equals(baselineBytesBefore, Files.readAllBytes(baseline)), "Baseline untouched");
            assertEquals(baselineMtimeBefore, Files.getLastModifiedTime(baseline), "Baseline mtime untouched");
            assertTrue(Arrays.equals(keepBytesBefore, Files.readAllBytes(keep)), "Monitored file untouched");

            // Invalid report target (existing regular file) returns REPORT_ERROR (6)
            Path regularFileAsReportDir = Files.writeString(temp.resolve("not-a-dir.txt"), "x", StandardCharsets.UTF_8);
            CliInvocation badReportTarget = invokeCli(
                    "verify", watched.toString(), baseline.toString(),
                    "--report", regularFileAsReportDir.toString());
            assertEquals(ExitCode.REPORT_ERROR.code(), badReportTarget.exitCode(), "Non-directory report target must return REPORT_ERROR");
        });
    }

    private void testCliReportExportWithIncompleteScan() throws Exception {
        runTest("cliReportExportWithIncompleteScan", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("ok.txt"), "good", StandardCharsets.UTF_8);
            Path locked = Files.writeString(watched.resolve("locked.txt"), "secret", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init");

            Path reportDir = temp.resolve("incomplete-reports");
            try (FileChannel channel = FileChannel.open(locked, StandardOpenOption.READ, StandardOpenOption.WRITE);
                    FileLock lock = channel.lock()) {
                assertTrue(lock.isValid(), "File lock must be active");

                CliInvocation res = invokeCli(
                        "verify", watched.toString(), baseline.toString(),
                        "--report", reportDir.toString());
                if (res.exitCode() == ExitCode.INCOMPLETE_SCAN.code()) {
                    List<Path> files;
                    try (Stream<Path> s = Files.list(reportDir)) {
                        files = s.toList();
                    }
                    assertEquals(2, files.size(), "Both TXT and CSV reports should be generated for incomplete scan");

                    Path txtFile = files.stream().filter(p -> p.toString().endsWith(".txt")).findFirst().orElseThrow();
                    Path csvFile = files.stream().filter(p -> p.toString().endsWith(".csv")).findFirst().orElseThrow();

                    String txt = Files.readString(txtFile, StandardCharsets.UTF_8);
                    assertContains(txt, "WARNING: Incomplete Scan", "TXT incomplete warning missing");
                    assertContains(txt, "[UNVERIFIED] locked.txt", "TXT unverified entry missing");

                    List<List<String>> rows = parseCsv(Files.readString(csvFile, StandardCharsets.UTF_8));
                    assertTrue(rows.stream().anyMatch(r -> "UNVERIFIED".equals(r.get(1)) && "locked.txt".equals(r.get(2))),
                            "CSV must contain UNVERIFIED row for locked.txt");
                    assertTrue(rows.stream().anyMatch(r -> "SCAN_FAILURE".equals(r.get(1)) && "locked.txt".equals(r.get(2))),
                            "CSV must contain SCAN_FAILURE row for locked.txt");
                } else {
                    skipped++;
                    System.out.println("[SKIP-SUBCHECK] OS file lock did not block intra-process read");
                }
            }
        });
    }

    private CliInvocation invokeCli(String... args) {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        TraceGuardCli cli = new TraceGuardCli(
                new FileScanner(),
                new BaselineManager(),
                new IntegrityChecker(),
                new ReportExporter(),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8));
        int code = cli.run(args);
        return new CliInvocation(
                code,
                outBuf.toString(StandardCharsets.UTF_8),
                errBuf.toString(StandardCharsets.UTF_8));
    }

    private static List<List<String>> parseCsv(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < csv.length(); i++) {
            char ch = csv.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    currentRow.add(field.toString());
                    field.setLength(0);
                } else if (ch == '\r') {
                    if (i + 1 < csv.length() && csv.charAt(i + 1) == '\n') {
                        i++;
                    }
                    currentRow.add(field.toString());
                    field.setLength(0);
                    rows.add(currentRow);
                    currentRow = new ArrayList<>();
                } else if (ch == '\n') {
                    currentRow.add(field.toString());
                    field.setLength(0);
                    rows.add(currentRow);
                    currentRow = new ArrayList<>();
                } else {
                    field.append(ch);
                }
            }
        }
        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString());
            rows.add(currentRow);
        }
        return rows;
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        List<Path> paths = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(paths::add);
        }
        for (Path p : paths) {
            Files.deleteIfExists(p);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(message + " | expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertContains(String text, String substring, String message) {
        if (text == null || !text.contains(substring)) {
            throw new AssertionError(message + " | missing '" + substring + "' in:\n" + text);
        }
    }

    private static void assertThrows(Class<? extends Throwable> expectedType, ThrowingAction action) {
        try {
            action.run();
        } catch (Throwable ex) {
            if (expectedType.isInstance(ex)) {
                return;
            }
            throw new AssertionError(
                    "Expected " + expectedType.getName() + " but threw " + ex.getClass().getName(), ex);
        }
        throw new AssertionError("Expected " + expectedType.getName() + " to be thrown, but nothing was thrown");
    }

    private record CliInvocation(int exitCode, String stdout, String stderr) {
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run(Path tempDir) throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }
}
