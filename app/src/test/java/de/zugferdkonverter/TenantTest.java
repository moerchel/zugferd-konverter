package de.zugferdkonverter;

import io.javalin.Javalin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two companies with their own links and folders. Instead of a conversion, the XML is returned as the "PDF". */
class TenantTest {

    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static final Converter ECHO = xml -> new Converter.Converted(xml,
            new InvoiceSummary("1", "", "", "", "", "", "", ""), "", List.of());

    @TempDir
    Path output;
    @TempDir
    Path input;
    private Config config;
    private List<Tenant> tenants;
    private Javalin server;

    @BeforeEach
    void start() throws Exception {
        Files.createDirectory(output.resolve("Firma-A"));
        Files.createDirectory(output.resolve("firma-b"));
        config = config("Firma-A", "firma-b");
        Tenant.prepareFolders(config);
        tenants = Tenant.create(config, ECHO);
        server = App.create(config, tenants).start("127.0.0.1", 0);
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void separatesTenants() throws Exception {
        HttpResponse<String> response = convert("/firma-a");
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(Files.exists(output.resolve("Firma-A/r_Lesekopie.pdf")));
        assertEquals(List.of(), files(output.resolve("firma-b")));

        String document = "/api/documents/" + id(response) + "/pdf";
        assertEquals(200, get("/firma-a" + document).statusCode());
        assertEquals(404, get("/firma-b" + document).statusCode());
        assertEquals(404, get(document).statusCode());
        assertTrue(get("/firma-a/api/info").body().contains("Firma-A"));
        assertEquals("no-store", get("/firma-a/api/info").headers().firstValue("Cache-Control").orElse(""));
    }

    @Test
    void deliversPdfAfterItWasPickedUp() throws Exception {
        String id = id(convert("/firma-a"));
        Files.delete(output.resolve("Firma-A/r_Lesekopie.pdf"));
        assertEquals("inhalt", get("/firma-a/api/documents/" + id + "/pdf").body());
    }

    @Test
    void rejectsUploadWithoutTenant() throws Exception {
        assertEquals(404, convert("").statusCode());
        assertEquals(404, convert("/firma-c").statusCode());
        assertEquals(List.of("Firma-A", "firma-b"), files(output));
    }

    @Test
    void servesPages() throws Exception {
        String selection = get("/").body();
        assertTrue(selection.contains("href=\"firma-a/\">Firma-A<") && selection.contains("href=\"firma-b/\""), selection);
        assertFalse(selection.contains("id=\"drop\"") || selection.contains("{{"), selection);

        for (String path : List.of("/firma-a/", "/Firma-A/")) {
            String page = get(path).body();
            assertTrue(page.contains("<title>ZUGFeRD-Konverter · Firma-A</title>") && page.contains("src=\"../app.js\""), page);
        }
        HttpResponse<String> redirect = get("/firma-a");
        assertEquals(302, redirect.statusCode());
        assertEquals("/firma-a/", redirect.uri().resolve(redirect.headers().firstValue("Location").orElse("")).getPath());
        assertEquals(200, get("/app.js").statusCode());
    }

    @Test
    void healthCoversAllTenants() throws Exception {
        assertEquals(200, get("/health").statusCode());
        Files.delete(output.resolve("firma-b"));
        assertEquals(503, get("/health").statusCode());
        assertEquals(503, convert("/firma-b").statusCode());
        assertFalse(Files.exists(output.resolve("firma-b")), "fehlenden Ordner nicht selbst anlegen");
        assertEquals(200, convert("/firma-a").statusCode());
    }

    @Test
    void requiresOutputFolders() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Tenant.prepareFolders(config("Firma-A", "tippfehler")));
        assertTrue(e.getMessage().contains("tippfehler"), e.getMessage());
        assertFalse(Files.exists(output.resolve("tippfehler")));
    }

    @Test
    void watchesInputFoldersSeparately() throws Exception {
        // A problem at the first company must not hold up the second
        Files.delete(output.resolve("Firma-A"));
        List<InputWatcher> watchers = tenants.stream().map(t -> new InputWatcher(t.inputDir(), t.service(), 1000)).toList();
        Files.writeString(input.resolve("Firma-A/a.xml"), "a");
        Files.writeString(input.resolve("firma-b/b.xml"), "b");
        Files.writeString(input.resolve("ohne-firma.xml"), "c");
        for (int i = 0; i < 2; i++) {
            for (InputWatcher watcher : watchers) {
                watcher.poll();
            }
        }
        InputWatcher.closeAll(watchers);
        assertTrue(Files.exists(input.resolve("Firma-A/a.xml")));
        assertTrue(Files.exists(input.resolve("firma-b/verarbeitet/b.xml")));
        assertEquals(List.of("b_Lesekopie.pdf"), files(output.resolve("firma-b")));
        assertTrue(Files.exists(input.resolve("ohne-firma.xml")));
    }

    private Config config(String... names) {
        return new Config(output, input, 0, 1, 60, output, List.of(names), Language.DE);
    }

    private static List<String> files(Path directory) throws Exception {
        try (var files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString()).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        }
    }

    private static String id(HttpResponse<String> response) {
        Matcher id = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(response.body());
        assertTrue(id.find(), response.body());
        return id.group(1);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return CLIENT.send(request(path).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> convert(String path) throws Exception {
        return CLIENT.send(request(path + "/api/convert").header("X-Filename", "r.xml")
                .POST(HttpRequest.BodyPublishers.ofString("inhalt", StandardCharsets.UTF_8)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path));
    }
}
