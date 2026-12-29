package de.zugferdkonverter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Legt PDFs im Ausgabeordner ab und merkt sich die zuletzt erzeugten für Vorschau und Download.
 * <p>
 * Die neuesten bleiben zusätzlich im Speicher, weil Programme wie Paperless den Ordner sofort leeren.
 */
final class OutputStore {

    private static final int MAX_REMEMBERED = 1000;
    private static final String TEMPORARY_PREFIX = ".zugferd-konverter-";

    private final Path directory;
    private final long cacheBytes;
    /** Älteste zuerst. Zugriff nur mit Sperre auf diesem Objekt. */
    private final Map<String, Document> documents = new LinkedHashMap<>();
    private long cached;

    record Stored(String id, String fileName) {
    }

    record Pdf(String fileName, InputStream content) {
    }

    /**
     * @param file    Ablageort oder null, wenn dort inzwischen ein anderes PDF liegt
     * @param content Inhalt oder null, wenn er nicht mehr im Speicher ist
     */
    private record Document(String fileName, Path file, byte[] content) {
    }

    /** @param cacheBytes so viele Bytes an PDFs bleiben höchstens im Speicher */
    OutputStore(Path directory, long cacheBytes) throws IOException {
        this.directory = Files.createDirectories(directory);
        this.cacheBytes = cacheBytes;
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
            target = SafeFiles.moveToFreeName(temporary, directory, SafeFiles.baseName(xmlFileName) + Text.FILE_SUFFIX.get(), ".pdf");
        } finally {
            Files.deleteIfExists(temporary);
        }
        String id = UUID.randomUUID().toString();
        remember(id, new Document(target.getFileName().toString(), target, pdf));
        return new Stored(id, target.getFileName().toString());
    }

    Optional<Pdf> find(String id) throws IOException {
        Document document;
        synchronized (documents) {
            document = documents.get(id);
        }
        if (document == null) {
            return Optional.empty();
        }
        if (document.content() != null) {
            return Optional.of(new Pdf(document.fileName(), new ByteArrayInputStream(document.content())));
        }
        try {
            return Optional.of(new Pdf(document.fileName(), Files.newInputStream(document.file())));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    boolean isWritable() {
        return Files.isWritable(directory);
    }

    private void remember(String id, Document added) {
        synchronized (documents) {
            // Der Name war wieder frei, weil jemand das alte PDF abgeholt hat. Dessen ID darf nie das neue liefern.
            documents.replaceAll((other, document) -> added.file().equals(document.file())
                    ? new Document(document.fileName(), null, document.content()) : document);
            documents.put(id, added);
            cached += added.content().length;

            int surplus = documents.size() - MAX_REMEMBERED;
            for (Map.Entry<String, Document> entry : documents.entrySet()) {
                Document document = entry.getValue();
                if (document.content() != null && (cached > cacheBytes || surplus > 0)) {
                    cached -= document.content().length;
                    entry.setValue(new Document(document.fileName(), document.file(), null));
                }
                surplus--;
            }
            documents.values().removeIf(document -> document.content() == null && document.file() == null);
            while (documents.size() > MAX_REMEMBERED) {
                documents.remove(documents.keySet().iterator().next());
            }
        }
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
