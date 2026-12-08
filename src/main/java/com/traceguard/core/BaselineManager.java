package com.traceguard.core;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Persists and loads TraceGuard baselines using a versioned, percent-encoded, integrity-checked format.
 */
public final class BaselineManager {

    public static final int CURRENT_FORMAT_VERSION = 1;
    static final long MAX_BASELINE_FILE_BYTES = 64L * 1024L * 1024L;

    private static final String HEADER_KEY = "TRACEGUARD_BASELINE";
    private static final String CREATED_AT_KEY = "CREATED_AT";
    private static final String ENTRY_COUNT_KEY = "ENTRY_COUNT";
    private static final String RECORD_KEY = "RECORD";
    private static final String DIGEST_KEY = "DIGEST";
    private static final HexFormat LOWERCASE_HEX = HexFormat.of();

    /**
     * Saves a baseline without overwriting an existing file.
     *
     * @param baselineFile destination baseline file path
     * @param records      records to persist
     * @return the persisted {@link Baseline}
     * @throws IOException if the file already exists or writing fails
     */
    public Baseline save(Path baselineFile, Collection<FileRecord> records) throws IOException {
        return save(baselineFile, records, false);
    }

    /**
     * Saves the records from a {@link ScanResult} without overwriting an existing file.
     *
     * @param baselineFile destination baseline file path
     * @param scanResult   scan result whose records will be persisted
     * @return the persisted {@link Baseline}
     * @throws IOException if the file already exists, the scan has failures, or writing fails
     */
    public Baseline save(Path baselineFile, ScanResult scanResult) throws IOException {
        Objects.requireNonNull(scanResult, "scanResult must not be null");
        if (scanResult.hasFailures()) {
            throw new IOException(
                    "Refusing to create baseline from an incomplete scan with "
                            + scanResult.getFailures().size()
                            + " failure(s)");
        }
        return save(baselineFile, scanResult.getRecordList(), false);
    }

