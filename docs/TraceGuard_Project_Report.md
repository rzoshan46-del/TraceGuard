# TraceGuard — File Integrity Monitor

---

## 1. Title Page

**PROJECT TITLE:** TraceGuard — File Integrity Monitor  
**SUBTITLE:** A Java 17 Cryptographic File Integrity Verification and Reporting System  

**Submitted in partial fulfillment of the requirements for the award of the degree of**  
**Bachelor of Technology (B.Tech) in `[Department Name]`**  

**Submitted by:**  
`[Student Name]`  
Roll No.: `[Roll Number]`  

**Under the Guidance of:**  
`[Project Guide Name]`  
`[Designation, Department Name]`  

**Institution:**  
`[College / University Name]`  
`[City, State]`  

**Academic Year:** `[Academic Year, e.g., 2026–2027]`  

---

## 2. Certificate

> **BONAFIDE CERTIFICATE** *(Editable Placeholder)*
>
> This is to certify that the project report entitled **"TraceGuard — File Integrity Monitor"** is a bonafide record of the work carried out by **`[Student Name]` (`[Roll Number]`)** in partial fulfillment of the requirements for the award of the degree of **Bachelor of Technology in `[Department Name]`** at **`[College / University Name]`** during the academic year **`[Academic Year]`**, under my supervision and guidance.
>
> **Project Guide:** `[Project Guide Name]` &nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp; **Head of Department:** `[HOD Name]`  
> Signature: ________________________ &nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp; Signature: ________________________  
> Date: `[Date]` &nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp; Date: `[Date]`

---

## 3. Declaration

> **STUDENT DECLARATION** *(Editable Placeholder)*
>
> I, **`[Student Name]` (`[Roll Number]`)**, hereby declare that the project work entitled **"TraceGuard — File Integrity Monitor"** submitted to **`[College / University Name]`** is an original work carried out by me under the guidance of **`[Project Guide Name]`**. All source code, architecture, documentation, and test results described in this report correspond directly to the implemented Java 17 codebase. This work has not been submitted elsewhere for the award of any other degree or diploma.
>
> **Signature of Student:** ________________________  
> **Name:** `[Student Name]` (`[Roll Number]`)  
> **Date:** `[Date]`

---

## 4. Acknowledgement

> **ACKNOWLEDGEMENT** *(Editable Placeholder)*
>
> I express my sincere gratitude to **`[Project Guide Name]`**, `[Designation]`, `[Department Name]`, for valuable guidance, feedback, and encouragement throughout this project. I also thank **`[HOD Name]`**, Head of `[Department Name]`, and the faculty members of **`[College / University Name]`** for providing the academic environment and resources required to complete this work. Finally, I thank my peers and family for their continuous support.

---

## 5. Abstract

TraceGuard is a File Integrity Monitoring (FIM) application built entirely using **Java 17** and standard Java libraries without external frameworks or third-party dependencies. It enables users to establish a trusted cryptographic baseline of regular files inside a monitored directory and subsequently verify directory integrity against that baseline. Using buffered streaming SHA-256 hashing (`MessageDigest` and `HexFormat`) and Java NIO directory traversal (`Files.walkFileTree`) without following symbolic links, TraceGuard classifies verified files into `UNCHANGED`, `MODIFIED`, `NEW`, and `DELETED`, while isolating unreadable or locked paths as `UNVERIFIED` so scan errors are never misreported as deletions.

Baselines are persisted in a versioned, UTF-8 percent-encoded, integrity-checked format (`TRACEGUARD_BASELINE` v1) with strict corruption validation and overwrite protection. TraceGuard exposes its functionality through both a scriptable Command-Line Interface (`com.traceguard.Main`) with centralized exit codes (`0`–`6`) and a dark-themed Java Swing desktop interface (`com.traceguard.gui.TraceGuardApp`) powered by `SwingWorker` background threads, alongside UTF-8 plain-text (TXT) and RFC 4180 CSV report exports. Five self-contained test suites compiled cleanly with `javac --release 17 -Xlint:all -Werror` and executed `42` passing tests (`2` skipped symlink tests due to Windows non-elevated privilege constraints, `0` failures).

---

## 6. Table of Contents

