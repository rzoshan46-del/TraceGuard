# TraceGuard — Viva Voce Preparation Guide

Below are 32 technical viva questions and concise answers grounded directly in the TraceGuard Java 17 implementation.

---

### 1. What is TraceGuard and what problem does it solve?
TraceGuard is a File Integrity Monitoring (FIM) utility written in Java 17. It records a cryptographic baseline of regular files in a directory and later compares the directory against that baseline to detect modified, newly added, deleted, or unreadable (`UNVERIFIED`) files.

### 2. Why did you choose SHA-256 over MD5 or SHA-1?
MD5 and SHA-1 have practical collision vulnerabilities, whereas SHA-256 (part of the SHA-2 family and guaranteed by every Java 17 JVM via `MessageDigest.getInstance("SHA-256")`) provides 256-bit collision resistance and is standard for file integrity verification.

### 3. What is the difference between hashing and encryption?
Hashing (`MessageDigest` SHA-256) is a **one-way** deterministic transformation producing a fixed 256-bit (64-hex-character) digest; you cannot decrypt a hash back into the original file. Encryption is **two-way** and uses a key to transform plaintext into ciphertext so authorized parties can decrypt it back.

### 4. How does `FileHasher` handle very large files without running out of memory?
`FileHasher.hashFile(Path)` opens an `InputStream` via `Files.newInputStream` and reads into a fixed-size byte buffer (default `64 * 1024` bytes = 64 KiB), calling `digest.update(buffer, 0, bytesRead)` in a loop inside a `try-with-resources` block. Memory usage stays constant regardless of file size.

### 5. Which Java 17 class converts the raw SHA-256 byte array to hexadecimal?
`java.util.HexFormat` (`HexFormat.of().formatHex(digest.digest())`), introduced in Java 17, formats the 32-byte digest into a 64-character lowercase hexadecimal string.

### 6. Why did you use Java NIO (`java.nio.file`) instead of `java.io.File`?
Java NIO provides `Files.walkFileTree` with `BasicFileAttributes`, explicit `LinkOption.NOFOLLOW_LINKS` checks, specific exception types (`NoSuchFileException`, `NotDirectoryException`, `FileAlreadyExistsException`), and `Path.relativize`, which are safer and cleaner than `java.io.File`.

### 7. How does `FileScanner` prevent infinite loops or escaping the root via symbolic links?
`FileScanner.scan` passes `EnumSet.noneOf(FileVisitOption.class)` (omitting `FOLLOW_LINKS`) to `Files.walkFileTree`. In `preVisitDirectory`, symlink directories return `FileVisitResult.SKIP_SUBTREE`, and in `visitFile`, symlinks and non-regular files are skipped. `FileHasher` also rejects symlinks via `Files.isSymbolicLink`.

