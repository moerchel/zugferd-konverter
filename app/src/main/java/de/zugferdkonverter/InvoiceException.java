package de.zugferdkonverter;

/**
 * The file was not converted. {@link #getMessage()} is always English and meant for the log,
 * {@link #userMessage()} is in the configured language and meant for the user.
 */
public class InvoiceException extends Exception {

    private static final long serialVersionUID = 1L;

    private final String userMessage;

    InvoiceException(Text text, Object... values) {
        this(null, text, values);
    }

    InvoiceException(Throwable cause, Text text, Object... values) {
        super(text.english(values), cause);
        this.userMessage = text.get(values);
    }

    /** For errors reported by the worker process. */
    InvoiceException(String userMessage, String logMessage) {
        super(logMessage);
        this.userMessage = userMessage;
    }

    String userMessage() {
        return userMessage;
    }
}
