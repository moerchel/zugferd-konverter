package de.zugferdkonverter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;

/** Shared process for web page and input folder: convert, store, log. */
public final class ConversionService {

    private static final Logger LOG = LoggerFactory.getLogger(ConversionService.class);

    private final Converter converter;
    private final OutputStore store;
    /** Company for the log, or empty. */
    private final String tenant;

    public record Result(String id, String fileName, String sourceName, InvoiceSummary invoice, String convertedFrom,
                         boolean valid, List<ValidationMessage> messages) {
    }

    ConversionService(Converter converter, OutputStore store, String tenant) {
        this.converter = converter;
        this.store = store;
        this.tenant = tenant;
    }

    public Result convert(String fileName, byte[] xml) throws InvoiceException {
        long start = System.nanoTime();
        String label = (tenant.isEmpty() ? "" : tenant + "/") + printable(fileName);
        try {
            Converter.Converted converted = converter.convert(xml);
            OutputStore.Stored stored = store.save(fileName, converted.pdf());
            boolean valid = converted.messages().stream().noneMatch(ValidationMessage::error);
            LOG.info("Converted: {} -> {} ({}, {} ms)", label, stored.fileName(),
                    valid ? "valid" : "validation errors", (System.nanoTime() - start) / 1_000_000);
            return new Result(stored.id(), stored.fileName(), fileName, converted.invoice(), converted.convertedFrom(),
                    valid, converted.messages());
        } catch (InvoiceException e) {
            LOG.warn("Not converted: {}: {}", label, printable(e.getMessage()));
            throw e;
        } catch (IOException e) {
            LOG.error("Storing failed: {}", label, e);
            throw new TemporaryException(e, Text.STORE_FAILED);
        }
    }

    /** Prevents forged log lines and terminal control sequences in file names. */
    private static String printable(String value) {
        return value == null ? "" : value.replaceAll("\\p{C}", "_");
    }
}
