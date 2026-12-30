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
 * Settings from environment variables.
 *
 * @param tenants names of the companies with their own link and subfolders, empty when there is no separation
 */
record Config(Path outputDir, Path inputDir, int port, int maxUploadMb, int timeoutSeconds, Path ubl2ciiDir,
              List<String> tenants, Language language) {

    /** The name becomes a folder and a link, so neither dots nor slashes are allowed. */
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
                throw new IllegalArgumentException("TENANTS contains an invalid name: \"" + name
                        + "\". Allowed are up to 40 letters without umlauts or accents, digits, - and _, separated by commas.");
            }
            String link = name.toLowerCase(Locale.ROOT);
            if (RESERVED.contains(link)) {
                throw new IllegalArgumentException("TENANTS contains a reserved name: " + name);
            }
            if (!links.add(link)) {
                throw new IllegalArgumentException("TENANTS contains a name twice, upper and lower case are treated the same: " + name);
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
            // reported below
        }
        throw new IllegalArgumentException(name + " must be a number from 1 to " + max + ", but is: " + value);
    }
}
