package de.zugferdkonverter;

import org.w3c.dom.Document;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/** Liest fremdes XML ohne DOCTYPE und ohne externe Zugriffe (Schutz vor XXE). */
final class SafeXml {

    /** Echte Rechnungen kommen mit weniger als 20 Ebenen aus. */
    private static final String MAX_DEPTH = "100";
    private static final String MAX_ATTRIBUTES = "100";

    private SafeXml() {
    }

    static Document parse(byte[] xml) throws InvoiceException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            // Ausdrücklich setzen, denn je nach Java-Version ist die Tiefe sonst unbegrenzt
            factory.setAttribute("jdk.xml.maxElementDepth", MAX_DEPTH);
            factory.setAttribute("jdk.xml.elementAttributeLimit", MAX_ATTRIBUTES);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new Silent());
            return builder.parse(new InputSource(new ByteArrayInputStream(xml)));
        } catch (SAXException e) {
            String detail = e.getMessage() == null ? "" : e.getMessage();
            if (detail.contains("DOCTYPE")) {
                throw new InvoiceException("Die Datei enthält eine DOCTYPE-Angabe. Das ist aus Sicherheitsgründen nicht erlaubt.", e);
            }
            if (detail.contains("maxElementDepth")) {
                throw new InvoiceException("Die Datei ist zu tief verschachtelt.", e);
            }
            throw new InvoiceException("Die Datei ist kein lesbares XML.", e);
        } catch (IOException e) {
            throw new InvoiceException("Die Datei ist kein lesbares XML.", e);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Silent implements ErrorHandler {
        @Override
        public void warning(SAXParseException e) {
            // ohne Bedeutung für uns
        }

        @Override
        public void error(SAXParseException e) throws SAXException {
            throw e;
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXException {
            throw e;
        }
    }
}