1. Title Page
2. Certificate
3. Declaration
4. Acknowledgement
5. Abstract
6. Table of Contents
7. Introduction
8. Problem Statement
9. Objectives
10. Existing System and Its Limitations
11. Proposed System
12. Scope of the Project
13. Technology Stack and Tools
14. System Architecture
15. Module Descriptions
16. Detailed Working Methodology
17. SHA-256 File Integrity Verification
18. Baseline Creation and Verification Process
19. File Status Classification
20. CLI Implementation
21. Java Swing GUI Implementation
22. TXT and CSV Report Generation
23. Security Considerations and Limitations
24. Testing Methodology
25. Test Results
26. Installation and Execution Instructions
27. Sample Usage and Expected Output
28. Advantages
29. Limitations
30. Future Enhancements
31. Conclusion
32. References

---

## 7. Introduction

Maintaining the integrity of configuration files, source code repositories, application binaries, and sensitive project directories is a foundational requirement in computer security and systems administration. Accidental corruption, unauthorized edits, malware injection, or unrecorded file deletions often go unnoticed until a system fails or a security breach occurs.

**TraceGuard — File Integrity Monitor** addresses this need as a lightweight, self-contained Core Java 17 desktop and CLI application. By capturing a cryptographic SHA-256 baseline snapshot of a directory and comparing subsequent scans against that baseline, TraceGuard provides deterministic visibility into exactly which files remained unchanged, were modified, were newly created, were deleted, or could not be verified due to I/O or permission errors.

---

## 8. Problem Statement

Conventional manual inspection or basic metadata checks (such as comparing file sizes or `lastModified` timestamps) cannot reliably detect tampering:
- File timestamps can be preserved or altered without changing content, and byte-for-byte replacements can preserve the exact file length.
- Naive hashing utilities often read entire files into memory (`Files.readAllBytes`), causing `OutOfMemoryError` on large files.
- Naive recursive scanners may follow symbolic links outside the monitored directory or crash on a single locked/unreadable file.
- Many simple comparison scripts treat any file missing from a failed scan as `DELETED`, generating false-positive deletion alerts when permissions or file locks prevent reading.
- Overwriting baselines or exported reports silently destroys audit history.

TraceGuard is designed to solve these problems cleanly using standard Java 17 APIs.

---

## 9. Objectives

1. Compute deterministic lowercase hexadecimal **SHA-256** digests via bounded buffered streaming (`FileHasher`).
2. Recursively scan regular files using **Java NIO** without following symbolic links (`FileScanner`).
3. Persist and validate **versioned baselines** with strict corruption checks and non-overwrite defaults (`BaselineManager`).
4. Accurately classify files into `UNCHANGED`, `MODIFIED`, `NEW`, `DELETED`, and `UNVERIFIED` (`IntegrityChecker`).
5. Provide a testable **Command-Line Interface** with documented exit codes (`0`–`6`) (`TraceGuardCli`).
6. Provide a responsive **Java Swing GUI** using `SwingWorker` so long-running scans never block the Event Dispatch Thread (`TraceGuardFrame`).
7. Export human-readable **TXT** and RFC 4180 **CSV** verification reports safely (`TxtReportWriter`, `CsvReportWriter`, `ReportExporter`).

---

## 10. Existing System and Its Limitations

| Existing Approach | Limitations |
|---|---|
| Manual file size / timestamp comparison | Cannot detect same-size byte modifications; timestamps are unreliable across copies or edits. |
| Ad-hoc shell scripts (`sha256sum` / `Get-FileHash`) | Lack structured baseline versioning, percent-encoded paths, partial-scan isolation (`UNVERIFIED`), and unified GUI/CSV reporting. |
| Enterprise FIM agents (OSSEC, Tripwire, Aide) | Require daemon installation, administrative setup, platform-specific packages, or complex configuration unsuitable for a lightweight portable Core Java desktop utility. |

---

## 11. Proposed System

