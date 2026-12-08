package com.traceguard.core;

/**
 * Integrity classification of a file when comparing a baseline against a current scan.
 */
public enum IntegrityStatus {
    UNCHANGED,
    MODIFIED,
    NEW,
    DELETED
}