    /**
     * Saves a baseline to {@code baselineFile}.
     *
     * @param baselineFile destination baseline file path
     * @param records      records to persist
     * @param overwrite    whether an existing regular baseline file may be replaced
     * @return the persisted {@link Baseline}
     * @throws IOException if writing fails or {@code overwrite} is {@code false} and the file exists
     */
    public Baseline save(Path baselineFile, Collection<FileRecord> records, boolean overwrite) throws IOException {
        Objects.requireNonNull(baselineFile, "baselineFile must not be null");
        Objects.requireNonNull(records, "records must not be null");

        Path target = baselineFile.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Refusing to write baseline to symbolic link: " + target);
        }
        if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Baseline target path is a directory: " + target);
        }
        if (!overwrite && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(target.toString());
        }

        Baseline baseline = new Baseline(CURRENT_FORMAT_VERSION, Instant.now(), records);
        List<FileRecord> sortedRecords = new ArrayList<>(baseline.getRecordList());
        sortedRecords.sort(Comparator.comparing(FileRecord::getRelativePath));

        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Path tempDir = (parent != null) ? parent : target.toAbsolutePath().getParent();
        Path tempFile = Files.createTempFile(tempDir, ".traceguard-baseline-", ".tmp");
        try {
            writeFormattedBaseline(tempFile, baseline, sortedRecords);
            moveIntoPlace(tempFile, target, overwrite);
        } finally {
            Files.deleteIfExists(tempFile);
        }
        return baseline;
    }

    /**
     * Loads and validates a baseline file.
     *
     * @param baselineFile path to the baseline file
     * @return validated {@link Baseline}
     * @throws IOException if the file cannot be read or is malformed/corrupted
     */
    public Baseline load(Path baselineFile) throws IOException {
        Objects.requireNonNull(baselineFile, "baselineFile must not be null");
        Path target = baselineFile.toAbsolutePath().normalize();

        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException(target.toString());
        }
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Refusing to read baseline from symbolic link: " + target);
        }
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Baseline path is not a regular file: " + target);
        }
        long fileSize = Files.size(target);
        if (fileSize > MAX_BASELINE_FILE_BYTES) {
            throw new BaselineException(
                    "Baseline file exceeds maximum allowed size (" + MAX_BASELINE_FILE_BYTES + " bytes): "
                            + fileSize);
        }

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        Files.newInputStream(target),
                        StandardCharsets.UTF_8
                                .newDecoder()
                                .onMalformedInput(CodingErrorAction.REPORT)
                                .onUnmappableCharacter(CodingErrorAction.REPORT)))) {
            return parseAndValidate(reader);
        } catch (MalformedInputException ex) {
            throw new BaselineException("Baseline file contains invalid UTF-8 byte sequences", ex);
        } catch (CharacterCodingException ex) {
            throw new BaselineException("Baseline file contains undecodable characters", ex);
        }
    }

    private static void writeFormattedBaseline(
            Path destination, Baseline baseline, List<FileRecord> sortedRecords) throws IOException {
        MessageDigest digest = createSha256Digest();
        try (BufferedWriter writer = Files.newBufferedWriter(destination, StandardCharsets.UTF_8)) {
            writeLineAndUpdateDigest(writer, digest, HEADER_KEY + "\t" + baseline.getFormatVersion());
            writeLineAndUpdateDigest(writer, digest, CREATED_AT_KEY + "\t" + baseline.getCreatedAt());
            writeLineAndUpdateDigest(writer, digest, ENTRY_COUNT_KEY + "\t" + sortedRecords.size());

            for (FileRecord record : sortedRecords) {
                String line = RECORD_KEY
                        + "\t" + encodePath(record.getRelativePath())
                        + "\t" + record.getSha256Hash()
                        + "\t" + record.getSizeBytes()
                        + "\t" + record.getLastModified();
                writeLineAndUpdateDigest(writer, digest, line);
            }

            String checksum = LOWERCASE_HEX.formatHex(digest.digest());
            writer.write(DIGEST_KEY + "\t" + checksum);
            writer.write('\n');
        }
    }

    private static void writeLineAndUpdateDigest(BufferedWriter writer, MessageDigest digest, String line)
            throws IOException {
        writer.write(line);
        writer.write('\n');
        digest.update(line.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\n');
    }

    private static void moveIntoPlace(Path tempFile, Path target, boolean overwrite) throws IOException {
        if (overwrite) {
            try {
                Files.move(
                        tempFile,
                        target,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return;
        }

        try {
            Files.move(tempFile, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tempFile, target);
        }
    }

    private static Baseline parseAndValidate(BufferedReader reader) throws IOException {
        MessageDigest digest = createSha256Digest();

        String headerLine = readRequiredLine(reader, "header");
        updateDigest(digest, headerLine);
        String[] headerParts = splitExact(headerLine, 2, "header");
        if (!HEADER_KEY.equals(headerParts[0])) {
            throw new BaselineException("Invalid baseline header");
        }
        int version = parseNonNegativeInt(headerParts[1], "format version");
        if (version != CURRENT_FORMAT_VERSION) {
            throw new BaselineException("Unsupported baseline format version: " + version);
        }

        String createdLine = readRequiredLine(reader, "CREATED_AT");
        updateDigest(digest, createdLine);
        String[] createdParts = splitExact(createdLine, 2, "CREATED_AT");
        if (!CREATED_AT_KEY.equals(createdParts[0])) {
            throw new BaselineException("Expected CREATED_AT line");
        }
        Instant createdAt = parseInstant(createdParts[1], "CREATED_AT");

        String countLine = readRequiredLine(reader, "ENTRY_COUNT");
        updateDigest(digest, countLine);
        String[] countParts = splitExact(countLine, 2, "ENTRY_COUNT");
        if (!ENTRY_COUNT_KEY.equals(countParts[0])) {
            throw new BaselineException("Expected ENTRY_COUNT line");
        }
        int expectedCount = parseNonNegativeInt(countParts[1], "ENTRY_COUNT");

        List<FileRecord> records = new ArrayList<>();
        String line;
        boolean digestFound = false;
        while ((line = reader.readLine()) != null) {
            if (line.startsWith(DIGEST_KEY + "\t")) {
                String[] digestParts = splitExact(line, 2, "DIGEST");
                String expectedChecksum = LOWERCASE_HEX.formatHex(digest.digest());
                if (!expectedChecksum.equals(digestParts[1])) {
                    throw new BaselineException("Baseline integrity digest mismatch");
                }
                digestFound = true;
                break;
            }
            updateDigest(digest, line);
            records.add(parseRecordLine(line));
        }

        if (!digestFound) {
            throw new BaselineException("Missing baseline integrity digest (file may be truncated)");
        }
        if (reader.readLine() != null) {
            throw new BaselineException("Unexpected trailing content after DIGEST line");
        }
        if (records.size() != expectedCount) {
            throw new BaselineException(
                    "Baseline entry count mismatch: expected " + expectedCount + ", found " + records.size());
        }

        try {
            return new Baseline(version, createdAt, records);
        } catch (IllegalArgumentException ex) {
            throw new BaselineException("Invalid baseline record collection: " + ex.getMessage(), ex);
        }
    }

    private static FileRecord parseRecordLine(String line) throws BaselineException {
        String[] parts = splitExact(line, 5, "RECORD");
        if (!RECORD_KEY.equals(parts[0])) {
            throw new BaselineException("Unexpected line type in baseline: " + parts[0]);
        }
        String relativePath = decodePath(parts[1]);
        long sizeBytes = parseNonNegativeLong(parts[3], "file size");
        Instant lastModified = parseInstant(parts[4], "lastModified");
        try {
            return new FileRecord(relativePath, parts[2], sizeBytes, lastModified);
        } catch (IllegalArgumentException ex) {
            throw new BaselineException("Invalid file record in baseline: " + ex.getMessage(), ex);
        }
    }

    private static String readRequiredLine(BufferedReader reader, String fieldName) throws IOException {
        String line = reader.readLine();
        if (line == null) {
            throw new BaselineException("Unexpected end of baseline file while reading " + fieldName);
        }
        return line;
    }

    private static String[] splitExact(String line, int expectedFields, String context) throws BaselineException {
        String[] parts = line.split("\t", -1);
        if (parts.length != expectedFields) {
            throw new BaselineException(
                    "Malformed " + context + " line: expected " + expectedFields + " fields, found " + parts.length);
        }
        return parts;
    }

    private static int parseNonNegativeInt(String value, String fieldName) throws BaselineException {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 0) {
                throw new BaselineException(fieldName + " must not be negative: " + value);
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new BaselineException("Invalid integer for " + fieldName + ": " + value, ex);
        }
    }

    private static long parseNonNegativeLong(String value, String fieldName) throws BaselineException {
        try {
            long parsed = Long.parseLong(value);
            if (parsed < 0) {
                throw new BaselineException(fieldName + " must not be negative: " + value);
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new BaselineException("Invalid integer for " + fieldName + ": " + value, ex);
        }
    }

    private static Instant parseInstant(String value, String fieldName) throws BaselineException {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            throw new BaselineException("Invalid timestamp for " + fieldName + ": " + value, ex);
        }
    }

    private static void updateDigest(MessageDigest digest, String line) {
        digest.update(line.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\n');
    }

    private static MessageDigest createSha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable in this JVM", ex);
        }
    }

    private static String encodePath(String relativePath) {
        byte[] bytes = relativePath.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(bytes.length);
        for (byte b : bytes) {
            int unsigned = b & 0xFF;
            if (isUnreservedPathChar(unsigned)) {
                out.append((char) unsigned);
            } else {
                out.append('%');
                out.append(Character.toUpperCase(Character.forDigit((unsigned >> 4) & 0xF, 16)));
                out.append(Character.toUpperCase(Character.forDigit(unsigned & 0xF, 16)));
            }
        }
        return out.toString();
    }

    private static boolean isUnreservedPathChar(int ch) {
        return (ch >= 'A' && ch <= 'Z')
                || (ch >= 'a' && ch <= 'z')
                || (ch >= '0' && ch <= '9')
                || ch == '.'
                || ch == '_'
                || ch == '/'
                || ch == '-';
    }

    private static String decodePath(String encoded) throws BaselineException {
        if (encoded == null || encoded.isEmpty()) {
            throw new BaselineException("Encoded path must not be empty");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(encoded.length());
        for (int i = 0; i < encoded.length(); i++) {
            char ch = encoded.charAt(i);
            if (ch == '%') {
                if (i + 2 >= encoded.length()) {
                    throw new BaselineException("Incomplete percent-escape in encoded path");
                }
                int hi = Character.digit(encoded.charAt(i + 1), 16);
                int lo = Character.digit(encoded.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) {
                    throw new BaselineException("Invalid percent-escape in encoded path");
                }
                bytes.write((hi << 4) | lo);
                i += 2;
            } else if (ch <= 0x7F && isUnreservedPathChar(ch)) {
                bytes.write(ch);
            } else {
                throw new BaselineException("Illegal unescaped character in encoded path");
            }
        }
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString();
        } catch (CharacterCodingException ex) {
            throw new BaselineException("Malformed UTF-8 sequence in encoded path", ex);
        }
    }
}