### 8. How does TraceGuard handle cross-platform relative paths between Windows and Linux/macOS?
`FileScanner` iterates over segments of `root.relativize(file)` and joins them with `/`. `FileRecord.normalizeAndValidateRelativePath` converts `\` to `/` and validates that paths are non-blank, relative, free of `.` or `..` segments, free of drive prefixes, and free of `\0`, `\n`, `\r`.

### 9. What happens when a file is modified while keeping the same byte size and timestamp?
`IntegrityChecker` compares the stored `sha256Hash` against the newly scanned `sha256Hash`. Even if byte size and `lastModified` appear unchanged, any single-bit content change alters the SHA-256 digest and classifies the file as `MODIFIED`.

### 10. How do you identify `NEW` and `DELETED` files?
`IntegrityChecker` indexes baseline records and current `ScanResult` records by normalized relative path in `TreeMap`s:
- Present in baseline, present in current scan with same hash -> `UNCHANGED`
- Present in baseline, present in current scan with different hash -> `MODIFIED`
- Present in current scan, absent from baseline -> `NEW`
- Present in baseline, absent from current scan, and not affected by any scan failure -> `DELETED`

### 11. Why are unreadable or locked files NOT classified as `DELETED`?
If a file or directory fails to scan (e.g., locked on Windows or permission denied), `FileScanner` records a `ScanFailure`. During comparison, `ScanResult.isPathAffectedByFailure(path)` checks whether `path` itself failed or lies under a failed directory (`path.startsWith(failedPath + "/")`). Such paths are placed in `IntegrityReport.unverifiedPaths` (`UNVERIFIED`) instead of raising a false `DELETED` alert.

### 12. What is the purpose of the baseline file, and what format does `BaselineManager` use?
The baseline captures a trusted snapshot of relative paths, SHA-256 hashes, file sizes, and timestamps at initialization time. `BaselineManager` uses a versioned UTF-8 tab-delimited text format (`TRACEGUARD_BASELINE\t1`) with `CREATED_AT`, `ENTRY_COUNT`, percent-encoded `RECORD` lines, and a trailing `DIGEST` SHA-256 line.

### 13. Why does `BaselineManager` percent-encode relative paths in the baseline file?
Filenames can contain spaces, Unicode characters, or special symbols. UTF-8 percent-encoding (preserving `[A-Za-z0-9._/-]` and encoding other bytes as `%XX`) eliminates tab/newline delimiter collisions while keeping ordinary ASCII paths readable.

### 14. What happens if the baseline file is truncated, edited, or corrupted?
`BaselineManager.load` validates the `TRACEGUARD_BASELINE\t1` header, strict UTF-8 byte decoding (`CodingErrorAction.REPORT`), `64 MiB` maximum size, exact field counts, valid percent-escapes, duplicate paths, `ENTRY_COUNT` matching parsed records, no trailing data after `DIGEST`, and the SHA-256 `DIGEST` checksum. Any violation throws `BaselineException`, and CLI/GUI refuse verification.

### 15. Can an attacker tamper with the baseline file and bypass detection?
Yes, if the attacker has write access to the baseline file itself. The SHA-256 `DIGEST` trailer detects accidental corruption or naive edits, **not** an attacker who modifies records and also recomputes the `DIGEST` line. True tamper-resistance requires a keyed HMAC or digital signature stored with a protected key.

### 16. How does `BaselineManager` prevent accidental overwriting or partial baseline writes?
`BaselineManager.save(Path, ScanResult)` defaults `overwrite` to `false` and throws `FileAlreadyExistsException` if the target already exists. It writes to a temporary file in the target's parent directory and moves it into place (`Files.move` without `REPLACE_EXISTING`), deleting the temp file in a `finally` block.

### 17. Why does TraceGuard forbid storing the baseline or report output inside the monitored directory?
If a baseline or report file were written inside the monitored directory, subsequent scans would detect those newly created/updated files as `NEW` or `MODIFIED` artifacts, polluting integrity checks. Both `TraceGuardCli` and `TraceGuardController` reject such paths using normalized prefix checks and resolved real-path ancestor checks.

### 18. Why is a database unnecessary for this project?
Each baseline is a self-contained point-in-time snapshot of file records read sequentially during verification. A lightweight, versioned flat file requires zero database server setup, zero external JDBC dependencies, and fits naturally into a portable Core Java 17 utility.

### 19. Which OOP principles are demonstrated in TraceGuard?
- **Encapsulation**: Immutable value types (`FileRecord`, `Baseline`, `ScanResult`, `IntegrityReport`) validate inputs in constructors and return unmodifiable collections.
- **Abstraction & Separation of Responsibilities**: Core (`com.traceguard.core`), CLI (`com.traceguard.cli`), Reporting (`com.traceguard.report`), and GUI (`com.traceguard.gui`) are cleanly decoupled.
- **Polymorphism**: `ResultsTableModel` extends Swing's `AbstractTableModel`, `ResultsCellRenderer` overrides `DefaultTableCellRenderer`, `FileScanner` uses `SimpleFileVisitor<Path>`, and `BaselineException` extends `IOException`.

### 20. Which Java Collections are used and why?
- `TreeMap<String, FileRecord>` and `TreeMap<String, IntegrityFinding>`: Keep records sorted deterministically by relative path for repeatable output and reports.
- `EnumMap<IntegrityStatus, List<IntegrityFinding>>`: Type-safe, fast grouping of findings by enum status.
- `TreeSet<String>`: Sorted, deduplicated `unverifiedPaths`.
- `ArrayList<ScanFailure>`: Preserves scan failure records in discovery order.

### 21. How is exception handling structured across the application?
Core I/O methods throw explicit checked exceptions (`IOException`, `NoSuchFileException`, `NotDirectoryException`, `FileAlreadyExistsException`, `BaselineException`). `FileScanner` catches per-file I/O exceptions so one unreadable file does not abort the whole directory scan. `TraceGuardCli` and `TraceGuardFrame` translate exceptions into user-friendly messages and documented exit codes without printing raw stack traces to end users.

### 22. Why does `TraceGuardCli.run(String[])` return an `int` instead of calling `System.exit` directly?
Separating `TraceGuardCli.run(String[])` from `Main.main(String[])` (which calls `System.exit`) allows automated integration tests (`TraceGuardCliTest`, `TraceGuardReportTest`, `TraceGuardSecurityTest`) to invoke the CLI in-process and assert exact exit codes without terminating the test JVM.

### 23. What exit codes does the TraceGuard CLI return?
Defined centrally in `com.traceguard.cli.ExitCode`: `0` (`SUCCESS`), `1` (`INTEGRITY_CHANGES`), `2` (`INVALID_ARGUMENTS`), `3` (`BASELINE_ERROR`), `4` (`INCOMPLETE_SCAN`), `5` (`INTERNAL_ERROR`), and `6` (`REPORT_ERROR`).

### 24. Why does `INCOMPLETE_SCAN` (`4`) take precedence over `INTEGRITY_CHANGES` (`1`) and `SUCCESS` (`0`)?
If some paths could not be scanned, verification did not cover the entire monitored tree. Returning `4` ensures automated scripts never mistake an incomplete scan for a complete pass or a clean verification.

### 25. Why does the Swing GUI use `SwingWorker` for scanning, baseline creation, verification, and export?
Swing components are not thread-safe and run on a single Event Dispatch Thread (EDT). Performing file hashing or directory traversal on the EDT would freeze the window. `SwingWorker` executes I/O in `doInBackground()` on a worker thread and updates UI components safely inside `done()` on the EDT.

### 26. How does `TraceGuardFrame` prevent conflicting user actions while a background task runs?
Before executing a `SwingWorker`, `setBusy(true, ...)` disables action buttons (`Select`, `Create`, `Verify`, `Export`) and shows an indeterminate `JProgressBar`. In `done()`, `setBusy(false, ...)` re-enables controls according to current state even if an exception occurred.

### 27. How does `ResultsTableModel` avoid fabricating missing metadata?
For `NEW` files, baseline SHA-256 and baseline size are empty strings `""`. For `DELETED` files, current SHA-256 and current size are `""`. For `UNVERIFIED` and `SCAN_FAILURE` rows, unavailable hash/size fields are left `""` rather than inventing placeholder numbers or hashes.

### 28. How does `CsvReportWriter` ensure CSV files are safe for spreadsheet applications?
`CsvReportWriter.escapeField` implements RFC 4180 rules: any field containing `,`, `"`, `\r`, or `\n` is enclosed in double quotes, and embedded `"` characters are doubled (`""`). Output is written in UTF-8 with `\r\n` row terminators.

### 29. How does `ReportExporter` ensure report files are never overwritten or left half-written?
`ReportExporter` generates timestamped filenames (`traceguard-report-yyyyMMdd-HHmmss-SSS[.txt|.csv]`), appends `-1`, `-2`, ... if a file already exists, writes using `StandardOpenOption.CREATE_NEW`, and deletes the `.txt` file if writing the paired `.csv` fails.

### 30. What is the known Java 17 TOCTOU limitation regarding symbolic links?
In standard Java 17, `Files.newInputStream(Path)` does not support `LinkOption.NOFOLLOW_LINKS`. `FileHasher` checks `Files.isSymbolicLink(filePath)` immediately before opening the stream, leaving a very narrow time-of-check-to-time-of-use window if a malicious local process swaps a regular file for a symlink between those two calls.

### 31. Why were two symlink tests skipped during test execution on Windows?
Creating symbolic links on Windows (`Files.createSymbolicLink`) requires either elevated Administrator privileges or Windows Developer Mode. In the non-elevated Windows test session, the JVM received `A required privilege is not held by the client`, so the tests cleanly skipped symlink creation instead of failing falsely.

### 32. What improvements would you add in a future version of TraceGuard?
Adding HMAC-SHA256 or asymmetric signatures for baseline authentication, real-time `WatchService` monitoring, configurable glob exclusion rules (e.g., ignoring `.tmp` or `out/`), and packaging as a runnable JAR or native `jpackage` installer.
