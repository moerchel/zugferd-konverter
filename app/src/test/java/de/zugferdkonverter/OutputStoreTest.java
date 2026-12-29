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
        OutputStore store = new OutputStore(output);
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
        OutputStore store = new OutputStore(output);
        String name = store.save(character.repeat(300) + ".xml", new byte[]{1}).fileName();
        assertTrue(name.getBytes(StandardCharsets.UTF_8).length <= 255, name);
        assertTrue(name.matches(character + "+_Lesekopie\\.pdf"), name);
        assertEquals("a_fdp", SafeFiles.baseName("a\u202Efdp.xml"), "unsichtbare Zeichen");
        assertEquals("a_b", SafeFiles.baseName("a\uD800b.xml"), "halbe Zeichen");
    }

    @Test
    void removesLeftoversOfCrash() throws Exception {
        Files.writeString(output.resolve(".zugferd-konverter-x.tmp"), "halb");
        Files.writeString(output.resolve("fremd.tmp"), "bleibt");
        new OutputStore(output);
        assertFalse(Files.exists(output.resolve(".zugferd-konverter-x.tmp")));
        assertTrue(Files.exists(output.resolve("fremd.tmp")));
    }
}