TraceGuard provides a self-contained, zero-dependency Java 17 application organized into four cohesive packages (`core`, `cli`, `report`, `gui`):
- **Non-destructive verification**: Neither `verify` in the CLI nor `Verify Integrity` in the GUI modifies monitored files or the baseline.
- **Explicit failure isolation**: Unreadable files or directories are captured in `ScanFailure` objects and surfaced as `UNVERIFIED` rather than `DELETED`.
- **Overwrite safety**: Creating a baseline or exporting reports never silently overwrites existing files.
- **Containment enforcement**: Baselines and report output directories inside (or equal to) the monitored directory are rejected to prevent self-polluting scans.

---

## 12. Scope of the Project

**In Scope:**
- Local filesystem monitoring of regular files beneath a user-selected root directory.
- On-demand baseline initialization, baseline validation, integrity verification, CLI automation, Swing desktop operation, and TXT/CSV report export.

**Out of Scope (for the current version):**
- Real-time kernel/filesystem event daemon monitoring (`WatchService` background service).
- Networked client-server telemetry or database storage.
- Keyed cryptographic authentication (HMAC or PKI digital signatures) for baseline files.

---

## 13. Technology Stack and Tools

- **Programming Language**: Java 17 (Temurin OpenJDK `17.0.21.1`)
- **Compiler & Flags**: `javac --release 17 -Xlint:all -Werror -encoding UTF-8`
- **Core Standard APIs**:
  - `java.security.MessageDigest` (`SHA-256`) and `java.util.HexFormat`
  - `java.nio.file.*` (`Files.walkFileTree`, `SimpleFileVisitor`, `BasicFileAttributes`, `LinkOption.NOFOLLOW_LINKS`, `StandardOpenOption.CREATE_NEW`, `SeekableByteChannel`, `FileChannel`, `FileLock`)
  - `java.nio.charset.StandardCharsets` with `CodingErrorAction.REPORT`
  - `java.util.TreeMap`, `java.util.EnumMap`, `java.util.TreeSet`, `java.util.ArrayList`
- **Desktop GUI APIs**: `javax.swing.*` (`JFrame`, `JTable`, `AbstractTableModel`, `DefaultTableCellRenderer`, `JFileChooser`, `JProgressBar`, `JSplitPane`, `SwingWorker`, `SwingUtilities`) and `java.awt.*`
- **External Dependencies / Build Tools**: None (pure JDK 17 compilation and self-contained test runners).

---

## 14. System Architecture

TraceGuard separates domain logic (`com.traceguard.core`) and report formatting (`com.traceguard.report`) from presentation layers (`com.traceguard.cli` and `com.traceguard.gui`). Detailed Mermaid architecture, class, sequence, and workflow diagrams are maintained in [ARCHITECTURE.md](ARCHITECTURE.md).

```text
+-----------------------------------+     +-----------------------------------+
|  CLI Entry (com.traceguard.Main)  |     | GUI Entry (com.traceguard.gui)    |
|  TraceGuardCli + ExitCode         |     | TraceGuardFrame + SwingWorker     |
+-----------------+-----------------+     +-----------------+-----------------+
                  |                                         |
                  v                                         v
         +--------+-----------------------------------------+--------+
         |                  TraceGuardController (GUI)               |
         +--------+------------------------+-------------------------+
                  |                        |
                  v                        v
+-----------------+----------+   +---------+-------------------------+
|    com.traceguard.core     |   |       com.traceguard.report       |
| FileHasher, FileScanner,   |-->| ReportMetadata, TxtReportWriter,  |
| BaselineManager,           |   | CsvReportWriter, ReportExporter   |
| IntegrityChecker           |   +-----------------------------------+
+----------------------------+
```

---

## 15. Module Descriptions

1. **`com.traceguard.core`**
   - `FileRecord`: Immutable file descriptor validating normalized relative paths (`/` separators, no `..`, no drive prefix, no control characters), 64-character lowercase hex SHA-256 hash, non-negative `sizeBytes`, and non-null `Instant lastModified`.
   - `IntegrityStatus`: Enum defining `UNCHANGED`, `MODIFIED`, `NEW`, and `DELETED`.
   - `FileHasher`: Computes SHA-256 digests with a configurable positive stream buffer (default `65536` bytes), rejecting missing paths, directories, and symbolic links.
   - `FileScanner`, `ScanResult`, `ScanFailure`: Traverses directories via `Files.walkFileTree` (`EnumSet.noneOf(FileVisitOption.class)`), records regular files as `FileRecord` entries in a `TreeMap`, and records unreadable files or subdirectories as `ScanFailure` entries.
   - `Baseline`, `BaselineManager`, `BaselineException`: Manages persistence and strict validation of `TRACEGUARD_BASELINE` v1 snapshots.
   - `IntegrityChecker`, `IntegrityReport`, `IntegrityFinding`: Compares `Baseline` against `ScanResult`, grouping findings by path and `IntegrityStatus` and tracking `unverifiedPaths`.
