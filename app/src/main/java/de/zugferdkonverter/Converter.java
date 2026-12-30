package de.zugferdkonverter;

import java.util.List;

/** Converts an XML invoice into a ZUGFeRD PDF. */
interface Converter {

    /**
     * @param convertedFrom source format if the embedded XML was converted, otherwise empty
     * @param messages      validation errors and warnings
     */
    record Converted(byte[] pdf, InvoiceSummary invoice, String convertedFrom, List<ValidationMessage> messages) {
    }

    Converted convert(byte[] xml) throws InvoiceException;
}
