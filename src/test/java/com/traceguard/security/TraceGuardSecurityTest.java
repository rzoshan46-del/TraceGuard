package com.traceguard.security;

import com.traceguard.cli.ExitCode;
import com.traceguard.cli.TraceGuardCli;
import com.traceguard.core.BaselineException;
import com.traceguard.core.BaselineManager;
import com.traceguard.core.FileRecord;
import com.traceguard.core.FileScanner;
import com.traceguard.core.IntegrityChecker;
import com.traceguard.core.IntegrityFinding;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.IntegrityStatus;
import com.traceguard.report.ReportExportResult;
import com.traceguard.report.ReportExporter;
import com.traceguard.report.ReportMetadata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Focused Stage 6 security audit and regression tests.
 */
public final class TraceGuardSecurityTest {

    private static final String HASH_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final Instant T0 = Instant.parse("2026-12-08T14:30:00Z");

    private int passed = 0;
    private int skipped = 0;

    public static void main(String[] args) throws Exception {
        new TraceGuardSecurityTest().runAll();
    }

    private void runAll() throws Exception {
        testBaselineRejectsMalformedRawUtf8Bytes();
        testBaselineRejectsOversizedFile();
        testBaselineRejectsDuplicatePathsAndTrailingContent();
        testPathTraversalAndControlCharactersRejected();
        testContainmentCheckRejectsEqualAndAliasPaths();
        testReportExporterSkipsDirectoryCreationOnInvalidArgs();
        testPartialReportCleanupOnSingleExtensionCollision();

        System.out.println("SECURITY_SUMMARY: passed=" + passed + ", skipped=" + skipped + ", failed=0");
    }

    private void runTest(String name, ThrowingRunnable body) throws Exception {
        Path tempRoot = Files.createTempDirectory("traceguard-sec-test-");
        try {
            body.run(tempRoot);
            passed++;
            System.out.println("[PASS] " + name);
        } finally {
            deleteRecursively(tempRoot);
        }
    }

