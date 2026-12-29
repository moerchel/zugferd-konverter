package de.zugferdkonverter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigTest {

    @Test
    void defaultsKeepSingleGermanSetup() {
        for (Map<String, String> env : List.of(Map.<String, String>of(), Map.of("TENANTS", "", "APP_LANGUAGE", ""))) {
            Config config = Config.fromEnvironment(env);
            assertEquals(List.of(), config.tenants());
            assertEquals(Language.DE, config.language());
        }
    }

    @Test
    void readsTenantsAndLanguage() {
        Config config = Config.fromEnvironment(Map.of("TENANTS", " firma-a, Firma_B ", "APP_LANGUAGE", "EN"));
        assertEquals(List.of("firma-a", "Firma_B"), config.tenants());
        assertEquals(Language.EN, config.language());
    }

    @ParameterizedTest
    @ValueSource(strings = {"..", "a/b", "a\\b", "a b", "app.js", "-a", "Müller", "firma-a,", ",", "API", "health", "firma-a,FIRMA-A",
            "<script>", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void rejectsUnsafeTenants(String value) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Config.fromEnvironment(Map.of("TENANTS", value)));
        assertTrue(e.getMessage().contains("TENANTS"), e.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"APP_LANGUAGE, fr", "PORT, 0", "MAX_UPLOAD_MB, viel"})
    void rejectsInvalidValues(String name, String value) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Config.fromEnvironment(Map.of(name, value)));
        assertTrue(e.getMessage().contains(name), e.getMessage());
    }
}
