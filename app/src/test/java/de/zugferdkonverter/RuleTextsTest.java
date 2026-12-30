package de.zugferdkonverter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mustangproject.validator.ZUGFeRDValidator;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleTextsTest {

    private static final String PARSER_ERROR = "schema validation fails:org.xml.sax.SAXParseException; lineNumber: 7; columnNumber: 5; ";
    /** Validation rules for all formats the converter creates, except those for invoices within France. */
    private static final Pattern STYLESHEETS = Pattern.compile(
            "xslt/(ZF_\\w+/FACTUR-X_.*\\.xslt|en16931schematron/EN16931-CII.*\\.xslt|XR_\\w+/XRechnung-CII-.*\\.xslt?)");
    private static final Pattern RULE = Pattern.compile("<svrl:(failed-assert|successful-report)\\b.*?</svrl:\\1>", Pattern.DOTALL);
    private static final Pattern ID = Pattern.compile("<xsl:attribute name=\"id\">(.*?)</xsl:attribute>");
    private static final Pattern TEXT = Pattern.compile("<svrl:text>(.*?)</svrl:text>", Pattern.DOTALL);
    private static final Pattern GERMAN_WORDS = Pattern.compile("[äöüß]|\\b(muss|darf|der|die|das|soll)\\b");
    private static final Pattern ENGLISH_WORDS = Pattern.compile("\\b(shall|must|should|the|of|is|not|be)\\b", Pattern.CASE_INSENSITIVE);

    @AfterEach
    void german() {
        Language.use(Language.DE);
    }

    /** Fails if a new version of Mustang contains rules without a translation. */
    @Test
    void translatesAllRules() throws Exception {
        List<String> messages = messages();
        assertTrue(messages.size() > 1000, "only " + messages.size() + " rules found");

        assertEquals(List.of(), messages.stream().map(RuleTexts::rule)
                .filter(text -> ENGLISH_WORDS.matcher(withoutTechnicalParts(text)).find()).distinct().toList());
        Language.use(Language.EN);
        assertEquals(List.of(), messages.stream().map(RuleTexts::rule)
                .filter(text -> GERMAN_WORDS.matcher(text).find()).distinct().toList());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "[BR-05]-An Invoice shall have an Invoice currency code (BT-5). ([ID BR-05]) | [BR-05] Die Rechnung muss einen Währungscode (BT-5) enthalten. | [BR-05] An Invoice shall have an Invoice currency code (BT-5).",
            "[BR-DE-15] Das Element \"Buyer reference\" (BT-10) muss übermittelt werden. ([ID BR-DE-15]) | [BR-DE-15] Das Element \"Buyer reference\" (BT-10) muss übermittelt werden. | [BR-DE-15] The buyer reference (BT-10) must be provided.",
            "Value of '@unitCode' is not allowed. ([ID FX-SCH-A-000613]) | [FX-SCH-A-000613] Der Wert von @unitCode ist nicht zulässig. | [FX-SCH-A-000613] Value of '@unitCode' is not allowed.",
            "Something $1 new ([ID NEW-1]) | [NEW-1] Regel nicht erfüllt. Originaltext: Something $1 new | [NEW-1] Something $1 new",
            "BR-FR-06/BT-21 : Le code sujet ([ID BR-FR-06_BT-21]) | [BR-FR-06_BT-21] Regel nicht erfüllt. Originaltext: BR-FR-06/BT-21 : Le code sujet | [BR-FR-06_BT-21] Rule not met. Original text: BR-FR-06/BT-21 : Le code sujet",
    })
    void translatesRules(String message, String german, String english) {
        assertEquals(german, RuleTexts.rule(message));
        Language.use(Language.EN);
        assertEquals(english, RuleTexts.rule(message));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "cvc-complex-type.2.4.a: Invalid content was found starting with element '{\"urn:a:100\":Foo}'. One of '{\"urn:a:100\":ID, \"urn:a:100\":Name}' is expected. | Zeile 7: Das Element Foo ist an dieser Stelle nicht erlaubt. Erwartet wird: ID, Name.",
            "cvc-datatype-valid.1.2.1: 'a$1b' is not a valid value for 'decimal'. | Zeile 7: „a$1b“ ist kein gültiger Wert vom Typ decimal.",
            "cvc-complex-type.4: Attribute 'currencyID' must appear on element 'cbc:TaxAmount'. | Zeile 7: Im Element cbc:TaxAmount fehlt das Attribut currencyID.",
            "cvc-new: Something new. | Zeile 7: Meldung im Original: Something new.",
    })
    void translatesParserErrors(String error, String german) {
        assertEquals(german, RuleTexts.rule(PARSER_ERROR + error));
        assertEquals(german.replace("Zeile 7: ", ""), RuleTexts.xmlError(error));
        Language.use(Language.EN);
        assertEquals(error, RuleTexts.xmlError(error));
    }

    @Test
    void logsNoValuesOfInvoice() {
        assertEquals("cvc-datatype-valid.1.2.1", RuleTexts.errorCode("cvc-datatype-valid.1.2.1: 'secret' is not a valid value for 'date'."));
        assertEquals("", RuleTexts.errorCode("secret"));
    }

    @Test
    void handlesHugeMessages() {
        assertTrue(RuleTexts.rule("'".repeat(5_000_000)).length() < 5000);
        assertTrue(RuleTexts.rule("cvc-x: Value '" + "' is not ".repeat(500_000)).length() < 5000);
        assertEquals("Meldung im Original: ", RuleTexts.rule(null));
    }

    /** All messages Mustang can report, in the form in which it reports them. */
    private static List<String> messages() throws Exception {
        List<String> messages = new ArrayList<>();
        Path jar = Path.of(ZUGFeRDValidator.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        try (JarFile file = new JarFile(jar.toFile())) {
            for (JarEntry entry : file.stream().filter(e -> STYLESHEETS.matcher(e.getName()).matches()).toList()) {
                String xslt = new String(file.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
                Matcher rule = RULE.matcher(xslt);
                while (rule.find()) {
                    Matcher id = ID.matcher(rule.group());
                    Matcher text = TEXT.matcher(rule.group());
                    assertTrue(text.find(), rule.group());
                    messages.add(text.group(1).replaceAll("<xsl:value-of[^>]*>", "x").replaceAll("<[^>]+>", "")
                            + (id.find() ? " ([ID " + id.group(1) + "])" : ""));
                }
            }
        }
        return messages;
    }

    private static String withoutTechnicalParts(String text) {
        // English terms in German rules, conditions such as ram:ReasonCode[not (@listID)], numbers of fields
        return text.replaceAll("\"[^\"]*\"", "").replaceAll("\\[[^]]*]", "").replaceAll("\\([^)]*\\)", "");
    }
}
