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
 * Converts a UBL invoice (EN 16931:2017) to CII D16B.
 * <p>
 * Loaded through a separate ClassLoader. Input and output therefore consist only of JDK types:
 * the input is the UBL XML, the output a map with {@code xml} (byte[], missing on failure) and
 * {@code errors} (list of strings).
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
                String text = problem.getErrorText(Locale.ENGLISH);
                errors.add(text == null ? "unknown error" : text.strip());
            }
        }
        if (!ok && errors.isEmpty()) {
            errors.add(String.format(Locale.ROOT, "UBL conversion without result (%d bytes)", ubl.length));
        }
        return ok && errors.isEmpty()
                ? Map.of("xml", out.toByteArray(), "errors", List.of())
                : Map.of("errors", List.copyOf(errors));
    }
}
