package de.zugferdkonverter;

/** Der Fehler liegt nicht an der Rechnung. Ein späterer Versuch kann gelingen. */
public class TemporaryException extends InvoiceException {

    private static final long serialVersionUID = 1L;

    public TemporaryException(String message, Throwable cause) {
        super(message, cause);
    }
}
