package de.zugferdkonverter;

/**
 * Sprache von Webseite, Meldungen, PDF und Dateinamen.
 * <p>
 * Sie gilt für den ganzen Prozess und wird einmal beim Start festgelegt.
 */
enum Language {
    DE("de"), EN("en");

    private static volatile Language current = DE;

    private final String code;

    Language(String code) {
        this.code = code;
    }

    String code() {
        return code;
    }

    static Language of(String code) {
        for (Language language : values()) {
            if (language.code.equalsIgnoreCase(code)) {
                return language;
            }
        }
        throw new IllegalArgumentException("APP_LANGUAGE muss de oder en sein, ist aber: " + code);
    }

    static Language current() {
        return current;
    }

    static void use(Language language) {
        current = language;
    }
}
