package de.zugferdkonverter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Lädt den UBL-Konverter über einen getrennten ClassLoader.
 * <p>
 * en16931-ubl2cii und Mustang brauchen unterschiedliche Hauptversionen derselben Bibliotheken
 * (ph-commons, ph-ubl, ph-cii). Im gemeinsamen Classpath würde eine von beiden brechen.
 */
final class Ubl2CiiBridge {

    private static final String ADAPTER = "de.zugferdkonverter.ubl2cii.Ubl2CiiAdapter";

    private final ClassLoader loader;
    private final Function<byte[], Map<String, Object>> adapter;

    @SuppressWarnings("unchecked")
    Ubl2CiiBridge(Path directory) {
        try (Stream<Path> files = Files.list(directory)) {
            URL[] jars = files.filter(f -> f.toString().endsWith(".jar")).sorted().map(Ubl2CiiBridge::url).toArray(URL[]::new);
            // Nur die JDK-Klassen als Eltern, damit nichts aus dem Classpath der App durchscheint
            loader = new URLClassLoader("ubl2cii", jars, ClassLoader.getPlatformClassLoader());
            adapter = (Function<byte[], Map<String, Object>>) loader.loadClass(ADAPTER).getDeclaredConstructor().newInstance();
        } catch (IOException e) {
            throw new UncheckedIOException("UBL-Konverter nicht gefunden in " + directory, e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("UBL-Konverter lässt sich nicht laden aus " + directory, e);
        }
    }

    byte[] convert(byte[] ubl) throws InvoiceException {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        // JAXB und ServiceLoader suchen ihre Klassen über den ContextClassLoader
        thread.setContextClassLoader(loader);
        Map<String, Object> result;
        try {
            result = adapter.apply(ubl);
        } catch (RuntimeException e) {
            throw new InvoiceException("Die UBL-Rechnung lässt sich nicht nach CII umwandeln.", e);
        } finally {
            thread.setContextClassLoader(previous);
        }
        if (result.get("xml") instanceof byte[] xml) {
            return xml;
        }
        List<?> errors = (List<?>) result.get("errors");
        throw new InvoiceException("Die UBL-Rechnung lässt sich nicht nach CII umwandeln: " + shorten(errors.getFirst().toString()));
    }

    private static String shorten(String text) {
        return text.length() > 400 ? text.substring(0, 400) + " …" : text;
    }

    private static URL url(Path file) {
        try {
            return file.toUri().toURL();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