2. **`com.traceguard.cli` & `com.traceguard.Main`**
   - `Main`: Invokes `new TraceGuardCli().run(args)` and exits via `System.exit`.
   - `ExitCode`: Central enum documenting exit codes `0`–`6`.
   - `TraceGuardCli`: Executes `init`, `verify` (with optional `--report`), and `help`.
3. **`com.traceguard.report`**
   - `ReportMetadata`: Holds `generatedAt`, `monitoredDirectory`, and optional `baselineFile`.
   - `TxtReportWriter`: Formats and writes structured plain-text UTF-8 reports.
   - `CsvReportWriter`: Formats and writes RFC 4180 CSV reports with `escapeField`.
   - `ReportExporter` & `ReportExportResult`: Generates collision-safe `.txt` and `.csv` pairs in a validated output directory.
4. **`com.traceguard.gui`**
   - `TraceGuardApp`: Configures the cross-platform Look & Feel and launches `TraceGuardFrame` on the Swing EDT.
   - `TraceGuardFrame`: Main window containing header, `DashboardPanel`, controls, `JTable` (`ResultsTableModel`), activity log, and `SwingWorker` tasks.
   - `TraceGuardController`: Coordinates baseline creation, loading, verification, and TXT/CSV export without UI dependencies.
   - `TraceGuardTheme`: Centralizes dark navy/charcoal colors, typography, and button styling.

---

## 16. Detailed Working Methodology

1. **Initialization (`init` / Create Baseline)**:
   - The user selects a monitored directory and a destination baseline path outside the monitored directory.
   - `FileScanner` traverses regular files and hashes each file sequentially using `FileHasher`.
   - If any `ScanFailure` occurred, baseline creation is aborted so an incomplete baseline is never saved.
   - Otherwise, `BaselineManager.save` writes records sorted by `relativePath` to a temporary file in the target's parent directory and moves it atomically into place.
2. **Verification (`verify` / Verify Integrity)**:
   - `BaselineManager.load` reads and validates the baseline file.
   - `FileScanner.scan` computes fresh SHA-256 digests of the current directory without modifying files or following symlinks.
   - `IntegrityChecker.check` compares baseline records against current records and isolates failure-affected paths into `unverifiedPaths`.
   - Results are displayed in the CLI summary or GUI dashboard/table and optionally exported to TXT and CSV reports.

---

## 17. SHA-256 File Integrity Verification

`FileHasher.hashFile(Path)` uses Java's `MessageDigest.getInstance("SHA-256")`:
- Before opening the stream, it verifies existence (`LinkOption.NOFOLLOW_LINKS`), rejects symbolic links (`Files.isSymbolicLink`), rejects directories, and requires `Files.isRegularFile`.
- Inside `try (InputStream input = Files.newInputStream(filePath))`, it reads into a `64 KiB` (`byte[65536]`) buffer and feeds bytes incrementally into `digest.update(buffer, 0, bytesRead)`.
- Finally, `HexFormat.of().formatHex(digest.digest())` formats the 32-byte digest into a 64-character lowercase hexadecimal string.
- Even a 0-byte empty file hashes deterministically to `e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855`.

---

## 18. Baseline Creation and Verification Process

`BaselineManager` persists baselines in a versioned, tab-delimited UTF-8 format (`TRACEGUARD_BASELINE\t1`):

```text
TRACEGUARD_BASELINE	1
CREATED_AT	2026-12-08T14:30:00Z
ENTRY_COUNT	2
RECORD	docs%2Fmy%20notes.txt	<64-char sha256>	128	2026-12-08T14:29:50Z
RECORD	src%2FMain.java	<64-char sha256>	512	2026-12-08T14:29:55Z
DIGEST	<64-char sha256 of all preceding lines>
```

