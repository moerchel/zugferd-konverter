package de.zugferdkonverter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;

/** Gemeinsamer Ablauf für Webseite und Eingangsordner: umwandeln, ablegen, protokollieren. */
public final class ConversionService {

    private static final Logger LOG = LoggerFactory.getLogger(ConversionService.class);

    private final Converter converter;
    private final OutputStore store;
    /** Firma fürs Protokoll oder leer. */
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
            LOG.info("Umgewandelt: {} -> {} ({}, {} ms)", label, stored.fileName(),
                    valid ? "gültig" : "Prüfung mit Fehlern", (System.nanoTime() - start) / 1_000_000);
            return new Result(stored.id(), stored.fileName(), fileName, converted.invoice(), converted.convertedFrom(),
                    valid, converted.messages());
        } catch (InvoiceException e) {
            LOG.warn("Nicht umgewandelt: {}: {}", label, printable(e.getMessage()));
            throw e;
        } catch (IOException e) {
            LOG.error("Ablage fehlgeschlagen: {}", label, e);
            throw new TemporaryException(Text.STORE_FAILED.get(), e);
        }
    }

    /** Verhindert gefälschte Protokollzeilen und Steuerbefehle fürs Terminal in Dateinamen. */
    private static String printable(String value) {
        return value == null ? "" : value.replaceAll("\\p{C}", "_");
    }
}
