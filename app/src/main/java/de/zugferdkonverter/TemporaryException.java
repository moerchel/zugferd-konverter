package de.zugferdkonverter;

/** The invoice is not the cause of the error. A later attempt may succeed. */
public class TemporaryException extends InvoiceException {

    private static final long serialVersionUID = 1L;

    TemporaryException(Throwable cause, Text text) {
        super(cause, text);
    }
}