**Validation checks performed by `BaselineManager.load`:**
1. Target must exist, must not be a symbolic link, must be a regular file, and must not exceed `64 MiB` (`MAX_BASELINE_FILE_BYTES`).
2. File bytes are decoded strictly with `CodingErrorAction.REPORT` (rejecting invalid UTF-8 sequences with `BaselineException`).
3. Header must match `TRACEGUARD_BASELINE\t1`, followed by valid `CREATED_AT` (`Instant`) and non-negative `ENTRY_COUNT`.
4. Each `RECORD` line must decode valid UTF-8 percent-encoded paths, a valid `FileRecord`, and no duplicate relative paths.
5. A `DIGEST` trailer must be present, match the computed SHA-256 of all preceding lines, have no trailing content after it, and match `ENTRY_COUNT`.

---

## 19. File Status Classification

`IntegrityChecker.check(Baseline, ScanResult)` evaluates every path as follows:

| Status | Condition |
|---|---|
| `UNCHANGED` | Path exists in both baseline and current scan, and `baseline.sha256Hash.equals(current.sha256Hash)`. |
| `MODIFIED` | Path exists in both baseline and current scan, and their SHA-256 digests differ. |
| `NEW` | Path exists in current scan (`ScanResult.records`) and is absent from baseline. |
| `DELETED` | Path exists in baseline, is absent from `ScanResult.records`, and `ScanResult.isPathAffectedByFailure(path)` is `false`. |
| `UNVERIFIED` | Path exists in baseline, is absent from `ScanResult.records`, and either the path itself or an ancestor directory (`path.startsWith(failedPath + "/")`) appears in `ScanResult.failures`. |

---

## 20. CLI Implementation

`TraceGuardCli` provides three commands routed from `com.traceguard.Main`:
- `traceguard init <directory> <baseline-file>`
- `traceguard verify <directory> <baseline-file> [--report <output-directory>]`
- `traceguard help` (also `--help`, `-h`)

Exit codes are centrally defined in `com.traceguard.cli.ExitCode`:
- `0` (`SUCCESS`): Completed with no integrity changes.
- `1` (`INTEGRITY_CHANGES`): Verification completed and `MODIFIED`, `NEW`, or `DELETED` files were found.
- `2` (`INVALID_ARGUMENTS`): Invalid command, missing/extra arguments, invalid path, or baseline/report path inside monitored directory.
- `3` (`BASELINE_ERROR`): Missing baseline, existing baseline overwrite refusal, corrupted baseline (`BaselineException`), or read/write error.
- `4` (`INCOMPLETE_SCAN`): Scan failure or `UNVERIFIED` paths detected (takes precedence over `1` and `0` so partial scans never masquerade as complete verification).
- `5` (`INTERNAL_ERROR`): Unexpected runtime error.
- `6` (`REPORT_ERROR`): Failure while exporting TXT/CSV reports.

Separating `TraceGuardCli.run(String[])` (returning `int`) from `Main.main` (calling `System.exit`) allows full in-process CLI testing.

---

## 21. Java Swing GUI Implementation

`TraceGuardApp` launches `TraceGuardFrame` on the Swing Event Dispatch Thread (`SwingUtilities.invokeLater`).
- **Theme**: Dark navy/charcoal palette (`TraceGuardTheme`: `#0F141C` window, `#161E29` surfaces, `#1C2533` cards, `#3B82F6` primary accent) using the cross-platform Swing Look & Feel for consistent rendering.
- **DashboardPanel**: Six cards (`TOTAL FILES`, `UNCHANGED`, `MODIFIED`, `NEW`, `DELETED`, `UNVERIFIED`) arranged in a responsive `GridLayout(1, 6, 10, 0)`.
- **ResultsTableModel**: Backs a `JTable` with columns `Status`, `Relative File Path`, `Baseline SHA-256`, `Current SHA-256`, `Baseline Size`, and `Current Size`, leaving unavailable metadata empty and rendering `UNVERIFIED` and `SCAN_FAILURE` entries with tooltips.
- **Concurrency (`SwingWorker`)**: `runCreateBaselineWorker`, `runLoadBaselineWorker`, `runVerifyWorker`, and `runExportWorker` run I/O off the EDT, show an indeterminate `JProgressBar`, disable conflicting buttons while busy, and update Swing components exclusively on the EDT in `done()`.

