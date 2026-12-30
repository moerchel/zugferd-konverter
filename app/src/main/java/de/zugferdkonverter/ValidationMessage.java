package de.zugferdkonverter;

/** Validation message: error or note. */
public record ValidationMessage(boolean error, String text) {
}
