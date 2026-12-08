# TraceGuard — File Integrity Monitor

TraceGuard is a Core Java 17 desktop and command-line File Integrity Monitoring (FIM) utility. It computes SHA-256 cryptographic digests of regular files in a monitored directory, stores versioned integrity-checked baselines, detects file modifications, additions, and deletions without modifying monitored files, isolates scan errors so unreadable paths are not misclassified as deleted, and exports human-readable TXT and RFC 4180 CSV reports.

## Main Features

- **Streaming SHA-256 Hashing**: Computes lowercase hexadecimal SHA-256 digests using bounded 64 KiB buffered streaming (`FileHasher`) without loading entire files into memory.
- **Safe Recursive Scanning**: Uses Java NIO `Files.walkFileTree` (`FileScanner`) over regular files only, without following symbolic links, and records I/O or lock errors as `ScanFailure` entries.
- **Versioned Baseline Management**: Saves and validates `TRACEGUARD_BASELINE` v1 files (`BaselineManager`) with UTF-8 percent-encoded paths, entry counts, a SHA-256 `DIGEST` trailer, strict UTF-8 decoding, a 64 MiB maximum file size guard, and accidental-overwrite prevention.
- **Accurate Integrity Classification**: Compares baselines against current scans (`IntegrityChecker`) into `UNCHANGED`, `MODIFIED`, `NEW`, `DELETED`, and `UNVERIFIED` (for paths affected by scan failures).
- **Command-Line Interface**: Supports `init`, `verify` (with optional `--report <output-directory>`), and `help` with centralized exit codes (`0`–`6`).
- **Java Swing Desktop GUI**: Dark cybersecurity-themed interface (`TraceGuardApp` / `TraceGuardFrame`) with six KPI dashboard cards, `JFileChooser` controls, `JTable` findings view, activity log, and non-blocking `SwingWorker` execution.
- **TXT & CSV Report Export**: Generates UTF-8 plain-text summaries (`TxtReportWriter`) and RFC 4180 escaped CSV files (`CsvReportWriter`) with collision-safe timestamps and non-overwrite guarantees (`ReportExporter`).

## Technology Stack

- **Language & Runtime**: Java 17 (OpenJDK / Temurin 17)
- **Standard Libraries Only**: `java.nio.file`, `java.security.MessageDigest`, `java.util.HexFormat`, `javax.swing`, `java.awt` (no external libraries, Maven, or Gradle)

## Project Structure

```text
TraceGuard/
├── README.md
├── docs/
│   ├── ARCHITECTURE.md
│   ├── SCREENSHOT_CHECKLIST.md
│   ├── TESTING.md
│   ├── TraceGuard_Presentation.md
│   ├── TraceGuard_Project_Report.md
│   └── VIVA_QUESTIONS.md
├── screenshots/
└── src/
    ├── main/java/com/traceguard/
    │   ├── Main.java
    │   ├── cli/
    │   │   ├── ExitCode.java
    │   │   └── TraceGuardCli.java
    │   ├── core/
    │   │   ├── Baseline.java
    │   │   ├── BaselineException.java
    │   │   ├── BaselineManager.java
    │   │   ├── FileHasher.java
    │   │   ├── FileRecord.java
    │   │   ├── FileScanner.java
    │   │   ├── IntegrityChecker.java
    │   │   ├── IntegrityFinding.java
    │   │   ├── IntegrityReport.java
    │   │   ├── IntegrityStatus.java
    │   │   ├── ScanFailure.java
    │   │   └── ScanResult.java
    │   ├── gui/
    │   │   ├── DashboardPanel.java
    │   │   ├── ResultsTableModel.java
    │   │   ├── TraceGuardApp.java
    │   │   ├── TraceGuardController.java
    │   │   ├── TraceGuardFrame.java
    │   │   └── TraceGuardTheme.java
    │   └── report/
    │       ├── CsvReportWriter.java
    │       ├── ReportExportResult.java
    │       ├── ReportExporter.java
    │       ├── ReportMetadata.java
    │       └── TxtReportWriter.java
    └── test/java/com/traceguard/
        ├── cli/TraceGuardCliTest.java
        ├── core/TraceGuardCoreTest.java
        ├── gui/TraceGuardGuiTest.java
        ├── report/TraceGuardReportTest.java
        └── security/TraceGuardSecurityTest.java
```

## Prerequisites

- Java Development Kit (JDK) 17 or newer (`javac` and `java` on `PATH`)
- Windows PowerShell (or compatible shell)

## Compilation Instructions

From the repository root (`TraceGuard`):

```powershell
New-Item -ItemType Directory -Force -Path out\main, out\test | Out-Null

javac --release 17 -Xlint:all -Werror -encoding UTF-8 -d out\main `
  src\main\java\com\traceguard\Main.java `
  src\main\java\com\traceguard\cli\*.java `
  src\main\java\com\traceguard\core\*.java `
  src\main\java\com\traceguard\report\*.java `
  src\main\java\com\traceguard\gui\*.java

