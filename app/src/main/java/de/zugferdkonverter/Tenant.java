package de.zugferdkonverter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A company with its own link and folders. Without TENANTS there is exactly one without a name, which works
 * directly under "/" and in the main folders.
 */
record Tenant(String name, Path outputDir, Path inputDir, OutputStore store, ConversionService service) {

    /**
     * Checks the output folders of the companies and creates missing input folders.
     * <p>
     * Output folders are deliberately not created automatically: with a typo or a missing network drive,
     * the PDFs would otherwise end up in the wrong place unnoticed.
     */
    static void prepareFolders(Config config) throws IOException {
        for (String name : config.tenants()) {
            Path output = config.outputDir().resolve(name);
            if (!Files.isDirectory(output)) {
                throw new IllegalArgumentException("The output folder " + output + " is missing. Please create it or correct TENANTS.");
            }
            if (Files.isDirectory(config.inputDir())) {
                Files.createDirectories(config.inputDir().resolve(name));
            }
        }
    }

    static List<Tenant> create(Config config, Converter converter) throws IOException {
        List<String> names = config.tenants().isEmpty() ? List.of("") : config.tenants();
        // When memory is short, converting matters more than the preview
        long cacheBytes = Runtime.getRuntime().maxMemory() / 10 / names.size();
        List<Tenant> tenants = new ArrayList<>();
        for (String name : names) {
            Path output = config.outputDir().resolve(name);
            OutputStore store = new OutputStore(output, cacheBytes);
            tenants.add(new Tenant(name, output, config.inputDir().resolve(name), store, new ConversionService(converter, store, name)));
        }
        return List.copyOf(tenants);
    }

    /** Prefix of all addresses of this company, for example "/firma-a", or empty. */
    String path() {
        return name.isEmpty() ? "" : "/" + link();
    }

    String link() {
        return name.toLowerCase(Locale.ROOT);
    }
}
