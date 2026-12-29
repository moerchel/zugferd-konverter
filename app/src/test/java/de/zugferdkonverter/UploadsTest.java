package de.zugferdkonverter;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UploadsTest {

    @Test
    void limitsSize() throws Exception {
        try (Uploads.Slot slot = new Uploads(100).acquire()) {
            assertEquals(100, slot.read(new ByteArrayInputStream(new byte[100])).length);
            assertThrows(Uploads.TooLargeException.class, () -> slot.read(new ByteArrayInputStream(new byte[101])));
            assertThrows(InvoiceException.class, () -> slot.read(new ByteArrayInputStream(new byte[0])));
        }
    }
}
