package de.zugferdkonverter;

/** Meldung der Prüfung: Fehler oder Hinweis. */
public record ValidationMessage(boolean error, String text) {
}
