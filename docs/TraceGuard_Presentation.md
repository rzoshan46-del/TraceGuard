# TraceGuard — File Integrity Monitor: Project Presentation (10 Slides)

---

## Slide 1: Project Title and Introduction

- **Title**: TraceGuard — File Integrity Monitor
- **Subtitle**: Cryptographic File Integrity Verification & Tamper Detection in Core Java 17
- **Presenter**: `[Student Name / Roll Number]` | `[Department of Computer Science]` | `[College Name]` | `[Academic Year]`
- **Overview**:
  - Lightweight desktop and CLI security utility built purely with Java 17 standard libraries.
  - Creates SHA-256 baselines of monitored directories and detects unauthorized modifications, additions, and deletions.
- **Suggested Visual / Diagram**: Title banner with the TraceGuard dark cybersecurity dashboard layout overview (`Core` + `CLI` + `Swing GUI` + `TXT/CSV Reports`).
- **Speaker Notes**: Introduce TraceGuard as a standalone File Integrity Monitoring (FIM) tool built without third-party frameworks. Highlight that it provides both a scriptable CLI (`com.traceguard.Main`) and a Swing desktop interface (`com.traceguard.gui.TraceGuardApp`).

---

## Slide 2: Problem Statement

- **Core Problem**: Configuration files, source code, logs, and academic/project directories can be altered, added, or deleted silently due to malware, misconfiguration, or unauthorized access.
- **Limitations of Simple Checks**:
  - Timestamps (`lastModified`) and file sizes alone can be spoofed or remain unchanged when bytes are replaced.
  - Naive scanners load entire files into memory (`OutOfMemoryError` on large files) or follow symbolic links out of the monitored tree.
  - Naive comparators treat unreadable/locked files as `DELETED`, producing false alerts.
- **Suggested Visual / Diagram**: Comparison diagram showing why timestamp/size checks fail vs. SHA-256 content hashing, and why an unreadable file should be `UNVERIFIED` rather than `DELETED`.
- **Speaker Notes**: Emphasize two real engineering pitfalls TraceGuard solves: streaming large files safely and distinguishing scan errors (`ScanFailure` -> `UNVERIFIED`) from genuine file deletions (`DELETED`).

---

## Slide 3: Objectives

- Compute deterministic **SHA-256** cryptographic digests using bounded buffered streaming (`64 KiB` buffer).
- Traverse directory trees safely with **Java NIO** without following symbolic links.
- Persist **versioned, integrity-checked** baselines (`TRACEGUARD_BASELINE` v1) with overwrite protection.
- Accurately classify every file as `UNCHANGED`, `MODIFIED`, `NEW`, `DELETED`, or `UNVERIFIED`.
- Provide both a testable **CLI** with documented exit codes (`0`–`6`) and a responsive **Java Swing GUI** using `SwingWorker`.
- Export **TXT** and RFC 4180 **CSV** reports without modifying monitored files or baselines.
- **Suggested Visual / Diagram**: Six-item objective checklist mapping each goal to its TraceGuard package (`core`, `cli`, `report`, `gui`).
- **Speaker Notes**: Walk through each objective briefly and note the constraint of using Java 17 standard libraries only.

---

## Slide 4: Proposed Solution

- **Two-Phase Integrity Workflow**:
  1. **Baseline Initialization**: Recursively scan regular files, hash each file via `FileHasher`, reject incomplete scans, and save an atomic `.tgb` baseline outside the monitored directory.
  2. **Integrity Verification**: Load and validate the baseline, rescan the directory, classify differences via `IntegrityChecker`, and optionally export TXT/CSV reports.
- **Safety Guarantees**:
  - Never silently overwrites existing baselines or reports (`FileAlreadyExistsException` / `CREATE_NEW`).
  - Rejects baselines or report output directories located inside the monitored directory.
  - Never modifies monitored files during verification.
- **Suggested Visual / Diagram**: Two-step horizontal flow diagram: `init` (Scan -> Validate -> Save `.tgb`) and `verify` (Load `.tgb` -> Rescan -> Compare -> Report).
- **Speaker Notes**: Explain how separating baseline creation from verification ensures read-only verification and clear tamper/change detection.

---

## Slide 5: Technology Stack

- **Language & Runtime**: Java 17 (`--release 17 -Xlint:all -Werror -encoding UTF-8`)
- **Cryptography**: `java.security.MessageDigest` (`SHA-256`), `java.util.HexFormat`
- **Filesystem & I/O**: `java.nio.file` (`Files.walkFileTree`, `SimpleFileVisitor`, `BasicFileAttributes`, `LinkOption.NOFOLLOW_LINKS`, `StandardOpenOption.CREATE_NEW`)
- **Desktop GUI**: `javax.swing` (`JFrame`, `JTable`, `AbstractTableModel`, `JFileChooser`, `SwingWorker`) & `java.awt`
- **Testing**: Self-contained Java 17 test suites using `java -ea` and temporary directories (zero external dependencies)
- **Suggested Visual / Diagram**: Layered technology stack card diagram showing Java 17 standard APIs powering each layer.
- **Speaker Notes**: Point out that zero external JARs, Maven, or Gradle are needed; everything compiles and runs with standard `javac` and `java`.

---

## Slide 6: System Architecture

