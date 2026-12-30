package de.zugferdkonverter;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** File operations that overwrite nothing and leave no partial files behind. */
final class SafeFiles {

    /** Linux allows 255 bytes per name. The rest is reserved for suffix, number and extension. */
    private static final int MAX_NAME_BYTES = 200;

    private SafeFiles() {
    }

    /** Moves to {@code base + extension}, or to {@code base_2 + extension} and so on if the name is taken. */
    static Path moveToFreeName(Path source, Path directory, String base, String extension) throws IOException {
        for (int number = 1; ; number++) {
            Path target = directory.resolve(base + (number == 1 ? "" : "_" + number) + extension);
            try {
                // Without REPLACE_EXISTING, so that an existing file is never lost
                return Files.move(source, target);
            } catch (FileAlreadyExistsException e) {
                // next number
            }
        }
    }

    /** Writes through to the disk, so that no empty file is left after a power failure. */
    static void writeDurably(Path file, byte[] data) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(data);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
    }

    /** File name without path and XML extension, without invisible characters and those not allowed by Windows or Linux. */
    static String baseName(String fileName) {
        String name = fileName == null ? "" : fileName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        if (name.regionMatches(true, name.length() - 4, ".xml", 0, 4)) {
            name = name.substring(0, name.length() - 4);
        }
        name = name.replaceAll("[\\p{C}<>:\"|?*]", "_").strip().replaceAll("^\\.+", "");
        name = shorten(name).strip();
        return name.isEmpty() ? Text.FILE_FALLBACK.get() : name;
    }

    /** Truncates at whole characters, measured in UTF-8 bytes. */
    private static String shorten(String name) {
        int bytes = 0;
        for (int i = 0; i < name.length(); ) {
            int codePoint = name.codePointAt(i);
            bytes += Character.toString(codePoint).getBytes(StandardCharsets.UTF_8).length;
            if (bytes > MAX_NAME_BYTES) {
                return name.substring(0, i);
            }
            i += Character.charCount(codePoint);
        }
        return name;
    }
}
