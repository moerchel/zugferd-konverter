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
 * Builds the web pages from the templates in resources/pages.
 * <p>
 * Lower-case placeholders such as {{title}} are values, upper-case ones such as {{DROP_TITLE}} are entries of {@link Text}.
 */
final class Page {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

    private Page() {
    }

    /** Conversion page. */
    static String converter(Tenant tenant) throws IOException {
        String title = Text.TITLE.get() + (tenant.name().isEmpty() ? "" : " · " + tenant.name());
        // With a tenant, the page is one level deeper. Relative, so that it also works behind a reverse proxy with a subpath
        return page("converter.html", title, tenant.name().isEmpty() ? "" : "../", Map.of());
    }

    /** Start page with links to the companies. */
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
