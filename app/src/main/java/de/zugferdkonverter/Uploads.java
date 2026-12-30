package de.zugferdkonverter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Limits how many uploads use memory at the same time and how long one may take. */
final class Uploads {

    private static final int MAX_PARALLEL = 4;
    private static final Duration WAIT = Duration.ofSeconds(20);
    private static final Duration READ = Duration.ofSeconds(60);

    private final int maxBytes;
    private final Semaphore slots;

    Uploads(int maxBytes) {
        this.maxBytes = maxBytes;
        // While being read, the data is briefly held in memory twice, plus some reserve
        long fitting = Runtime.getRuntime().maxMemory() / (3L * maxBytes);
        this.slots = new Semaphore((int) Math.clamp(fitting, 1, MAX_PARALLEL), true);
    }

    static final class TooLargeException extends InvoiceException {
        private static final long serialVersionUID = 1L;

        TooLargeException(int maxBytes) {
            super(Text.UPLOAD_TOO_LARGE, maxBytes / (1024 * 1024));
        }
    }

    /** Waits briefly for a free slot, so that a load peak does not tie up all server threads. */
    Slot acquire() throws TemporaryException {
        try {
            if (slots.tryAcquire(WAIT.toSeconds(), TimeUnit.SECONDS)) {
                return new Slot();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw new TemporaryException(null, Text.UPLOAD_BUSY);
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
                    throw new InvoiceException(Text.UPLOAD_TOO_SLOW);
                }
                data.write(buffer, 0, count);
            }
            if (data.size() == 0) {
                throw new InvoiceException(Text.UPLOAD_EMPTY);
            }
            return data.toByteArray();
        }

        @Override
        public void close() {
            slots.release();
        }
    }
}
