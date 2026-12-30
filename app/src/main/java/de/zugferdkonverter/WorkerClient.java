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
 * Runs conversions in a separate process and restarts it if it hangs or crashes.
 * <p>
 * Even an XML file of a few MB can keep Mustang busy for minutes or fill up the memory.
 * A thread cannot be aborted reliably in that case, a process can.
 */
final class WorkerClient implements Converter, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(WorkerClient.class);
    private static final Duration START_TIMEOUT = Duration.ofMinutes(3);
    /** This is all the worker process gets to see of the environment. */
    private static final Set<String> PASSED_ENVIRONMENT = Set.of("LANG", "LC_ALL", "TZ", "PATH", "SystemRoot");

    private final List<String> command;
    private final Duration timeout;
    /** Fair, so that web page and input folder take turns. */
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

    /** @param command Java options, class and arguments of the worker process */
    WorkerClient(List<String> command, Duration timeout) {
        this.command = List.copyOf(command);
        this.timeout = timeout;
        lock.lock();
        try {
            restart();
        } catch (IOException e) {
            LOG.error("Worker process cannot be started", e);
        } finally {
            lock.unlock();
        }
    }

    static WorkerClient create(Path ubl2ciiDir, Duration timeout) {
        return new WorkerClient(List.of("-XX:MaxRAMPercentage=55", Worker.class.getName(),
                ubl2ciiDir.toAbsolutePath().toString(), Language.current().code()), timeout);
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
                throw new TemporaryException(e, Text.WORKER_STOPPING);
            }
            restartQuietly();
            if (e instanceof TimeoutException) {
                LOG.warn("Conversion aborted after {} s", timeout.toSeconds());
                throw new InvoiceException(e, Text.WORKER_TIMEOUT);
            }
            LOG.warn("Worker process terminated unexpectedly: {}", e.toString());
            throw new InvoiceException(e, Text.WORKER_CRASHED);
        } finally {
            lock.unlock();
        }
    }

    private void ensureReady() throws TemporaryException {
        try {
            if (running == null || !running.process().isAlive()) {
                restart();
            }
            // After starting, the process reports ready exactly once
            Running worker = running;
            if (!ready) {
                within(START_TIMEOUT, worker, () -> {
                    if (worker.in().readByte() != Protocol.READY) {
                        throw new IOException("Unexpected start message");
                    }
                    return null;
                });
                ready = true;
            }
        } catch (IOException | InvoiceException e) {
            stop();
            throw new TemporaryException(e, Text.WORKER_UNAVAILABLE);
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
                // The time limit struck at the last moment: do not reuse the process
                stop();
            }
        }
    }

    private static final class TimeoutException extends IOException {
        private static final long serialVersionUID = 1L;

        TimeoutException(Throwable cause) {
            super("Time limit exceeded", cause);
        }
    }

    private void restartQuietly() {
        try {
            restart();
        } catch (IOException e) {
            LOG.error("Worker process cannot be started", e);
        }
    }

    /** Only starts it. The next conversion is what waits until it is ready. */
    private void restart() throws IOException {
        stop();
        if (closed) {
            throw new IOException("The converter is shutting down");
        }
        Path temporary = Files.createTempDirectory("zugferd-worker-");
        try {
            List<String> line = new ArrayList<>(List.of(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    // RuleTexts expects the messages of the Java XML parser in English
                    "-Duser.language=en",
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
        // Leftovers of an aborted conversion may contain invoice data
        deleteRecursively(worker.temporary());
    }

    private static void deleteRecursively(Path directory) {
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            LOG.warn("Temporary folder cannot be deleted: {}", directory);
        }
    }

    @Override
    public void close() {
        closed = true;
        Running worker = running;
        if (worker != null) {
            // Also ends a running conversion, which would otherwise hold the lock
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
