package de.zugferdkonverter;

import org.mustangproject.ZUGFeRD.Profiles;
import org.mustangproject.ZUGFeRD.XMLUpgrader;
import org.mustangproject.ZUGFeRD.ZUGFeRDExporterFromPDFA;
import org.mustangproject.ZUGFeRD.ZUGFeRDVisualizer;
import org.mustangproject.validator.ESeverity;
import org.mustangproject.validator.ValidationResultItem;
import org.mustangproject.validator.ZUGFeRDValidator;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Converts an XML invoice into a validated ZUGFeRD PDF. Not thread-safe.
 * <p>
 * In production this runs in the worker process ({@link Worker}), because untrusted XML can take any
 * amount of time and memory.
 */
final class InvoiceConverter implements Converter {

    private static final String PRODUCER = "ZUGFeRD-Konverter mit Mustang";
    private static final int MAX_MESSAGES = 200;
    private static final int MAX_MESSAGE_LENGTH = 1000;

    private final Ubl2CiiBridge ubl2cii;
    private final ZUGFeRDVisualizer visualizer = new ZUGFeRDVisualizer();

    InvoiceConverter(Ubl2CiiBridge ubl2cii) {
        this.ubl2cii = ubl2cii;
    }

    @Override
    public Converted convert(byte[] input) throws InvoiceException {
        try {
            return convertUnchecked(input);
        } catch (IOException | RuntimeException e) {
            throw new InvoiceException(e, Text.INVOICE_FAILED);
        } catch (StackOverflowError e) {
            throw new InvoiceException(e, Text.INVOICE_TOO_DEEP);
        }
    }

    private Converted convertUnchecked(byte[] input) throws InvoiceException, IOException {
        Document source = SafeXml.parse(input);
        InvoiceDetector.Format format = InvoiceDetector.detect(source);
        byte[] cii = switch (format) {
            case CII -> input;
            case UBL -> ubl2cii.convert(input);
            case ZUGFERD_1 -> upgradeZugferd1(input);
        };
        Document ciiDocument = format == InvoiceDetector.Format.CII ? source : SafeXml.parse(cii);
        InvoiceSummary summary = InvoiceSummary.from(ciiDocument);

        byte[] pdf = embed(render(serialize(ciiDocument)), cii, summary);
        List<ValidationMessage> messages = validate(new ZUGFeRDValidator(), pdf);
        String convertedFrom = switch (format) {
            case CII -> "";
            case UBL -> "UBL";
            case ZUGFERD_1 -> "ZUGFeRD 1.0";
        };
        return new Converted(pdf, summary, convertedFrom, messages);
    }

    private byte[] render(String xml) throws InvoiceException {
        byte[] pdf = visualizer.toPDF(xml, switch (Language.current()) {
            case DE -> ZUGFeRDVisualizer.Language.DE;
            case EN -> ZUGFeRDVisualizer.Language.EN;
        });
        // Mustang only logs rendering errors and then returns null or an empty result
        if (pdf == null || pdf.length < 5 || !new String(pdf, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
            throw new InvoiceException(Text.PDF_FAILED);
        }
        return pdf;
    }

    private static byte[] embed(byte[] pdf, byte[] cii, InvoiceSummary summary) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZUGFeRDExporterFromPDFA exporter = new ZUGFeRDExporterFromPDFA()) {
            exporter.load(new ByteArrayInputStream(pdf));
            exporter.setProducer(PRODUCER);
            exporter.setCreator(PRODUCER);
            exporter.setZUGFeRDVersion(2);
            exporter.setProfile(Profiles.getByName(summary.profile()));
            exporter.setXML(cii);
            exporter.export(out);
        }
        return out.toByteArray();
    }

    private static List<ValidationMessage> validate(ZUGFeRDValidator validator, byte[] pdf) {
        validator.disableNotices();
        validator.enableUseOfPdfValidityForCompleteValidity();
        validator.validate(pdf, "rechnung.pdf");
        Set<ValidationMessage> messages = new LinkedHashSet<>();
        for (ValidationResultItem item : validator.getContext().getResults()) {
            if (messages.size() == MAX_MESSAGES) {
                break;
            }
            ESeverity severity = item.getSeverity();
            if (severity != ESeverity.notice) {
                messages.add(new ValidationMessage(severity != ESeverity.warning, readable(item.getMessage())));
            }
        }
        if (messages.stream().noneMatch(ValidationMessage::error) && !validator.wasCompletelyValid()) {
            messages.add(new ValidationMessage(true, (validator.getPdfValidity()
                    ? Text.CHECK_MORE_ERRORS : Text.CHECK_NOT_PDFA).get()));
        }
        return List.copyOf(messages);
    }

    /** Message without internal paths of the validation rules and in the configured language. */
    private static String readable(String message) {
        String text = RuleTexts.rule(message == null ? "" : message.replaceAll("\\s+from /xslt/[^)]*\\)", ")"));
        return text.length() > MAX_MESSAGE_LENGTH ? text.substring(0, MAX_MESSAGE_LENGTH) + " …" : text;
    }

    private static byte[] upgradeZugferd1(byte[] input) throws InvoiceException, IOException {
        Path file = Files.createTempFile("zugferd1-", ".xml");
        try {
            Files.write(file, input);
            byte[] upgraded = new XMLUpgrader().migrateFromV1ToV2(file.toString()).getBytes(StandardCharsets.UTF_8);
            return removeZugferd1Leftovers(SafeXml.parse(upgraded));
        } catch (TransformerException e) {
            throw new InvoiceException(e, Text.ZUGFERD_1_FAILED);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /** Removes elements that Mustang leaves in place when upgrading but that ZUGFeRD 2 does not allow. */
    private static byte[] removeZugferd1Leftovers(Document document) {
        NodeList elements = document.getElementsByTagNameNS("*", "*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (!"TaxTotalAmount".equals(element.getLocalName())) {
                element.removeAttribute("currencyID");
            }
        }
        String profile = InvoiceDetector.profileName(InvoiceDetector.specificationId(document, InvoiceDetector.Format.CII));
        Element header = InvoiceDetector.child(document.getDocumentElement(), "ExchangedDocument");
        Element name = InvoiceDetector.child(header, "Name");
        if (name != null && !"EXTENDED".equals(profile)) {
            header.removeChild(name);
        }
        return serialize(document).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * XML as text with a UTF-8 declaration. Mustang always assumes UTF-8 when rendering. The output goes
     * through a Writer, because the Transformer would otherwise adopt the encoding of the source document.
     */
    private static String serialize(Document document) {
        StringWriter out = new StringWriter();
        try {
            Transformer transformer = TransformerFactory.newDefaultInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            transformer.transform(new DOMSource(document.getDocumentElement()), new StreamResult(out));
        } catch (TransformerException e) {
            throw new IllegalStateException(e);
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + out;
    }
}
