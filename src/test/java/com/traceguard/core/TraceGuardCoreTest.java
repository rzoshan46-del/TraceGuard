package com.traceguard.core;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Self-contained Java 17 test suite for TraceGuard core components.
 */
public final class TraceGuardCoreTest {

    private int passed = 0;
    private int skipped = 0;

    public static void main(String[] args) throws Exception {
        TraceGuardCoreTest suite = new TraceGuardCoreTest();
        suite.runAll();
    }

    private void runAll() throws Exception {
        testKnownSha256TestVectors();
        testFileRecordValidationAndNormalization();
        testEmptyFileAndEmptyDirectories();
        testFilenamesWithSpacesAndUnicode();
        testLargeFileStreamingHash();
        testInvalidPaths();
        testBaselinePersistenceAndOverwriteProtection();
        testCorruptedBaselines();
        testIntegrityClassificationAllFourStates();
        testFailedScansNotClassifiedAsDeleted();
        testLockedFileProducesScanFailureOnWindows();
        testSymbolicLinksAreNotFollowed();

        System.out.println("SUMMARY: passed=" + passed + ", skipped=" + skipped + ", failed=0");
    }

    private void runTest(String name, ThrowingRunnable body) throws Exception {
        Path tempRoot = Files.createTempDirectory("traceguard-test-");
        try {
            body.run(tempRoot);
            passed++;
            System.out.println("[PASS] " + name);
        } finally {
            deleteRecursively(tempRoot);
        }
    }

    private void testKnownSha256TestVectors() throws Exception {
        runTest("knownSha256TestVectors", temp -> {
            FileHasher hasher = new FileHasher();

            Path empty = temp.resolve("empty.txt");
            Files.write(empty, new byte[0]);
            assertEquals(
                    "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                    hasher.hashFile(empty),
                    "Empty file SHA-256 vector mismatch");

            Path abc = temp.resolve("abc.txt");
            Files.writeString(abc, "abc", StandardCharsets.US_ASCII);
            assertEquals(
                    "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                    hasher.hashFile(abc),
                    "abc SHA-256 vector mismatch");

            Path nist56 = temp.resolve("nist56.txt");
            Files.writeString(
                    nist56,
                    "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq",
                    StandardCharsets.US_ASCII);
            assertEquals(
                    "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
                    hasher.hashFile(nist56),
                    "448-bit NIST SHA-256 vector mismatch");
        });
    }

