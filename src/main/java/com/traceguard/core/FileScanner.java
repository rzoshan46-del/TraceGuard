package com.traceguard.core;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Recursively scans a directory tree using Java NIO without following symbolic links.
 */
public final class FileScanner {

    private final FileHasher fileHasher;

    /**
     * Creates a {@code FileScanner} using a default {@link FileHasher}.
     */
    public FileScanner() {
        this(new FileHasher());
    }

    /**
     * Creates a {@code FileScanner} with the provided {@link FileHasher}.
     *
     * @param fileHasher hasher used to compute file digests
     */
    public FileScanner(FileHasher fileHasher) {
        this.fileHasher = Objects.requireNonNull(fileHasher, "fileHasher must not be null");
    }

    /**
     * Recursively scans regular files beneath {@code rootDirectory}.
     * Symbolic links are never followed and inaccessible files or subdirectories are recorded
     * as {@link ScanFailure} entries so they are not misclassified as deleted.
     *
     * @param rootDirectory directory to scan
     * @return scan result containing file records and any scan failures
     * @throws IOException if {@code rootDirectory} does not exist, is a symbolic link, or is not a readable directory
     */
    public ScanResult scan(Path rootDirectory) throws IOException {
        Objects.requireNonNull(rootDirectory, "rootDirectory must not be null");
        Path normalizedRoot = rootDirectory.toAbsolutePath().normalize();

        if (!Files.exists(normalizedRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(normalizedRoot.toString());
        }
        if (Files.isSymbolicLink(normalizedRoot)) {
            throw new IOException("Root directory must not be a symbolic link: " + normalizedRoot);
        }
        if (!Files.isDirectory(normalizedRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new NotDirectoryException(normalizedRoot.toString());
        }

        Map<String, FileRecord> records = new TreeMap<>();
        List<ScanFailure> failures = new ArrayList<>();

        Files.walkFileTree(
                normalizedRoot,
                EnumSet.noneOf(FileVisitOption.class),
                Integer.MAX_VALUE,
                new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        if (!dir.equals(normalizedRoot) && attrs.isSymbolicLink()) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (attrs.isSymbolicLink() || !attrs.isRegularFile()) {
                            return FileVisitResult.CONTINUE;
                        }
                        String relativePath = toNormalizedRelativePath(normalizedRoot, file);
                        try {
                            String hash = fileHasher.hashFile(file);
                            FileRecord record = new FileRecord(
                                    relativePath,
                                    hash,
                                    attrs.size(),
                                    attrs.lastModifiedTime().toInstant());
                            records.put(relativePath, record);
                        } catch (IOException | RuntimeException ex) {
                            failures.add(new ScanFailure(relativePath, formatFailureReason(ex), ex));
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                        if (file.equals(normalizedRoot)) {
                            throw exc;
                        }
                        String relativePath = toNormalizedRelativePath(normalizedRoot, file);
                        failures.add(new ScanFailure(relativePath, formatFailureReason(exc), exc));
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                        if (exc != null) {
                            if (dir.equals(normalizedRoot)) {
                                throw exc;
                            }
                            String relativePath = toNormalizedRelativePath(normalizedRoot, dir);
                            failures.add(new ScanFailure(relativePath, formatFailureReason(exc), exc));
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });

        return new ScanResult(normalizedRoot, records, failures);
    }

    private static String toNormalizedRelativePath(Path root, Path target) {
        Path relative = root.relativize(target);
        List<String> parts = new ArrayList<>(relative.getNameCount());
        for (Path segment : relative) {
            parts.add(segment.toString());
        }
        return FileRecord.normalizeAndValidateRelativePath(String.join("/", parts));
    }

    private static String formatFailureReason(Throwable ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return ex.getClass().getSimpleName() + ": " + message;
    }
}
