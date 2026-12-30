package de.zugferdkonverter;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Messages of the validation in the configured language.
 * <p>
 * The rules contain fixed texts: those of EN 16931, Factur-X and Peppol are English, those of XRechnung are
 * German. They are translated by the ID of the rule (rules_de.properties, rules_en.properties), uniform texts
 * by patterns. If there is no translation, the original text is shown and marked as such.
 */
final class RuleTexts {

    private static final int MAX_ORIGINAL_LENGTH = 4000;

    private static final Properties GERMAN = load("/rules_de.properties");
    private static final Properties ENGLISH = load("/rules_en.properties");

    private static final Pattern ID_IN_FRONT = Pattern.compile("^\\[([A-Z][\\w-]+)]\\s*-?\\s*(.*)$");
    private static final Pattern ID_AT_END = Pattern.compile("^(.*?)\\s*\\(\\[ID ([^]]+)]\\s*\\)$");
    private static final Pattern XML_ERROR = Pattern.compile(
            "^(?:schema validation fails:)?\\s*(?:[\\w.]+Exception;)?\\s*(?:lineNumber: (\\d+);)?\\s*(?:columnNumber: \\d+;)?\\s*(cvc-[\\w.-]+): (.*)$");
    /** Namespaces make the names of elements unreadable: {"urn:...":ID, "urn:...":Name} */
    private static final Pattern NAMESPACE = Pattern.compile("\"[^\"]*\":");

    private record Translation(Pattern english, String german) {
        Translation(String english, String german) {
            this(Pattern.compile(english), german);
        }
    }

    /** Uniform rules about the structure, from Factur-X and the CII syntax of EN 16931. */
    private static final List<Translation> RULES = List.of(
            new Translation("Element (?:variant )?'(.+)' must occur exactly (\\d+) times\\.", "Das Element $1 muss genau $2-mal vorkommen."),
            new Translation("Element (?:variant )?'(.+)' must occur at least (\\d+) times\\.", "Das Element $1 muss mindestens $2-mal vorkommen."),
            new Translation("Element (?:variant )?'(.+)' may occur at maximum (\\d+) times\\.", "Das Element $1 darf höchstens $2-mal vorkommen."),
            new Translation("Element (?:variant )?'(.+)' is marked as not used in the given context\\.", "Das Element $1 ist an dieser Stelle nicht vorgesehen."),
            new Translation("Attribute '?(@\\w+)'? (?:is )?marked as not used in the given context\\.", "Das Attribut $1 ist an dieser Stelle nicht vorgesehen."),
            new Translation("Attribute '?(@\\w+)'? is required in this context\\.", "Das Attribut $1 muss an dieser Stelle angegeben sein."),
            new Translation("Value of '(.+)' is not allowed\\.", "Der Wert von $1 ist nicht zulässig."),
            new Translation("(@?[\\w/]+?) ?should not be (?:present|used)\\.?", "$1 soll nicht angegeben werden."),
            new Translation("(@?[\\w/]+) shall not be (?:present|used)\\.?", "$1 darf nicht angegeben werden."),
            new Translation("(\\w+) of (\\w+) shall exist maximum once\\.?", "$1 darf in $2 höchstens einmal vorkommen."),
            new Translation("(\\w+) (\\w+) should exist maximum once\\.?", "$2 soll in $1 höchstens einmal vorkommen."),
            new Translation("(\\w+) with TypeCode (\\d+) should exist maximum once\\.?", "$1 mit TypeCode $2 soll höchstens einmal vorkommen."),
            new Translation("([\\w/]+) should (?:exist|occur) (?:maximum|at most) once\\.?", "$1 soll höchstens einmal vorkommen."),
            new Translation("([\\w/]+) shall (?:exist|occur) (?:maximum|at most) once\\.?", "$1 darf höchstens einmal vorkommen."),
            new Translation("([\\w/]+) shall (?:exist|occur) (?:maximum|at most) once in (\\w+)\\.?", "$1 darf in $2 höchstens einmal vorkommen."),
            new Translation("(\\w+) must exist exactly once\\.?", "$1 muss genau einmal vorkommen."),
            new Translation("Only one ([\\w ]+) should be present\\.?", "$1 soll nur einmal vorkommen."),
            new Translation("Only one ([\\w ]+) shall be present\\.?", "$1 darf nur einmal vorkommen."));