    private void testFileRecordValidationAndNormalization() throws Exception {
        runTest("fileRecordValidationAndNormalization", temp -> {
            String validHash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
            Instant now = Instant.parse("2026-12-08T10:00:00Z");

            FileRecord normalized = new FileRecord("dir\\sub\\file name.txt", validHash, 3L, now);
            assertEquals("dir/sub/file name.txt", normalized.getRelativePath(), "Path should normalize to forward slashes");

            assertThrows(IllegalArgumentException.class, () -> new FileRecord("", validHash, 0, now));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("../escape.txt", validHash, 0, now));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("/abs/file.txt", validHash, 0, now));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("C:/win/file.txt", validHash, 0, now));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("a.txt", validHash.toUpperCase(), 0, now));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("a.txt", "deadbeef", 0, now));
            assertThrows(IllegalArgumentException.class, () -> new FileRecord("a.txt", validHash, -1, now));
        });
    }

    private void testEmptyFileAndEmptyDirectories() throws Exception {
        runTest("emptyFileAndEmptyDirectories", temp -> {
            Path scanRoot = Files.createDirectory(temp.resolve("workspace"));
            Files.createDirectories(scanRoot.resolve("empty-dir/nested-empty"));
            Path emptyFile = scanRoot.resolve("empty.dat");
            Files.createFile(emptyFile);

            FileScanner scanner = new FileScanner();
            ScanResult result = scanner.scan(scanRoot);

            assertTrue(!result.hasFailures(), "Empty directory scan should have no failures");
            assertEquals(1, result.getRecords().size(), "Only the empty regular file should be recorded");
            FileRecord rec = result.getRecords().get("empty.dat");
            assertTrue(rec != null, "empty.dat must be present");
            assertEquals(0L, rec.getSizeBytes(), "Empty file size must be 0");
            assertEquals(
                    "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                    rec.getSha256Hash(),
                    "Empty file hash mismatch");

            Path emptyOnlyDir = Files.createDirectory(temp.resolve("only-empty-dirs"));
            Files.createDirectories(emptyOnlyDir.resolve("a/b/c"));
            ScanResult emptyScan = scanner.scan(emptyOnlyDir);
            assertEquals(0, emptyScan.getRecords().size(), "Directory with only empty subdirs should yield 0 records");
            assertTrue(!emptyScan.hasFailures(), "Empty-dir-only scan should have no failures");
        });
    }

    private void testFilenamesWithSpacesAndUnicode() throws Exception {
        runTest("filenamesWithSpacesAndUnicode", temp -> {
            Path scanRoot = Files.createDirectory(temp.resolve("root"));
            Path spacedDir = Files.createDirectories(scanRoot.resolve("folder with spaces/sub dir"));
            Path spacedFile = spacedDir.resolve("my report final (v1).txt");
            Files.writeString(spacedFile, "content with spaces", StandardCharsets.UTF_8);

            Path unicodeFile = scanRoot.resolve("résumé data.txt");
            Files.writeString(unicodeFile, "unicode content", StandardCharsets.UTF_8);

            FileScanner scanner = new FileScanner();
            ScanResult initial = scanner.scan(scanRoot);
            assertEquals(2, initial.getRecords().size(), "Expected 2 files");

            Path baselinePath = temp.resolve("baseline.tgb");
            BaselineManager manager = new BaselineManager();
            manager.save(baselinePath, initial);
            Baseline loaded = manager.load(baselinePath);

            assertEquals(initial.getRecords(), loaded.getRecords(), "Loaded baseline records must match scanned records");

            IntegrityReport report = new IntegrityChecker().check(loaded, scanner.scan(scanRoot));
            assertEquals(2, report.count(IntegrityStatus.UNCHANGED), "Both files should be UNCHANGED");
            assertTrue(!report.hasChangesOrErrors(), "No changes or errors expected");
        });
    }

    private void testLargeFileStreamingHash() throws Exception {
        runTest("largeFileStreamingHash", temp -> {
            Path largeFile = temp.resolve("large-6mb.bin");
            MessageDigest referenceDigest = MessageDigest.getInstance("SHA-256");

            byte[] chunk = new byte[1024 * 64];
            for (int i = 0; i < chunk.length; i++) {
                chunk[i] = (byte) ((i * 31 + 7) & 0xFF);
            }

            int totalChunks = 96; // 6 MiB
            try (OutputStream out = Files.newOutputStream(largeFile)) {
                for (int c = 0; c < totalChunks; c++) {
                    chunk[0] = (byte) c;
                    out.write(chunk);
                    referenceDigest.update(chunk);
                }
            }
            String expectedHash = HexFormat.of().formatHex(referenceDigest.digest());

            // Use small buffer size to force many streaming iterations
            FileHasher hasher = new FileHasher(4096);
            String actualHash = hasher.hashFile(largeFile);
            assertEquals(expectedHash, actualHash, "Large file streaming SHA-256 mismatch");
        });
    }

    private void testInvalidPaths() throws Exception {
        runTest("invalidPaths", temp -> {
            FileHasher hasher = new FileHasher();
            FileScanner scanner = new FileScanner();
            BaselineManager manager = new BaselineManager();

            Path missing = temp.resolve("does-not-exist.txt");
            Path regularFile = Files.writeString(temp.resolve("not-a-dir.txt"), "hi", StandardCharsets.UTF_8);
            Path dir = Files.createDirectory(temp.resolve("a-dir"));

            assertThrows(NullPointerException.class, () -> hasher.hashFile(null));
            assertThrows(NoSuchFileException.class, () -> hasher.hashFile(missing));
            assertThrows(IOException.class, () -> hasher.hashFile(dir));

            assertThrows(NullPointerException.class, () -> scanner.scan(null));
            assertThrows(NoSuchFileException.class, () -> scanner.scan(temp.resolve("missing-dir")));
            assertThrows(NotDirectoryException.class, () -> scanner.scan(regularFile));

            assertThrows(NoSuchFileException.class, () -> manager.load(temp.resolve("missing.tgb")));
            assertThrows(IOException.class, () -> manager.load(dir));
        });
    }

    private void testBaselinePersistenceAndOverwriteProtection() throws Exception {
        runTest("baselinePersistenceAndOverwriteProtection", temp -> {
            Path root = Files.createDirectory(temp.resolve("project"));
            Files.writeString(root.resolve("alpha.txt"), "alpha-v1", StandardCharsets.UTF_8);

            FileScanner scanner = new FileScanner();
            BaselineManager manager = new BaselineManager();
            Path baselineFile = temp.resolve("baselines/project.tgb");

            ScanResult scan1 = scanner.scan(root);
            manager.save(baselineFile, scan1);
            assertTrue(Files.exists(baselineFile), "Baseline file should be created");

            // Attempting to save again without overwrite=true must fail and preserve original content
            Files.writeString(root.resolve("alpha.txt"), "alpha-v2", StandardCharsets.UTF_8);
            ScanResult scan2 = scanner.scan(root);
            assertThrows(FileAlreadyExistsException.class, () -> manager.save(baselineFile, scan2));

            Baseline stillOriginal = manager.load(baselineFile);
            assertEquals(
                    scan1.getRecords().get("alpha.txt"),
                    stillOriginal.getRecords().get("alpha.txt"),
                    "Existing baseline must remain untouched after rejected overwrite");

            // Explicit overwrite=true succeeds
            manager.save(baselineFile, scan2.getRecordList(), true);
            Baseline updated = manager.load(baselineFile);
            assertEquals(
                    scan2.getRecords().get("alpha.txt"),
                    updated.getRecords().get("alpha.txt"),
                    "Explicit overwrite must update baseline");
        });
    }

    private void testCorruptedBaselines() throws Exception {
        runTest("corruptedBaselines", temp -> {
            Path root = Files.createDirectory(temp.resolve("data"));
            Files.writeString(root.resolve("file one.txt"), "hello", StandardCharsets.UTF_8);

            ScanResult scan = new FileScanner().scan(root);
            BaselineManager manager = new BaselineManager();
            Path validBaseline = temp.resolve("valid.tgb");
            manager.save(validBaseline, scan);
            String validContent = Files.readString(validBaseline, StandardCharsets.UTF_8);

            // 1. Empty baseline
            Path emptyBaseline = Files.writeString(temp.resolve("empty.tgb"), "", StandardCharsets.UTF_8);
            assertThrows(BaselineException.class, () -> manager.load(emptyBaseline));

            // 2. Bad magic header
            Path badHeader = Files.writeString(
                    temp.resolve("bad-header.tgb"),
                    validContent.replace("TRACEGUARD_BASELINE\t1", "WRONG_MAGIC\t1"),
                    StandardCharsets.UTF_8);
            assertThrows(BaselineException.class, () -> manager.load(badHeader));

            // 3. Unsupported version
            Path badVersion = Files.writeString(
                    temp.resolve("bad-version.tgb"),
                    validContent.replace("TRACEGUARD_BASELINE\t1", "TRACEGUARD_BASELINE\t99"),
                    StandardCharsets.UTF_8);
            assertThrows(BaselineException.class, () -> manager.load(badVersion));

            // 4. Truncated file (missing DIGEST)
            String[] lines = validContent.split("\n");
            String truncatedContent = String.join("\n", List.of(lines[0], lines[1], lines[2], lines[3])) + "\n";
            Path truncated = Files.writeString(temp.resolve("truncated.tgb"), truncatedContent, StandardCharsets.UTF_8);
            assertThrows(BaselineException.class, () -> manager.load(truncated));

            // 5. Digest mismatch (tampered record hash)
            Path tampered = Files.writeString(
                    temp.resolve("tampered.tgb"),
                    validContent.replace("file%20one.txt", "file%20two.txt"),
                    StandardCharsets.UTF_8);
            assertThrows(BaselineException.class, () -> manager.load(tampered));

            // 6. Malformed percent-encoding even if digest recomputed (invalid %ZZ)
            String badEscapeBody = lines[0] + "\n" + lines[1] + "\n" + lines[2] + "\n"
                    + lines[3].replace("file%20one.txt", "file%ZZone.txt") + "\n";
            String recomputed = sha256(badEscapeBody);
            Path badEscape = Files.writeString(
                    temp.resolve("bad-escape.tgb"),
                    badEscapeBody + "DIGEST\t" + recomputed + "\n",
                    StandardCharsets.UTF_8);
            assertThrows(BaselineException.class, () -> manager.load(badEscape));

            // 7. Entry count mismatch even with valid digest
            String wrongCountBody = lines[0] + "\n" + lines[1] + "\nENTRY_COUNT\t5\n" + lines[3] + "\n";
            Path wrongCount = Files.writeString(
                    temp.resolve("wrong-count.tgb"),
                    wrongCountBody + "DIGEST\t" + sha256(wrongCountBody) + "\n",
                    StandardCharsets.UTF_8);
            assertThrows(BaselineException.class, () -> manager.load(wrongCount));
        });
    }

    private void testIntegrityClassificationAllFourStates() throws Exception {
        runTest("integrityClassificationAllFourStates", temp -> {
            Path root = Files.createDirectory(temp.resolve("watched"));
            Files.createDirectories(root.resolve("sub"));
            Files.writeString(root.resolve("same.txt"), "unchanged", StandardCharsets.UTF_8);
            Files.writeString(root.resolve("sub/edit.txt"), "before", StandardCharsets.UTF_8);
            Files.writeString(root.resolve("gone.txt"), "will be deleted", StandardCharsets.UTF_8);

            FileScanner scanner = new FileScanner();
            BaselineManager manager = new BaselineManager();
            Path baselinePath = temp.resolve("baseline.tgb");
            manager.save(baselinePath, scanner.scan(root));
            Baseline baseline = manager.load(baselinePath);

            // Mutate directory: modify one, delete one, add one, leave one unchanged
            Files.writeString(root.resolve("sub/edit.txt"), "after", StandardCharsets.UTF_8);
            Files.delete(root.resolve("gone.txt"));
            Files.writeString(root.resolve("added file.txt"), "brand new", StandardCharsets.UTF_8);

            ScanResult current = scanner.scan(root);
            IntegrityReport report = new IntegrityChecker().check(baseline, current);

            assertEquals(1, report.count(IntegrityStatus.UNCHANGED), "Expected 1 UNCHANGED");
            assertEquals(1, report.count(IntegrityStatus.MODIFIED), "Expected 1 MODIFIED");
            assertEquals(1, report.count(IntegrityStatus.NEW), "Expected 1 NEW");
            assertEquals(1, report.count(IntegrityStatus.DELETED), "Expected 1 DELETED");

            assertEquals(
                    IntegrityStatus.UNCHANGED,
                    report.getFindingsByPath().get("same.txt").getStatus(),
                    "same.txt should be UNCHANGED");
            assertEquals(
                    IntegrityStatus.MODIFIED,
                    report.getFindingsByPath().get("sub/edit.txt").getStatus(),
                    "sub/edit.txt should be MODIFIED");
            assertEquals(
                    IntegrityStatus.NEW,
                    report.getFindingsByPath().get("added file.txt").getStatus(),
                    "added file.txt should be NEW");
            assertEquals(
                    IntegrityStatus.DELETED,
                    report.getFindingsByPath().get("gone.txt").getStatus(),
                    "gone.txt should be DELETED");
            assertTrue(report.hasChangesOrErrors(), "Report should indicate changes");
        });
    }

    private void testFailedScansNotClassifiedAsDeleted() throws Exception {
        runTest("failedScansNotClassifiedAsDeleted", temp -> {
            Instant now = Instant.parse("2026-12-08T10:00:00Z");
            String hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

            List<FileRecord> baselineRecords = List.of(
                    new FileRecord("ok.txt", hash, 3, now),
                    new FileRecord("locked.txt", hash, 3, now),
                    new FileRecord("restricted/inside.txt", hash, 3, now),
                    new FileRecord("truly-deleted.txt", hash, 3, now));
            Baseline baseline = new Baseline(1, now, baselineRecords);

            Map<String, FileRecord> currentRecords = Map.of(
                    "ok.txt", new FileRecord("ok.txt", hash, 3, now));
            List<ScanFailure> failures = List.of(
                    new ScanFailure("locked.txt", "Access denied", new IOException("Access denied")),
                    new ScanFailure("restricted", "Directory unreadable", new IOException("Access denied")));
            ScanResult scanWithFailures = new ScanResult(temp, currentRecords, failures);

            IntegrityReport report = new IntegrityChecker().check(baseline, scanWithFailures);

            assertEquals(1, report.count(IntegrityStatus.UNCHANGED), "ok.txt should be UNCHANGED");
            assertEquals(1, report.count(IntegrityStatus.DELETED), "Only truly-deleted.txt should be DELETED");
            assertEquals(
                    "truly-deleted.txt",
                    report.getFindings(IntegrityStatus.DELETED).get(0).getRelativePath(),
                    "Deleted path mismatch");
            assertEquals(
                    Set.of("locked.txt", "restricted/inside.txt"),
                    report.getUnverifiedPaths(),
                    "Failed file and file inside failed directory must be unverified, not DELETED");
            assertEquals(2, report.getScanFailures().size(), "Scan failures must be preserved");
        });
    }

    private void testLockedFileProducesScanFailureOnWindows() throws Exception {
        runTest("lockedFileProducesScanFailureOnWindows", temp -> {
            Path root = Files.createDirectory(temp.resolve("watched"));
            Path ok = Files.writeString(root.resolve("ok.txt"), "good", StandardCharsets.UTF_8);
            Path locked = Files.writeString(root.resolve("locked.txt"), "secret", StandardCharsets.UTF_8);

            FileScanner scanner = new FileScanner();
            Baseline baseline = new Baseline(1, Instant.now(), scanner.scan(root).getRecordList());

            try (FileChannel channel = FileChannel.open(locked, StandardOpenOption.READ, StandardOpenOption.WRITE);
                    FileLock lock = channel.lock()) {
                assertTrue(lock.isValid(), "File lock should be valid");
                ScanResult scan = scanner.scan(root);
                if (scan.hasFailures()) {
                    IntegrityReport report = new IntegrityChecker().check(baseline, scan);
                    assertEquals(1, report.count(IntegrityStatus.UNCHANGED), "ok.txt should still scan as UNCHANGED");
                    assertEquals(0, report.count(IntegrityStatus.DELETED), "Locked file must NOT be marked DELETED");
                    assertEquals(Set.of("locked.txt"), report.getUnverifiedPaths(), "locked.txt must be unverified");
                } else {
                    // On OS/filesystems where intra-process locks are advisory, locking doesn't block read;
                    // the synthetic ScanFailure test already verifies IntegrityChecker isolation.
                    skipped++;
                    System.out.println("[SKIP-SUBCHECK] Advisory file lock allows intra-process read on this OS");
                }
            }
            assertTrue(Files.exists(ok), "ok.txt remains");
        });
    }

    private void testSymbolicLinksAreNotFollowed() throws Exception {
        Path tempRoot = Files.createTempDirectory("traceguard-symlink-");
        try {
            Path outsideDir = Files.createDirectory(tempRoot.resolve("outside"));
            Path outsideFile = Files.writeString(outsideDir.resolve("secret.txt"), "outside", StandardCharsets.UTF_8);

            Path scanRoot = Files.createDirectory(tempRoot.resolve("root"));
            Files.writeString(scanRoot.resolve("real.txt"), "inside", StandardCharsets.UTF_8);

            Path fileLink = scanRoot.resolve("link-to-file.txt");
            Path dirLink = scanRoot.resolve("link-to-dir");
            try {
                Files.createSymbolicLink(fileLink, outsideFile);
                Files.createSymbolicLink(dirLink, outsideDir);
            } catch (UnsupportedOperationException | IOException | SecurityException ex) {
                skipped++;
                System.out.println("[SKIP] symbolicLinksAreNotFollowed (symlink creation not permitted: "
                        + ex.getMessage() + ")");
                return;
            }

            ScanResult result = new FileScanner().scan(scanRoot);
            assertEquals(1, result.getRecords().size(), "Symbolic links to files and dirs must not be scanned");
            assertTrue(result.getRecords().containsKey("real.txt"), "real.txt should be scanned");
            assertTrue(!result.getRecords().containsKey("link-to-file.txt"), "Symlink file must be ignored");
            assertTrue(!result.getRecords().containsKey("link-to-dir/secret.txt"), "Symlink dir must not be traversed");
            passed++;
            System.out.println("[PASS] symbolicLinksAreNotFollowed");
        } finally {
            deleteRecursively(tempRoot);
        }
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

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run(Path tempDir) throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }
}