    private void testBaselineRejectsMalformedRawUtf8Bytes() throws Exception {
        runTest("baselineRejectsMalformedRawUtf8Bytes", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("ok.txt"), "data", StandardCharsets.UTF_8);

            Path badUtf8Baseline = temp.resolve("bad-utf8.tgb");
            byte[] invalidUtf8 = new byte[] {
                'T', 'R', 'A', 'C', 'E', 'G', 'U', 'A', 'R', 'D', '_', 'B', 'A', 'S', 'E', 'L', 'I', 'N', 'E', '\t', '1', '\n',
                (byte) 0xFF, (byte) 0xFE, '\n'
            };
            Files.write(badUtf8Baseline, invalidUtf8);

            BaselineManager manager = new BaselineManager();
            assertThrows(BaselineException.class, () -> manager.load(badUtf8Baseline));

            CliInvocation res = invokeCli("verify", watched.toString(), badUtf8Baseline.toString());
            assertEquals(ExitCode.BASELINE_ERROR.code(), res.exitCode(), "Malformed UTF-8 baseline must exit BASELINE_ERROR");
        });
    }

    private void testBaselineRejectsOversizedFile() throws Exception {
        runTest("baselineRejectsOversizedFile", temp -> {
            Path oversized = temp.resolve("oversized.tgb");
            try (SeekableByteChannel ch = Files.newByteChannel(
                    oversized,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.SPARSE)) {
                ch.position(65L * 1024L * 1024L);
                ch.write(ByteBuffer.wrap(new byte[] {'x'}));
            }

            BaselineManager manager = new BaselineManager();
            assertThrows(BaselineException.class, () -> manager.load(oversized));
        });
    }

    private void testBaselineRejectsDuplicatePathsAndTrailingContent() throws Exception {
        runTest("baselineRejectsDuplicatePathsAndTrailingContent", temp -> {
            String bodyWithDup = "TRACEGUARD_BASELINE\t1\n"
                    + "CREATED_AT\t" + T0 + "\n"
                    + "ENTRY_COUNT\t2\n"
                    + "RECORD\tdup.txt\t" + HASH_A + "\t1\t" + T0 + "\n"
                    + "RECORD\tdup.txt\t" + HASH_A + "\t1\t" + T0 + "\n";
            Path dupBaseline = Files.writeString(
                    temp.resolve("dup.tgb"),
                    bodyWithDup + "DIGEST\t" + sha256(bodyWithDup) + "\n",
                    StandardCharsets.UTF_8);

            BaselineManager manager = new BaselineManager();
            assertThrows(BaselineException.class, () -> manager.load(dupBaseline));

            String cleanBody = "TRACEGUARD_BASELINE\t1\n"
                    + "CREATED_AT\t" + T0 + "\n"
                    + "ENTRY_COUNT\t0\n";
            Path trailingBaseline = Files.writeString(
                    temp.resolve("trailing.tgb"),
                    cleanBody + "DIGEST\t" + sha256(cleanBody) + "\nextra\n",
                    StandardCharsets.UTF_8);
            assertThrows(BaselineException.class, () -> manager.load(trailingBaseline));
        });
    }

    private void testPathTraversalAndControlCharactersRejected() throws Exception {
        runTest("pathTraversalAndControlCharactersRejected", temp -> {
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("a/../b.txt", HASH_A, 0, T0));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("a/./b.txt", HASH_A, 0, T0));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("\\\\server\\share\\x.txt", HASH_A, 0, T0));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("D:relative.txt", HASH_A, 0, T0));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("a\0b.txt", HASH_A, 0, T0));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("a\nb.txt", HASH_A, 0, T0));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("a\rb.txt", HASH_A, 0, T0));
        });
    }

    private void testContainmentCheckRejectsEqualAndAliasPaths() throws Exception {
        runTest("containmentCheckRejectsEqualAndAliasPaths", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("a.txt"), "hello", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            // Equal directory path rejected for init and verify --report
            assertEquals(
                    ExitCode.INVALID_ARGUMENTS.code(),
                    invokeCli("init", watched.toString(), watched.toString()).exitCode(),
                    "init with baseline equal to monitored dir must be rejected");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init succeeds");
            assertEquals(
                    ExitCode.INVALID_ARGUMENTS.code(),
                    invokeCli("verify", watched.toString(), baseline.toString(), "--report", watched.toString()).exitCode(),
                    "verify --report equal to monitored dir must be rejected");

            // Symlink alias pointing inside monitored directory
            Path alias = temp.resolve("alias-to-watched");
            try {
                Files.createSymbolicLink(alias, watched);
            } catch (UnsupportedOperationException | IOException | SecurityException ex) {
                skipped++;
                System.out.println("[SKIP-SUBCHECK] Symlink alias test skipped (privilege unavailable)");
                return;
            }
            assertEquals(
                    ExitCode.INVALID_ARGUMENTS.code(),
                    invokeCli("verify", watched.toString(), baseline.toString(), "--report", alias.resolve("rep").toString()).exitCode(),
                    "Report output inside symlink alias to monitored dir must be rejected");
        });
    }

    private void testReportExporterSkipsDirectoryCreationOnInvalidArgs() throws Exception {
        runTest("reportExporterSkipsDirectoryCreationOnInvalidArgs", temp -> {
            Path uncreated = temp.resolve("should-not-exist/sub");
            ReportExporter exporter = new ReportExporter();
            assertThrows(NullPointerException.class, () -> exporter.export(
                    uncreated,
                    null,
                    new ReportMetadata(T0, temp.resolve("watched"), null)));
            assertTrue(!Files.exists(temp.resolve("should-not-exist")), "Output dir must not be created when export args fail");
        });
    }

    private void testPartialReportCleanupOnSingleExtensionCollision() throws Exception {
        runTest("partialReportCleanupOnSingleExtensionCollision", temp -> {
            Path reportDir = Files.createDirectory(temp.resolve("reports"));
            // Pre-create only the .csv for T0 (20261208-143000-000) to simulate a half-present collision
            Path preExistingCsv = Files.writeString(
                    reportDir.resolve("traceguard-report-20261208-143000-000.csv"),
                    "existing-csv",
                    StandardCharsets.UTF_8);

            FileRecord rec = new FileRecord("a.txt", HASH_A, 1, T0);
            IntegrityReport report = new IntegrityReport(
                    List.of(new IntegrityFinding("a.txt", IntegrityStatus.UNCHANGED, rec, rec)),
                    Set.of(),
                    List.of());

            ReportExportResult result = new ReportExporter().export(
                    reportDir,
                    report,
                    new ReportMetadata(T0, temp.resolve("watched"), null));

            assertEquals("existing-csv", Files.readString(preExistingCsv, StandardCharsets.UTF_8), "Pre-existing CSV untouched");
            assertTrue(result.getTxtReportPath().getFileName().toString().endsWith("-1.txt"), "Should allocate -1.txt");
            assertTrue(result.getCsvReportPath().getFileName().toString().endsWith("-1.csv"), "Should allocate -1.csv");
            assertTrue(!Files.exists(reportDir.resolve("traceguard-report-20261208-143000-000.txt")),
                    "Must not leave orphaned .txt when .csv already exists");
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

    private static String sha256(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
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
