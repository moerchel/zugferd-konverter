# ZUGFeRD Converter

**English** | [Deutsch](README.de.md)

Converts plain XML invoices into ZUGFeRD PDFs: a readable invoice with the XML embedded in it.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/webpage-dark.png">
  <img src="docs/webpage-light.png" alt="Web page of the ZUGFeRD Converter: header data and validation result of a sample invoice on the left, PDF preview on the right">
</picture>

- Web page: drop XML files, view the preview, download the PDF
- Input folder: XML files copied into it are converted automatically
- Every PDF is validated (PDF/A-3 and invoice rules) and stored in the mounted folder
- `invoice123.xml` becomes `invoice123_ReadingCopy.pdf`. Existing files are never overwritten.
- Optionally several companies, each with its own link and folders
- Web page and PDF in German or English. **The default is German**, set `APP_LANGUAGE=en` for English, see
  [Language](#language).

> **No access control.** Anyone who can reach the page can convert invoices. Run it only in your own network
> or behind a reverse proxy with authentication, never openly on the internet.

## Supported formats

| Input | What happens to the XML |
|---|---|
| XRechnung and Peppol as UBL (invoice and credit note) | Converted to CII, because ZUGFeRD only allows CII |
| XRechnung as CII, Factur-X, ZUGFeRD 2.x | Embedded unchanged |
| ZUGFeRD 1.0 | Upgraded to ZUGFeRD 2. For EXTENDED, the validation often reports errors afterwards. |

Not supported: Order-X, delivery notes and the new edition EN 16931:2026.

For UBL and ZUGFeRD 1.0, the embedded XML differs from the original. **Therefore always keep the original XML
file as well.** The PDF is a reading copy, and the web page does not store the original.

## Setup in Portainer

Requirement: GitHub has built the image at least once ("Actions" tab in the repository).

1. Create the folders on the Docker host and give them to the container's user:

   ```bash
   sudo mkdir -p /opt/zugferd-konverter/output /opt/zugferd-konverter/input
   sudo chown -R 1000:1000 /opt/zugferd-konverter
   ```

2. In Portainer, open **Stacks > Add stack > Web editor** and paste the contents of
   [`docker-compose.yml`](docker-compose.yml).
3. Under **Environment variables**, set `APP_LANGUAGE` to `en` for English, and other values from the following
   table if needed.
4. **Deploy the stack**, then open `http://<docker-host>:8080`.

If the package on GitHub is private, first add `ghcr.io` under **Registries > Add registry > Custom registry**,
with your GitHub user name and a token with the `read:packages` permission. Alternatively, make the package
public in its settings on GitHub.

| Variable | Default | Meaning |
|---|---|---|
| `OUTPUT_PATH` | `/opt/zugferd-konverter/output` | Folder on the host for the PDFs |
| `INPUT_PATH` | `/opt/zugferd-konverter/input` | Input folder on the host |
| `HOST_PORT` | `8080` | Port of the web page |
| `PUID`, `PGID` | `1000` | User and group that own the files |
| `MAX_UPLOAD_MB` | `20` | Largest XML file allowed, 100 at most |
| `MEM_LIMIT` | `1536m` | Memory limit of the container. More memory allows more extensive invoices. |
| `TIMEOUT_SECONDS` | `120` | A conversion is cancelled after this time. Increase it on slow devices. |
| `TENANTS` | empty | Companies with their own link and folders, see [Several companies](#several-companies) |
| `APP_LANGUAGE` | `de` | Language: `de` or `en`, see [Language](#language) |
| `IMAGE_TAG` | `latest` | Version of the image, for example `1.1.0`. Only `latest` is rebuilt weekly with security updates. |
| `TZ` | `Europe/Berlin` | Time zone in the log |

**Updating:** Open the stack, choose **Update the stack** and switch on **Re-pull image**.

**If the container does not start** or is shown as "unhealthy", write permissions are usually missing: `PUID` and
`PGID` must match the owner of the folders. If a setting is wrong, the log states the reason.

## HTTPS via a reverse proxy

The converter itself only speaks HTTP. For HTTPS, put a reverse proxy such as Traefik in front of it. If the
proxy runs on the same Docker host, the converter no longer needs a port of its own:

1. Remove the `ports:` section from the stack, otherwise the unencrypted way past the proxy stays open.
2. Add the container to the proxy's Docker network, called `proxy` here:

   ```yaml
   services:
     zugferd-konverter:
       # everything else unchanged
       networks:
         - proxy

   networks:
     proxy:
       external: true
   ```

3. In the proxy, set `http://zugferd-konverter:8080` as the target and restrict access, for example to your own
   network or with authentication.

All addresses on the web page are relative, so a subpath that the proxy strips before forwarding works too.
Other containers in the same Docker network can still reach the converter directly, bypassing the proxy.

## Input folder

The folder is checked every 5 seconds. A file is only processed once it has stopped changing. After that, it is
in a subfolder (names with `APP_LANGUAGE=en`):

- `processed`: the PDF was created
- `failed`: conversion was not possible, the `.txt` file of the same name states the reason

If a problem has nothing to do with the invoice, such as a full disk, the files stay where they are. The next
attempt follows after one minute.

If you do not need the input folder, remove its line under `volumes`.

## Several companies

Without `TENANTS`, there is one shared page and one folder each for input and output. With
`TENANTS=firma-a,firma-b`, each company gets its own link and its own subfolders:

| | firma-a | firma-b |
|---|---|---|
| Web page | `http://<docker-host>:8080/firma-a/` | `http://<docker-host>:8080/firma-b/` |
| PDFs | `<OUTPUT_PATH>/firma-a` | `<OUTPUT_PATH>/firma-b` |
| Input folder | `<INPUT_PATH>/firma-a` | `<INPUT_PATH>/firma-b` |

- The start page shows a selection of the companies.
- **You have to create the subfolders in the output folder yourself**, otherwise the container does not start.
  This way, typos and missing network drives are noticed. The subfolders in the input folder are created
  automatically.
- Up to 40 letters without umlauts or accents, digits, `-` and `_` are allowed. The folder is named exactly like
  the entry, while the link is not case-sensitive.
- Files directly in the input folder are then no longer processed, only those in the subfolders.
- This separates the storage but is **not access control**: anyone who can reach the page can open all companies.

**Straight to Paperless-ngx:** Point `OUTPUT_PATH` to the folder that contains the consumption folders (`consume`)
of your Paperless instances, and name the companies in `TENANTS` exactly like these folders. Paperless picks up
the PDFs there and deletes them. Preview and download keep working, because the converter holds the newest PDFs in
memory until newer ones displace them or the container restarts. PDFs for which the validation reports errors
also end up in Paperless this way.

## Language

`APP_LANGUAGE=en` switches the web page, error messages and the labels in the PDFs to English, as well as the
names: `_ReadingCopy.pdf` instead of `_Lesekopie.pdf`, `processed` and `failed` instead of `verarbeitet` and
`fehler`. Existing files and folders stay as they are. The container log is always in English.

The messages of the validation also appear in the configured language, with the ID of the rule in front, for example
`[BR-CO-15]`. The translations are not official. Messages without a translation are shown in their original wording,
for example the additional rules for invoices within France.

## API

```bash
curl -H 'X-Filename: invoice123.xml' --data-binary @invoice123.xml http://localhost:8080/api/convert
```

The response contains header data, the validation result and an `id`. The PDF is available at
`/api/documents/<id>/pdf`. The `id` is valid until the container restarts at the latest, the file in the output
folder remains. File names with special characters must be URL-encoded. With `TENANTS`, the company comes first:
`/firma-a/api/convert`.

## Development

All you need is a JDK, version 21 or later. The wrapper downloads Maven itself.

```powershell
.\mvnw.cmd package
```

```powershell
$env:OUTPUT_DIR="data/output"; $env:INPUT_DIR="data/input"; $env:UBL2CII_DIR="ubl2cii-adapter/target/dist"; java -cp "app/target/dist/*" de.zugferdkonverter.App
```

On every push to `main`, every `v*` tag and once a week, GitHub Actions tests the code, starts the container as a
trial and publishes the image for amd64 and arm64 on `ghcr.io`.

## Security

- Conversion runs in a separate process with a time and memory limit. An oversized or malicious invoice only
  ends this process, the service keeps running.
- XML with a DOCTYPE or extreme nesting is rejected.
- The container runs without root privileges, with a read-only file system and without special capabilities.
- There are no outgoing connections and no telemetry. The log contains file names but no invoice contents.
- Links and attachments in a PDF come from the sender of the invoice. Treat them as you would in an email.

## Software used

- [Mustang](https://github.com/ZUGFeRD/mustangproject): PDF creation, embedding and validation (Apache-2.0)
- [en16931-ubl2cii](https://github.com/phax/en16931-ubl2cii): conversion from UBL to CII (Apache-2.0)
- [Javalin](https://javalin.io): web server (Apache-2.0)

The sample invoices in `app/src/test/resources/samples` come from Mustang, en16931-ubl2cii and the
[XRechnung test suite by KoSIT](https://github.com/itplr-kosit/xrechnung-testsuite) (each Apache-2.0).

This project is licensed under the [Apache License 2.0](LICENSE).
