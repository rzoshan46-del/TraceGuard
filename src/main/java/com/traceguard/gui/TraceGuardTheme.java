package com.traceguard.gui;

import com.traceguard.core.IntegrityStatus;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;

/**
 * Centralized dark cybersecurity color palette, typography, and component styling helpers.
 */
final class TraceGuardTheme {

    static final Color BG_WINDOW = new Color(15, 20, 28);
    static final Color BG_SURFACE = new Color(22, 30, 41);
    static final Color BG_CARD = new Color(28, 37, 51);
    static final Color BG_INPUT = new Color(18, 24, 34);
    static final Color BG_TABLE_ALT = new Color(25, 34, 47);
    static final Color BG_SELECTION = new Color(37, 63, 102);

    static final Color BORDER = new Color(45, 58, 77);
    static final Color ACCENT_BLUE = new Color(59, 130, 246);
    static final Color ACCENT_BLUE_HOVER = new Color(37, 99, 235);
    static final Color BTN_SECONDARY = new Color(36, 48, 66);

    static final Color TEXT_PRIMARY = new Color(230, 237, 243);
    static final Color TEXT_MUTED = new Color(139, 152, 169);

    static final Color STATUS_UNCHANGED = new Color(34, 197, 94);
    static final Color STATUS_MODIFIED = new Color(245, 158, 11);
    static final Color STATUS_NEW = new Color(56, 189, 248);
    static final Color STATUS_DELETED = new Color(239, 68, 68);
    static final Color STATUS_UNVERIFIED = new Color(249, 115, 22);
    static final Color STATUS_FAILURE = new Color(220, 38, 38);

    static final Font FONT_TITLE = new Font("SansSerif", Font.BOLD, 20);
    static final Font FONT_SUBTITLE = new Font("SansSerif", Font.PLAIN, 12);
    static final Font FONT_SECTION = new Font("SansSerif", Font.BOLD, 13);
    static final Font FONT_BODY = new Font("SansSerif", Font.PLAIN, 12);
    static final Font FONT_BUTTON = new Font("SansSerif", Font.BOLD, 12);
    static final Font FONT_CARD_VALUE = new Font("SansSerif", Font.BOLD, 24);
    static final Font FONT_CARD_LABEL = new Font("SansSerif", Font.BOLD, 11);
    static final Font FONT_MONO = new Font("Monospaced", Font.PLAIN, 12);

    private TraceGuardTheme() {
    }

    static Border cardBorder() {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1),
                BorderFactory.createEmptyBorder(10, 12, 10, 12));
    }

    static Border panelBorder(String title) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1),
                BorderFactory.createEmptyBorder(10, 12, 10, 12));
    }

    static JButton primaryButton(String text) {
        return styleButton(new JButton(text), ACCENT_BLUE, TEXT_PRIMARY, ACCENT_BLUE_HOVER);
    }

    static JButton secondaryButton(String text) {
        return styleButton(new JButton(text), BTN_SECONDARY, TEXT_PRIMARY, BORDER);
    }

    private static JButton styleButton(JButton button, Color bg, Color fg, Color borderColor) {
        button.setBackground(bg);
        button.setForeground(fg);
        button.setFont(FONT_BUTTON);
        button.setOpaque(true);
        button.setContentAreaFilled(true);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor, 1),
                BorderFactory.createEmptyBorder(7, 13, 7, 13)));
        return button;
    }

    static Color colorForStatus(String status) {
        if (IntegrityStatus.UNCHANGED.name().equals(status)) {
            return STATUS_UNCHANGED;
        }
        if (IntegrityStatus.MODIFIED.name().equals(status)) {
            return STATUS_MODIFIED;
        }
        if (IntegrityStatus.NEW.name().equals(status)) {
            return STATUS_NEW;
        }
        if (IntegrityStatus.DELETED.name().equals(status)) {
            return STATUS_DELETED;
        }
        if ("UNVERIFIED".equals(status)) {
            return STATUS_UNVERIFIED;
        }
        if ("SCAN_FAILURE".equals(status)) {
            return STATUS_FAILURE;
        }
        return TEXT_PRIMARY;
    }
}
