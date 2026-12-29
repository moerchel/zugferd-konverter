package de.zugferdkonverter;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Dateioperationen, die nichts überschreiben und keine halben Dateien hinterlassen. */
final class SafeFiles {

    /** Linux erlaubt 255 Bytes je Name. Der Rest bleibt für Zusatz, Nummer und Endung. */
    private static final int MAX_NAME_BYTES = 200;

    private SafeFiles() {
    }

    /** Verschiebt nach {@code base + extension}, bei belegtem Namen nach {@code base_2 + extension} und so weiter. */
    static Path moveToFreeName(Path source, Path directory, String base, String extension) throws IOException {
        for (int number = 1; ; number++) {
            Path target = directory.resolve(base + (number == 1 ? "" : "_" + number) + extension);
            try {
                // Ohne REPLACE_EXISTING, damit nie eine vorhandene Datei verloren geht
                return Files.move(source, target);
            } catch (FileAlreadyExistsException e) {
                // nächste Nummer
            }
        }
    }

    /** Schreibt bis auf den Datenträger, damit nach einem Stromausfall keine leere Datei übrig bleibt. */
    static void writeDurably(Path file, byte[] data) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(data);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
    }

    /** Dateiname ohne Pfad und XML-Endung, ohne unsichtbare Zeichen und solche, die Windows oder Linux nicht erlauben. */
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

    /** Kürzt auf ganze Zeichen, gerechnet in UTF-8-Bytes. */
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