---

## 22. TXT and CSV Report Generation

- **TXT (`TxtReportWriter`)**: Produces a structured UTF-8 report containing application name (`TraceGuard`), UTC timestamp, monitored directory, baseline path (or `N/A`), overall result, incomplete-scan warning when applicable, summary counts, findings list, and scan failure details.
- **CSV (`CsvReportWriter`)**: Produces UTF-8 RFC 4180 CSV (`\r\n` line endings, full quoting/doubling of `,`, `"`, `\r`, `\n`) with 10 fixed columns:
  `record_type,status,relative_path,baseline_sha256,baseline_size_bytes,baseline_last_modified,current_sha256,current_size_bytes,current_last_modified,details`
- **Export Safety (`ReportExporter` / `TraceGuardController`)**: Formats before creating directories, allocates collision-safe `traceguard-report-yyyyMMdd-HHmmss-SSS[.txt|.csv]` names (with `-1`, `-2`, ... disambiguation), writes with `StandardOpenOption.CREATE_NEW`, cleans up partial `.txt` files if `.csv` creation fails, and rejects output directories inside the monitored directory.

---

## 23. Security Considerations and Limitations

1. **Baseline Digest Is Integrity-Only, Not Authentication**: The SHA-256 `DIGEST` trailer detects accidental file corruption, truncation, and naive manual edits. However, it is **not** a keyed HMAC or digital signature; anyone with write permission to the baseline file can alter records and recompute a valid `DIGEST`.
2. **Java 17 Symlink TOCTOU Window**: `FileScanner` and `FileHasher` verify `Files.isSymbolicLink` / `LinkOption.NOFOLLOW_LINKS` prior to reading, but Java 17's `Files.newInputStream(Path)` does not accept `LinkOption.NOFOLLOW_LINKS`, leaving a narrow TOCTOU window between the symlink check and opening the stream.
3. **Windows Symlink Privilege Restriction**: Non-elevated Windows accounts cannot execute `Files.createSymbolicLink` without Developer Mode or Administrator privileges, causing the two live symlink creation tests to skip on standard Windows sessions.
4. **CSV Metadata for `UNVERIFIED` Paths**: Because `IntegrityReport` tracks `unverifiedPaths` as a `Set<String>`, CSV `UNVERIFIED` rows leave baseline metadata columns empty rather than fabricating values.

---

## 24. Testing Methodology

All testing uses self-contained Java 17 test classes executed with assertions enabled (`java -ea`) over isolated temporary directories (`Files.createTempDirectory`) that are deleted in `finally` blocks:
- Unit and integration tests cover known NIST SHA-256 vectors, path validation, large-file streaming, corrupted baselines, Windows file locking (`FileChannel.lock()`), CLI exit codes, RFC 4180 CSV escaping, security edge cases (malformed UTF-8 bytes, 65 MiB sparse oversized baseline, path traversal), and programmatic Swing EDT / `SwingWorker` execution.

---

## 25. Test Results

Compiled with `javac --release 17 -Xlint:all -Werror -encoding UTF-8` (zero warnings) and executed cleanly:

| Test Suite | Passed | Skipped | Failed |
|---|---:|---:|---:|
| `com.traceguard.core.TraceGuardCoreTest` | 11 | 1 | 0 |
| `com.traceguard.cli.TraceGuardCliTest` | 11 | 0 | 0 |
| `com.traceguard.report.TraceGuardReportTest` | 9 | 0 | 0 |
| `com.traceguard.security.TraceGuardSecurityTest` | 7 | 1 | 0 |
| `com.traceguard.gui.TraceGuardGuiTest` | 4 | 0 | 0 |
| **Total** | **42** | **2** | **0** |

*Limitation*: `TraceGuardGuiTest` verified `TraceGuardFrame` and `SwingWorker` behavior programmatically on the Swing EDT, but an interactive visual inspection of the rendered desktop window and modal `JFileChooser`/`JOptionPane` dialogs was not performed automatically.

---

## 26. Installation and Execution Instructions

