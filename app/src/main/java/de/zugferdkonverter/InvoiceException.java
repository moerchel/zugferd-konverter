package de.zugferdkonverter;

/** Verständliche Fehlermeldung für den Benutzer: Die Datei wurde nicht umgewandelt. */
public class InvoiceException extends Exception {

    private static final long serialVersionUID = 1L;

    public InvoiceException(String message) {
        super(message);
    }

    public InvoiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
