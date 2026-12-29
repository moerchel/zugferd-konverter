# ZUGFeRD-Konverter

Wandelt reine XML-Rechnungen in ZUGFeRD-PDFs um: eine lesbare Rechnung, in die das XML eingebettet ist.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/webseite-dunkel.png">
  <img src="docs/webseite-hell.png" alt="Webseite des ZUGFeRD-Konverters: links Kopfdaten und Prüfergebnis einer Beispielrechnung, rechts die PDF-Vorschau">
</picture>

- Webseite: XML-Dateien ablegen, Vorschau ansehen, PDF herunterladen
- Eingangsordner: hineinkopierte XML-Dateien werden automatisch umgewandelt
- Jedes PDF wird geprüft (PDF/A-3 und Rechnungsregeln) und im gemounteten Ordner abgelegt
- Aus `rechnung123.xml` wird `rechnung123_Lesekopie.pdf`. Vorhandene Dateien werden nie überschrieben.

> **Kein Zugriffsschutz.** Wer die Seite erreicht, kann Rechnungen umwandeln. Betreibe sie nur im
> eigenen Netz oder hinter einem Reverse Proxy mit Anmeldung, nie offen im Internet.

## Unterstützte Formate

| Eingabe | Was passiert mit dem XML |
|---|---|
| XRechnung und Peppol als UBL (Rechnung und Gutschrift) | Wird nach CII umgewandelt, weil ZUGFeRD nur CII erlaubt |
| XRechnung als CII, Factur-X, ZUGFeRD 2.x | Wird unverändert eingebettet |
| ZUGFeRD 1.0 | Wird auf ZUGFeRD 2 angehoben. Bei EXTENDED meldet die Prüfung danach oft Fehler. |

Nicht unterstützt: Order-X, Lieferscheine und die neue Ausgabe EN 16931:2026.

Bei UBL und ZUGFeRD 1.0 unterscheidet sich das eingebettete XML vom Original. **Bewahre deshalb immer
auch die ursprüngliche XML-Datei auf.** Das PDF ist eine Lesekopie, die Webseite speichert das Original nicht.

## Einrichten in Portainer