See [README.md](../README.md) for full Windows PowerShell commands. In summary:

```powershell
# Compile main & test classes
New-Item -ItemType Directory -Force -Path out\main, out\test | Out-Null
javac --release 17 -Xlint:all -Werror -encoding UTF-8 -d out\main src\main\java\com\traceguard\Main.java src\main\java\com\traceguard\cli\*.java src\main\java\com\traceguard\core\*.java src\main\java\com\traceguard\report\*.java src\main\java\com\traceguard\gui\*.java

# Launch GUI
java -cp out\main com.traceguard.gui.TraceGuardApp

# Run CLI
java -cp out\main com.traceguard.Main help
```

---

## 27. Sample Usage and Expected Output

Observed CLI output from running `verify` with `--report` after modifying `config,prod.txt`, adding `extra, new.txt`, and deleting `old.txt` (`keep.txt` unchanged):

```text
TraceGuard Verification Report
  Monitored directory : C:\...\watched
  Baseline file       : C:\...\baseline.tgb
Summary:
  UNCHANGED     : 1
  MODIFIED      : 1
  NEW           : 1
  DELETED       : 1
  UNVERIFIED    : 0
  SCAN FAILURES : 0
Affected Paths:
  [MODIFIED] config,prod.txt
  [NEW] extra, new.txt
  [DELETED] old.txt
Result: Integrity changes detected.
Exported Reports:
  TXT : C:\...\reports\traceguard-report-20261208-143752-522.txt
  CSV : C:\...\reports\traceguard-report-20261208-143752-522.csv
```

Exit code returned: `1` (`INTEGRITY_CHANGES`).

---

## 28. Advantages

- Zero external dependencies or database setup; runs on any standard Java 17 runtime.
- Constant-memory streaming SHA-256 hashing scales safely to large files.
- Eliminates false `DELETED` alerts on locked or inaccessible files via `UNVERIFIED` isolation.
- Dual CLI + non-blocking Swing GUI workflows built on one shared core engine.
- Non-overwrite protection for baselines and exported reports, with RFC 4180 CSV escaping.

---

## 29. Limitations

- No cryptographic authentication (HMAC/digital signature) on baseline files against privileged attackers.
- On-demand scanning only (no background real-time filesystem watcher).
- Narrow Java 17 TOCTOU window between symlink verification and `Files.newInputStream`.
- Live symlink tests require elevated/Developer Mode privileges on Windows; interactive GUI layout requires manual visual confirmation.

---

## 30. Future Enhancements

*(Proposed future work; not implemented in the current version.)*
1. Add HMAC-SHA256 or asymmetric signature verification for baseline authentication.
2. Add optional `java.nio.file.WatchService` real-time monitoring mode.
3. Support user-configurable glob ignore patterns (e.g., excluding `.git` or temporary build folders).
4. Package the application into a standalone executable bundle using `jpackage`.

---

## 31. Conclusion

TraceGuard demonstrates how Core Java 17 libraries (`java.nio.file`, `MessageDigest`, `HexFormat`, and `javax.swing`) can be combined into a clean, security-conscious File Integrity Monitoring tool. Through strict separation of concerns, defensive path and baseline validation, `UNVERIFIED` failure isolation, `SwingWorker` responsiveness, and 42 passing automated tests across five suites, the project fulfills its academic and engineering objectives cleanly without external dependencies.

---

## 32. References

1. Oracle / OpenJDK Java 17 Documentation — `java.nio.file` Package (`Files`, `Path`, `SimpleFileVisitor`): https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/file/package-summary.html
2. Oracle / OpenJDK Java 17 Documentation — `java.security.MessageDigest` & `java.util.HexFormat`: https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/security/MessageDigest.html
3. NIST FIPS 180-4 — Secure Hash Standard (SHA-256): https://csrc.nist.gov/publications/detail/fips/180-4/final
4. IETF RFC 4180 — Common Format and MIME Type for Comma-Separated Values (CSV) Files: https://datatracker.ietf.org/doc/html/rfc4180
5. Oracle Java Tutorials — Concurrency in Swing (`SwingWorker` & Event Dispatch Thread): https://docs.oracle.com/javase/tutorial/uiswing/concurrency/
