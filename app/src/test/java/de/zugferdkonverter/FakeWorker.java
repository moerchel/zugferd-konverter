package de.zugferdkonverter;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Behaves like a healthy, hanging or crashing worker process, depending on the content. */
final class FakeWorker {

    private FakeWorker() {
    }

    public static void main(String[] args) throws Exception {
        DataInputStream in = new DataInputStream(System.in);
        DataOutputStream out = new DataOutputStream(System.out);
        out.writeByte(Protocol.READY);
        out.flush();
        while (true) {
            String text = new String(Protocol.readBlock(in), StandardCharsets.UTF_8);
            switch (text) {
                case "hängen" -> {
                    Files.writeString(Path.of(System.getProperty("java.io.tmpdir"), "rest.xml"), "vertraulich");
                    Thread.sleep(60_000);
                }
                case "abstürzen" -> Runtime.getRuntime().halt(3);
                case "speicher" -> {
                    byte[][] blocks = new byte[100_000][];
                    for (int i = 0; i < blocks.length; i++) {
                        blocks[i] = new byte[10_000_000];
                    }
                }
                case "ablehnen" -> Protocol.writeRejected(out, "Größe ungültig", "Invalid size");
                case "umgebung" -> Protocol.writeRejected(out, "", System.getenv().keySet().toString() + System.getProperty("java.io.tmpdir"));
                default -> Protocol.writeConverted(out, new Converter.Converted(text.getBytes(StandardCharsets.UTF_8),
                        new InvoiceSummary("1", "", "", "Müller", "", "", "", ""), "UBL", List.of(new ValidationMessage(true, "ä"))));
            }
        }
    }
}
