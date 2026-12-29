package de.zugferdkonverter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutputStoreTest {

    @TempDir
    Path output;

    @ParameterizedTest
    @CsvSource({
            "rechnung123.xml,           rechnung123",
            "Rechnung Müller.XML,       Rechnung Müller",
            "../../etc/passwd.xml,      passwd",
            "C:\\temp\\r.xml,           r",
            "a:b*c?.xml,                a_b_c_",
            "..xml,                     Rechnung",
            ".versteckt.xml,            versteckt",
            "'',                        Rechnung",
    })
    void cleansNames(String input, String expected) {
        assertEquals(expected, SafeFiles.baseName(input));
    }

    @Test
    void neverOverwrites() throws Exception {
        OutputStore store = new OutputStore(output, 1_000_000);
        assertEquals("r_Lesekopie.pdf", store.save("r.xml", new byte[]{1}).fileName());
        assertEquals("r_Lesekopie_2.pdf", store.save("r.xml", new byte[]{2}).fileName());

        assertArrayEquals(new byte[]{1}, Files.readAllBytes(output.resolve("r_Lesekopie.pdf")));
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(output.resolve("r_Lesekopie_2.pdf")));
        try (var files = Files.list(output)) {
            assertEquals(2, files.count(), "keine temporären Reste");
        }
        assertTrue(store.find("../r_Lesekopie.pdf").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ü", "€", "😀"})
    void shortensLongNamesToWholeCharacters(String character) throws Exception {
        OutputStore store = new OutputStore(output, 1_000_000);
        String name = store.save(character.repeat(300) + ".xml", new byte[]{1}).fileName();
        assertTrue(name.getBytes(StandardCharsets.UTF_8).length <= 255, name);
        assertTrue(name.matches(character + "+_Lesekopie\\.pdf"), name);
        assertEquals("a_fdp", SafeFiles.baseName("a\u202Efdp.xml"), "unsichtbare Zeichen");
        assertEquals("a_b", SafeFiles.baseName("a\uD800b.xml"), "halbe Zeichen");
    }

    @Test
    void deliversPdfAfterItWasPickedUp() throws Exception {
        OutputStore store = new OutputStore(output, 10);
        String first = store.save("r.xml", new byte[]{1, 1, 1, 1}).id();
        Files.delete(output.resolve("r_Lesekopie.pdf"));
        String second = store.save("r.xml", new byte[]{2, 2, 2, 2}).id();
        assertArrayEquals(new byte[]{1, 1, 1, 1}, content(store, first), "gleicher Name, anderes PDF");
        assertArrayEquals(new byte[]{2, 2, 2, 2}, content(store, second));

        store.save("weitere.xml", new byte[]{3, 3, 3, 3});
        assertTrue(store.find(first).isEmpty(), "aus dem Speicher verdrängt, unter dem Namen liegt ein anderes PDF");
        assertArrayEquals(new byte[]{2, 2, 2, 2}, content(store, second));
    }

    @Test
    void limitsMemory() throws Exception {
        OutputStore store = new OutputStore(output, 10);
        String small = store.save("klein.xml", new byte[6]).id();
        String large = store.save("gross.xml", new byte[11]).id();
        // Beide passen nicht in den Speicher, kommen also aus dem Ordner
        assertEquals(6, content(store, small).length);
        assertEquals(11, content(store, large).length);
        Files.delete(output.resolve("klein_Lesekopie.pdf"));
        Files.delete(output.resolve("gross_Lesekopie.pdf"));
        assertTrue(store.find(small).isEmpty());
        assertTrue(store.find(large).isEmpty());
        // Der Platz ist wieder frei
        String next = store.save("neu.xml", new byte[10]).id();
        Files.delete(output.resolve("neu_Lesekopie.pdf"));
        assertEquals(10, content(store, next).length);
    }

    @Test
    void forgetsOldestDocuments() throws Exception {
        OutputStore store = new OutputStore(output, 1_000_000);
        String first = store.save("r0.xml", new byte[]{1}).id();
        String second = store.save("r1.xml", new byte[]{1}).id();
        for (int i = 2; i <= 1000; i++) {
            store.save("r" + i + ".xml", new byte[]{1});
        }
        assertTrue(store.find(first).isEmpty());
        assertTrue(store.find(second).isPresent());
    }

    private static byte[] content(OutputStore store, String id) throws Exception {
        try (var in = store.find(id).orElseThrow().content()) {
            return in.readAllBytes();
        }
    }

    @Test
    void removesLeftoversOfCrash() throws Exception {
        Files.writeString(output.resolve(".zugferd-konverter-x.tmp"), "halb");
        Files.writeString(output.resolve("fremd.tmp"), "bleibt");
        new OutputStore(output, 1_000_000);
        assertFalse(Files.exists(output.resolve(".zugferd-konverter-x.tmp")));
        assertTrue(Files.exists(output.resolve("fremd.tmp")));
    }
}
