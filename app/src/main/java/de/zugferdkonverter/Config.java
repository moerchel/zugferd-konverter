package de.zugferdkonverter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Einstellungen aus Umgebungsvariablen.
 *
 * @param tenants Namen der Firmen mit eigenem Link und eigenen Unterordnern, leer für den Betrieb ohne Aufteilung
 */
record Config(Path outputDir, Path inputDir, int port, int maxUploadMb, int timeoutSeconds, Path ubl2ciiDir,
              List<String> tenants, Language language) {

    /** Der Name wird zu Ordner und Link. Deshalb sind weder Punkte noch Schrägstriche erlaubt. */
    private static final Pattern TENANT = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,39}");
    private static final Set<String> RESERVED = Set.of("api", "health");

    static Config fromEnvironment(Map<String, String> env) {
        return new Config(
                Path.of(value(env, "OUTPUT_DIR", "/data/output")),
                Path.of(value(env, "INPUT_DIR", "/data/input")),
                positiveInt(env, "PORT", 8080, 65535),
                positiveInt(env, "MAX_UPLOAD_MB", 20, 100),
                positiveInt(env, "TIMEOUT_SECONDS", 120, 3600),
                Path.of(value(env, "UBL2CII_DIR", "/app/ubl2cii")),
                tenants(value(env, "TENANTS", "")),
                Language.of(value(env, "APP_LANGUAGE", "de")));
    }

    int maxUploadBytes() {
        return maxUploadMb * 1024 * 1024;
    }

    private static List<String> tenants(String value) {
        if (value.isEmpty()) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        Set<String> links = new HashSet<>();
        for (String part : value.split(",", -1)) {
            String name = part.strip();
            if (!TENANT.matcher(name).matches()) {
                throw new IllegalArgumentException("TENANTS enthält einen ungültigen Namen: \"" + name
                        + "\". Erlaubt sind bis zu 40 Buchstaben ohne Umlaute, Ziffern, - und _, getrennt durch Kommas.");
            }
            String link = name.toLowerCase(Locale.ROOT);
            if (RESERVED.contains(link)) {
                throw new IllegalArgumentException("TENANTS enthält einen reservierten Namen: " + name);
            }
            if (!links.add(link)) {
                throw new IllegalArgumentException("TENANTS enthält einen Namen doppelt, Groß- und Kleinschreibung zählt nicht: " + name);
            }
            names.add(name);
        }
        return List.copyOf(names);
    }

    private static String value(Map<String, String> env, String name, String fallback) {
        String value = env.get(name);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static int positiveInt(Map<String, String> env, String name, int fallback, int max) {
        String value = value(env, name, Integer.toString(fallback));
        try {
            int number = Integer.parseInt(value);
            if (number >= 1 && number <= max) {
                return number;
            }
        } catch (NumberFormatException e) {
            // Meldung folgt unten
        }
        throw new IllegalArgumentException(name + " muss eine Zahl von 1 bis " + max + " sein, ist aber: " + value);
    }
}
