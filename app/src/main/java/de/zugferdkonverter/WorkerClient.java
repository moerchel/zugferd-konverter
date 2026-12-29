package de.zugferdkonverter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

/**
 * Führt Umwandlungen in einem eigenen Prozess aus und startet ihn neu, wenn er hängt oder abstürzt.
 * <p>
 * Schon eine wenige MB große XML-Datei kann Mustang minutenlang beschäftigen oder den Speicher
 * füllen. Ein Thread lässt sich dabei nicht zuverlässig abbrechen, ein Prozess schon.
 */
final class WorkerClient implements Converter, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(WorkerClient.class);
    private static final Duration START_TIMEOUT = Duration.ofMinutes(3);
    /** Mehr bekommt der Arbeitsprozess von der Umgebung nicht zu sehen. */
    private static final Set<String> PASSED_ENVIRONMENT = Set.of("LANG", "LC_ALL", "TZ", "PATH", "SystemRoot");

    private final List<String> command;
    private final Duration timeout;
    /** Fair, damit Webseite und Eingangsordner abwechselnd drankommen. */
    private final ReentrantLock lock = new ReentrantLock(true);
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "zeitgrenze");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Running running;
    private boolean ready;
    private volatile boolean closed;

    private record Running(Process process, Path temporary, DataInputStream in, DataOutputStream out) {
    }

    private interface Exchange<T> {
        T run() throws IOException, InvoiceException;
    }

    /** @param command Java-Optionen, Klasse und Argumente des Arbeitsprozesses */
    WorkerClient(List<String> command, Duration timeout) {
        this.command = List.copyOf(command);
        this.timeout = timeout;
        lock.lock();
        try {
            restart();
        } catch (IOException e) {
            LOG.error("Arbeitsprozess lässt sich nicht starten", e);
        } finally {
            lock.unlock();
        }
    }

    static WorkerClient create(Path ubl2ciiDir, Duration timeout) {
        return new WorkerClient(List.of("-XX:MaxRAMPercentage=55", Worker.class.getName(),
                ubl2ciiDir.toAbsolutePath().toString()), timeout);
    }

    @Override
    public Converted convert(byte[] xml) throws InvoiceException {
        lock.lock();
        try {
            ensureReady();
            Running worker = running;
            return within(timeout, worker, () -> {
                Protocol.writeBlock(worker.out(), xml);
                worker.out().flush();
                return Protocol.readResult(worker.in());
            });
        } catch (IOException e) {
            if (closed) {
                throw new TemporaryException("Der Konverter wird gerade beendet.", e);
            }
            restartQuietly();
            if (e instanceof TimeoutException) {
                LOG.warn("Umwandlung nach {} s abgebrochen", timeout.toSeconds());
                throw new InvoiceException("Die Umwandlung dauerte zu lange und wurde abgebrochen. Vermutlich ist die Rechnung zu umfangreich.", e);
            }
            LOG.warn("Arbeitsprozess ist abgebrochen: {}", e.toString());
            throw new InvoiceException("Die Umwandlung ist abgebrochen. Vermutlich braucht die Rechnung zu viel Speicher.", e);
        } finally {
            lock.unlock();
        }
    }

    private void ensureReady() throws TemporaryException {
        try {
            if (running == null || !running.process().isAlive()) {
                restart();
            }
            // Nach dem Start meldet sich der Prozess genau einmal bereit
            Running worker = running;
            if (!ready) {
                within(START_TIMEOUT, worker, () -> {
                    if (worker.in().readByte() != Protocol.READY) {
                        throw new IOException("Unerwartete Startmeldung");
                    }
                    return null;
                });
                ready = true;
            }
        } catch (IOException | InvoiceException e) {
            stop();
            throw new TemporaryException("Der Konverter ist gerade nicht verfügbar. Bitte später erneut versuchen.", e);
        }
    }

    private <T> T within(Duration limit, Running worker, Exchange<T> exchange) throws IOException, InvoiceException {
        AtomicBoolean expired = new AtomicBoolean();
        ScheduledFuture<?> kill = timer.schedule(() -> {
            expired.set(true);
            worker.process().destroyForcibly();
        }, limit.toMillis(), TimeUnit.MILLISECONDS);
        try {
            return exchange.run();
        } catch (IOException e) {
            if (expired.get()) {
                throw new TimeoutException(e);
            }
            throw e;
        } finally {
            if (!kill.cancel(false)) {
                // Zeitgrenze griff im letzten Moment: Prozess nicht weiterverwenden
                stop();
            }
        }
    }

    private static final class TimeoutException extends IOException {
        private static final long serialVersionUID = 1L;

        TimeoutException(Throwable cause) {
            super("Zeitgrenze überschritten", cause);
        }
    }

    private void restartQuietly() {
        try {
            restart();
        } catch (IOException e) {
            LOG.error("Arbeitsprozess lässt sich nicht starten", e);
        }
    }

    /** Startet nur. Auf die Bereitschaft wartet erst die nächste Umwandlung. */
    private void restart() throws IOException {
        stop();
        if (closed) {
            throw new IOException("Der Konverter wird beendet");
        }
        Path temporary = Files.createTempDirectory("zugferd-worker-");
        try {
            List<String> line = new ArrayList<>(List.of(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-XX:+UseSerialGC", "-XX:+ExitOnOutOfMemoryError", "-XX:-UsePerfData",
                    "-Djava.awt.headless=true", "-Dstderr.encoding=UTF-8",
                    "-Djava.io.tmpdir=" + temporary, "-Duser.home=" + temporary,
                    "-cp", System.getProperty("java.class.path")));
            line.addAll(command);
            ProcessBuilder builder = new ProcessBuilder(line).redirectError(ProcessBuilder.Redirect.INHERIT);
            Map<String, String> environment = builder.environment();
            environment.keySet().removeIf(name -> PASSED_ENVIRONMENT.stream().noneMatch(name::equalsIgnoreCase));
            Process process = builder.start();
            running = new Running(process, temporary,
                    new DataInputStream(new BufferedInputStream(process.getInputStream())),
                    new DataOutputStream(new BufferedOutputStream(process.getOutputStream())));
        } catch (IOException e) {
            deleteRecursively(temporary);
            throw e;
        }
    }

    private void stop() {
        Running worker = running;
        running = null;
        ready = false;
        if (worker == null) {
            return;
        }
        worker.process().destroyForcibly();
        try {
            worker.process().waitFor(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // Reste einer abgebrochenen Umwandlung können Rechnungsdaten enthalten
        deleteRecursively(worker.temporary());
    }

    private static void deleteRecursively(Path directory) {
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            LOG.warn("Temporärer Ordner lässt sich nicht löschen: {}", directory);
        }
    }

    @Override
    public void close() {
        closed = true;
        Running worker = running;
        if (worker != null) {
            // Beendet auch eine laufende Umwandlung, die sonst die Sperre hält
            worker.process().destroyForcibly();
        }
        lock.lock();
        try {
            stop();
        } finally {
            lock.unlock();
        }
        timer.shutdownNow();
    }
}
