package de.zugferdkonverter;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import static de.zugferdkonverter.InvoiceDetector.child;
import static de.zugferdkonverter.InvoiceDetector.text;

/** Kopfdaten für die Anzeige, gelesen aus dem CII-XML. Fehlende Angaben sind leer. */
public record InvoiceSummary(String number, String date, String typeCode, String seller, String buyer,
                             String total, String currency, String profile) {

    static InvoiceSummary from(Document cii) {
        Element root = cii.getDocumentElement();
        Element document = child(root, "ExchangedDocument");
        Element transaction = child(root, "SupplyChainTradeTransaction");
        Element agreement = child(transaction, "ApplicableHeaderTradeAgreement");
        Element settlement = child(transaction, "ApplicableHeaderTradeSettlement");
        Element sums = child(settlement, "SpecifiedTradeSettlementHeaderMonetarySummation");
        return new InvoiceSummary(
                text(child(document, "ID")),
                isoDate(text(child(child(document, "IssueDateTime"), "DateTimeString"))),
                text(child(document, "TypeCode")),
                text(child(child(agreement, "SellerTradeParty"), "Name")),
                text(child(child(agreement, "BuyerTradeParty"), "Name")),
                text(child(sums, "GrandTotalAmount")),
                text(child(settlement, "InvoiceCurrencyCode")),
                InvoiceDetector.profileName(InvoiceDetector.specificationId(cii, InvoiceDetector.Format.CII)));
    }

    private static String isoDate(String value) {
        return value.matches("\\d{8}")
                ? value.substring(0, 4) + "-" + value.substring(4, 6) + "-" + value.substring(6)
                : value;
    }
}
