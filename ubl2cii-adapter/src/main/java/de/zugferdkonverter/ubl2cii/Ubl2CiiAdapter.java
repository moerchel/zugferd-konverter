package de.zugferdkonverter.ubl2cii;

import com.helger.diagnostics.error.IError;
import com.helger.diagnostics.error.list.ErrorList;
import com.helger.en16931.ubl2cii.UBLToCIIConversionHelper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Wandelt eine UBL-Rechnung (EN 16931:2017) nach CII D16B um.
 * <p>
 * Wird über einen getrennten ClassLoader geladen. Ein- und Ausgabe bestehen deshalb nur aus
 * JDK-Typen: Eingabe ist das UBL-XML, Ausgabe eine Map mit {@code xml} (byte[], fehlt bei
 * Misserfolg) und {@code errors} (Liste von Texten).
 */
public final class Ubl2CiiAdapter implements Function<byte[], Map<String, Object>> {

    @Override
    public Map<String, Object> apply(byte[] ubl) {
        ErrorList problems = new ErrorList();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        boolean ok = UBLToCIIConversionHelper
                .convertUBL21AutoDetectToCIID16B(new ByteArrayInputStream(ubl), out, problems)
                .isSuccess();

        List<String> errors = new ArrayList<>();
        for (IError problem : problems) {
            if (problem.isError()) {
                String text = problem.getErrorText(Locale.GERMAN);
                errors.add(text == null ? "unbekannter Fehler" : text.strip());
            }
        }
        if (!ok && errors.isEmpty()) {
            errors.add(String.format(Locale.ROOT, "UBL-Umwandlung ohne Ergebnis (%d Bytes)", ubl.length));
        }
        return ok && errors.isEmpty()
                ? Map.of("xml", out.toByteArray(), "errors", List.of())
                : Map.of("errors", List.copyOf(errors));
    }
}
