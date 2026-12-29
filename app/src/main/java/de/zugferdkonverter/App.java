package de.zugferdkonverter;

import io.javalin.Javalin;
import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.staticfiles.Location;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Startet Webseite, Schnittstelle und Eingangsordner. */
public final class App {

    private static final Logger LOG = LoggerFactory.getLogger(App.class);
    private static final String CSP = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
            + "connect-src 'self'; frame-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'self'";

    private App() {
    }

    public static void main(String[] args) throws IOException {
        Config config;
        try {
            config = Config.fromEnvironment(System.getenv());
            Tenant.prepareFolders(config);
        } catch (IllegalArgumentException e) {
            LOG.error("Start nicht möglich: {}", e.getMessage());
            System.exit(1);
            return;
        }
        Language.use(config.language());
        WorkerClient worker = WorkerClient.create(config.ubl2ciiDir(), Duration.ofSeconds(config.timeoutSeconds()));
        List<Tenant> tenants = Tenant.create(config, worker);

        Javalin server = create(config, tenants).start(config.port());
        List<InputWatcher> watchers = new ArrayList<>();
        if (Files.isDirectory(config.inputDir())) {
            for (Tenant tenant : tenants) {
                InputWatcher watcher = new InputWatcher(tenant.inputDir(), tenant.service(), config.maxUploadBytes());
                watcher.start();
                watchers.add(watcher);
            }
        }
        LOG.info("Bereit auf Port {}. Ausgabeordner: {}. Eingangsordner: {}. Firmen: {}", config.port(), config.outputDir(),
                watchers.isEmpty() ? "nicht eingebunden" : config.inputDir(),
                config.tenants().isEmpty() ? "keine Aufteilung" : String.join(", ", config.tenants()));

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            InputWatcher.closeAll(watchers);
            worker.close();
        }));
    }

    static Javalin create(Config config, List<Tenant> tenants) throws IOException {
        Map<Tenant, String> pages = new LinkedHashMap<>();
        for (Tenant tenant : tenants) {
            pages.put(tenant, Page.converter(tenant));
        }
        String selection = config.tenants().isEmpty() ? null : Page.selection(tenants);
        Uploads uploads = new Uploads(config.maxUploadBytes());
        return Javalin.create(javalin -> {
            javalin.startup.showJavalinBanner = false;
            javalin.http.maxRequestSize = config.maxUploadBytes();
            javalin.router.caseInsensitiveRoutes = true;
            javalin.staticFiles.add("/public", Location.CLASSPATH);

            javalin.routes.before(App::securityHeaders);
            javalin.routes.get("/health", ctx -> health(ctx, tenants));
            if (selection != null) {
                javalin.routes.get("/", ctx -> ctx.html(selection));
            }
            // Feste Adressen statt {firma}: Ein Platzhalter würde auch style.css und app.js abfangen
            pages.forEach((tenant, page) -> {
                String path = tenant.path();
                javalin.routes.get(path + "/", ctx -> page(ctx, tenant, page));
                javalin.routes.get(path + "/api/info", ctx -> ctx.json(Map.of(
                        "outputDir", tenant.outputDir().toString(), "maxUploadMb", config.maxUploadMb())));
                javalin.routes.post(path + "/api/convert", ctx -> convert(ctx, uploads, tenant.service()));
                javalin.routes.get(path + "/api/documents/{id}/pdf", ctx -> pdf(ctx, tenant.store()));
            });
        });
    }

    private static void securityHeaders(Context ctx) {
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.header("Referrer-Policy", "no-referrer");
        ctx.header("X-Frame-Options", "SAMEORIGIN");
        ctx.header("Cross-Origin-Resource-Policy", "same-origin");
        if (ctx.path().toLowerCase(Locale.ROOT).contains("/api/")) {
            ctx.header("Cache-Control", "no-store");
        } else {
            ctx.header("Content-Security-Policy", CSP);
            ctx.header("Cache-Control", "no-cache");
        }
    }

    private static void page(Context ctx, Tenant tenant, String page) {
        if (ctx.path().endsWith("/")) {
            ctx.html(page);
        } else {
            // Ohne Schrägstrich am Ende gingen die relativen Adressen der Seite an der Firma vorbei
            ctx.redirect(tenant.link() + "/");
        }
    }

    private static void health(Context ctx, List<Tenant> tenants) {
        boolean writable = tenants.stream().allMatch(tenant -> tenant.store().isWritable());
        ctx.status(writable ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .json(Map.of("status", writable ? "ok" : Text.OUTPUT_NOT_WRITABLE.get()));
    }

    /**
     * Erwartet das XML als Body und den Dateinamen URL-kodiert im Header X-Filename. Der eigene
     * Header ist Absicht: Fremde Webseiten können ihn ohne Freigabe (CORS) nicht mitsenden.
     */
    private static void convert(Context ctx, Uploads uploads, ConversionService service) throws IOException {
        String header = ctx.header("X-Filename");
        if (header == null || header.isBlank()) {
            error(ctx, HttpStatus.BAD_REQUEST, Text.HEADER_MISSING.get());
            return;
        }
        String fileName;
        try {
            fileName = URLDecoder.decode(header, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            error(ctx, HttpStatus.BAD_REQUEST, Text.HEADER_INVALID.get());
            return;
        }
        try (Uploads.Slot slot = uploads.acquire()) {
            ctx.json(service.convert(fileName, slot.read(ctx.req().getInputStream())));
        } catch (Uploads.TooLargeException e) {
            error(ctx, HttpStatus.CONTENT_TOO_LARGE, e.getMessage());
        } catch (TemporaryException e) {
            error(ctx, HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        } catch (InvoiceException e) {
            error(ctx, HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
        }
    }

    private static void pdf(Context ctx, OutputStore store) throws IOException {
        Optional<OutputStore.Pdf> pdf = store.find(ctx.pathParam("id"));
        if (pdf.isEmpty()) {
            error(ctx, HttpStatus.NOT_FOUND, Text.PDF_GONE.get());
            return;
        }
        String name = URLEncoder.encode(pdf.get().fileName(), StandardCharsets.UTF_8).replace("+", "%20");
        String disposition = ctx.queryParam("download") == null ? "inline" : "attachment";
        ctx.header("Content-Disposition", disposition + "; filename*=UTF-8''" + name)
                .contentType(ContentType.APPLICATION_PDF)
                .result(pdf.get().content());
    }

    private static void error(Context ctx, HttpStatus status, String message) {
        ctx.status(status).json(Map.of("error", message));
    }
}
