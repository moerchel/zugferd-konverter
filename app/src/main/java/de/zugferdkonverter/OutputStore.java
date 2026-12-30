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
 * Stores PDFs in the output folder and remembers the most recent ones for preview and download.
 * <p>
 * The newest also stay in memory, because programs such as Paperless empty the folder immediately.
 */
final class OutputStore {

    private static final int MAX_REMEMBERED = 1000;
    private static final String TEMPORARY_PREFIX = ".zugferd-konverter-";

    private final Path directory;
    private final long cacheBytes;
    /** Oldest first. Access only while holding the lock on this object. */
    private final Map<String, Document> documents = new LinkedHashMap<>();
    private long cached;

    record Stored(String id, String fileName) {
    }

    record Pdf(String fileName, InputStream content) {
    }

    /**
     * @param file    storage location, or null if a different PDF is there by now
     * @param content content, or null if it is no longer in memory
     */
    private record Document(String fileName, Path file, byte[] content) {
    }

    /** @param cacheBytes maximum number of bytes of PDFs kept in memory */
    OutputStore(Path directory, long cacheBytes) throws IOException {
        this.directory = Files.createDirectories(directory);
        this.cacheBytes = cacheBytes;
        removeLeftovers();
    }

    /**
     * Saves the PDF under an unused name. It only appears once it is complete, so that programs
     * watching the folder do not read partial files.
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
            // The name was free again because someone picked up the old PDF. Its ID must never return the new one.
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

    /** Leftovers after a crash. */
    private void removeLeftovers() throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, TEMPORARY_PREFIX + "*.tmp")) {
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
        }
    }
}
