package com.traceguard.gui;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridLayout;

/**
 * Displays the six integrity summary KPI cards across the top of the workspace.
 */
public final class DashboardPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final StatusCard totalCard;
    private final StatusCard unchangedCard;
    private final StatusCard modifiedCard;
    private final StatusCard newCard;
    private final StatusCard deletedCard;
    private final StatusCard unverifiedCard;

    public DashboardPanel() {
        setLayout(new GridLayout(1, 6, 10, 0));
        setBackground(TraceGuardTheme.BG_WINDOW);

        this.totalCard = new StatusCard("TOTAL FILES", TraceGuardTheme.ACCENT_BLUE);
        this.unchangedCard = new StatusCard("UNCHANGED", TraceGuardTheme.STATUS_UNCHANGED);
        this.modifiedCard = new StatusCard("MODIFIED", TraceGuardTheme.STATUS_MODIFIED);
        this.newCard = new StatusCard("NEW", TraceGuardTheme.STATUS_NEW);
        this.deletedCard = new StatusCard("DELETED", TraceGuardTheme.STATUS_DELETED);
        this.unverifiedCard = new StatusCard("UNVERIFIED", TraceGuardTheme.STATUS_UNVERIFIED);

        add(totalCard);
        add(unchangedCard);
        add(modifiedCard);
        add(newCard);
        add(deletedCard);
        add(unverifiedCard);
    }

    /**
     * Updates all six summary cards after a verification run.
     */
    public void updateCounts(
            int totalFiles,
            int unchanged,
            int modified,
            int added,
            int deleted,
            int unverified) {
        totalCard.setCount(totalFiles);
        unchangedCard.setCount(unchanged);
        modifiedCard.setCount(modified);
        newCard.setCount(added);
        deletedCard.setCount(deleted);
        unverifiedCard.setCount(unverified);
    }

    /**
     * Updates the total count when a baseline is loaded or created before verification runs.
     */
    public void showBaselineCountOnly(int baselineTotal) {
        totalCard.setCount(baselineTotal);
        unchangedCard.setPlaceholder();
        modifiedCard.setPlaceholder();
        newCard.setPlaceholder();
        deletedCard.setPlaceholder();
        unverifiedCard.setPlaceholder();
    }

    /**
     * Resets all cards to placeholder values.
     */
    public void reset() {
        totalCard.setPlaceholder();
        unchangedCard.setPlaceholder();
        modifiedCard.setPlaceholder();
        newCard.setPlaceholder();
        deletedCard.setPlaceholder();
        unverifiedCard.setPlaceholder();
    }

    private static final class StatusCard extends JPanel {

        private static final long serialVersionUID = 1L;

        private final JLabel valueLabel;

        StatusCard(String title, Color accentColor) {
            setLayout(new BorderLayout(0, 4));
            setBackground(TraceGuardTheme.BG_CARD);
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(2, 1, 1, 1, accentColor),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)));

            JLabel titleLabel = new JLabel(title, SwingConstants.LEFT);
            titleLabel.setFont(TraceGuardTheme.FONT_CARD_LABEL);
            titleLabel.setForeground(TraceGuardTheme.TEXT_MUTED);

            this.valueLabel = new JLabel("0", SwingConstants.LEFT);
            this.valueLabel.setFont(TraceGuardTheme.FONT_CARD_VALUE);
            this.valueLabel.setForeground(accentColor);

            add(titleLabel, BorderLayout.NORTH);
            add(valueLabel, BorderLayout.CENTER);
        }

        void setCount(int count) {
            valueLabel.setText(Integer.toString(count));
        }

        void setPlaceholder() {
            valueLabel.setText("-");
        }
    }
}
