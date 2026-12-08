# TraceGuard Screenshot & Demonstration Checklist

Capture the screenshots below into the `screenshots/` directory before final college submission. Do not fabricate or edit results; run the actual GUI and CLI commands against a sample test folder.

| # | Suggested Filename | What It Should Show / Prove |
|---:|---|---|
| 1 | `01-gui-dashboard-initial.png` | Main `TraceGuard — File Integrity Monitor` window launched via `java -cp out\main com.traceguard.gui.TraceGuardApp`, showing the dark theme, header, six KPI cards, controls, empty findings table, and initial activity log entry. |
| 2 | `02-gui-directory-selected.png` | `Select Monitored Directory` completed via `JFileChooser`, with the monitored directory path populated and `Create New Baseline` enabled. |
| 3 | `03-gui-baseline-created.png` | `Baseline Created` confirmation dialog after running `Create New Baseline`, showing total files included and the `.tgb` baseline path, plus updated `TOTAL FILES` card and activity log. |
| 4 | `04-gui-baseline-loaded.png` | Existing baseline loaded via `Select Existing Baseline`, showing the baseline path populated, `TOTAL FILES` card updated, and `Loaded valid baseline (...)` in the activity log. |
| 5 | `05-gui-verify-unchanged.png` | `Verify Integrity` executed on an unmodified folder, showing `Verified clean` status badge, `UNCHANGED` count equal to `TOTAL FILES`, and `0` for `MODIFIED`/`NEW`/`DELETED`/`UNVERIFIED`. |
| 6 | `06-gui-verify-changes-detected.png` | `Verify Integrity` executed after modifying one file, adding one file, and deleting one file, showing `Changes detected` status and updated counts across the KPI cards. |
| 7 | `07-gui-results-table-details.png` | Close-up of the `Verification Findings` `JTable` showing color-coded `UNCHANGED`, `MODIFIED`, `NEW`, and `DELETED` rows, SHA-256 digests, and empty cells where baseline/current metadata does not exist. |
| 8 | `08-txt-report-output.png` | Exported `traceguard-report-*.txt` opened in an editor, showing the `TraceGuard` header, timestamp, paths, overall result, summary counts, findings, and scan failure section. |
| 9 | `09-csv-report-output.png` | Exported `traceguard-report-*.csv` opened in a spreadsheet or text editor, showing the 10-column header row, properly quoted paths, and empty fields for missing metadata. |
| 10 | `10-cli-help-and-verify.png` | PowerShell terminal showing `java -cp out\main com.traceguard.Main help`, `init`, and `verify ... --report ...` output along with printed exit codes (`0` / `1`). |