Voraussetzung: GitHub hat das Image mindestens einmal gebaut (Reiter „Actions" im Repository).

1. Ordner auf dem Docker-Host anlegen und dem Benutzer des Containers geben:

   ```bash
   sudo mkdir -p /opt/zugferd-konverter/output /opt/zugferd-konverter/input
   sudo chown -R 1000:1000 /opt/zugferd-konverter
   ```

2. In Portainer **Stacks > Add stack > Web editor** öffnen und den Inhalt von
   [`docker-compose.yml`](docker-compose.yml) einfügen.
3. Bei Bedarf unter **Environment variables** Werte aus der folgenden Tabelle setzen.
4. **Deploy the stack**, danach `http://<docker-host>:8080` öffnen.

Ist das Paket auf GitHub privat, trage vorher unter **Registries > Add registry > Custom registry**
`ghcr.io` ein, mit deinem GitHub-Benutzernamen und einem Token mit dem Recht `read:packages`. Alternativ
stellst du das Paket in seinen Einstellungen auf GitHub auf öffentlich.

| Variable | Vorgabe | Bedeutung |
|---|---|---|
| `OUTPUT_PATH` | `/opt/zugferd-konverter/output` | Ordner auf dem Host für die PDFs |
| `INPUT_PATH` | `/opt/zugferd-konverter/input` | Eingangsordner auf dem Host |
| `HOST_PORT` | `8080` | Port der Webseite |
| `PUID`, `PGID` | `1000` | Benutzer und Gruppe, denen die Dateien gehören |
| `MAX_UPLOAD_MB` | `20` | Größte erlaubte XML-Datei, höchstens 100 |
| `MEM_LIMIT` | `1536m` | Speichergrenze des Containers. Mehr Speicher erlaubt umfangreichere Rechnungen. |
| `TIMEOUT_SECONDS` | `120` | Nach dieser Zeit wird eine Umwandlung abgebrochen. Auf langsamen Geräten erhöhen. |
| `IMAGE_TAG` | `latest` | Version des Images |
| `TZ` | `Europe/Berlin` | Zeitzone im Protokoll |

**Aktualisieren:** Stack öffnen, **Update the stack** wählen und **Re-pull image** einschalten.

**Startet der Container nicht** oder steht er auf „unhealthy", fehlen meist die Schreibrechte: `PUID` und
`PGID` müssen zum Besitzer der Ordner passen.

## Eingangsordner

Der Ordner wird alle 5 Sekunden abgefragt. Eine Datei wird erst verarbeitet, wenn sie sich nicht mehr
verändert. Danach liegt sie in einem Unterordner:

- `verarbeitet`: PDF wurde erzeugt
- `fehler`: keine Umwandlung möglich, der Grund steht in der gleichnamigen `.txt`

Bei Störungen, die nichts mit der Rechnung zu tun haben, etwa einem vollen Datenträger, bleiben die
Dateien liegen. Nach einer Minute folgt der nächste Versuch.

Wer den Eingangsordner nicht braucht, entfernt seine Zeile unter `volumes`.

## Schnittstelle

```bash
curl -H 'X-Filename: rechnung123.xml' --data-binary @rechnung123.xml http://localhost:8080/api/convert
```

Die Antwort enthält Kopfdaten, Prüfergebnis und eine `id`. Das PDF liefert `/api/documents/<id>/pdf`. Die
`id` gilt bis zum Neustart des Containers, die Datei im Ausgabeordner bleibt. Dateinamen mit
Sonderzeichen müssen URL-kodiert sein.

## Entwicklung

Nötig ist nur ein JDK ab Version 21, Maven lädt der Wrapper selbst.

```powershell
.\mvnw.cmd package
```

```powershell
$env:OUTPUT_DIR="data/output"; $env:INPUT_DIR="data/input"; $env:UBL2CII_DIR="ubl2cii-adapter/target/dist"; java -cp "app/target/dist/*" de.zugferdkonverter.App
```

Bei jedem Push auf `main`, jedem Tag `v*` und einmal pro Woche testet GitHub Actions den Code, startet den Container zur
Probe und veröffentlicht das Image für amd64 und arm64 auf `ghcr.io`.

## Sicherheit

- Umgewandelt wird in einem eigenen Prozess mit Zeit- und Speichergrenze. Eine übergroße oder bösartige
  Rechnung beendet nur diesen Prozess, der Dienst läuft weiter.
- XML mit DOCTYPE oder extremer Verschachtelung wird abgelehnt.
- Der Container läuft ohne Root-Rechte, mit schreibgeschütztem Dateisystem und ohne Sonderrechte.
- Es gibt keine Verbindungen nach außen und keine Telemetrie. Im Protokoll stehen Dateinamen, aber keine
  Rechnungsinhalte.
- Links und Anhänge in einem PDF stammen vom Absender der Rechnung. Behandle sie wie bei einer E-Mail.

## Verwendete Software

- [Mustang](https://github.com/ZUGFeRD/mustangproject): PDF-Erzeugung, Einbettung und Prüfung (Apache-2.0)
- [en16931-ubl2cii](https://github.com/phax/en16931-ubl2cii): Umwandlung von UBL nach CII (Apache-2.0)
- [Javalin](https://javalin.io): Webserver (Apache-2.0)

Die Beispielrechnungen unter `app/src/test/resources/samples` stammen aus Mustang, en16931-ubl2cii und der
[XRechnung-Testsuite der KoSIT](https://github.com/itplr-kosit/xrechnung-testsuite) (jeweils Apache-2.0).

Dieses Projekt steht unter der [Apache License 2.0](LICENSE).
