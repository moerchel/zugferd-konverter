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

/** Reads untrusted XML without DOCTYPE and without external access (protection against XXE). */
final class SafeXml {

    /** Real invoices need fewer than 20 levels. */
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
            // Set explicitly, because depending on the Java version the depth is otherwise unlimited
            factory.setAttribute("jdk.xml.maxElementDepth", MAX_DEPTH);
            factory.setAttribute("jdk.xml.elementAttributeLimit", MAX_ATTRIBUTES);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new Silent());
            return builder.parse(new InputSource(new ByteArrayInputStream(xml)));
        } catch (SAXException e) {
            String detail = e.getMessage() == null ? "" : e.getMessage();
            if (detail.contains("DOCTYPE")) {
                throw new InvoiceException(e, Text.XML_DOCTYPE);
            }
            if (detail.contains("maxElementDepth")) {
                throw new InvoiceException(e, Text.XML_TOO_DEEP);
            }
            throw new InvoiceException(e, Text.XML_UNREADABLE);
        } catch (IOException e) {
            throw new InvoiceException(e, Text.XML_UNREADABLE);
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Silent implements ErrorHandler {
        @Override
        public void warning(SAXParseException e) {
            // irrelevant for us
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
