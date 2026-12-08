package com.traceguard;

import com.traceguard.cli.TraceGuardCli;

/**
 * Application entry point for the TraceGuard command-line interface.
 */
public final class Main {

    private Main() {
    }

    /**
     * Launches the TraceGuard CLI and exits with the resulting status code.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        int exitCode = new TraceGuardCli().run(args);
        System.exit(exitCode);
    }
}