    /** Errors of the Java XML parser. */
    private static final List<Translation> XML_ERRORS = List.of(
            new Translation("Invalid content was found starting with element '(.+?)'\\. One of '(.+)' is expected\\.", "Das Element $1 ist an dieser Stelle nicht erlaubt. Erwartet wird: $2."),
            new Translation("Invalid content was found starting with element '(.+?)'\\. No child element .*", "Das Element $1 ist an dieser Stelle nicht erlaubt."),
            new Translation("Invalid content was found starting with element '(.+?)'\\. '(.+)' is expected to occur a minimum of '(\\d+)' times.*", "Das Element $1 ist an dieser Stelle nicht erlaubt. $2 muss mindestens $3-mal vorkommen."),
            new Translation("The content of element '(.+?)' is not complete\\. One of '(.+)' is expected\\.", "Der Inhalt des Elements $1 ist unvollständig. Erwartet wird: $2."),
            new Translation("The content of element '(.+?)' is not complete\\. '(.+)' is expected to occur a minimum of '(\\d+)' times.*", "Der Inhalt des Elements $1 ist unvollständig. $2 muss mindestens $3-mal vorkommen."),
            new Translation("'(.+?)' can occur a maximum of '(\\d+)' times in the current sequence\\..*", "Das Element $1 darf an dieser Stelle höchstens $2-mal vorkommen."),
            new Translation("Element '(.+?)' must have no (?:character or )?element .*", "Das Element $1 darf keine weiteren Elemente enthalten."),
            new Translation("Element '(.+?)' cannot have character .*", "Das Element $1 darf keinen Text enthalten, nur weitere Elemente."),
            new Translation("Attribute '(.+?)' is not allowed to appear in element '(.+?)'\\.", "Das Attribut $1 ist im Element $2 nicht erlaubt."),
            new Translation("Element '(.+?)' is a simple type, so it cannot have attributes.*", "Das Element $1 darf keine Attribute haben."),
            new Translation("Attribute '(.+?)' (?:belonging to namespace '.*', )?must appear on element '(.+?)'\\.", "Im Element $2 fehlt das Attribut $1."),
            new Translation("The value '(.*)' of attribute '(.+?)' on element '(.+?)' is not valid with respect to its .*", "Der Wert „$1“ des Attributs $2 im Element $3 ist ungültig."),
            new Translation("The value '(.*)' of element '(.+?)' is not valid\\.", "Der Wert „$1“ des Elements $2 ist ungültig."),
            new Translation("'(.*)' is not a valid value (?:for|of list type|of union type) '(.+?)'\\.", "„$1“ ist kein gültiger Wert vom Typ $2."),
            new Translation("Value '(.*)' is not facet-valid with respect to enumeration .*", "Der Wert „$1“ steht nicht in der Liste der erlaubten Werte."),
            new Translation("Value '(.*)' is not facet-valid with respect to pattern '(.*)' for type .*", "Der Wert „$1“ hat nicht die vorgeschriebene Form $2."),
            new Translation("Value '(.*)' with length = '(\\d+)' is not facet-valid with respect to maxLength '(\\d+)' for type .*", "Der Wert „$1“ ist zu lang. Erlaubt sind höchstens $3 Zeichen."),
            new Translation("Value '(.*)' with length = '(\\d+)' is not facet-valid with respect to (?:minLength|length) '(\\d+)' for type .*", "Der Wert „$1“ hat $2 Zeichen, vorgeschrieben sind $3."),
            new Translation("Value '(.*)' is not facet-valid with respect to max(?:In|Ex)clusive '(.+?)' for type .*", "Der Wert „$1“ ist zu groß. Die Grenze ist $2."),
            new Translation("Value '(.*)' is not facet-valid with respect to min(?:In|Ex)clusive '(.+?)' for type .*", "Der Wert „$1“ ist zu klein. Die Grenze ist $2."),
            new Translation("Value '(.*)' has (\\d+) fraction digits, but .* limited to (\\d+)\\.", "Der Wert „$1“ hat $2 Nachkommastellen. Erlaubt sind höchstens $3."),
            new Translation("Value '(.*)' has (\\d+) total digits, but .* limited to (\\d+)\\.", "Der Wert „$1“ hat $2 Stellen. Erlaubt sind höchstens $3."),
            new Translation("Cannot find the declaration of element '(.+?)'\\.", "Das Element $1 ist unbekannt."));

