package de.zugferdkonverter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static de.zugferdkonverter.TestSupport.sample;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversionServiceTest {

    @TempDir
    Path output;
    private OutputStore store;
    private ConversionService service;

    @BeforeEach
    void setUp() throws Exception {
        store = new OutputStore(output, 1_000_000);
        service = new ConversionService(new InvoiceConverter(TestSupport.BRIDGE), store, "");
    }

    @ParameterizedTest
    @CsvSource({
            "xrechnung-cii.xml,        XRECHNUNG, xrechnung.xml",
            "facturx-en16931.xml,      EN16931,   factur-x.xml",
            "facturx-extended.xml,     EXTENDED,  factur-x.xml",
            "facturx-minimum.xml,      MINIMUM,   factur-x.xml",
    })
    void embedsCiiUnchanged(String name, String profile, String attachment) throws Exception {
        ConversionService.Result result = service.convert(name, sample(name));

        assertTrue(result.valid(), () -> result.messages().toString());
        assertEquals(profile, result.invoice().profile());
        assertEquals("", result.convertedFrom());
        Map<String, byte[]> attachments = TestSupport.attachments(pdf(result));
        assertArrayEquals(sample(name), attachments.get(attachment), attachments.keySet().toString());
    }

    @Test
    void rendersReadablePdf() throws Exception {
        ConversionService.Result result = service.convert("a.xml", sample("facturx-en16931.xml"));

        String text = TestSupport.text(pdf(result));
        assertTrue(text.contains(result.invoice().number()), text);
        assertTrue(text.contains(result.invoice().seller()), text);
    }

    @Test
    void keepsUmlautsOfOtherEncodings() throws Exception {
        String xml = new String(sample("facturx-en16931.xml"), StandardCharsets.UTF_8)
                .replace("UTF-8", "windows-1252").replace("Lieferant GmbH", "Müller & Söhne".replace("&", "&amp;"));
        byte[] cp1252 = xml.getBytes(Charset.forName("windows-1252"));
        ConversionService.Result result = service.convert("cp1252.xml", cp1252);

        assertEquals("Müller & Söhne", result.invoice().seller());
        String text = TestSupport.text(pdf(result));
        assertTrue(text.contains("Müller & Söhne"), text);
        assertArrayEquals(cp1252, TestSupport.attachments(pdf(result)).get("factur-x.xml"));
    }

    @Test
    void storesInvalidInvoiceWithMessages() throws Exception {
        byte[] wrongSum = new String(sample("xrechnung-cii.xml"), StandardCharsets.UTF_8)
                .replaceFirst("(<ram:GrandTotalAmount[^>]*>)[^<]+", "$199999.99").getBytes(StandardCharsets.UTF_8);
        ConversionService.Result result = service.convert("falsch.xml", wrongSum);

        assertFalse(result.valid());
        assertTrue(result.messages().stream().anyMatch(ValidationMessage::error));
        assertTrue(Files.exists(output.resolve("falsch_Lesekopie.pdf")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "kein xml                                                                                       | kein lesbares XML",
            "<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><a>&x;</a>                                | DOCTYPE",
            "<DespatchAdvice xmlns='urn:oasis:names:specification:ubl:schema:xsd:DespatchAdvice-2'/>         | DespatchAdvice",
            "<Invoice xmlns='urn:oasis:names:specification:ubl:schema:xsd:Invoice-2'/>                       | nicht nach CII umwandeln",
    })
    void rejectsOtherFiles(String content, String message) throws Exception {
        InvoiceException e = assertThrows(InvoiceException.class,
                () -> service.convert("x.xml", content.getBytes(StandardCharsets.UTF_8)));
        assertTrue(e.userMessage().contains(message), e.userMessage());
        assertOutputEmpty();
    }

    @Test
    void rejectsDeepNesting() throws Exception {
        String deep = "<a>".repeat(5000) + "</a>".repeat(5000);
        InvoiceException e = assertThrows(InvoiceException.class, () -> service.convert("x.xml", deep.getBytes(StandardCharsets.UTF_8)));
        assertEquals("Die Datei ist zu tief verschachtelt.", e.userMessage());
        assertEquals("The file is nested too deeply.", e.getMessage(), "the log is always English");
        assertOutputEmpty();
    }

    @Test
    void rejectsOrderX() throws Exception {
        byte[] order = sample("orderx.xml");
        assertThrows(InvoiceException.class, () -> service.convert("order.xml", order));
        assertOutputEmpty();
    }

    private void assertOutputEmpty() throws Exception {
        try (var files = Files.list(output)) {
            assertEquals(0, files.count());
        }
    }

    private byte[] pdf(ConversionService.Result result) throws Exception {
        return store.find(result.id()).orElseThrow().content().readAllBytes();
    }

}
