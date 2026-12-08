package com.traceguard.gui;

import com.traceguard.core.Baseline;
import com.traceguard.core.IntegrityReport;
import com.traceguard.core.IntegrityStatus;
import com.traceguard.core.ScanFailure;
import com.traceguard.gui.TraceGuardController.BaselineCreationOutcome;
import com.traceguard.gui.TraceGuardController.VerificationOutcome;
import com.traceguard.report.ReportMetadata;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumnModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.ExecutionException;

/**
 * Main Swing desktop window for TraceGuard File Integrity Monitor.
 */
public final class TraceGuardFrame extends JFrame {

    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter LOG_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final TraceGuardController controller;
    private final DashboardPanel dashboardPanel;
    private final ResultsTableModel resultsTableModel;

    private final JLabel statusBadgeLabel;
    private final JProgressBar progressBar;

    private final JTextField directoryField;
    private final JTextField baselineField;

    private final JButton selectDirectoryButton;
    private final JButton selectBaselineButton;
    private final JButton createBaselineButton;
    private final JButton verifyButton;
    private final JButton exportTxtButton;
    private final JButton exportCsvButton;

    private final JTable resultsTable;
    private final JTextArea activityLogArea;

    // EDT-confined UI state
    private Path selectedDirectory;
    private Path selectedBaseline;
    private IntegrityReport lastReport;
    private ReportMetadata lastMetadata;
    private boolean busy;

    public TraceGuardFrame() {
        this(new TraceGuardController());
    }

    public TraceGuardFrame(TraceGuardController controller) {
        super("TraceGuard \u2014 File Integrity Monitor");
        this.controller = Objects.requireNonNull(controller, "controller must not be null");

        this.dashboardPanel = new DashboardPanel();
        this.resultsTableModel = new ResultsTableModel();
        this.statusBadgeLabel = new JLabel("Ready");
        this.progressBar = new JProgressBar();

        this.directoryField = createReadOnlyPathField("(No monitored directory selected)");
        this.baselineField = createReadOnlyPathField("(No baseline file selected)");

        this.selectDirectoryButton = TraceGuardTheme.secondaryButton("Select Monitored Directory");
        this.selectBaselineButton = TraceGuardTheme.secondaryButton("Select Existing Baseline");
        this.createBaselineButton = TraceGuardTheme.secondaryButton("Create New Baseline");
        this.verifyButton = TraceGuardTheme.primaryButton("Verify Integrity");
        this.exportTxtButton = TraceGuardTheme.secondaryButton("Export TXT Report");
        this.exportCsvButton = TraceGuardTheme.secondaryButton("Export CSV Report");

        this.resultsTable = createResultsTable();
        this.activityLogArea = createActivityLogArea();

        initLayout();
        wireActions();
        dashboardPanel.reset();
        updateActionStates();
        appendLog("TraceGuard GUI initialized. Select a monitored directory and baseline to begin.");
    }