    /** Everything else that a faulty invoice typically triggers. */
    private static final List<Translation> OTHERS = List.of(
            new Translation("Cannot convert string \"(.*?)\" to xs:(?:decimal|double|float|integer).*", "„$1“ ist keine gültige Zahl."),
            new Translation("Cannot convert string \"(.*?)\" to xs:(\\w+).*", "„$1“ ist kein gültiger Wert vom Typ $2."),
            new Translation("Character .* is neither a decimal digit number, decimal point, nor .*", "Ein Betrag oder eine Menge ist keine gültige Zahl."),
            new Translation("Sub invoice line hierarchy mismatch: GROUP line (.*) has total (.*) but sum of child lines is (.*)",
                    "Zwischensumme der Position $1: Angegeben ist $2, die Summe der untergeordneten Positionen ist $3."),
            new Translation("No rules matched, XML too minimal\\?", "Keine Prüfregel war anwendbar. Vermutlich enthält die Rechnung zu wenige Angaben."),
            new Translation("Not a PDF/A-3", "Das PDF erfüllt den Standard PDF/A-3 nicht."),
            new Translation("Unsupported profile type (.*)", "Das Profil $1 wird nicht unterstützt."));

    private RuleTexts() {
    }

    /** Message of a validation rule, with the ID in front. */
    static String rule(String message) {
        String text = normalize(message);
        String id = "";
        Matcher end = ID_AT_END.matcher(text);
        if (end.matches()) {
            text = end.group(1);
            id = end.group(2);
        }
        Matcher front = ID_IN_FRONT.matcher(text);
        if (front.matches()) {
            id = front.group(1);
            text = front.group(2);
        }
        if (id.isEmpty()) {
            return xmlError(text);
        }
        return "[" + id + "] " + translate(id, text);
    }

    /** Message of the XML parser or a library. These are always English. */
    static String xmlError(String message) {
        String text = normalize(message);
        if (Language.current() == Language.EN) {
            return text;
        }
        Matcher xml = XML_ERROR.matcher(text);
        if (!xml.matches()) {
            return firstMatch(OTHERS, text, Text.ORIGINAL_MESSAGE.get(text));
        }
        String error = NAMESPACE.matcher(xml.group(3)).replaceAll("").replace("'{", "'").replace("}'", "'");
        String german = firstMatch(XML_ERRORS, error, Text.ORIGINAL_MESSAGE.get(error));
        return (xml.group(1) == null ? "" : "Zeile " + xml.group(1) + ": ") + german;
    }

    /** For the log: only the code of the error, because the message can contain values of the invoice. */
    static String errorCode(String message) {
        Matcher xml = XML_ERROR.matcher(normalize(message));
        return xml.matches() ? xml.group(2) : "";
    }

    private static String translate(String id, String text) {
        // These rules of the French invoicing reform are published in French
        boolean french = id.startsWith("BR-FR-");
        return switch (Language.current()) {
            case EN -> french ? Text.ORIGINAL_RULE.get(text) : ENGLISH.getProperty(id, text);
            case DE -> {
                String german = GERMAN.getProperty(id);
                if (german != null) {
                    yield german;
                }
                // Published in German
                if (ENGLISH.containsKey(id)) {
                    yield text;
                }
                yield firstMatch(RULES, text, Text.ORIGINAL_RULE.get(text));
            }
        };
    }

    private static String firstMatch(List<Translation> translations, String text, String otherwise) {
        for (Translation translation : translations) {
            Matcher matcher = translation.english().matcher(text);
            if (matcher.matches()) {
                return matcher.replaceFirst(translation.german());
            }
        }
        return otherwise;
    }

    /** One line and limited, because messages can contain arbitrarily long values of the invoice. */
    private static String normalize(String message) {
        String text = message == null ? "" : message;
        if (text.length() > MAX_ORIGINAL_LENGTH) {
            text = text.substring(0, MAX_ORIGINAL_LENGTH) + " …";
        }
        return text.replaceAll("\\s+", " ").strip();
    }

    private static Properties load(String resource) {
        Properties properties = new Properties();
        try (Reader in = new InputStreamReader(RuleTexts.class.getResourceAsStream(resource), StandardCharsets.UTF_8)) {
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }
}
