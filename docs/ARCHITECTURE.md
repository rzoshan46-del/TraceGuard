# TraceGuard Architecture & Design

## 1. High-Level System Architecture

TraceGuard follows a layered modular architecture using only Java 17 standard libraries. The **Core** package (`com.traceguard.core`) encapsulates hashing, NIO directory traversal, baseline persistence, and integrity comparison. Three presentation/integration layers sit cleanly atop Core without duplicating domain logic:

- **CLI Layer (`com.traceguard.Main`, `com.traceguard.cli`)**: Parses commands (`init`, `verify`, `help`), validates containment constraints, invokes core and report modules, and maps outcomes to centralized `ExitCode` values.
- **GUI Layer (`com.traceguard.gui`)**: Uses `TraceGuardController` and `SwingWorker` tasks inside `TraceGuardFrame` to run core and report workflows off the Event Dispatch Thread (EDT) and render KPI cards (`DashboardPanel`), findings (`ResultsTableModel`), and activity logs.
- **Reporting Layer (`com.traceguard.report`)**: Consumes immutable `IntegrityReport` and `ReportMetadata` instances to write UTF-8 TXT and RFC 4180 CSV files with non-overwrite enforcement.

```mermaid
flowchart TD
    UserCLI["CLI User"] --> Main["com.traceguard.Main"]
    Main --> CLI["TraceGuardCli"]
    UserGUI["Desktop User"] --> App["TraceGuardApp"]
    App --> Frame["TraceGuardFrame (Swing EDT + SwingWorker)"]
    Frame --> Ctrl["TraceGuardController"]

    CLI --> Scanner["FileScanner"]
    CLI --> BaseMgr["BaselineManager"]
    CLI --> Checker["IntegrityChecker"]
    CLI --> Exporter["ReportExporter"]

    Ctrl --> Scanner
    Ctrl --> BaseMgr
    Ctrl --> Checker
    Ctrl --> TxtWriter["TxtReportWriter"]
    Ctrl --> CsvWriter["CsvReportWriter"]

    Scanner --> Hasher["FileHasher (SHA-256)"]
    Exporter --> TxtWriter
    Exporter --> CsvWriter
    Checker --> Report["IntegrityReport"]
    Exporter --> Report
    Frame --> TableModel["ResultsTableModel"]
    Frame --> Dashboard["DashboardPanel"]
```

## 2. Module Responsibilities

| Package | Class | Responsibility |
|---|---|---|
| `com.traceguard` | `Main` | CLI process entry point; delegates to `TraceGuardCli.run` and calls `System.exit`. |
| `com.traceguard.cli` | `ExitCode` | Centralized exit code enum (`0` `SUCCESS` through `6` `REPORT_ERROR`). |
| `com.traceguard.cli` | `TraceGuardCli` | Argument parsing, path/containment validation, console output, exit-code mapping. |
| `com.traceguard.core` | `FileRecord` | Immutable validated record (`relativePath`, 64-char lowercase `sha256Hash`, `sizeBytes`, `lastModified`). |
| `com.traceguard.core` | `IntegrityStatus` | Enum: `UNCHANGED`, `MODIFIED`, `NEW`, `DELETED`. |
| `com.traceguard.core` | `FileHasher` | Buffered streaming SHA-256 (`MessageDigest` + `HexFormat`), rejecting symlinks and directories. |
| `com.traceguard.core` | `FileScanner` | Recursive `Files.walkFileTree` traversal (`NOFOLLOW_LINKS`), returning `ScanResult`. |
| `com.traceguard.core` | `ScanResult` / `ScanFailure` | Separates scanned `FileRecord` map from failed paths and checks subtree failure coverage. |
| `com.traceguard.core` | `Baseline` / `BaselineManager` / `BaselineException` | Atomic temp-file baseline persistence (`TRACEGUARD_BASELINE` v1), percent-encoded paths, SHA-256 `DIGEST` trailer, strict UTF-8 & 64 MiB size validation, overwrite protection. |
| `com.traceguard.core` | `IntegrityChecker` / `IntegrityReport` / `IntegrityFinding` | Compares baseline records against `ScanResult`, classifying `UNCHANGED`, `MODIFIED`, `NEW`, `DELETED`, and isolating failure-affected paths into `unverifiedPaths`. |
| `com.traceguard.report` | `ReportMetadata` | Immutable context (`generatedAt`, `monitoredDirectory`, optional `baselineFile`). |
| `com.traceguard.report` | `TxtReportWriter` / `CsvReportWriter` | Formats and writes UTF-8 TXT and RFC 4180 CSV files using `CREATE_NEW`. |
| `com.traceguard.report` | `ReportExporter` / `ReportExportResult` | Allocates collision-safe report filenames and writes TXT + CSV atomically as a pair. |
| `com.traceguard.gui` | `TraceGuardApp` / `TraceGuardFrame` | Cross-platform Look & Feel launcher, dark-theme Swing window, `SwingWorker` orchestration. |
| `com.traceguard.gui` | `TraceGuardController` | Swing-independent coordinator for GUI baseline, verify, and report workflows. |
| `com.traceguard.gui` | `DashboardPanel` / `ResultsTableModel` / `TraceGuardTheme` | Six KPI cards, `JTable` model, and centralized palette/typography constants. |