- **Four Cleanly Separated Packages**:
  - `com.traceguard.core`: `FileRecord`, `IntegrityStatus`, `FileHasher`, `FileScanner`, `ScanResult`, `ScanFailure`, `Baseline`, `BaselineManager`, `BaselineException`, `IntegrityChecker`, `IntegrityReport`, `IntegrityFinding`.
  - `com.traceguard.cli`: `Main`, `TraceGuardCli`, `ExitCode`.
  - `com.traceguard.report`: `TxtReportWriter`, `CsvReportWriter`, `ReportExporter`, `ReportExportResult`, `ReportMetadata`.
  - `com.traceguard.gui`: `TraceGuardApp`, `TraceGuardFrame`, `TraceGuardController`, `DashboardPanel`, `ResultsTableModel`, `TraceGuardTheme`.
- **Key Design Principle**: Both CLI and GUI reuse the exact same Core and Report engines—no duplicated hashing or comparison logic.
- **Suggested Visual / Diagram**: Mermaid component/layered architecture diagram from `docs/ARCHITECTURE.md`.
- **Speaker Notes**: Highlight separation of concerns: `TraceGuardController` bridges Swing `SwingWorker` threads and core classes cleanly.

---

## Slide 7: Core Functionality and Working

- **`FileHasher`**: Opens `Files.newInputStream` after verifying regular file (not symlink/directory) and streams in `64 KiB` chunks into `MessageDigest`.
- **`FileScanner`**: Walks tree with empty `FileVisitOption` set; skips symlink directories/files; captures `IOException` per-file/per-directory into `ScanFailure` rather than crashing or dropping paths.
- **`BaselineManager`**: Stores `TRACEGUARD_BASELINE\t1`, `CREATED_AT`, `ENTRY_COUNT`, percent-encoded `RECORD` lines, and a SHA-256 `DIGEST` trailer; validates UTF-8 strictly (`CodingErrorAction.REPORT`) and caps size at `64 MiB`.
- **`IntegrityChecker`**: Compares baseline `TreeMap` vs. current scan using `ScanResult.isPathAffectedByFailure(path)` so unreadable subtrees become `UNVERIFIED`, not `DELETED`.
- **Suggested Visual / Diagram**: Decision tree showing how each baseline path transitions to `UNCHANGED`, `MODIFIED`, `UNVERIFIED`, or `DELETED`, and extra scanned paths become `NEW`.
- **Speaker Notes**: Walk through the `ScanResult.isPathAffectedByFailure` check—if directory `secret/` fails to open, `secret/file.txt` is marked `UNVERIFIED`, never `DELETED`.

---

## Slide 8: CLI, GUI, and Report Generation

- **CLI (`com.traceguard.Main`)**:
  - `init <directory> <baseline-file>`
  - `verify <directory> <baseline-file> [--report <output-directory>]`
  - `help`
  - Documented exit codes `0` (`SUCCESS`) to `6` (`REPORT_ERROR`).
- **Swing GUI (`com.traceguard.gui.TraceGuardApp`)**:
  - Dark cybersecurity theme, 6 KPI summary cards, `JFileChooser` controls, `JTable` findings view, activity log, and non-blocking `SwingWorker` execution.
- **TXT & CSV Reports**:
  - UTF-8 human-readable TXT summary + RFC 4180 escaped CSV (`record_type`, `status`, `relative_path`, baseline/current SHA-256 & sizes, `details`), collision-safe filenames (`traceguard-report-yyyyMMdd-HHmmss-SSS[.txt|.csv]`).
- **Suggested Visual / Diagram**: Split visual showing CLI terminal output on the left and the Swing GUI layout + sample CSV/TXT snippets on the right.
- **Speaker Notes**: Note how `TraceGuardCli.run(String[])` returns an integer exit code without calling `System.exit` directly, making CLI integration testing clean.

---

## Slide 9: Testing, Security, and Limitations

- **Compilation**: `javac --release 17 -Xlint:all -Werror -encoding UTF-8` — zero warnings.
- **Automated Test Results**:
  - Core: `11 passed, 1 skipped, 0 failed`
  - CLI: `11 passed, 0 skipped, 0 failed`
  - Reporting: `9 passed, 0 skipped, 0 failed`
  - Security: `7 passed, 1 skipped, 0 failed`
  - GUI: `4 passed, 0 skipped, 0 failed`
  - **Total**: `42 passed, 2 skipped, 0 failed`
- **Security & Limitations (Honest Scope)**:
  - Baseline SHA-256 `DIGEST` detects accidental corruption, **not** an attacker with write access who rewrites both records and digest.
  - Java 17 `Files.newInputStream` lacks `O_NOFOLLOW`, leaving a narrow TOCTOU window after `isSymbolicLink`.
  - Symlink tests skipped on non-elevated Windows; GUI tested programmatically on EDT, awaiting manual visual screenshot capture.
- **Suggested Visual / Diagram**: Test summary bar/table + security boundaries callout box.
- **Speaker Notes**: Be transparent during viva: distinguish integrity detection from cryptographic authentication (HMAC/signatures), and explain why symlink tests skipped on Windows.

---

## Slide 10: Conclusion and Future Scope

- **Conclusion**:
  - TraceGuard delivers a complete, verified Java 17 File Integrity Monitor across Core, CLI, TXT/CSV Reporting, Security hardening, and Swing GUI layers using zero external dependencies.
- **Future Enhancements** (not yet implemented):
  - HMAC-SHA256 or asymmetric digital signatures to authenticate baseline files against privileged tampering.
  - Scheduled/background directory monitoring (`WatchService`) and real-time alerting.
  - Inclusion/exclusion glob filters (e.g., ignoring temporary build files).
  - Externalized configuration profiles and dark/light theme toggle.
- **Suggested Visual / Diagram**: Summary timeline showing Phases 3–8 completed on the left and Phase 9+ future roadmap on the right.
- **Speaker Notes**: Conclude by summarizing what is built and verified today, and clearly separating future enhancements from the implemented project.
