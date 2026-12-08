package com.traceguard.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Computes lowercase hexadecimal SHA-256 digests using bounded buffered streaming.
 */
public final class FileHasher {

    private static final String ALGORITHM = "SHA-256";
    private static final int DEFAULT_BUFFER_SIZE = 64 * 1024;
    private static final HexFormat LOWERCASE_HEX = HexFormat.of();

    private final int bufferSize;

    /**
     * Creates a {@code FileHasher} with the default 64 KiB streaming buffer.
     */
    public FileHasher() {
        this(DEFAULT_BUFFER_SIZE);
    }

    /**
     * Creates a {@code FileHasher} with a custom positive buffer size in bytes.
     *
     * @param bufferSize buffer size in bytes (must be {@code > 0})
     */
    public FileHasher(int bufferSize) {
        if (bufferSize <= 0) {
            throw new IllegalArgumentException("bufferSize must be positive: " + bufferSize);
        }
        this.bufferSize = bufferSize;
    }

    /**
     * Computes the lowercase hexadecimal SHA-256 hash of a regular file without loading it fully into memory.
     *
     * @param filePath path to the regular file to hash
     * @return 64-character lowercase hexadecimal SHA-256 digest
     * @throws IOException if the path does not exist, is not a regular file, or cannot be read
     */
    public String hashFile(Path filePath) throws IOException {
        Objects.requireNonNull(filePath, "filePath must not be null");

        if (!Files.exists(filePath, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(filePath.toString());
        }
        if (Files.isSymbolicLink(filePath)) {
            throw new IOException("Refusing to hash symbolic link: " + filePath);
        }
        if (Files.isDirectory(filePath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Cannot hash directory: " + filePath);
        }
        if (!Files.isRegularFile(filePath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Path is not a regular file: " + filePath);
        }

        MessageDigest digest = createSha256Digest();
        byte[] buffer = new byte[bufferSize];
        try (InputStream input = Files.newInputStream(filePath)) {
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                if (bytesRead > 0) {
                    digest.update(buffer, 0, bytesRead);
                }
            }
        }
        return LOWERCASE_HEX.formatHex(digest.digest());
    }

    private static MessageDigest createSha256Digest() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable in this JVM", ex);
        }
    }
}