## 3. Class & Module Relationships

```mermaid
classDiagram
    class FileScanner {
        -FileHasher fileHasher
        +scan(Path rootDirectory) ScanResult
    }
    class FileHasher {
        -int bufferSize
        +hashFile(Path filePath) String
    }
    class ScanResult {
        -Path rootDirectory
        -Map~String, FileRecord~ records
        -List~ScanFailure~ failures
        +isPathAffectedByFailure(String relativePath) boolean
    }
    class BaselineManager {
        +save(Path baselineFile, ScanResult scanResult) Baseline
        +load(Path baselineFile) Baseline
    }
    class Baseline {
        -int formatVersion
        -Instant createdAt
        -Map~String, FileRecord~ records
    }
    class IntegrityChecker {
        +check(Baseline baseline, ScanResult currentScan) IntegrityReport
    }
    class IntegrityReport {
        -Map~String, IntegrityFinding~ findingsByPath
        -Set~String~ unverifiedPaths
        -List~ScanFailure~ scanFailures
    }
    class ReportExporter {
        -TxtReportWriter txtWriter
        -CsvReportWriter csvWriter
        +export(Path outputDir, IntegrityReport report, ReportMetadata meta) ReportExportResult
    }

    FileScanner --> FileHasher : hashes regular files
    FileScanner --> ScanResult : produces
    BaselineManager --> Baseline : saves and loads
    BaselineManager --> ScanResult : reads records
    IntegrityChecker --> Baseline : compares
    IntegrityChecker --> ScanResult : compares
    IntegrityChecker --> IntegrityReport : produces
    ReportExporter --> IntegrityReport : formats
```

## 4. Core Operational Flows

### Baseline Creation Flow (CLI `init` and GUI `Create New Baseline`)

1. Validate monitored directory exists, is a directory, and is not a symbolic link.
2. Validate baseline target path is not inside (or equal to) the monitored directory (checking normalized paths and resolved existing ancestor real paths), is not a symlink or directory, and does not already exist.
3. Run `FileScanner.scan(monitoredDir)`.
4. If `ScanResult.hasFailures()` is `true`, abort without writing any baseline file (`ExitCode.INCOMPLETE_SCAN` in CLI; error dialog in GUI).
5. Save via `BaselineManager.save` (temp file + `Files.move` without `REPLACE_EXISTING`).

### Integrity Verification Sequence

```mermaid
sequenceDiagram
    actor Caller as CLI / SwingWorker
    participant BaseMgr as BaselineManager
    participant Scanner as FileScanner
    participant Hasher as FileHasher
    participant Checker as IntegrityChecker
    participant Exporter as ReportExporter

    Caller->>BaseMgr: load(baselineFile)
    BaseMgr-->>Caller: Baseline (validated v1 + digest)
    Caller->>Scanner: scan(monitoredDir)
    loop Every non-symlink regular file
        Scanner->>Hasher: hashFile(file)
        Hasher-->>Scanner: SHA-256 hex (or IOException -> ScanFailure)
    end
    Scanner-->>Caller: ScanResult(records, failures)
    Caller->>Checker: check(baseline, currentScan)
    Checker-->>Caller: IntegrityReport(findings, unverifiedPaths, scanFailures)
    opt Report export requested
        Caller->>Exporter: export(outputDir, report, metadata)
        Exporter-->>Caller: ReportExportResult(txtPath, csvPath)
    end
```

### Application Decision Workflow

```mermaid
flowchart TD
    Start([Start Verify]) --> LoadBase{Baseline valid?}
    LoadBase -- No --> ErrBase[Exit 3 / Error Dialog]
    LoadBase -- Yes --> ScanDir[FileScanner.scan]
    ScanDir --> Compare[IntegrityChecker.check]
    Compare --> ExportOpt{Export requested?}
    ExportOpt -- Yes --> ExportCheck{Valid safe dir?}
    ExportCheck -- No --> ErrReport[Exit 2 or 6 / Error Dialog]
    ExportCheck -- Yes --> WriteReports[Write collision-safe TXT & CSV]
    WriteReports --> OutcomeCheck
    ExportOpt -- No --> OutcomeCheck
    OutcomeCheck{Scan failures or unverified?}
    OutcomeCheck -- Yes --> Exit4[Exit 4: INCOMPLETE_SCAN]
    OutcomeCheck -- No --> ChangesCheck{Modified, New, or Deleted > 0?}
    ChangesCheck -- Yes --> Exit1[Exit 1: INTEGRITY_CHANGES]
    ChangesCheck -- No --> Exit0[Exit 0: SUCCESS]
```