javac --release 17 -Xlint:all -Werror -encoding UTF-8 -cp out\main -d out\test `
  src\test\java\com\traceguard\core\TraceGuardCoreTest.java `
  src\test\java\com\traceguard\cli\TraceGuardCliTest.java `
  src\test\java\com\traceguard\report\TraceGuardReportTest.java `
  src\test\java\com\traceguard\security\TraceGuardSecurityTest.java `
  src\test\java\com\traceguard\gui\TraceGuardGuiTest.java
```

## CLI Execution Instructions

Run the CLI entry point `com.traceguard.Main`:

```powershell
# Display usage and exit code reference
java -cp out\main com.traceguard.Main help

# Create a new baseline (baseline file must be outside the monitored directory and must not already exist)
java -cp out\main com.traceguard.Main init C:\path\to\monitored C:\path\to\store\baseline.tgb

# Verify directory integrity against an existing baseline
java -cp out\main com.traceguard.Main verify C:\path\to\monitored C:\path\to\store\baseline.tgb

# Verify integrity and export TXT + CSV reports to an external output directory
java -cp out\main com.traceguard.Main verify C:\path\to\monitored C:\path\to\store\baseline.tgb --report C:\path\to\reports
```

### CLI Exit Codes (`com.traceguard.cli.ExitCode`)

| Code | Name | Meaning |
|---:|---|---|
| 0 | `SUCCESS` | Command completed successfully with no integrity changes. |
| 1 | `INTEGRITY_CHANGES` | Verification completed and integrity changes were detected. |
| 2 | `INVALID_ARGUMENTS` | Invalid command, arguments, or directory path. |
| 3 | `BASELINE_ERROR` | Baseline read, write, overwrite, or validation failure. |
| 4 | `INCOMPLETE_SCAN` | Scan failed or left paths unverified. |
| 5 | `INTERNAL_ERROR` | Unexpected internal error. |
| 6 | `REPORT_ERROR` | Report generation or export failure. |

## GUI Execution Instructions

Launch the Swing desktop application via `com.traceguard.gui.TraceGuardApp`:

```powershell
java -cp out\main com.traceguard.gui.TraceGuardApp
```

## Report Export Instructions

- **Via CLI**: Pass `--report <output-directory>` to `verify`. Both `traceguard-report-yyyyMMdd-HHmmss-SSS.txt` and `.csv` are created in `<output-directory>` (with `-1`, `-2`, ... suffixes if filenames already exist). Output directories inside the monitored directory are rejected.
- **Via GUI**: After running **Verify Integrity**, click **Export TXT Report** or **Export CSV Report** and choose an output directory outside the monitored directory.

## Test Execution Instructions

Run all five self-contained test suites (compiled into `out\test`):

```powershell
java -ea -cp "out\main;out\test" com.traceguard.core.TraceGuardCoreTest
java -ea -cp "out\main;out\test" com.traceguard.cli.TraceGuardCliTest
java -ea -cp "out\main;out\test" com.traceguard.report.TraceGuardReportTest
java -ea -cp "out\main;out\test" com.traceguard.security.TraceGuardSecurityTest
java -ea -cp "out\main;out\test" com.traceguard.gui.TraceGuardGuiTest
```

## Known Limitations

- **Baseline Integrity vs. Authentication**: The baseline file includes a SHA-256 `DIGEST` trailer that detects accidental corruption or naive edits, but it is not a keyed MAC or digital signature; an attacker with write access to the baseline file can rewrite both entries and the `DIGEST` line.
- **Java 17 Symlink TOCTOU Window**: `FileScanner` and `FileHasher` check `Files.isSymbolicLink` / `LinkOption.NOFOLLOW_LINKS` before opening files, but `Files.newInputStream` in standard Java 17 does not accept `LinkOption.NOFOLLOW_LINKS`, leaving a narrow TOCTOU window if a file is replaced by a symlink mid-scan.
- **Windows Symlink Test Privileges**: Live symlink creation tests in `TraceGuardCoreTest` and `TraceGuardSecurityTest` skip on non-elevated Windows accounts that lack symlink creation privileges.
- **Unverified CSV Metadata**: `IntegrityReport` tracks `unverifiedPaths` as path strings without baseline `FileRecord` objects, so `UNVERIFIED` rows in CSV exports leave baseline metadata columns empty.
- **GUI Visual Inspection**: `TraceGuardFrame` and its `SwingWorker` execution were tested programmatically on the Swing EDT, but interactive modal dialogs (`JFileChooser` / `JOptionPane`) and live visual layout require manual desktop inspection.
