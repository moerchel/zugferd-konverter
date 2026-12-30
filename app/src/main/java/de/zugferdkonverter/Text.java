package de.zugferdkonverter;

/**
 * All texts shown to users, in German and English. The texts of app.js are kept there, those of the
 * validation rules in {@link RuleTexts}.
 * <p>
 * An enum, so that a missing translation is already noticed at build time.
 */
enum Text {

    // File and folder names
    FILE_SUFFIX("_Lesekopie", "_ReadingCopy"),
    FILE_FALLBACK("Rechnung", "Invoice"),
    FOLDER_DONE("verarbeitet", "processed"),
    FOLDER_FAILED("fehler", "failed"),

    // API
    OUTPUT_NOT_WRITABLE("Ausgabeordner nicht beschreibbar", "Output folder is not writable"),
    HEADER_MISSING("Der Header X-Filename fehlt.", "The X-Filename header is missing."),
    HEADER_INVALID("Der Header X-Filename ist nicht gültig kodiert.", "The X-Filename header is not encoded correctly."),
    PDF_GONE("Das PDF ist nicht mehr vorhanden.", "The PDF is no longer available."),
    UPLOAD_TOO_LARGE("Die Datei ist größer als %s MB.", "The file is larger than %s MB."),
    UPLOAD_BUSY("Der Konverter ist gerade ausgelastet. Bitte später erneut versuchen.",
            "The converter is busy. Please try again later."),
    UPLOAD_TOO_SLOW("Das Hochladen dauerte zu lange.", "The upload took too long."),
    UPLOAD_EMPTY("Die Datei ist leer.", "The file is empty."),

    // Storage and input folder
    STORE_FAILED("Das PDF konnte nicht im Ausgabeordner gespeichert werden. Bitte Schreibrechte und Speicherplatz prüfen.",
            "The PDF could not be saved to the output folder. Please check write permissions and disk space."),
    FILE_UNREADABLE("Die Datei ist nicht lesbar.", "The file cannot be read."),
    FILE_TOO_LARGE("Die Datei ist zu groß.", "The file is too large."),

    // Conversion
    XML_UNREADABLE("Die Datei ist kein lesbares XML.", "The file is not readable XML."),
    XML_DOCTYPE("Die Datei enthält eine DOCTYPE-Angabe. Das ist aus Sicherheitsgründen nicht erlaubt.",
            "The file contains a DOCTYPE declaration, which is not allowed for security reasons."),
    XML_TOO_DEEP("Die Datei ist zu tief verschachtelt.", "The file is nested too deeply."),
    INVOICE_UNSUPPORTED("Die Datei ist keine unterstützte Rechnung. Gefunden: %s. Erwartet: UBL Invoice, UBL CreditNote oder CrossIndustryInvoice.",
            "The file is not a supported invoice. Found: %s. Expected: UBL Invoice, UBL CreditNote or CrossIndustryInvoice."),
    INVOICE_2026("Die neue Ausgabe EN 16931:2026 wird noch nicht unterstützt.",
            "The new edition EN 16931:2026 is not supported yet."),
    INVOICE_FAILED("Die Rechnung lässt sich nicht verarbeiten.", "The invoice cannot be processed."),
    INVOICE_TOO_DEEP("Die Rechnung ist zu tief verschachtelt.", "The invoice is nested too deeply."),
    PDF_FAILED("Aus der Rechnung konnte kein PDF erzeugt werden.", "No PDF could be created from the invoice."),
    ZUGFERD_1_FAILED("Die ZUGFeRD-1.0-Rechnung lässt sich nicht auf ZUGFeRD 2 anheben.",
            "The ZUGFeRD 1.0 invoice cannot be upgraded to ZUGFeRD 2."),
    UBL_FAILED("Die UBL-Rechnung lässt sich nicht nach CII umwandeln.", "The UBL invoice cannot be converted to CII."),
    UBL_FAILED_REASON("Die UBL-Rechnung lässt sich nicht nach CII umwandeln: %s", "The UBL invoice cannot be converted to CII: %s"),
    ORIGINAL_RULE("Regel nicht erfüllt. Originaltext: %s", "Rule not met. Original text: %s"),
    ORIGINAL_MESSAGE("Meldung im Original: %s", "Original message: %s"),
    CHECK_MORE_ERRORS("Die Prüfung meldet weitere Fehler.", "The validation reports further errors."),
    CHECK_NOT_PDFA("Das PDF erfüllt den Standard PDF/A-3 nicht.", "The PDF does not comply with the PDF/A-3 standard."),

    // Worker process
    WORKER_STOPPING("Der Konverter wird gerade beendet.", "The converter is shutting down."),
    WORKER_TIMEOUT("Die Umwandlung dauerte zu lange und wurde abgebrochen. Vermutlich ist die Rechnung zu umfangreich.",
            "The conversion took too long and was cancelled. The invoice is probably too extensive."),
    WORKER_CRASHED("Die Umwandlung ist abgebrochen. Vermutlich braucht die Rechnung zu viel Speicher.",
            "The conversion was aborted. The invoice probably needs too much memory."),
    WORKER_UNAVAILABLE("Der Konverter ist gerade nicht verfügbar. Bitte später erneut versuchen.",
            "The converter is currently unavailable. Please try again later."),

    // Web page, used in resources/pages
    TITLE("ZUGFeRD-Konverter", "ZUGFeRD Converter"),
    AUTHOR("Autor: Philipp Mörchel · Mit Hilfe von KI erstellt", "Author: Philipp Mörchel · Created with the help of AI"),
    SOURCE_CODE("Quellcode auf GitHub", "Source code on GitHub"),
    LICENSE("Lizenz: Apache 2.0", "License: Apache 2.0"),
    SELECT_TENANT("Bitte auswählen", "Please select"),
    DROP_TITLE("XML-Rechnungen hier ablegen", "Drop XML invoices here"),
    DROP_HINT("oder klicken zum Auswählen. XRechnung (UBL und CII), Factur-X, ZUGFeRD",
            "or click to choose files. XRechnung (UBL and CII), Factur-X, ZUGFeRD"),
    UPLOADED_FILES("Hochgeladene Dateien", "Uploaded files"),
    CONVERTING("wird umgewandelt …", "is being converted …"),
    NOT_CONVERTED("Nicht umgewandelt", "Not converted"),
    NOTHING_STORED("Es wurde nichts abgelegt.", "Nothing was stored."),
    NUMBER("Nummer", "Number"),
    DATE("Datum", "Date"),
    SELLER("Verkäufer", "Seller"),
    BUYER("Käufer", "Buyer"),
    PROFILE("Profil", "Profile"),
    TOTAL("Brutto", "Total incl. VAT"),
    DOWNLOAD("PDF herunterladen", "Download PDF"),
    STORED_AS("Abgelegt als", "Stored as"),
    PREVIEW("Vorschau der Rechnung", "Invoice preview");

    private final String german;
    private final String english;

    Text(String german, String english) {
        this.german = german;
        this.english = english;
    }

    /** Text in the configured language. Placeholders %s are replaced in order. */
    String get(Object... values) {
        return fill(Language.current() == Language.EN ? english : german, values);
    }

    /** English text for the log, regardless of the configured language. */
    String english(Object... values) {
        return fill(english, values);
    }

    private static String fill(String text, Object... values) {
        return values.length == 0 ? text : text.formatted(values);
    }
}
