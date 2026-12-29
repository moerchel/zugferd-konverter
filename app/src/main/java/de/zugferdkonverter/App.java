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
import java.nio.file.Path;
import java.time.Duration;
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
        Config config = Config.fromEnvironment(System.getenv());
        OutputStore store = new OutputStore(config.outputDir());
        WorkerClient worker = WorkerClient.create(config.ubl2ciiDir(), Duration.ofSeconds(config.timeoutSeconds()));
        ConversionService service = new ConversionService(worker, store);

        Javalin server = create(config, store, service).start(config.port());
        InputWatcher watcher = null;
        if (Files.isDirectory(config.inputDir())) {
            watcher = new InputWatcher(config.inputDir(), service, config.maxUploadBytes());
            watcher.start();
        }
        LOG.info("Bereit auf Port {}. Ausgabeordner: {}. Eingangsordner: {}", config.port(), config.outputDir(),
                watcher == null ? "nicht eingebunden" : config.inputDir());

        InputWatcher active = watcher;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            if (active != null) {
                active.close();
            }
            worker.close();
        }));
    }

    static Javalin create(Config config, OutputStore store, ConversionService service) {
        Uploads uploads = new Uploads(config.maxUploadBytes());
        return Javalin.create(javalin -> {
            javalin.startup.showJavalinBanner = false;
            javalin.http.maxRequestSize = config.maxUploadBytes();
            javalin.staticFiles.add("/public", Location.CLASSPATH);

            javalin.routes.before(App::securityHeaders);
            javalin.routes.get("/health", ctx -> health(ctx, store));
            javalin.routes.get("/api/info", ctx -> ctx.json(Map.of(
                    "outputDir", config.outputDir().toString(), "maxUploadMb", config.maxUploadMb())));
            javalin.routes.post("/api/convert", ctx -> convert(ctx, uploads, service));
            javalin.routes.get("/api/documents/{id}/pdf", ctx -> pdf(ctx, store));
        });
    }

    private static void securityHeaders(Context ctx) {
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.header("Referrer-Policy", "no-referrer");
        ctx.header("X-Frame-Options", "SAMEORIGIN");
        ctx.header("Cross-Origin-Resource-Policy", "same-origin");
        if (ctx.path().startsWith("/api/")) {
            ctx.header("Cache-Control", "no-store");
        } else {
            ctx.header("Content-Security-Policy", CSP);
            ctx.header("Cache-Control", "no-cache");
        }
    }

    private static void health(Context ctx, OutputStore store) {
        boolean writable = store.isWritable();
        ctx.status(writable ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .json(Map.of("status", writable ? "ok" : "Ausgabeordner nicht beschreibbar"));
    }

    /**
     * Erwartet das XML als Body und den Dateinamen URL-kodiert im Header X-Filename. Der eigene
     * Header ist Absicht: Fremde Webseiten können ihn ohne Freigabe (CORS) nicht mitsenden.
     */
    private static void convert(Context ctx, Uploads uploads, ConversionService service) throws IOException {
        String header = ctx.header("X-Filename");
        if (header == null || header.isBlank()) {
            error(ctx, HttpStatus.BAD_REQUEST, "Der Header X-Filename fehlt.");
            return;
        }
        String fileName;
        try {
            fileName = URLDecoder.decode(header, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            error(ctx, HttpStatus.BAD_REQUEST, "Der Header X-Filename ist nicht gültig kodiert.");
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
        Optional<Path> file = store.find(ctx.pathParam("id"));
        if (file.isEmpty()) {
            error(ctx, HttpStatus.NOT_FOUND, "Das PDF ist nicht mehr vorhanden.");
            return;
        }
        String name = URLEncoder.encode(file.get().getFileName().toString(), StandardCharsets.UTF_8).replace("+", "%20");
        String disposition = ctx.queryParam("download") == null ? "inline" : "attachment";
        ctx.header("Content-Disposition", disposition + "; filename*=UTF-8''" + name)
                .contentType(ContentType.APPLICATION_PDF)
                .result(Files.newInputStream(file.get()));
    }

    private static void error(Context ctx, HttpStatus status, String message) {
        ctx.status(status).json(Map.of("error", message));
    }
}
