package de.zugferdkonverter;

import io.javalin.Javalin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppTest {

    @TempDir
    static Path output;
    private static Javalin server;
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @BeforeAll
    static void start() throws Exception {
        Config config = new Config(output, output, 0, 1, 60, output, List.of(), Language.DE);
        server = App.create(config, Tenant.create(config, new InvoiceConverter(TestSupport.BRIDGE))).start("127.0.0.1", 0);
    }

    @AfterAll
    static void stop() {
        server.stop();
    }

    @Test
    void convertsAndDeliversPdf() throws Exception {
        HttpResponse<String> response = convert("B%C3%BCro.xml", TestSupport.sample("facturx-minimum.xml"));
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("Büro_Lesekopie.pdf"), response.body());

        Matcher id = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(response.body());
        assertTrue(id.find());
        HttpResponse<byte[]> pdf = CLIENT.send(request("/api/documents/" + id.group(1) + "/pdf?download=1").build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals("application/pdf", pdf.headers().firstValue("Content-Type").orElse(""));
        assertEquals("attachment; filename*=UTF-8''B%C3%BCro_Lesekopie.pdf",
                pdf.headers().firstValue("Content-Disposition").orElse(""));
        assertEquals("%PDF", new String(pdf.body(), 0, 4));
    }

    @Test
    void reportsErrors() throws Exception {
        assertEquals(422, convert("x.xml", "kein xml".getBytes()).statusCode());
        assertEquals(422, convert("x.xml", new byte[0]).statusCode());
        assertEquals(413, convert("x.xml", new byte[1024 * 1024 + 1]).statusCode());
        assertEquals(400, CLIENT.send(request("/api/convert").POST(HttpRequest.BodyPublishers.ofString("x")).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, get("/api/documents/unbekannt/pdf").statusCode());
    }

    @Test
    void servesPageWithSecurityHeaders() throws Exception {
        HttpResponse<String> page = get("/");
        assertEquals(200, page.statusCode());
        assertTrue(page.headers().firstValue("Content-Security-Policy").orElse("").contains("default-src 'none'"));
        assertTrue(page.body().contains("<title>ZUGFeRD-Konverter</title>"), page.body());
        assertTrue(page.body().contains("href=\"style.css\"") && page.body().contains("id=\"drop\""), page.body());
        assertFalse(page.body().contains("{{"), page.body());
        assertEquals(200, get("/style.css").statusCode());
        assertEquals(200, get("/health").statusCode());
    }

    private static HttpResponse<String> get(String path) throws Exception {
        return CLIENT.send(request(path).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> convert(String name, byte[] body) throws Exception {
        return CLIENT.send(request("/api/convert").header("X-Filename", name)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path));
    }
}
