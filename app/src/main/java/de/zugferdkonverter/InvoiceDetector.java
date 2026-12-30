package de.zugferdkonverter;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.util.Locale;

/** Detects the format and profile of an XML invoice. */
final class InvoiceDetector {

    enum Format {
        UBL, CII, ZUGFERD_1
    }

    private static final String UBL_INVOICE = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String UBL_CREDIT_NOTE = "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
    private static final String CII = "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100";

    private InvoiceDetector() {
    }

    static Format detect(Document document) throws InvoiceException {
        Element root = document.getDocumentElement();
        String name = root.getLocalName();
        String namespace = root.getNamespaceURI() == null ? "" : root.getNamespaceURI();

        Format format;
        if ("Invoice".equals(name) && UBL_INVOICE.equals(namespace)
                || "CreditNote".equals(name) && UBL_CREDIT_NOTE.equals(namespace)) {
            format = Format.UBL;
        } else if ("CrossIndustryInvoice".equals(name) && CII.equals(namespace)) {
            format = Format.CII;
        } else if ("CrossIndustryDocument".equals(name) && namespace.startsWith("urn:ferd:CrossIndustryDocument:invoice:1p0")) {
            format = Format.ZUGFERD_1;
        } else {
            throw new InvoiceException(Text.INVOICE_UNSUPPORTED, shorten(name));
        }
        if (specificationId(document, format).toLowerCase(Locale.ROOT).startsWith("urn:cen.eu:en16931:2026")) {
            throw new InvoiceException(Text.INVOICE_2026);
        }
        return format;
    }

    /** Specification identifier (BT-24), or empty. */
    static String specificationId(Document document, Format format) {
        Element root = document.getDocumentElement();
        if (format == Format.UBL) {
            return text(child(root, "CustomizationID"));
        }
        String context = format == Format.CII ? "ExchangedDocumentContext" : "SpecifiedExchangedDocumentContext";
        return text(child(child(child(root, context), "GuidelineSpecifiedDocumentContextParameter"), "ID"));
    }

    /**
     * Name of the Mustang profile for a BT-24 identifier. Other specifications based on EN 16931, for
     * example Peppol, have no profile of their own in ZUGFeRD and count as EN16931.
     */
    static String profileName(String specificationId) {
        String id = specificationId.toLowerCase(Locale.ROOT);
        if (id.contains("extended-ctc-fr")) {
            return "EXTENDED-CTC-FR";
        }
        if (id.contains("xrechnung")) {
            return "XRECHNUNG";
        }
        if (id.endsWith(":minimum")) {
            return "MINIMUM";
        }
        if (id.endsWith(":basicwl")) {
            return "BASICWL";
        }
        if (id.endsWith(":basic")) {
            return "BASIC";
        }
        if (id.endsWith(":extended")) {
            return "EXTENDED";
        }
        return "EN16931";
    }

    static Element child(Node parent, String localName) {
        if (parent == null) {
            return null;
        }
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && localName.equals(element.getLocalName())) {
                return element;
            }
        }
        return null;
    }

    static String text(Element element) {
        return element == null ? "" : element.getTextContent().trim();
    }

    private static String shorten(String name) {
        return name.length() > 60 ? name.substring(0, 60) + "…" : name;
    }
}
