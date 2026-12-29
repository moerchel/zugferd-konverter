package de.zugferdkonverter;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Der echte Arbeitsprozess, einschließlich Vorwärmen. */
class WorkerTest {

    @Test
    void convertsInOwnProcess() throws Exception {
        List<String> command = List.of("-Xmx512m", "-XX:TieredStopAtLevel=1", Worker.class.getName(),
                Path.of(System.getProperty("ubl2cii.dir")).toAbsolutePath().toString(), "en");
        try (WorkerClient client = new WorkerClient(command, Duration.ofSeconds(60))) {
            Converter.Converted result = client.convert(TestSupport.sample("xrechnung-ubl.xml"));
            assertEquals("UBL", result.convertedFrom());
            assertEquals(List.of(), result.messages().stream().filter(ValidationMessage::error).toList());
            assertTrue(TestSupport.attachments(result.pdf()).containsKey("xrechnung.xml"));

            // Hier gilt Deutsch, die Meldung kommt aber aus dem Arbeitsprozess
            InvoiceException e = assertThrows(InvoiceException.class, () -> client.convert("kein xml".getBytes(StandardCharsets.UTF_8)));
            assertEquals("The file is not readable XML.", e.getMessage());
        }
    }

    @Test
    void warmUpInvoiceIsValid() throws Exception {
        byte[] xml = Worker.class.getResourceAsStream("/warmup.xml").readAllBytes();
        Converter.Converted result = new InvoiceConverter(TestSupport.BRIDGE).convert(xml);
        assertEquals(List.of(), result.messages().stream().filter(ValidationMessage::error).toList());
    }
}
