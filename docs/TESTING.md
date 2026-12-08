# TraceGuard Testing Documentation

## 1. Test Execution Summary

All five self-contained test suites were compiled with `javac --release 17 -Xlint:all -Werror -encoding UTF-8` (zero warnings) and freshly executed with assertions enabled (`java -ea`) against the final codebase:

| Test Suite | Class | Passed | Skipped | Failed |
|---|---|---:|---:|---:|
| Core | `com.traceguard.core.TraceGuardCoreTest` | 11 | 1 | 0 |
| CLI | `com.traceguard.cli.TraceGuardCliTest` | 11 | 0 | 0 |
| Reporting | `com.traceguard.report.TraceGuardReportTest` | 9 | 0 | 0 |
| Security | `com.traceguard.security.TraceGuardSecurityTest` | 7 | 1 | 0 |
| GUI | `com.traceguard.gui.TraceGuardGuiTest` | 4 | 0 | 0 |
| **Total** | | **42** | **2** | **0** |

*Note*: In `TraceGuardSecurityTest`, the `containmentCheckRejectsEqualAndAliasPaths` test passed its equal-path checks while its inner symlink-alias subcheck reported `[SKIP-SUBCHECK]` due to Windows symlink privilege restrictions (counted as 1 pass + 1 skipped subcheck).

## 2. Compilation Verification

Both production and test sources compile cleanly under strict Java 17 compiler flags (`--release 17 -Xlint:all -Werror -encoding UTF-8`) with zero warnings and no external dependencies.

## 3. Suite-by-Suite Scenarios

### Core Suite (`TraceGuardCoreTest`)
- Known NIST SHA-256 test vectors (`""`, `"abc"`, 448-bit `"abcdbcdecdef..."`).
- `FileRecord` validation and cross-platform path normalization (`\` -> `/`, rejecting `..`, empty segments, drive prefixes, uppercase/short hashes, negative sizes).
- Empty files (0 bytes) and nested empty directories.
- Filenames with spaces and Unicode characters round-tripped through `BaselineManager`.
- Large-file buffered streaming (6 MiB file with 4 KiB buffer matching reference `MessageDigest`).
- Invalid paths (nulls, missing files, directories passed to `FileHasher`, regular files passed to `FileScanner`).
- Baseline persistence and accidental-overwrite refusal (`FileAlreadyExistsException` unless `overwrite = true`).
- Corrupted baselines (empty file, bad magic header, unsupported version, truncated file missing `DIGEST`, tampered digest, malformed percent-encoding, entry-count mismatch).
- Integrity classification for `UNCHANGED`, `MODIFIED`, `NEW`, and `DELETED`.
- Incomplete scan isolation (`ScanFailure` on file and directory prevents false `DELETED` classification).
- Real Windows file locking (`FileChannel.lock()`) producing a `ScanFailure` and `UNVERIFIED` state rather than `DELETED`.
- `symbolicLinksAreNotFollowed` (`[SKIP]` on non-elevated Windows).

### CLI Suite (`TraceGuardCliTest`)
- `help` / `--help` and extra-argument rejection.
- Missing and invalid arguments, non-existent directories, file-as-directory, and baseline inside monitored directory rejection.
- Successful `init` baseline creation and file-count reporting.
- Refusal to overwrite an existing baseline (`EXIT=3`), leaving original bytes intact.
- `verify` with all files unchanged (`EXIT=0`), modified file (`EXIT=1`), newly added file (`EXIT=1`), and deleted file (`EXIT=1`).
- Missing and corrupted baseline handling (`EXIT=3`).
- Incomplete scan handling during both `init` and `verify` (`EXIT=4`, `UNVERIFIED` listed, `DELETED : 0`).
- Repeated `verify` runs leaving monitored files and baseline bytes/timestamps unchanged.

### Reporting Suite (`TraceGuardReportTest`)
- TXT report formatting (header, timestamp, monitored directory, baseline or `N/A`, result, counts, findings, scan failure details).
- CSV report formatting (10-column header, empty metadata fields for unavailable baseline/current attributes).
- RFC 4180 CSV escaping for commas, double quotes, and embedded newlines verified via round-trip CSV parsing.
- Status counts, `UNVERIFIED` findings, and `SCAN_FAILURE` rows with incomplete-scan warnings.
- UTF-8 output and Unicode filenames.
- Non-overwrite enforcement in `TxtReportWriter` / `CsvReportWriter` (`FileAlreadyExistsException`) and collision-safe filename allocation in `ReportExporter`.
- Deferred report directory creation and rejection of report directories inside the monitored directory.
- CLI `--report` integration preserving exit codes `1` and `6` (`REPORT_ERROR`) and keeping baseline/monitored files untouched.
- CLI `--report` export during an incomplete scan (`EXIT=4`).

### Security Suite (`TraceGuardSecurityTest`)
- Rejection of malformed raw UTF-8 byte sequences (`0xFF`, `0xFE`) in `BaselineManager.load` (`CodingErrorAction.REPORT`).
- Rejection of oversized (> 64 MiB) baseline files using a sparse test file without reading into memory.
- Rejection of duplicate relative paths and trailing content after `DIGEST`.
- Rejection of mid-path `..`, `.`, UNC paths, drive-relative paths, and control characters (`\0`, `\n`, `\r`).
- Containment rejection when baseline or report directory equals monitored directory (symlink-alias subcheck skipped due to Windows privilege).
- Non-creation of report output directory when export arguments fail.
- Cleanup of partial `.txt` file if `.csv` collides on the same timestamp stem.

### GUI Suite (`TraceGuardGuiTest`)
- `ResultsTableModel` mapping of all statuses without fabricating missing SHA-256 or size values.
- `TraceGuardController` baseline creation, loading, verification, and collision-safe TXT/CSV export.
- `TraceGuardController` refusal of incomplete scans, overwrites, corrupt baselines, and paths inside the monitored directory.
- `TraceGuardFrame` instantiation on the Swing Event Dispatch Thread (`SwingUtilities.invokeAndWait`) and background `SwingWorker` execution (`runLoadBaselineWorker`, `runVerifyWorker`) updating the table, status badge, and activity log without blocking the EDT.

## 4. Skipped Tests and Testing Limitations

- **Symbolic Link Tests**: On Windows without Administrator or Developer Mode privileges, `Files.createSymbolicLink` throws `FileSystemException: A required privilege is not held by the client`. Consequently, `symbolicLinksAreNotFollowed` (`TraceGuardCoreTest`) and the symlink-alias subcheck in `containmentCheckRejectsEqualAndAliasPaths` (`TraceGuardSecurityTest`) were skipped at runtime. Non-follow logic is enforced via `EnumSet.noneOf(FileVisitOption.class)`, `attrs.isSymbolicLink()`, and `LinkOption.NOFOLLOW_LINKS` in source code.
- **GUI Visual and Dialog Inspection**: `TraceGuardGuiTest` verified `TraceGuardFrame` creation and `SwingWorker` integration programmatically on the EDT, **not** via interactive visual inspection of a rendered desktop window or manual clicking through `JFileChooser` and `JOptionPane` dialogs. Visual verification remains a manual step prior to final submission.
