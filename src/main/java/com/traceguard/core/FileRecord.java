package com.traceguard.core;

import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable representation of a scanned regular file and its cryptographic digest.
 */
public final class FileRecord {

    private static final Pattern SHA256_HEX_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    private final String relativePath;
    private final String sha256Hash;
    private final long sizeBytes;
    private final Instant lastModified;

    /**
     * Creates a validated {@code FileRecord}.
     *
     * @param relativePath normalized relative path using {@code /} separators
     * @param sha256Hash   64-character lowercase hexadecimal SHA-256 digest
     * @param sizeBytes    file size in bytes (must be {@code >= 0})
     * @param lastModified last-modified timestamp (non-null)
     */
    public FileRecord(String relativePath, String sha256Hash, long sizeBytes, Instant lastModified) {
        this.relativePath = validateRelativePath(relativePath);
        this.sha256Hash = validateSha256Hash(sha256Hash);
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must not be negative: " + sizeBytes);
        }
        this.sizeBytes = sizeBytes;
        this.lastModified = Objects.requireNonNull(lastModified, "lastModified must not be null");
    }

    /**
     * Normalizes and validates a relative path string so paths are consistent across platforms.
     *
     * @param rawPath raw relative path
     * @return normalized path using {@code /} separators
     */
    public static String normalizeAndValidateRelativePath(String rawPath) {
        return validateRelativePath(rawPath);
    }

    private static String validateRelativePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new IllegalArgumentException("relativePath must not be null or blank");
        }
        String normalized = rawPath.replace('\\', '/');
        if (normalized.startsWith("/") || hasWindowsDrivePrefix(normalized)) {
            throw new IllegalArgumentException("relativePath must be relative: " + rawPath);
        }
        if (normalized.indexOf('\0') >= 0 || normalized.indexOf('\n') >= 0 || normalized.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("relativePath contains illegal control characters");
        }

        String[] segments = normalized.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("relativePath contains invalid segment: " + rawPath);
            }
        }
        return String.join("/", segments);
    }

    private static boolean hasWindowsDrivePrefix(String path) {
        return path.length() >= 2 && Character.isLetter(path.charAt(0)) && path.charAt(1) == ':';
    }

    private static String validateSha256Hash(String hash) {
        if (hash == null || !SHA256_HEX_PATTERN.matcher(hash).matches()) {
            throw new IllegalArgumentException("sha256Hash must be a 64-character lowercase hex string");
        }
        return hash;
    }

    public String getRelativePath() {
        return relativePath;
    }

    public String getSha256Hash() {
        return sha256Hash;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public Instant getLastModified() {
        return lastModified;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof FileRecord other)) {
            return false;
        }
        return sizeBytes == other.sizeBytes
                && relativePath.equals(other.relativePath)
                && sha256Hash.equals(other.sha256Hash)
                && lastModified.equals(other.lastModified);
    }

    @Override
    public int hashCode() {
        return Objects.hash(relativePath, sha256Hash, sizeBytes, lastModified);
    }

    @Override
    public String toString() {
        return "FileRecord{"
                + "relativePath='" + relativePath + '\''
                + ", sha256Hash='" + sha256Hash + '\''
                + ", sizeBytes=" + sizeBytes
                + ", lastModified=" + lastModified
                + '}';
    }
}
