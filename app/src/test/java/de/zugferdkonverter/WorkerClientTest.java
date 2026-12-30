package de.zugferdkonverter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkerClientTest {

    private WorkerClient client;

    @BeforeEach
    void start() {
        client = new WorkerClient(List.of("-Xmx64m", FakeWorker.class.getName()), Duration.ofSeconds(2));
    }

    @AfterEach
    void stop() {
        client.close();
    }

    @Test
    void transfersResultsAndRejections() throws Exception {
        Converter.Converted result = client.convert(bytes("Inhalt ü"));
        assertEquals("Inhalt ü", new String(result.pdf(), StandardCharsets.UTF_8));
        assertEquals("Müller", result.invoice().seller());
        assertEquals(List.of(new ValidationMessage(true, "ä")), result.messages());
        InvoiceException rejected = failure("ablehnen");
        assertEquals("Größe ungültig", rejected.userMessage());
        assertEquals("Invalid size", rejected.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"hängen, zu lange", "abstürzen, abgebrochen", "speicher, zu viel Speicher"})
    void recoversFromBrokenWorker(String input, String message) throws Exception {
        InvoiceException e = failure(input);
        assertTrue(e.userMessage().contains(message), e.userMessage());
        assertFalse(e instanceof TemporaryException, "liegt an der Rechnung");
        assertEquals("ok", new String(client.convert(bytes("ok")).pdf(), StandardCharsets.UTF_8));
    }

    @Test
    void hidesEnvironmentAndRemovesTemporaryFiles() {
        String answer = failure("umgebung").getMessage();
        assertFalse(answer.contains("USERNAME") || answer.contains("HOME"), answer);
        Path temporary = Path.of(answer.substring(answer.indexOf(']') + 1));
        assertTrue(Files.isDirectory(temporary));
        failure("hängen");
        assertFalse(Files.exists(temporary));
    }

    @Test
    void reportsShutdownAndMissingWorkerAsTemporary() {
        client.close();
        assertInstanceOf(TemporaryException.class, failure("ok"));
        try (WorkerClient broken = new WorkerClient(List.of("gibt.es.Nicht"), Duration.ofSeconds(2))) {
            assertThrows(TemporaryException.class, () -> broken.convert(bytes("ok")));
        }
    }

    private InvoiceException failure(String input) {
        return assertThrows(InvoiceException.class, () -> client.convert(bytes(input)));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
