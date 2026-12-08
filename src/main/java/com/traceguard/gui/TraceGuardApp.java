package com.traceguard.gui;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Desktop GUI launcher for TraceGuard File Integrity Monitor.
 */
public final class TraceGuardApp {

    private TraceGuardApp() {
    }

    /**
     * Configures the cross-platform Swing Look & Feel and launches the main window on the EDT.
     *
     * @param args command-line arguments (unused)
     */
    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
            // Fall back to default Swing Look & Feel
        }

        SwingUtilities.invokeLater(() -> {
            TraceGuardFrame frame = new TraceGuardFrame();
            frame.setVisible(true);
        });
    }
}
