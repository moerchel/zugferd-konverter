package de.zugferdkonverter;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Messages between server and worker process, each consisting of length and content. */
final class Protocol {

    static final byte READY = 1;
    private static final byte CONVERTED = 2;
    private static final byte REJECTED = 3;
    private static final int MAX_BLOCK = 200 * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    private record Details(InvoiceSummary invoice, String convertedFrom, List<ValidationMessage> messages) {
    }

    private Protocol() {
    }

    static void writeBlock(DataOutputStream out, byte[] data) throws IOException {
        out.writeInt(data.length);
        out.write(data);
    }

    static byte[] readBlock(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > MAX_BLOCK) {
            throw new IOException("Invalid length: " + length);
        }
        byte[] data = in.readNBytes(length);
        if (data.length != length) {
            throw new IOException("Message is incomplete");
        }
        return data;
    }

    static void writeConverted(DataOutputStream out, Converter.Converted result) throws IOException {
        byte[] details = JSON.writeValueAsBytes(new Details(result.invoice(), result.convertedFrom(), result.messages()));
        out.writeByte(CONVERTED);
        writeBlock(out, details);
        writeBlock(out, result.pdf());
        out.flush();
    }

    static void writeRejected(DataOutputStream out, String userMessage, String logMessage) throws IOException {
        out.writeByte(REJECTED);
        writeBlock(out, userMessage.getBytes(StandardCharsets.UTF_8));
        writeBlock(out, logMessage.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    static Converter.Converted readResult(DataInputStream in) throws IOException, InvoiceException {
        byte kind = in.readByte();
        if (kind == REJECTED) {
            String userMessage = new String(readBlock(in), StandardCharsets.UTF_8);
            throw new InvoiceException(userMessage, new String(readBlock(in), StandardCharsets.UTF_8));
        }
        if (kind != CONVERTED) {
            throw new IOException("Unknown message: " + kind);
        }
        Details details = JSON.readValue(readBlock(in), Details.class);
        return new Converter.Converted(readBlock(in), details.invoice(), details.convertedFrom(), details.messages());
    }
}
