package de.zugferdkonverter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Baut die Webseiten aus den Vorlagen in resources/pages.
 * <p>
 * Kleingeschriebene Platzhalter wie {{title}} sind Werte, großgeschriebene wie {{DROP_TITLE}} Einträge aus {@link Text}.
 */
final class Page {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

    private Page() {
    }

    /** Seite zum Umwandeln. */
    static String converter(Tenant tenant) throws IOException {
        String title = Text.TITLE.get() + (tenant.name().isEmpty() ? "" : " · " + tenant.name());
        // Mit Firma liegt die Seite eine Ebene tiefer. Relativ, damit sie auch hinter einem Reverse Proxy mit Unterpfad läuft
        return page("converter.html", title, tenant.name().isEmpty() ? "" : "../", Map.of());
    }

    /** Startseite mit Links zu den Firmen. */
    static String selection(List<Tenant> tenants) throws IOException {
        String links = tenants.stream()
                .map(tenant -> "<a class=\"button\" href=\"" + escape(tenant.link()) + "/\">" + escape(tenant.name()) + "</a>")
                .collect(Collectors.joining("\n    "));
        return page("selection.html", Text.TITLE.get(), "", Map.of("links", links));
    }

    private static String page(String content, String title, String base, Map<String, String> html) throws IOException {
        String template = read("layout.html").replace("{{content}}", read(content));
        return PLACEHOLDER.matcher(template).replaceAll(match -> {
            String name = match.group(1);
            return Matcher.quoteReplacement(switch (name) {
                case "title" -> escape(title);
                case "base" -> base;
                case "lang" -> Language.current().code();
                default -> html.containsKey(name) ? html.get(name) : escape(Text.valueOf(name).get());
            });
        });
    }

    private static String read(String name) throws IOException {
        try (InputStream in = Page.class.getResourceAsStream("/pages/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
