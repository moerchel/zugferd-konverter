package de.zugferdkonverter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Englische Ausgabe. Deutsch prüfen alle anderen Tests. */
class LanguageTest {

    @TempDir
    Path output;
    @TempDir
    Path input;

    @BeforeEach
    void english() {
        Language.use(Language.EN);
    }

    @AfterEach
    void german() {
        Language.use(Language.DE);
    }

    @Test
    void usesEnglishNamesAndTexts() throws Exception {
        ConversionService service = new ConversionService(new InvoiceConverter(TestSupport.BRIDGE), new OutputStore(output, 0), "");
        InputWatcher watcher = new InputWatcher(input, service, 1_000_000);
        Files.write(input.resolve("a.xml"), TestSupport.sample("facturx-en16931.xml"));
        Files.writeString(input.resolve("b.xml"), "no xml");
        watcher.poll();
        watcher.poll();

        assertTrue(Files.exists(input.resolve("processed/a.xml")));
        assertEquals("The file is not readable XML.", Files.readString(input.resolve("failed/b.xml.txt")).strip());
        String pdf = TestSupport.text(Files.readAllBytes(output.resolve("a_ReadingCopy.pdf")));
        assertTrue(pdf.contains("Invoice") && !pdf.contains("Rechnungsnummer"), pdf);
    }

    @Test
    void translatesPages() throws Exception {
        Config config = new Config(output, input, 0, 1, 60, output, List.of("firma-a"), Language.EN);
        List<Tenant> tenants = Tenant.create(config, xml -> null);
        for (String page : List.of(Page.converter(tenants.getFirst()), Page.selection(tenants))) {
            assertTrue(page.contains("<html lang=\"en\">") && page.contains("ZUGFeRD Converter"), page);
            // Außer dem Namen des Autors darf nichts Deutsches übrig sein
            assertFalse(Pattern.compile("[äöüß]").matcher(page.replace("Mörchel", "")).find() || page.contains("{{"), page);
        }
    }

    @Test
    void translationsUseSamePlaceholders() {
        for (Text text : Text.values()) {
            String english = text.get();
            Language.use(Language.DE);
            String german = text.get();
            Language.use(Language.EN);
            assertEquals(german.split("%s", -1).length, english.split("%s", -1).length, text.name());
        }
    }

    @Test
    void scriptHasSameTextsInBothLanguages() throws Exception {
        String script = new String(Page.class.getResourceAsStream("/public/app.js").readAllBytes(), StandardCharsets.UTF_8);
        List<String> german = keys(script.substring(script.indexOf("  de: {"), script.indexOf("  en: {")));
        assertTrue(german.size() > 10, german.toString());
        assertEquals(german, keys(script.substring(script.indexOf("  en: {"), script.indexOf("const T ="))));
    }

    private static List<String> keys(String block) {
        return Pattern.compile("(?m)^    (\\w+): ").matcher(block).results().map(match -> match.group(1)).toList();
    }
}
