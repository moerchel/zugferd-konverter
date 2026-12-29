package de.zugferdkonverter;

import java.nio.file.Path;
import java.util.Map;

/** Einstellungen aus Umgebungsvariablen. */
public record Config(Path outputDir, Path inputDir, int port, int maxUploadMb, int timeoutSeconds,
                     Path ubl2ciiDir) {

    public static Config fromEnvironment(Map<String, String> env) {
        return new Config(
                Path.of(value(env, "OUTPUT_DIR", "/data/output")),
                Path.of(value(env, "INPUT_DIR", "/data/input")),
                positiveInt(env, "PORT", 8080, 65535),
                positiveInt(env, "MAX_UPLOAD_MB", 20, 100),
                positiveInt(env, "TIMEOUT_SECONDS", 120, 3600),
                Path.of(value(env, "UBL2CII_DIR", "/app/ubl2cii")));
    }

    public int maxUploadBytes() {
        return maxUploadMb * 1024 * 1024;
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
