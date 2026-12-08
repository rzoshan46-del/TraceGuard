package com.traceguard.gui;

import com.traceguard.core.Baseline;
import com.traceguard.core.FileRecord;
import com.traceguard.core.IntegrityFinding;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.IntegrityStatus;
import com.traceguard.core.ScanFailure;
import com.traceguard.gui.TraceGuardController.BaselineCreationOutcome;
import com.traceguard.gui.TraceGuardController.VerificationOutcome;

import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * Focused Stage 7 tests for Swing table model, GUI controller workflows, and EDT/SwingWorker behavior.
 */
public final class TraceGuardGuiTest {

    private static final String HASH_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String HASH_B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final Instant T0 = Instant.parse("2026-12-08T14:30:00Z");

    private int passed = 0;
    private int skipped = 0;

    public static void main(String[] args) throws Exception {
        new TraceGuardGuiTest().runAll();
    }

    private void runAll() throws Exception {
        testResultsTableModelWithoutFabricatedMetadata();
        testControllerBaselineCreationLoadVerifyAndExport();
        testControllerRefusesIncompleteScanOverwriteAndUnsafePaths();
        testSwingFrameAndWorkerOnEdt();

        System.out.println("GUI_SUMMARY: passed=" + passed + ", skipped=" + skipped + ", failed=0");
    }

    private void runTest(String name, ThrowingRunnable body) throws Exception {
        Path tempRoot = Files.createTempDirectory("traceguard-gui-test-");
        try {
            body.run(tempRoot);
            passed++;
            System.out.println("[PASS] " + name);
        } finally {
            deleteRecursively(tempRoot);
        }
    }

    private void testResultsTableModelWithoutFabricatedMetadata() throws Exception {
        runTest("resultsTableModelWithoutFabricatedMetadata", temp -> {
            FileRecord same = new FileRecord("same.txt", HASH_A, 10, T0);
            FileRecord baseMod = new FileRecord("mod.txt", HASH_A, 10, T0);
            FileRecord currMod = new FileRecord("mod.txt", HASH_B, 14, T0);
            FileRecord added = new FileRecord("new.txt", HASH_B, 5, T0);
            FileRecord deleted = new FileRecord("del.txt", HASH_A, 8, T0);

            IntegrityReport report = new IntegrityReport(
                    List.of(
                            new IntegrityFinding("del.txt", IntegrityStatus.DELETED, deleted, null),
                            new IntegrityFinding("mod.txt", IntegrityStatus.MODIFIED, baseMod, currMod),
                            new IntegrityFinding("new.txt", IntegrityStatus.NEW, null, added),
                            new IntegrityFinding("same.txt", IntegrityStatus.UNCHANGED, same, same)),
                    Set.of("locked.txt"),
                    List.of(new ScanFailure("locked.txt", "Access denied", null)));

            ResultsTableModel model = new ResultsTableModel();
            model.setReport(report);

            assertEquals(6, model.getRowCount(), "4 findings + 1 unverified + 1 scan failure");
            assertEquals("DELETED", model.getValueAt(0, 0), "Row 0 status");
            assertEquals("", model.getValueAt(0, 3), "Deleted current SHA256 must stay empty");
            assertEquals("", model.getValueAt(0, 5), "Deleted current size must stay empty");

            assertEquals("NEW", model.getValueAt(2, 0), "Row 2 status");
            assertEquals("", model.getValueAt(2, 2), "New baseline SHA256 must stay empty");
            assertEquals("", model.getValueAt(2, 4), "New baseline size must stay empty");

            assertEquals("UNVERIFIED", model.getValueAt(4, 0), "Row 4 unverified");
            assertEquals("locked.txt", model.getValueAt(4, 1), "Row 4 path");
            assertEquals("SCAN_FAILURE", model.getValueAt(5, 0), "Row 5 scan failure");
        });
    }

