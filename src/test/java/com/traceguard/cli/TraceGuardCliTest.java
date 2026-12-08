package com.traceguard.cli;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * End-to-end integration tests for {@link TraceGuardCli} using temporary directories.
 */
public final class TraceGuardCliTest {

    private int passed = 0;
    private int skipped = 0;

    public static void main(String[] args) throws Exception {
        new TraceGuardCliTest().runAll();
    }

    private void runAll() throws Exception {
        testHelpCommand();
        testMissingAndInvalidArguments();
        testSuccessfulBaselineCreation();
        testRefusalToOverwriteExistingBaseline();
        testVerifyAllUnchanged();
        testVerifyDetectsModifiedFile();
        testVerifyDetectsNewlyAddedFile();
        testVerifyDetectsDeletedFile();
        testInvalidOrCorruptedBaseline();
        testIncompleteScanInitAndVerify();
        testRepeatedVerificationDoesNotModifyFilesOrBaseline();

        System.out.println("CLI_SUMMARY: passed=" + passed + ", skipped=" + skipped + ", failed=0");
    }

    private void runTest(String name, ThrowingRunnable body) throws Exception {
        Path tempRoot = Files.createTempDirectory("traceguard-cli-test-");
        try {
            body.run(tempRoot);
            passed++;
            System.out.println("[PASS] " + name);
        } finally {
            deleteRecursively(tempRoot);
        }
    }

    private CliInvocation invokeCli(String... args) {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        PrintStream outStream = new PrintStream(outBuf, true, StandardCharsets.UTF_8);
        PrintStream errStream = new PrintStream(errBuf, true, StandardCharsets.UTF_8);

        TraceGuardCli cli = new TraceGuardCli(
                new com.traceguard.core.FileScanner(),
                new com.traceguard.core.BaselineManager(),
                new com.traceguard.core.IntegrityChecker(),
                outStream,
                errStream);
        int code = cli.run(args);
        return new CliInvocation(
                code,
                outBuf.toString(StandardCharsets.UTF_8),
                errBuf.toString(StandardCharsets.UTF_8));
    }

    private void testHelpCommand() throws Exception {
        runTest("helpCommand", temp -> {
            CliInvocation res = invokeCli("help");
            assertEquals(ExitCode.SUCCESS.code(), res.exitCode(), "help should exit 0");
            assertContains(res.stdout(), "traceguard init <directory> <baseline-file>", "Usage for init missing");
            assertContains(res.stdout(), "traceguard verify <directory> <baseline-file>", "Usage for verify missing");
            assertContains(res.stdout(), "Exit Codes:", "Exit code documentation missing");
            for (ExitCode code : ExitCode.values()) {
                assertContains(res.stdout(), code.name(), "Help should document exit code " + code.name());
            }

            CliInvocation flagHelp = invokeCli("--help");
            assertEquals(ExitCode.SUCCESS.code(), flagHelp.exitCode(), "--help should exit 0");

            CliInvocation extraHelp = invokeCli("help", "extra");
            assertEquals(ExitCode.INVALID_ARGUMENTS.code(), extraHelp.exitCode(), "help with extra arg should fail");
        });
    }

