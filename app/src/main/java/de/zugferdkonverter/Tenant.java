package de.zugferdkonverter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Eine Firma mit eigenem Link und eigenen Ordnern. Ohne TENANTS gibt es genau eine ohne Namen, die direkt
 * unter "/" und in den Hauptordnern arbeitet.
 */
record Tenant(String name, Path outputDir, Path inputDir, OutputStore store, ConversionService service) {

    /**
     * Prüft die Ausgabeordner der Firmen und legt fehlende Eingangsordner an.
     * <p>
     * Ausgabeordner entstehen absichtlich nicht von selbst: Bei einem Tippfehler oder fehlendem Netzlaufwerk
     * lägen die PDFs sonst unbemerkt am falschen Ort.
     */
    static void prepareFolders(Config config) throws IOException {
        for (String name : config.tenants()) {
            Path output = config.outputDir().resolve(name);
            if (!Files.isDirectory(output)) {
                throw new IllegalArgumentException("Der Ausgabeordner " + output + " fehlt. Bitte anlegen oder TENANTS korrigieren.");
            }
            if (Files.isDirectory(config.inputDir())) {
                Files.createDirectories(config.inputDir().resolve(name));
            }
        }
    }

    static List<Tenant> create(Config config, Converter converter) throws IOException {
        List<String> names = config.tenants().isEmpty() ? List.of("") : config.tenants();
        // Bei wenig Speicher zählt das Umwandeln mehr als die Vorschau
        long cacheBytes = Runtime.getRuntime().maxMemory() / 10 / names.size();
        List<Tenant> tenants = new ArrayList<>();
        for (String name : names) {
            Path output = config.outputDir().resolve(name);
            OutputStore store = new OutputStore(output, cacheBytes);
            tenants.add(new Tenant(name, output, config.inputDir().resolve(name), store, new ConversionService(converter, store, name)));
        }
        return List.copyOf(tenants);
    }

    /** Anfang aller Adressen dieser Firma, zum Beispiel "/firma-a", oder leer. */
    String path() {
        return name.isEmpty() ? "" : "/" + link();
    }

    String link() {
        return name.toLowerCase(Locale.ROOT);
    }
}
