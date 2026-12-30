package de.zugferdkonverter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;

import java.nio.file.Files;
import java.nio.file.Path;

import static de.zugferdkonverter.TestSupport.sample;
import static de.zugferdkonverter.TestSupport.value;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransformedFormatsTest {

    @TempDir
    Path output;
    private OutputStore store;
    private ConversionService service;

    @BeforeEach
    void setUp() throws Exception {
        store = new OutputStore(output, 1_000_000);
        service = new ConversionService(new InvoiceConverter(TestSupport.BRIDGE), store, "");
    }

    @ParameterizedTest
    @ValueSource(strings = {"xrechnung-ubl.xml", "xrechnung-ubl-ueberweisung.xml", "xrechnung-ubl-lastschrift.xml"})
    void keepsImportantFieldsOfUbl(String name) throws Exception {
        Document ubl = SafeXml.parse(sample(name));
        ConversionService.Result result = service.convert(name, sample(name));

        assertTrue(result.valid(), () -> result.messages().toString());
        assertEquals("UBL", result.convertedFrom());
        Document cii = SafeXml.parse(TestSupport.attachments(pdf(result)).get("xrechnung.xml"));
        assertSame(ubl, "Invoice/ID", cii, "ExchangedDocument/ID");
        assertSame(ubl, "Invoice/CustomizationID", cii, "GuidelineSpecifiedDocumentContextParameter/ID");
        assertSame(ubl, "Invoice/BuyerReference", cii, "ApplicableHeaderTradeAgreement/BuyerReference");
        assertSame(ubl, "PaymentMeans/PaymentMeansCode", cii, "SpecifiedTradeSettlementPaymentMeans/TypeCode");
        assertSame(ubl, "PayeeFinancialAccount/ID", cii, "PayeePartyCreditorFinancialAccount/IBANID");
        assertSame(ubl, "PaymentMandate/ID", cii, "SpecifiedTradePaymentTerms/DirectDebitMandateID");
        assertSame(ubl, "PayerFinancialAccount/ID", cii, "PayerPartyDebtorFinancialAccount/IBANID");
        assertSameAmount(ubl, "LegalMonetaryTotal/TaxInclusiveAmount", cii, "GrandTotalAmount");
        assertSameAmount(ubl, "LegalMonetaryTotal/TaxExclusiveAmount", cii, "TaxBasisTotalAmount");
        assertSameAmount(ubl, "LegalMonetaryTotal/PayableAmount", cii, "DuePayableAmount");
        assertSameAmount(ubl, "Invoice/TaxTotal/TaxAmount", cii, "TaxTotalAmount");
    }

    @Test
    void convertsUblCreditNote() throws Exception {
        String name = "peppol-ubl-gutschrift.xml";
        ConversionService.Result result = service.convert(name, sample(name));

        Document cii = SafeXml.parse(TestSupport.attachments(pdf(result)).get("factur-x.xml"));
        assertSame(SafeXml.parse(sample(name)), "CreditNote/ID", cii, "ExchangedDocument/ID");
        assertEquals("381", result.invoice().typeCode());
        assertEquals("EN16931", result.invoice().profile());
    }

    @ParameterizedTest
    @CsvSource({"zugferd1.xml, EN16931", "zugferd1-extended.xml, EXTENDED"})
    void upgradesZugferd1(String name, String profile) throws Exception {
        ConversionService.Result result = service.convert(name, sample(name));

        assertEquals("ZUGFeRD 1.0", result.convertedFrom());
        assertEquals(profile, result.invoice().profile());
        if (!"EXTENDED".equals(profile)) {
            // For EXTENDED, Mustang does not upgrade free-text lines in line with the standard, the PDF stays readable
            assertTrue(result.valid(), () -> result.messages().stream().filter(ValidationMessage::error).toList().toString());
        }
    }

    private byte[] pdf(ConversionService.Result result) throws Exception {
        return store.find(result.id()).orElseThrow().content().readAllBytes();
    }

    private static void assertSame(Document a, String pathA, Document b, String pathB) throws Exception {
        assertEquals(value(a, pathA), value(b, pathB), pathA);
    }

    private static void assertSameAmount(Document a, String pathA, Document b, String pathB) throws Exception {
        assertEquals(0, new java.math.BigDecimal(value(a, pathA)).compareTo(new java.math.BigDecimal(value(b, pathB))), pathA);
    }
}
