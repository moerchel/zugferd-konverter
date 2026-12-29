package de.zugferdkonverter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Begrenzt, wie viele Uploads gleichzeitig Speicher belegen und wie lange einer dauern darf. */
final class Uploads {

    private static final int MAX_PARALLEL = 4;
    private static final Duration WAIT = Duration.ofSeconds(20);
    private static final Duration READ = Duration.ofSeconds(60);

    private final int maxBytes;
    private final Semaphore slots;

    Uploads(int maxBytes) {
        this.maxBytes = maxBytes;
        // Beim Einlesen liegen die Daten kurzzeitig doppelt im Speicher, dazu kommt Reserve
        long fitting = Runtime.getRuntime().maxMemory() / (3L * maxBytes);
        this.slots = new Semaphore((int) Math.clamp(fitting, 1, MAX_PARALLEL), true);
    }

    static final class TooLargeException extends InvoiceException {
        private static final long serialVersionUID = 1L;

        TooLargeException(int maxBytes) {
            super("Die Datei ist größer als " + maxBytes / (1024 * 1024) + " MB.");
        }
    }

    /** Wartet kurz auf einen freien Platz, damit eine Lastspitze nicht alle Threads des Servers bindet. */
    Slot acquire() throws TemporaryException {
        try {
            if (slots.tryAcquire(WAIT.toSeconds(), TimeUnit.SECONDS)) {
                return new Slot();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw new TemporaryException("Der Konverter ist gerade ausgelastet. Bitte später erneut versuchen.", null);
    }

    final class Slot implements AutoCloseable {

        private Slot() {
        }

        byte[] read(InputStream in) throws IOException, InvoiceException {
            long deadline = System.nanoTime() + READ.toNanos();
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            for (int count; (count = in.read(buffer)) >= 0; ) {
                if (data.size() + count > maxBytes) {
                    throw new TooLargeException(maxBytes);
                }
                if (System.nanoTime() - deadline > 0) {
                    throw new InvoiceException("Das Hochladen dauerte zu lange.");
                }
                data.write(buffer, 0, count);
            }
            if (data.size() == 0) {
                throw new InvoiceException("Die Datei ist leer.");
            }
            return data.toByteArray();
        }

        @Override
        public void close() {
            slots.release();
        }
    }
}
