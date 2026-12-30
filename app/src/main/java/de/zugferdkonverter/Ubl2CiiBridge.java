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
 * Loads the UBL converter through a separate ClassLoader.
 * <p>
 * en16931-ubl2cii and Mustang need different major versions of the same libraries
 * (ph-commons, ph-ubl, ph-cii). On a shared classpath, one of the two would break.
 */
final class Ubl2CiiBridge {

    private static final String ADAPTER = "de.zugferdkonverter.ubl2cii.Ubl2CiiAdapter";

    private final ClassLoader loader;
    private final Function<byte[], Map<String, Object>> adapter;

    @SuppressWarnings("unchecked")
    Ubl2CiiBridge(Path directory) {
        try (Stream<Path> files = Files.list(directory)) {
            URL[] jars = files.filter(f -> f.toString().endsWith(".jar")).sorted().map(Ubl2CiiBridge::url).toArray(URL[]::new);
            // Only the JDK classes as parent, so that nothing from the app's classpath shines through
            loader = new URLClassLoader("ubl2cii", jars, ClassLoader.getPlatformClassLoader());
            adapter = (Function<byte[], Map<String, Object>>) loader.loadClass(ADAPTER).getDeclaredConstructor().newInstance();
        } catch (IOException e) {
            throw new UncheckedIOException("UBL converter not found in " + directory, e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("UBL converter cannot be loaded from " + directory, e);
        }
    }

    byte[] convert(byte[] ubl) throws InvoiceException {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        // JAXB and ServiceLoader look up their classes through the context ClassLoader
        thread.setContextClassLoader(loader);
        Map<String, Object> result;
        try {
            result = adapter.apply(ubl);
        } catch (RuntimeException e) {
            throw new InvoiceException(e, Text.UBL_FAILED);
        } finally {
            thread.setContextClassLoader(previous);
        }
        if (result.get("xml") instanceof byte[] xml) {
            return xml;
        }
        String reason = ((List<?>) result.get("errors")).getFirst().toString();
        String code = RuleTexts.errorCode(reason);
        throw new InvoiceException(Text.UBL_FAILED_REASON.get(shorten(RuleTexts.xmlError(reason))),
                Text.UBL_FAILED.english() + (code.isEmpty() ? "" : " (" + code + ")"));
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