    private void testControllerBaselineCreationLoadVerifyAndExport() throws Exception {
        runTest("controllerBaselineCreationLoadVerifyAndExport", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Path keep = Files.writeString(watched.resolve("keep.txt"), "same", StandardCharsets.UTF_8);
            Path mod = Files.writeString(watched.resolve("mod.txt"), "v1", StandardCharsets.UTF_8);
            Path del = Files.writeString(watched.resolve("del.txt"), "bye", StandardCharsets.UTF_8);
            Path baselinePath = temp.resolve("baseline.tgb");

            TraceGuardController controller = new TraceGuardController();
            BaselineCreationOutcome created = controller.createBaseline(watched, baselinePath);
            assertTrue(created.isCreated(), "Baseline should be created");
            assertEquals(3, created.baseline().size(), "3 files in baseline");

            Baseline loaded = controller.loadBaseline(baselinePath);
            assertEquals(3, loaded.size(), "Loaded baseline count");

            Files.writeString(mod, "v2", StandardCharsets.UTF_8);
            Files.delete(del);
            Files.writeString(watched.resolve("added.txt"), "hello", StandardCharsets.UTF_8);

            byte[] baselineBytesBefore = Files.readAllBytes(baselinePath);
            FileTime baselineMtimeBefore = Files.getLastModifiedTime(baselinePath);
            byte[] keepBytesBefore = Files.readAllBytes(keep);

            VerificationOutcome verify = controller.verifyIntegrity(watched, baselinePath);
            assertEquals(1, verify.report().count(IntegrityStatus.UNCHANGED), "1 unchanged");
            assertEquals(1, verify.report().count(IntegrityStatus.MODIFIED), "1 modified");
            assertEquals(1, verify.report().count(IntegrityStatus.NEW), "1 new");
            assertEquals(1, verify.report().count(IntegrityStatus.DELETED), "1 deleted");

            Path reportsDir = temp.resolve("gui-reports");
            Path txt = controller.exportTxtReport(reportsDir, verify.report(), verify.metadata());
            Path csv = controller.exportCsvReport(reportsDir, verify.report(), verify.metadata());
            assertTrue(Files.exists(txt), "TXT exported");
            assertTrue(Files.exists(csv), "CSV exported");
            assertContains(Files.readString(txt, StandardCharsets.UTF_8), "TraceGuard", "TXT header");
            assertContains(Files.readString(csv, StandardCharsets.UTF_8), "MODIFIED", "CSV finding");

            // Collision-safe second export with same metadata does not overwrite first
            Path txt2 = controller.exportTxtReport(reportsDir, verify.report(), verify.metadata());
            assertTrue(!txt.equals(txt2), "Second TXT export must use collision-safe name");
            assertTrue(Files.exists(txt) && Files.exists(txt2), "Both TXT exports preserved");

            assertTrue(Arrays.equals(baselineBytesBefore, Files.readAllBytes(baselinePath)), "Baseline untouched");
            assertEquals(baselineMtimeBefore, Files.getLastModifiedTime(baselinePath), "Baseline mtime untouched");
            assertTrue(Arrays.equals(keepBytesBefore, Files.readAllBytes(keep)), "Monitored file untouched");
        });
    }

    private void testControllerRefusesIncompleteScanOverwriteAndUnsafePaths() throws Exception {
        runTest("controllerRefusesIncompleteScanOverwriteAndUnsafePaths", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("ok.txt"), "ok", StandardCharsets.UTF_8);
            Path locked = Files.writeString(watched.resolve("locked.txt"), "secret", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            TraceGuardController controller = new TraceGuardController();
            assertThrows(IOException.class, () -> controller.createBaseline(watched, watched.resolve("inside.tgb")));
            assertTrue(controller.createBaseline(watched, baseline).isCreated(), "Clean baseline created");
            assertThrows(FileAlreadyExistsException.class, () -> controller.createBaseline(watched, baseline));

            Path corrupt = Files.writeString(temp.resolve("corrupt.tgb"), "not-a-baseline", StandardCharsets.UTF_8);
            assertThrows(IOException.class, () -> controller.loadBaseline(corrupt));

            try (FileChannel channel = FileChannel.open(locked, StandardOpenOption.READ, StandardOpenOption.WRITE);
                    FileLock lock = channel.lock()) {
                assertTrue(lock.isValid(), "Lock active");
                BaselineCreationOutcome aborted = controller.createBaseline(watched, temp.resolve("aborted.tgb"));
                if (!aborted.isCreated()) {
                    assertTrue(!Files.exists(temp.resolve("aborted.tgb")), "Incomplete baseline must not be written");
                    VerificationOutcome verify = controller.verifyIntegrity(watched, baseline);
                    assertEquals(0, verify.report().count(IntegrityStatus.DELETED), "Locked file not marked DELETED");
                    assertEquals(Set.of("locked.txt"), verify.report().getUnverifiedPaths(), "Locked file marked UNVERIFIED");
                } else {
                    skipped++;
                    System.out.println("[SKIP-SUBCHECK] Advisory lock allowed intra-process read");
                }
            }
        });
    }

    private void testSwingFrameAndWorkerOnEdt() throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            skipped++;
            System.out.println("[SKIP] swingFrameAndWorkerOnEdt (headless environment)");
            return;
        }

        runTest("swingFrameAndWorkerOnEdt", temp -> {
            Path watched = Files.createDirectory(temp.resolve("watched"));
            Files.writeString(watched.resolve("same.txt"), "same", StandardCharsets.UTF_8);
            Files.writeString(watched.resolve("edit.txt"), "before", StandardCharsets.UTF_8);
            Path baseline = temp.resolve("baseline.tgb");

            TraceGuardController controller = new TraceGuardController();
            controller.createBaseline(watched, baseline);
            Files.writeString(watched.resolve("edit.txt"), "after", StandardCharsets.UTF_8);
            Files.writeString(watched.resolve("added.txt"), "new", StandardCharsets.UTF_8);

            AtomicReference<TraceGuardFrame> frameRef = new AtomicReference<>();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    TraceGuardFrame frame = new TraceGuardFrame(controller);
                    frameRef.set(frame);
                    assertEquals("TraceGuard \u2014 File Integrity Monitor", frame.getTitle(), "Window title mismatch");
                    frame.setSelectedDirectory(watched);
                    frame.runLoadBaselineWorker(baseline);
                });

                waitUntilNotBusy(frameRef.get());

                SwingUtilities.invokeAndWait(() -> {
                    TraceGuardFrame frame = frameRef.get();
                    assertContains(frame.getActivityLogText(), "Loaded valid baseline", "Load log missing");
                    frame.runVerifyWorker(watched, baseline);
                });

                waitUntilNotBusy(frameRef.get());

                SwingUtilities.invokeAndWait(() -> {
                    TraceGuardFrame frame = frameRef.get();
                    assertEquals(3, frame.getResultsTableModel().getRowCount(), "Table should show 3 findings");
                    assertEquals("Changes detected", frame.getStatusText(), "Status badge after verification");
                    assertContains(frame.getActivityLogText(), "Integrity changes detected", "Verify log missing");
                });
            } finally {
                if (frameRef.get() != null) {
                    SwingUtilities.invokeAndWait(() -> frameRef.get().dispose());
                }
            }
        });
    }

    private static void waitUntilNotBusy(TraceGuardFrame frame) throws Exception {
        long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            boolean[] busy = new boolean[1];
            SwingUtilities.invokeAndWait(() -> busy[0] = frame.isBusy());
            if (!busy[0]) {
                return;
            }
            Thread.sleep(25L);
        }
        throw new AssertionError("Timed out waiting for SwingWorker to finish");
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

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run(Path tempDir) throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }
}
