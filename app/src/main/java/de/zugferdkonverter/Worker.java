package de.zugferdkonverter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Arbeitsprozess: nimmt Rechnungen über die Standardeingabe entgegen und antwortet über die
 * Standardausgabe. Endet, wenn der Server die Eingabe schließt.
 */
final class Worker {

    private Worker() {
    }

    public static void main(String[] args) throws IOException {
        PrintStream stdout = System.out;
        // Ausgaben von Bibliotheken dürfen das Protokoll nicht stören
        System.setOut(System.err);
        Logger log = LoggerFactory.getLogger(Worker.class);

        Language.use(Language.of(args[1]));
        InvoiceConverter converter = new InvoiceConverter(new Ubl2CiiBridge(Path.of(args[0])));
        warmUp(converter, log);

        DataInputStream in = new DataInputStream(new BufferedInputStream(System.in));
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stdout));
        out.writeByte(Protocol.READY);
        out.flush();
        while (true) {
            byte[] xml;
            try {
                xml = Protocol.readBlock(in);
            } catch (EOFException e) {
                return;
            }
            Converter.Converted result;
            try {
                result = converter.convert(xml);
            } catch (InvoiceException e) {
                if (e.getCause() instanceof RuntimeException || e.getCause() instanceof IOException) {
                    log.error("Unerwarteter Fehler bei der Umwandlung", e.getCause());
                }
                Protocol.writeRejected(out, e.getMessage());
                continue;
            }
            Protocol.writeConverted(out, result);
        }
    }

    /** Lädt Klassen, Schriften und Prüfregeln vorab. Sonst dauert die erste Rechnung etwa zehnmal so lang. */
    private static void warmUp(InvoiceConverter converter, Logger log) {
        try (InputStream in = Worker.class.getResourceAsStream("/warmup.xml")) {
            byte[] ubl = in.readAllBytes();
            converter.convert(ubl);
            converter.convert(new String(ubl, StandardCharsets.UTF_8)
                    .replaceFirst("#compliant#urn:xeinkauf[^<]+", "").getBytes(StandardCharsets.UTF_8));
        } catch (IOException | InvoiceException e) {
            log.warn("Vorwärmen fehlgeschlagen", e);
        }
    }
}
