package de.zugferdkonverter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Wandelt XML-Dateien aus dem Eingangsordner um und verschiebt sie danach.
 * <p>
 * Fragt regelmäßig ab, statt auf Dateisystem-Ereignisse zu warten: Die fehlen auf Netzlaufwerken oft.
 */
final class InputWatcher {

    private static final Logger LOG = LoggerFactory.getLogger(InputWatcher.class);
    private static final int INTERVAL_SECONDS = 5;
    private static final Duration PAUSE = Duration.ofMinutes(1);
    private static final Duration STOP_LIMIT = Duration.ofSeconds(8);

    private final Path directory;
    private final ConversionService service;
    private final int maxBytes;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "eingangsordner");
        thread.setDaemon(true);
        return thread;
    });

    /** Nach einer Störung, etwa vollem Datenträger, erst ab diesem Zeitpunkt weitermachen. */
    private Instant pausedUntil = Instant.MIN;
    /** Stand der Dateien bei der letzten Abfrage. */
    private Map<Path, State> previous = Map.of();
    /** Verarbeitet, ließ sich aber nicht verschieben. Verhindert endlose Wiederholung. */
    private final Map<Path, State> stuck = new HashMap<>();

    private record State(long size, long modified) {
    }

    InputWatcher(Path directory, ConversionService service, int maxBytes) {
        this.directory = directory;
        this.service = service;
        this.maxBytes = maxBytes;
    }

    void start() {
        executor.scheduleWithFixedDelay(() -> {
            try {
                poll();
            } catch (IOException | RuntimeException e) {
                LOG.error("Eingangsordner nicht lesbar: {}", directory, e);
            }
        }, INTERVAL_SECONDS, INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    /** Verarbeitet alle Dateien, die sich seit der letzten Abfrage nicht verändert haben. */
    void poll() throws IOException {
        if (Instant.now().isBefore(pausedUntil)) {
            return;
        }
        // Vorab prüfen, sonst entstünde bei jedem Neustart eine weitere Kopie derselben Rechnung
        if (!Files.isWritable(directory)) {
            LOG.error("Keine Schreibrechte im Eingangsordner {}, Dateien bleiben liegen", directory);
            pausedUntil = Instant.now().plus(PAUSE);
            return;
        }
        Map<Path, State> current = new HashMap<>();
        List<Path> files;
        try (Stream<Path> entries = Files.list(directory)) {
            files = entries.filter(InputWatcher::isCandidate).sorted().toList();
        }
        for (Path file : files) {
            try {
                BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                current.put(file, new State(attributes.size(), attributes.lastModifiedTime().toMillis()));
            } catch (IOException e) {
                LOG.debug("Datei ist inzwischen verschwunden: {}", file);
            }
        }
        stuck.keySet().retainAll(current.keySet());
        Set<Path> finished = new HashSet<>();
        for (Path file : files) {
            State state = current.get(file);
            if (state != null && state.equals(previous.get(file)) && !state.equals(stuck.get(file))) {
                if (!process(file, state)) {
                    pausedUntil = Instant.now().plus(PAUSE);
                    break;
                }
                finished.add(file);
            }
        }
        current.keySet().removeAll(finished);
        // Nicht verschobene Dateien weiter kennen, damit "stuck" beim nächsten Mal greift
        stuck.forEach(current::put);
        previous = current;
    }

    /** @return false, wenn eine Störung vorliegt, die nichts mit der Datei zu tun hat. Sie bleibt dann liegen. */
    private boolean process(Path file, State state) {
        String error = null;
        try {
            service.convert(file.getFileName().toString(), read(file));
        } catch (TemporaryException e) {
            return false;
        } catch (InvoiceException e) {
            error = e.getMessage();
        } catch (IOException e) {
            error = Text.FILE_UNREADABLE.get();
            LOG.warn("Nicht lesbar: {}", file, e);
        }
        try {
            Path target = Files.createDirectories(directory.resolve((error == null ? Text.FOLDER_DONE : Text.FOLDER_FAILED).get()));
            Path moved = SafeFiles.moveToFreeName(file, target, SafeFiles.baseName(file.getFileName().toString()), ".xml");
            if (error != null) {
                Files.writeString(moved.resolveSibling(moved.getFileName() + ".txt"), error + System.lineSeparator(),
                        StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            stuck.put(file, state);
            LOG.error("Datei lässt sich nicht verschieben, bitte Schreibrechte prüfen: {}", file, e);
        }
        return true;
    }

    private byte[] read(Path file) throws IOException, InvoiceException {
        // Begrenzt lesen, denn die Datei könnte seit der Größenabfrage gewachsen sein
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = in.readNBytes(maxBytes + 1);
            if (data.length > maxBytes) {
                throw new InvoiceException(Text.FILE_TOO_LARGE.get());
            }
            return data;
        }
    }

    private static boolean isCandidate(Path file) {
        String name = file.getFileName().toString();
        return name.toLowerCase(Locale.ROOT).endsWith(".xml") && !name.startsWith(".")
                && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * Beendet alle gemeinsam und lässt laufende Umwandlungen zu Ende kommen. Die Wartezeit gilt für alle
     * zusammen, weil Docker den Container nach 10 Sekunden abbricht.
     */
    static void closeAll(List<InputWatcher> watchers) {
        watchers.forEach(watcher -> watcher.executor.shutdown());
        long deadline = System.nanoTime() + STOP_LIMIT.toNanos();
        try {
            for (InputWatcher watcher : watchers) {
                if (!watcher.executor.awaitTermination(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                    watcher.executor.shutdownNow();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
