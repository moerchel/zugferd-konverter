package de.zugferdkonverter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InputWatcherTest {

    @TempDir
    Path input;
    @TempDir
    Path output;
    private InputWatcher watcher;

    @BeforeEach
    void setUp() throws Exception {
        watcher = new InputWatcher(input, new ConversionService(new InvoiceConverter(TestSupport.BRIDGE), new OutputStore(output, 1_000_000), ""), 1_000_000);
    }

    @Test
    void waitsUntilFileIsComplete() throws Exception {
        byte[] xml = TestSupport.sample("facturx-minimum.xml");
        Path file = input.resolve("r.xml");
        Files.write(file, java.util.Arrays.copyOf(xml, 100));
        watcher.poll();
        Files.write(file, xml);
        watcher.poll();
        assertTrue(Files.exists(file), "Datei hat sich gerade noch verändert");

        watcher.poll();
        assertFalse(Files.exists(file));
        assertTrue(Files.exists(input.resolve("verarbeitet/r.xml")));
        assertTrue(Files.exists(output.resolve("r_Lesekopie.pdf")));
    }

    @Test
    void movesBrokenFilesWithReason() throws Exception {
        Files.createDirectories(input.resolve("fehler"));
        Files.writeString(input.resolve("fehler/kaputt.xml"), "von früher");
        Files.writeString(input.resolve("kaputt.xml"), "kein xml");
        Files.writeString(input.resolve("notiz.txt"), "bleibt liegen");
        watcher.poll();
        watcher.poll();

        assertTrue(Files.readString(input.resolve("fehler/kaputt.xml")).contains("früher"));
        assertTrue(Files.exists(input.resolve("fehler/kaputt_2.xml")));
        assertTrue(Files.readString(input.resolve("fehler/kaputt_2.xml.txt")).contains("kein lesbares XML"));
        assertTrue(Files.exists(input.resolve("notiz.txt")));
    }

    @Test
    void keepsFileWhenServiceIsUnavailable() throws Exception {
        Converter unavailable = xml -> {
            throw new TemporaryException(null, Text.WORKER_UNAVAILABLE);
        };
        watcher = new InputWatcher(input, new ConversionService(unavailable, new OutputStore(output, 1_000_000), ""), 1000);
        Files.writeString(input.resolve("r.xml"), "<a/>");
        watcher.poll();
        watcher.poll();
        assertTrue(Files.exists(input.resolve("r.xml")));
        assertFalse(Files.exists(input.resolve("fehler")));
    }

    @Test
    void rejectsOversizedFiles() throws Exception {
        Files.write(input.resolve("gross.xml"), new byte[1_000_001]);
        watcher.poll();
        watcher.poll();
        assertTrue(Files.readString(input.resolve("fehler/gross.xml.txt")).contains("zu groß"));
    }
}
