package de.zugferdkonverter;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.text.PDFTextStripper;
import org.w3c.dom.Document;

import javax.xml.xpath.XPathFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

final class TestSupport {

    /** Einmal je JVM, weil das Laden Zeit kostet. */
    static final Ubl2CiiBridge BRIDGE = new Ubl2CiiBridge(Path.of(System.getProperty("ubl2cii.dir")));

    private TestSupport() {
    }

    static byte[] sample(String name) throws IOException {
        try (InputStream in = TestSupport.class.getResourceAsStream("/samples/" + name)) {
            return in.readAllBytes();
        }
    }

    static Map<String, byte[]> attachments(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            Map<String, byte[]> result = new LinkedHashMap<>();
            for (var entry : new PDDocumentNameDictionary(document.getDocumentCatalog()).getEmbeddedFiles().getNames().entrySet()) {
                result.put(entry.getKey(), entry.getValue().getEmbeddedFile().toByteArray());
            }
            return result;
        }
    }

    static String text(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    /** Text des ersten Treffers, unabhängig von Namensräumen: a/b/c wird zu //a/b/c. */
    static String value(Document document, String path) throws Exception {
        StringBuilder xpath = new StringBuilder("//");
        for (String step : path.split("/")) {
            xpath.append(xpath.length() == 2 ? "" : "/").append("*[local-name()='").append(step).append("']");
        }
        return XPathFactory.newInstance().newXPath().evaluate("normalize-space((" + xpath + ")[1])", document);
    }
}