    private void testMissingAndInvalidArguments() throws Exception {
        runTest("missingAndInvalidArguments", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Path regularFile = Files.writeString(temp.resolve("file.txt"), "hello", StandardCharsets.UTF_8);
            Path missingDir = temp.resolve("does-not-exist");

            assertEquals(ExitCode.INVALID_ARGUMENTS.code(), invokeCli().exitCode(), "No args must fail");
            assertEquals(ExitCode.INVALID_ARGUMENTS.code(), invokeCli("unknown").exitCode(), "Unknown command must fail");
            assertEquals(ExitCode.INVALID_ARGUMENTS.code(), invokeCli("init", watched.toString()).exitCode(), "Missing baseline arg");
            assertEquals(ExitCode.INVALID_ARGUMENTS.code(), invokeCli("verify", watched.toString()).exitCode(), "Missing baseline arg");
            assertEquals(
                    ExitCode.INVALID_ARGUMENTS.code(),
                    invokeCli("init", missingDir.toString(), temp.resolve("b.tgb").toString()).exitCode(),
                    "Missing monitored dir must fail");
            assertEquals(
                    ExitCode.INVALID_ARGUMENTS.code(),
                    invokeCli("init", regularFile.toString(), temp.resolve("b.tgb").toString()).exitCode(),
                    "Regular file as monitored dir must fail");

            // Baseline inside monitored directory must be rejected
            CliInvocation inside = invokeCli(
                    "init",
                    watched.toString(),
                    watched.resolve("sub/baseline.tgb").toString());
            assertEquals(ExitCode.INVALID_ARGUMENTS.code(), inside.exitCode(), "Baseline inside monitored dir must be rejected");
            assertContains(inside.stderr(), "inside the monitored directory", "Clear explanation expected");
        });
    }

    private void testSuccessfulBaselineCreation() throws Exception {
        runTest("successfulBaselineCreation", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.createDirectories(watched.resolve("nested"));
            Files.writeString(watched.resolve("a.txt"), "alpha", StandardCharsets.UTF_8);
            Files.writeString(watched.resolve("nested/b file.txt"), "beta", StandardCharsets.UTF_8);

            Path baseline = temp.resolve("store/baseline.tgb");
            CliInvocation res = invokeCli("init", watched.toString(), baseline.toString());

            assertEquals(ExitCode.SUCCESS.code(), res.exitCode(), "init should succeed");
            assertTrue(Files.exists(baseline), "Baseline file must be created");
            assertContains(res.stdout(), "Files included      : 2", "Should display file count");
            assertContains(res.stdout(), baseline.toAbsolutePath().normalize().toString(), "Should display baseline path");
        });
    }

    private void testRefusalToOverwriteExistingBaseline() throws Exception {
        runTest("refusalToOverwriteExistingBaseline", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("a.txt"), "v1", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "First init succeeds");
            byte[] originalBytes = Files.readAllBytes(baseline);

            Files.writeString(watched.resolve("a.txt"), "v2", StandardCharsets.UTF_8);
            CliInvocation second = invokeCli("init", watched.toString(), baseline.toString());
            assertEquals(ExitCode.BASELINE_ERROR.code(), second.exitCode(), "Second init must refuse overwrite");
            assertContains(second.stderr(), "already exists", "Overwrite refusal message expected");
            assertTrue(Arrays.equals(originalBytes, Files.readAllBytes(baseline)), "Original baseline bytes must remain unchanged");
        });
    }

    private void testVerifyAllUnchanged() throws Exception {
        runTest("verifyAllUnchanged", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("one.txt"), "111", StandardCharsets.UTF_8);
            Files.writeString(watched.resolve("two.txt"), "222", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init succeeds");

            CliInvocation verify = invokeCli("verify", watched.toString(), baseline.toString());
            assertEquals(ExitCode.SUCCESS.code(), verify.exitCode(), "Unchanged directory verify should exit 0");
            assertContains(verify.stdout(), "UNCHANGED     : 2", "Expected UNCHANGED count 2");
            assertContains(verify.stdout(), "MODIFIED      : 0", "Expected MODIFIED count 0");
            assertContains(verify.stdout(), "NEW           : 0", "Expected NEW count 0");
            assertContains(verify.stdout(), "DELETED       : 0", "Expected DELETED count 0");
        });
    }

    private void testVerifyDetectsModifiedFile() throws Exception {
        runTest("verifyDetectsModifiedFile", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("keep.txt"), "same", StandardCharsets.UTF_8);
            Files.writeString(watched.resolve("change.txt"), "before", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init succeeds");
            Files.writeString(watched.resolve("change.txt"), "after", StandardCharsets.UTF_8);

            CliInvocation verify = invokeCli("verify", watched.toString(), baseline.toString());
            assertEquals(ExitCode.INTEGRITY_CHANGES.code(), verify.exitCode(), "Modified file must yield INTEGRITY_CHANGES");
            assertContains(verify.stdout(), "UNCHANGED     : 1", "Expected 1 unchanged");
            assertContains(verify.stdout(), "MODIFIED      : 1", "Expected 1 modified");
            assertContains(verify.stdout(), "[MODIFIED] change.txt", "Modified file path must be displayed");
        });
    }

    private void testVerifyDetectsNewlyAddedFile() throws Exception {
        runTest("verifyDetectsNewlyAddedFile", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("keep.txt"), "same", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init succeeds");
            Files.writeString(watched.resolve("extra file.txt"), "new", StandardCharsets.UTF_8);

            CliInvocation verify = invokeCli("verify", watched.toString(), baseline.toString());
            assertEquals(ExitCode.INTEGRITY_CHANGES.code(), verify.exitCode(), "New file must yield INTEGRITY_CHANGES");
            assertContains(verify.stdout(), "NEW           : 1", "Expected 1 new");
            assertContains(verify.stdout(), "[NEW] extra file.txt", "Added file path must be displayed");
        });
    }

    private void testVerifyDetectsDeletedFile() throws Exception {
        runTest("verifyDetectsDeletedFile", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("keep.txt"), "same", StandardCharsets.UTF_8);
            Path deleted = Files.writeString(watched.resolve("remove.txt"), "bye", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init succeeds");
            Files.delete(deleted);

            CliInvocation verify = invokeCli("verify", watched.toString(), baseline.toString());
            assertEquals(ExitCode.INTEGRITY_CHANGES.code(), verify.exitCode(), "Deleted file must yield INTEGRITY_CHANGES");
            assertContains(verify.stdout(), "DELETED       : 1", "Expected 1 deleted");
            assertContains(verify.stdout(), "[DELETED] remove.txt", "Deleted file path must be displayed");
        });
    }

    private void testInvalidOrCorruptedBaseline() throws Exception {
        runTest("invalidOrCorruptedBaseline", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("a.txt"), "hello", StandardCharsets.UTF_8);

            Path missingBaseline = temp.resolve("missing.tgb");
            CliInvocation missingRes = invokeCli("verify", watched.toString(), missingBaseline.toString());
            assertEquals(ExitCode.BASELINE_ERROR.code(), missingRes.exitCode(), "Missing baseline must fail with BASELINE_ERROR");

            Path validBaseline = temp.resolve("valid.tgb");
            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), validBaseline.toString()).exitCode(), "init succeeds");
            String corrupted = Files.readString(validBaseline, StandardCharsets.UTF_8).replace("a.txt", "tampered.txt");
            Path corruptedBaseline = Files.writeString(temp.resolve("corrupt.tgb"), corrupted, StandardCharsets.UTF_8);

            CliInvocation corruptRes = invokeCli("verify", watched.toString(), corruptedBaseline.toString());
            assertEquals(ExitCode.BASELINE_ERROR.code(), corruptRes.exitCode(), "Corrupted baseline must fail with BASELINE_ERROR");
            assertContains(corruptRes.stderr(), "invalid or corrupted", "Corruption message expected");
        });
    }

    private void testIncompleteScanInitAndVerify() throws Exception {
        runTest("incompleteScanInitAndVerify", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("ok.txt"), "good", StandardCharsets.UTF_8);
            Path locked = Files.writeString(watched.resolve("locked.txt"), "secret", StandardCharsets.UTF_8);

            Path cleanBaseline = temp.resolve("clean.tgb");
            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), cleanBaseline.toString()).exitCode(), "Initial clean init succeeds");

            Path rejectedBaseline = temp.resolve("rejected.tgb");
            try (FileChannel channel = FileChannel.open(locked, StandardOpenOption.READ, StandardOpenOption.WRITE);
                    FileLock lock = channel.lock()) {
                assertTrue(lock.isValid(), "File lock should be active");

                // Probe whether OS enforces lock against Files.newInputStream in this environment
                CliInvocation initDuringLock = invokeCli("init", watched.toString(), rejectedBaseline.toString());
                if (initDuringLock.exitCode() == ExitCode.INCOMPLETE_SCAN.code()) {
                    assertTrue(!Files.exists(rejectedBaseline), "Baseline must not be created from incomplete scan");
                    assertContains(initDuringLock.stderr(), "locked.txt", "Scan failure path must be shown on init");

                    CliInvocation verifyDuringLock = invokeCli("verify", watched.toString(), cleanBaseline.toString());
                    assertEquals(ExitCode.INCOMPLETE_SCAN.code(), verifyDuringLock.exitCode(), "Incomplete verify must exit INCOMPLETE_SCAN");
                    assertContains(verifyDuringLock.stdout(), "UNCHANGED     : 1", "ok.txt should remain UNCHANGED");
                    assertContains(verifyDuringLock.stdout(), "DELETED       : 0", "Locked file must NOT be marked DELETED");
                    assertContains(verifyDuringLock.stdout(), "UNVERIFIED    : 1", "Locked file must be UNVERIFIED");
                    assertContains(verifyDuringLock.stdout(), "[UNVERIFIED] locked.txt", "Unverified path must be listed");
                    assertContains(verifyDuringLock.stdout(), "SCAN FAILURES : 1", "Scan failure count must be displayed");
                } else {
                    skipped++;
                    System.out.println("[SKIP-SUBCHECK] OS file lock did not block intra-process FileScanner read");
                }
            }
        });
    }

    private void testRepeatedVerificationDoesNotModifyFilesOrBaseline() throws Exception {
        runTest("repeatedVerificationDoesNotModifyFilesOrBaseline", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Path fileA = Files.writeString(watched.resolve("a.txt"), "alpha", StandardCharsets.UTF_8);
            Path fileB = Files.writeString(watched.resolve("b.txt"), "beta", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            assertEquals(ExitCode.SUCCESS.code(), invokeCli("init", watched.toString(), baseline.toString()).exitCode(), "init succeeds");

            byte[] baselineBytesBefore = Files.readAllBytes(baseline);
            FileTime baselineMtimeBefore = Files.getLastModifiedTime(baseline);
            byte[] aBytesBefore = Files.readAllBytes(fileA);
            FileTime aMtimeBefore = Files.getLastModifiedTime(fileA);
            byte[] bBytesBefore = Files.readAllBytes(fileB);
            FileTime bMtimeBefore = Files.getLastModifiedTime(fileB);

            CliInvocation v1 = invokeCli("verify", watched.toString(), baseline.toString());
            CliInvocation v2 = invokeCli("verify", watched.toString(), baseline.toString());

            assertEquals(ExitCode.SUCCESS.code(), v1.exitCode(), "First verify must succeed");
            assertEquals(ExitCode.SUCCESS.code(), v2.exitCode(), "Second verify must succeed");
            assertEquals(v1.stdout(), v2.stdout(), "Repeated verify output should be deterministic");

            assertTrue(Arrays.equals(baselineBytesBefore, Files.readAllBytes(baseline)), "Baseline content must not change");
            assertEquals(baselineMtimeBefore, Files.getLastModifiedTime(baseline), "Baseline mtime must not change");
            assertTrue(Arrays.equals(aBytesBefore, Files.readAllBytes(fileA)), "Monitored file A content must not change");
            assertEquals(aMtimeBefore, Files.getLastModifiedTime(fileA), "Monitored file A mtime must not change");
            assertTrue(Arrays.equals(bBytesBefore, Files.readAllBytes(fileB)), "Monitored file B content must not change");
            assertEquals(bMtimeBefore, Files.getLastModifiedTime(fileB), "Monitored file B mtime must not change");
        });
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

    private record CliInvocation(int exitCode, String stdout, String stderr) {
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run(Path tempDir) throws Exception;
    }
}
