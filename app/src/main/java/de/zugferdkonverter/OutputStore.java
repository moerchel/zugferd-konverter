package de.zugferdkonverter;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Legt PDFs im Ausgabeordner ab und merkt sich die zuletzt erzeugten für Vorschau und Download. */
final class OutputStore {

    private static final int MAX_REMEMBERED = 1000;
    private static final String SUFFIX = "_Lesekopie";
    private static final String TEMPORARY_PREFIX = ".zugferd-konverter-";

    private final Path directory;
    private final Map<String, Path> documents = Collections.synchronizedMap(new LinkedHashMap<>() {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Path> eldest) {
            return size() > MAX_REMEMBERED;
        }
    });

    record Stored(String id, String fileName) {
    }

    OutputStore(Path directory) throws IOException {
        this.directory = Files.createDirectories(directory);
        removeLeftovers();
    }

    /**
     * Speichert das PDF unter einem freien Namen. Es erscheint erst, wenn es vollständig ist, damit
     * Programme, die den Ordner überwachen, keine halben Dateien einlesen.
     */
    Stored save(String xmlFileName, byte[] pdf) throws IOException {
        Path temporary = directory.resolve(TEMPORARY_PREFIX + UUID.randomUUID() + ".tmp");
        Path target;
        try {
            SafeFiles.writeDurably(temporary, pdf);
            target = SafeFiles.moveToFreeName(temporary, directory, SafeFiles.baseName(xmlFileName) + SUFFIX, ".pdf");
        } finally {
            Files.deleteIfExists(temporary);
        }
        String id = UUID.randomUUID().toString();
        documents.put(id, target);
        return new Stored(id, target.getFileName().toString());
    }

    Optional<Path> find(String id) {
        return Optional.ofNullable(documents.get(id)).filter(Files::isRegularFile);
    }

    boolean isWritable() {
        return Files.isWritable(directory);
    }

    /** Reste nach einem Absturz. */
    private void removeLeftovers() throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, TEMPORARY_PREFIX + "*.tmp")) {
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
        }
    }
}
