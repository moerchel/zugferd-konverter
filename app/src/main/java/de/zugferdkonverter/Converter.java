package de.zugferdkonverter;

import java.util.List;

/** Wandelt eine XML-Rechnung in ein ZUGFeRD-PDF um. */
interface Converter {

    /**
     * @param convertedFrom Ausgangsformat, falls das eingebettete XML umgewandelt wurde, sonst leer
     * @param messages      Fehler und Warnungen der Prüfung
     */
    record Converted(byte[] pdf, InvoiceSummary invoice, String convertedFrom, List<ValidationMessage> messages) {
    }

    Converted convert(byte[] xml) throws InvoiceException;
}
