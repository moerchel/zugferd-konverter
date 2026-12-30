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
 * Worker process: receives invoices via standard input and responds via standard output.
 * Ends when the server closes the input.
 */
final class Worker {

    private Worker() {
    }

    public static void main(String[] args) throws IOException {
        PrintStream stdout = System.out;
        // Output from libraries must not disturb the protocol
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
                    log.error("Unexpected error during conversion", e.getCause());
                }
                Protocol.writeRejected(out, e.userMessage(), e.getMessage());
                continue;
            }
            Protocol.writeConverted(out, result);
        }
    }

    /** Preloads classes, fonts and validation rules. Otherwise the first invoice takes about ten times as long. */
    private static void warmUp(InvoiceConverter converter, Logger log) {
        try (InputStream in = Worker.class.getResourceAsStream("/warmup.xml")) {
            byte[] ubl = in.readAllBytes();
            converter.convert(ubl);
            converter.convert(new String(ubl, StandardCharsets.UTF_8)
                    .replaceFirst("#compliant#urn:xeinkauf[^<]+", "").getBytes(StandardCharsets.UTF_8));
        } catch (IOException | InvoiceException e) {
            log.warn("Warm-up failed", e);
        }
    }
}