    private void initLayout() {
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(1020, 680));
        setPreferredSize(new Dimension(1180, 760));

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(TraceGuardTheme.BG_WINDOW);
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));

        JPanel topStack = new JPanel();
        topStack.setLayout(new BoxLayout(topStack, BoxLayout.Y_AXIS));
        topStack.setBackground(TraceGuardTheme.BG_WINDOW);

        topStack.add(buildHeaderPanel());
        topStack.add(Box.createVerticalStrut(12));
        topStack.add(dashboardPanel);
        topStack.add(Box.createVerticalStrut(12));
        topStack.add(buildControlPanel());

        root.add(topStack, BorderLayout.NORTH);
        root.add(buildCenterSplitPane(), BorderLayout.CENTER);

        setContentPane(root);
        pack();
        setLocationRelativeTo(null);
    }

    private JPanel buildHeaderPanel() {
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setBackground(TraceGuardTheme.BG_SURFACE);
        header.setBorder(TraceGuardTheme.cardBorder());

        JPanel titles = new JPanel();
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.setBackground(TraceGuardTheme.BG_SURFACE);

        JLabel appTitle = new JLabel("TraceGuard");
        appTitle.setFont(TraceGuardTheme.FONT_TITLE);
        appTitle.setForeground(TraceGuardTheme.TEXT_PRIMARY);

        JLabel subtitle = new JLabel("File Integrity Monitoring & Tamper Detection");
        subtitle.setFont(TraceGuardTheme.FONT_SUBTITLE);
        subtitle.setForeground(TraceGuardTheme.TEXT_MUTED);

        titles.add(appTitle);
        titles.add(Box.createVerticalStrut(2));
        titles.add(subtitle);

        JPanel statusArea = new JPanel();
        statusArea.setLayout(new BoxLayout(statusArea, BoxLayout.Y_AXIS));
        statusArea.setBackground(TraceGuardTheme.BG_SURFACE);

        statusBadgeLabel.setFont(TraceGuardTheme.FONT_BUTTON);
        statusBadgeLabel.setForeground(TraceGuardTheme.ACCENT_BLUE);
        statusBadgeLabel.setAlignmentX(Component.RIGHT_ALIGNMENT);

        progressBar.setPreferredSize(new Dimension(210, 10));
        progressBar.setMaximumSize(new Dimension(210, 10));
        progressBar.setBackground(TraceGuardTheme.BG_INPUT);
        progressBar.setForeground(TraceGuardTheme.ACCENT_BLUE);
        progressBar.setBorder(BorderFactory.createLineBorder(TraceGuardTheme.BORDER));
        progressBar.setIndeterminate(false);
        progressBar.setValue(0);
        progressBar.setVisible(false);
        progressBar.setAlignmentX(Component.RIGHT_ALIGNMENT);

        statusArea.add(statusBadgeLabel);
        statusArea.add(Box.createVerticalStrut(6));
        statusArea.add(progressBar);

        header.add(titles, BorderLayout.WEST);
        header.add(statusArea, BorderLayout.EAST);
        return header;
    }

    private JPanel buildControlPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBackground(TraceGuardTheme.BG_SURFACE);
        panel.setBorder(TraceGuardTheme.panelBorder("Controls"));

        JPanel pathGrid = new JPanel(new GridBagLayout());
        pathGrid.setBackground(TraceGuardTheme.BG_SURFACE);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 0, 3, 8);
        gbc.anchor = GridBagConstraints.WEST;

        JLabel dirLabel = new JLabel("Monitored Directory:");
        dirLabel.setFont(TraceGuardTheme.FONT_BODY);
        dirLabel.setForeground(TraceGuardTheme.TEXT_MUTED);
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        pathGrid.add(dirLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        pathGrid.add(directoryField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        gbc.insets = new Insets(3, 0, 3, 0);
        gbc.fill = GridBagConstraints.NONE;
        pathGrid.add(selectDirectoryButton, gbc);

        JLabel baseLabel = new JLabel("Baseline File:");
        baseLabel.setFont(TraceGuardTheme.FONT_BODY);
        baseLabel.setForeground(TraceGuardTheme.TEXT_MUTED);
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.insets = new Insets(3, 0, 3, 8);
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        pathGrid.add(baseLabel, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        pathGrid.add(baselineField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        gbc.insets = new Insets(3, 0, 3, 0);
        gbc.fill = GridBagConstraints.NONE;
        pathGrid.add(selectBaselineButton, gbc);

        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actionRow.setBackground(TraceGuardTheme.BG_SURFACE);
        actionRow.add(createBaselineButton);
        actionRow.add(verifyButton);
        actionRow.add(Box.createHorizontalStrut(12));
        actionRow.add(exportTxtButton);
        actionRow.add(exportCsvButton);

        panel.add(pathGrid, BorderLayout.CENTER);
        panel.add(actionRow, BorderLayout.SOUTH);
        return panel;
    }

    private JSplitPane buildCenterSplitPane() {
        JPanel tableContainer = new JPanel(new BorderLayout(0, 6));
        tableContainer.setBackground(TraceGuardTheme.BG_SURFACE);
        tableContainer.setBorder(TraceGuardTheme.panelBorder("Results"));

        JLabel tableHeader = new JLabel("Verification Findings");
        tableHeader.setFont(TraceGuardTheme.FONT_SECTION);
        tableHeader.setForeground(TraceGuardTheme.TEXT_PRIMARY);
        tableContainer.add(tableHeader, BorderLayout.NORTH);

        JScrollPane tableScroll = new JScrollPane(resultsTable);
        tableScroll.getViewport().setBackground(TraceGuardTheme.BG_INPUT);
        tableScroll.setBorder(BorderFactory.createLineBorder(TraceGuardTheme.BORDER));
        tableContainer.add(tableScroll, BorderLayout.CENTER);

        JPanel logContainer = new JPanel(new BorderLayout(0, 6));
        logContainer.setBackground(TraceGuardTheme.BG_SURFACE);
        logContainer.setBorder(TraceGuardTheme.panelBorder("Activity Log"));

        JLabel logHeader = new JLabel("Activity Log");
        logHeader.setFont(TraceGuardTheme.FONT_SECTION);
        logHeader.setForeground(TraceGuardTheme.TEXT_PRIMARY);
        logContainer.add(logHeader, BorderLayout.NORTH);

        JScrollPane logScroll = new JScrollPane(activityLogArea);
        logScroll.getViewport().setBackground(TraceGuardTheme.BG_INPUT);
        logScroll.setBorder(BorderFactory.createLineBorder(TraceGuardTheme.BORDER));
        logContainer.add(logScroll, BorderLayout.CENTER);

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableContainer, logContainer);
        splitPane.setResizeWeight(0.68);
        splitPane.setDividerSize(6);
        splitPane.setBorder(null);
        splitPane.setBackground(TraceGuardTheme.BG_WINDOW);
        return splitPane;
    }

    private JTable createResultsTable() {
        JTable table = new JTable(resultsTableModel) {
            @Override
            public String getToolTipText(MouseEvent event) {
                int viewRow = rowAtPoint(event.getPoint());
                int viewCol = columnAtPoint(event.getPoint());
                if (viewRow < 0 || viewCol < 0) {
                    return null;
                }
                int modelRow = convertRowIndexToModel(viewRow);
                int modelCol = convertColumnIndexToModel(viewCol);
                ResultsTableModel.Row row = resultsTableModel.getRowAt(modelRow);
                if (!row.detailNote().isEmpty() && (modelCol == 0 || modelCol == 1)) {
                    return row.detailNote();
                }
                Object value = resultsTableModel.getValueAt(modelRow, modelCol);
                String text = value != null ? value.toString() : "";
                return text.isEmpty() ? null : text;
            }
        };

        table.setBackground(TraceGuardTheme.BG_INPUT);
        table.setForeground(TraceGuardTheme.TEXT_PRIMARY);
        table.setSelectionBackground(TraceGuardTheme.BG_SELECTION);
        table.setSelectionForeground(TraceGuardTheme.TEXT_PRIMARY);
        table.setGridColor(TraceGuardTheme.BORDER);
        table.setRowHeight(24);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);

        JTableHeader header = table.getTableHeader();
        header.setBackground(TraceGuardTheme.BG_CARD);
        header.setForeground(TraceGuardTheme.TEXT_PRIMARY);
        header.setFont(TraceGuardTheme.FONT_BUTTON);
        header.setReorderingAllowed(false);

        TableColumnModel cols = table.getColumnModel();
        cols.getColumn(0).setPreferredWidth(115);
        cols.getColumn(1).setPreferredWidth(270);
        cols.getColumn(2).setPreferredWidth(210);
        cols.getColumn(3).setPreferredWidth(210);
        cols.getColumn(4).setPreferredWidth(95);
        cols.getColumn(5).setPreferredWidth(95);

        table.setDefaultRenderer(Object.class, new ResultsCellRenderer());
        return table;
    }

    private JTextArea createActivityLogArea() {
        JTextArea area = new JTextArea(6, 80);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(TraceGuardTheme.FONT_MONO);
        area.setBackground(TraceGuardTheme.BG_INPUT);
        area.setForeground(TraceGuardTheme.TEXT_PRIMARY);
        area.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        return area;
    }

    private JTextField createReadOnlyPathField(String placeholder) {
        JTextField field = new JTextField(placeholder);
        field.setEditable(false);
        field.setFont(TraceGuardTheme.FONT_MONO);
        field.setBackground(TraceGuardTheme.BG_INPUT);
        field.setForeground(TraceGuardTheme.TEXT_MUTED);
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(TraceGuardTheme.BORDER),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        return field;
    }

    private void wireActions() {
        selectDirectoryButton.addActionListener(e -> onSelectDirectory());
        selectBaselineButton.addActionListener(e -> onSelectExistingBaseline());
        createBaselineButton.addActionListener(e -> onCreateBaseline());
        verifyButton.addActionListener(e -> onVerifyIntegrity());
        exportTxtButton.addActionListener(e -> onExportReport(true));
        exportCsvButton.addActionListener(e -> onExportReport(false));
    }

    private void onSelectDirectory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select Monitored Directory");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        if (selectedDirectory != null && Files.exists(selectedDirectory)) {
            chooser.setCurrentDirectory(selectedDirectory.toFile());
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        Path candidate = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        try {
            Path valid = TraceGuardController.validateMonitoredDirectory(candidate);
            setSelectedDirectory(valid);
            appendLog("Selected monitored directory: " + valid);
            setStatus("Directory selected", TraceGuardTheme.ACCENT_BLUE);
        } catch (Exception ex) {
            appendLog("ERROR: " + safeMessage(ex));
            showError("Invalid Directory", safeMessage(ex));
        }
    }

    private void onSelectExistingBaseline() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select Existing Baseline File");
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setFileFilter(new FileNameExtensionFilter("TraceGuard Baselines (*.tgb)", "tgb"));
        if (selectedBaseline != null && selectedBaseline.getParent() != null
                && Files.exists(selectedBaseline.getParent())) {
            chooser.setCurrentDirectory(selectedBaseline.getParent().toFile());
        } else if (selectedDirectory != null && selectedDirectory.getParent() != null) {
            chooser.setCurrentDirectory(selectedDirectory.getParent().toFile());
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        Path candidate = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        runLoadBaselineWorker(candidate);
    }

    private void onCreateBaseline() {
        if (selectedDirectory == null) {
            showError("Missing Directory", "Select a monitored directory before creating a baseline.");
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Create New Baseline File");
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setFileFilter(new FileNameExtensionFilter("TraceGuard Baselines (*.tgb)", "tgb"));
        Path suggestedParent = selectedDirectory.getParent() != null
                ? selectedDirectory.getParent()
                : selectedDirectory;
        chooser.setCurrentDirectory(suggestedParent.toFile());
        chooser.setSelectedFile(suggestedParent.resolve("traceguard-baseline.tgb").toFile());

        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File chosen = chooser.getSelectedFile();
        Path baselineTarget = chosen.toPath().toAbsolutePath().normalize();
        if (TraceGuardController.isPathInsideOrEqual(baselineTarget, selectedDirectory)) {
            String msg = "Baseline file cannot be stored inside the monitored directory:\n" + baselineTarget;
            appendLog("ERROR: Refused baseline inside monitored directory: " + baselineTarget);
            showError("Unsafe Baseline Location", msg);
            return;
        }
        if (Files.exists(baselineTarget, LinkOption.NOFOLLOW_LINKS)) {
            String msg = "Baseline file already exists and will not be overwritten:\n" + baselineTarget;
            appendLog("ERROR: Refused to overwrite existing baseline: " + baselineTarget);
            showError("Baseline Already Exists", msg);
            return;
        }

        runCreateBaselineWorker(selectedDirectory, baselineTarget);
    }

    private void onVerifyIntegrity() {
        if (selectedDirectory == null) {
            showError("Missing Directory", "Select a monitored directory first.");
            return;
        }
        if (selectedBaseline == null) {
            showError("Missing Baseline", "Select or create a baseline file first.");
            return;
        }
        runVerifyWorker(selectedDirectory, selectedBaseline);
    }

    private void onExportReport(boolean exportTxt) {
        if (lastReport == null || lastMetadata == null) {
            showError("No Verification Results", "Run integrity verification before exporting reports.");
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(exportTxt ? "Select Directory for TXT Report" : "Select Directory for CSV Report");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        Path initialDir = lastMetadata.getMonitoredDirectory().getParent();
        if (initialDir != null && Files.exists(initialDir)) {
            chooser.setCurrentDirectory(initialDir.toFile());
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        Path outputDir = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        if (TraceGuardController.isPathInsideOrEqual(outputDir, lastMetadata.getMonitoredDirectory())) {
            String msg = "Report output directory cannot be inside the monitored directory:\n" + outputDir;
            appendLog("ERROR: Refused report export inside monitored directory: " + outputDir);
            showError("Unsafe Report Location", msg);
            return;
        }

        runExportWorker(outputDir, lastReport, lastMetadata, exportTxt);
    }

    void runCreateBaselineWorker(Path dir, Path baselineTarget) {
        setBusy(true, "Creating baseline...");
        appendLog("Scanning directory to create baseline: " + dir);

        new SwingWorker<BaselineCreationOutcome, Void>() {
            @Override
            protected BaselineCreationOutcome doInBackground() throws Exception {
                return controller.createBaseline(dir, baselineTarget);
            }

            @Override
            protected void done() {
                try {
                    BaselineCreationOutcome outcome = get();
                    if (!outcome.isCreated()) {
                        for (ScanFailure failure : outcome.scanResult().getFailures()) {
                            appendLog("SCAN FAILURE: " + failure.getRelativePath() + " - " + failure.getReason());
                        }
                        setBusy(false, "Baseline aborted (incomplete scan)", TraceGuardTheme.STATUS_UNVERIFIED);
                        showError(
                                "Incomplete Scan",
                                "Baseline was NOT created because "
                                        + outcome.scanResult().getFailures().size()
                                        + " file(s) or folder(s) could not be scanned.");
                        return;
                    }

                    Baseline created = outcome.baseline();
                    setSelectedBaseline(baselineTarget);
                    lastReport = null;
                    lastMetadata = null;
                    resultsTableModel.setReport(null);
                    dashboardPanel.showBaselineCountOnly(created.size());
                    appendLog("Baseline created (" + created.size() + " files): " + baselineTarget);
                    setBusy(false, "Baseline created (" + created.size() + " files)", TraceGuardTheme.STATUS_UNCHANGED);
                    JOptionPane.showMessageDialog(
                            TraceGuardFrame.this,
                            "Baseline created successfully.\nFiles included: " + created.size()
                                    + "\nLocation: " + baselineTarget,
                            "Baseline Created",
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setBusy(false, "Baseline creation interrupted", TraceGuardTheme.STATUS_FAILURE);
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    appendLog("ERROR creating baseline: " + safeMessage(cause));
                    setBusy(false, "Baseline creation failed", TraceGuardTheme.STATUS_FAILURE);
                    showError("Baseline Creation Failed", safeMessage(cause));
                }
            }
        }.execute();
    }

    void runLoadBaselineWorker(Path baselinePath) {
        setBusy(true, "Loading baseline...");
        appendLog("Validating baseline: " + baselinePath);

        new SwingWorker<Baseline, Void>() {
            @Override
            protected Baseline doInBackground() throws Exception {
                return controller.loadBaseline(baselinePath);
            }

            @Override
            protected void done() {
                try {
                    Baseline loaded = get();
                    setSelectedBaseline(baselinePath);
                    lastReport = null;
                    lastMetadata = null;
                    resultsTableModel.setReport(null);
                    dashboardPanel.showBaselineCountOnly(loaded.size());
                    appendLog("Loaded valid baseline (" + loaded.size() + " entries): " + baselinePath);
                    setBusy(false, "Baseline loaded (" + loaded.size() + " entries)", TraceGuardTheme.ACCENT_BLUE);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setBusy(false, "Baseline load interrupted", TraceGuardTheme.STATUS_FAILURE);
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    appendLog("ERROR loading baseline: " + safeMessage(cause));
                    setBusy(false, "Invalid baseline", TraceGuardTheme.STATUS_FAILURE);
                    showError("Invalid Baseline", safeMessage(cause));
                }
            }
        }.execute();
    }

    void runVerifyWorker(Path dir, Path baselinePath) {
        setBusy(true, "Verifying directory integrity...");
        appendLog("Verification started for " + dir + " against " + baselinePath);

        new SwingWorker<VerificationOutcome, Void>() {
            @Override
            protected VerificationOutcome doInBackground() throws Exception {
                return controller.verifyIntegrity(dir, baselinePath);
            }

            @Override
            protected void done() {
                try {
                    VerificationOutcome outcome = get();
                    IntegrityReport report = outcome.report();
                    lastReport = report;
                    lastMetadata = outcome.metadata();

                    int unchanged = report.count(IntegrityStatus.UNCHANGED);
                    int modified = report.count(IntegrityStatus.MODIFIED);
                    int added = report.count(IntegrityStatus.NEW);
                    int deleted = report.count(IntegrityStatus.DELETED);
                    int unverified = report.getUnverifiedPaths().size();
                    int total = unchanged + modified + added + deleted + unverified;

                    dashboardPanel.updateCounts(total, unchanged, modified, added, deleted, unverified);
                    resultsTableModel.setReport(report);

                    for (ScanFailure failure : report.getScanFailures()) {
                        appendLog("SCAN FAILURE: " + failure.getRelativePath() + " - " + failure.getReason());
                    }

                    if (!report.getScanFailures().isEmpty() || unverified > 0) {
                        appendLog("Verification incomplete: UNCHANGED=" + unchanged
                                + ", MODIFIED=" + modified + ", NEW=" + added
                                + ", DELETED=" + deleted + ", UNVERIFIED=" + unverified
                                + ", SCAN_FAILURES=" + report.getScanFailures().size());
                        setBusy(false, "Incomplete scan (" + unverified + " unverified)", TraceGuardTheme.STATUS_UNVERIFIED);
                    } else if (report.hasChangesOrErrors()) {
                        appendLog("Integrity changes detected: UNCHANGED=" + unchanged
                                + ", MODIFIED=" + modified + ", NEW=" + added + ", DELETED=" + deleted);
                        setBusy(false, "Changes detected", TraceGuardTheme.STATUS_MODIFIED);
                    } else {
                        appendLog("Verification completed: all " + unchanged + " file(s) match baseline.");
                        setBusy(false, "Verified clean (" + unchanged + " files)", TraceGuardTheme.STATUS_UNCHANGED);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setBusy(false, "Verification interrupted", TraceGuardTheme.STATUS_FAILURE);
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    appendLog("ERROR during verification: " + safeMessage(cause));
                    setBusy(false, "Verification failed", TraceGuardTheme.STATUS_FAILURE);
                    showError("Verification Failed", safeMessage(cause));
                }
            }
        }.execute();
    }

    void runExportWorker(Path outputDir, IntegrityReport report, ReportMetadata metadata, boolean txt) {
        String kind = txt ? "TXT" : "CSV";
        setBusy(true, "Exporting " + kind + " report...");

        new SwingWorker<Path, Void>() {
            @Override
            protected Path doInBackground() throws Exception {
                return txt
                        ? controller.exportTxtReport(outputDir, report, metadata)
                        : controller.exportCsvReport(outputDir, report, metadata);
            }

            @Override
            protected void done() {
                try {
                    Path exported = get();
                    appendLog(kind + " report exported: " + exported);
                    setBusy(false, kind + " report exported", TraceGuardTheme.STATUS_UNCHANGED);
                    JOptionPane.showMessageDialog(
                            TraceGuardFrame.this,
                            kind + " report exported successfully:\n" + exported,
                            "Report Exported",
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    setBusy(false, "Export interrupted", TraceGuardTheme.STATUS_FAILURE);
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    appendLog("ERROR exporting " + kind + " report: " + safeMessage(cause));
                    setBusy(false, "Report export failed", TraceGuardTheme.STATUS_FAILURE);
                    showError("Report Export Failed", safeMessage(cause));
                }
            }
        }.execute();
    }

    private void setBusy(boolean busy, String statusText) {
        setBusy(busy, statusText, TraceGuardTheme.ACCENT_BLUE);
    }

    private void setBusy(boolean busy, String statusText, Color statusColor) {
        this.busy = busy;
        progressBar.setIndeterminate(busy);
        progressBar.setVisible(busy);
        setStatus(statusText, statusColor);
        updateActionStates();
    }

    private void setStatus(String text, Color color) {
        statusBadgeLabel.setText(text);
        statusBadgeLabel.setForeground(color);
    }

    private void updateActionStates() {
        boolean enabled = !busy;
        selectDirectoryButton.setEnabled(enabled);
        selectBaselineButton.setEnabled(enabled);
        createBaselineButton.setEnabled(enabled && selectedDirectory != null);
        verifyButton.setEnabled(enabled && selectedDirectory != null && selectedBaseline != null);
        exportTxtButton.setEnabled(enabled && lastReport != null);
        exportCsvButton.setEnabled(enabled && lastReport != null);
    }

    void setSelectedDirectory(Path dir) {
        this.selectedDirectory = dir;
        if (dir == null) {
            directoryField.setText("(No monitored directory selected)");
            directoryField.setForeground(TraceGuardTheme.TEXT_MUTED);
        } else {
            directoryField.setText(dir.toString());
            directoryField.setForeground(TraceGuardTheme.TEXT_PRIMARY);
        }
        updateActionStates();
    }

    void setSelectedBaseline(Path baseline) {
        this.selectedBaseline = baseline;
        if (baseline == null) {
            baselineField.setText("(No baseline file selected)");
            baselineField.setForeground(TraceGuardTheme.TEXT_MUTED);
        } else {
            baselineField.setText(baseline.toString());
            baselineField.setForeground(TraceGuardTheme.TEXT_PRIMARY);
        }
        updateActionStates();
    }

    private void appendLog(String message) {
        String line = "[" + LOG_TIME_FORMAT.format(LocalTime.now()) + "] " + message + "\n";
        activityLogArea.append(line);
        activityLogArea.setCaretPosition(activityLogArea.getDocument().getLength());
    }

    private void showError(String title, String message) {
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.ERROR_MESSAGE);
    }

    private static String safeMessage(Throwable ex) {
        String msg = ex.getMessage();
        return (msg == null || msg.isBlank()) ? ex.getClass().getSimpleName() : msg;
    }

    // Accessors for verification/testing on EDT
    public DashboardPanel getDashboardPanel() {
        return dashboardPanel;
    }

    public ResultsTableModel getResultsTableModel() {
        return resultsTableModel;
    }

    public String getActivityLogText() {
        return activityLogArea.getText();
    }

    public String getStatusText() {
        return statusBadgeLabel.getText();
    }

    public boolean isBusy() {
        return busy;
    }

    public static void ensureEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Must be called on the Swing Event Dispatch Thread");
        }
    }

    private static final class ResultsCellRenderer extends DefaultTableCellRenderer {

        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(
                JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component comp = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (!(comp instanceof JComponent jc)) {
                return comp;
            }
            jc.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));

            if (!isSelected) {
                setBackground(row % 2 == 0 ? TraceGuardTheme.BG_INPUT : TraceGuardTheme.BG_TABLE_ALT);
            }

            if (column == 0) {
                String status = value != null ? value.toString() : "";
                setFont(TraceGuardTheme.FONT_BUTTON);
                setForeground(TraceGuardTheme.colorForStatus(status));
                setHorizontalAlignment(SwingConstants.LEFT);
            } else if (column == 2 || column == 3) {
                setFont(TraceGuardTheme.FONT_MONO);
                setForeground(TraceGuardTheme.TEXT_MUTED);
                setHorizontalAlignment(SwingConstants.LEFT);
            } else if (column == 4 || column == 5) {
                setFont(TraceGuardTheme.FONT_MONO);
                setForeground(TraceGuardTheme.TEXT_PRIMARY);
                setHorizontalAlignment(SwingConstants.RIGHT);
            } else {
                setFont(TraceGuardTheme.FONT_BODY);
                setForeground(TraceGuardTheme.TEXT_PRIMARY);
                setHorizontalAlignment(SwingConstants.LEFT);
            }
            return comp;
        }
    }
}
