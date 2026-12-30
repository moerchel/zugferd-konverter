package de.zugferdkonverter;

/**
 * Language of the web page, messages, PDF and file names.
 * <p>
 * It applies to the whole process and is set once at startup.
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
        throw new IllegalArgumentException("APP_LANGUAGE must be de or en, but is: " + code);
    }

    static Language current() {
        return current;
    }

    static void use(Language language) {
        current = language;
    }
}
