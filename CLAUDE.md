# ZUGFeRD-Konverter

Webdienst in Java 21, der XML-Rechnungen in ZUGFeRD-PDFs umwandelt. Läuft als Docker-Container, Image auf `ghcr.io`.

## Regeln

- Nichts committen oder pushen ohne Freigabe.
- **Keine echten Rechnungen ins Repo**, auch nicht als Testdaten. Testdateien nur aus Mustang, KoSIT-Testsuite oder en16931-ubl2cii. Lokale Laufzeitdaten gehören nach `data/` (ignoriert).
- Keine Rechnungsinhalte protokollieren, nur Dateiname und Status.
- **Kommentare in Code und Konfigurationsdateien immer auf Englisch**, ebenso Bezeichner, Commit-Nachrichten, das Protokoll des Containers und die Ausgaben von `smoke-test.sh`. Vor jedem Push prüfen.
- Doku auf Deutsch. Ausnahme: `README.md`.
- `README.md` (Englisch, Startseite auf GitHub) und `README.de.md` (Deutsch) immer zusammen ändern. Dasselbe gilt für ihre Screenshots in `docs/`.
- Texte für Benutzer immer auf Deutsch und Englisch: im Enum `Text`, nur im Browser erzeugte in `TEXTS` in `app.js`, Prüfregeln in `rules_de.properties` und `rules_en.properties`.
- **Keine echten Firmennamen ins Repo.** Firmen kommen nur über die Umgebungsvariable `TENANTS`. In Doku, Tests und Bildern `firma-a` und `firma-b` verwenden.
- Dieses Projekt liegt ausnahmsweise auf GitHub, nicht auf dem eigenen Gitea. Das Repo ist öffentlich: keine Adressen, Domains oder Pfade der eigenen Installation eintragen.

## Befehle

```powershell
.\mvnw.cmd package                                          # alles bauen und testen
.\mvnw.cmd package "-Dtest=OutputStoreTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

`mvnw test` reicht nicht: Die Tests in `app` brauchen `ubl2cii-adapter/target/dist`, das erst in `package` entsteht.
Testklassen laufen parallel in getrennten JVMs. Lokal starten: siehe `README.de.md`, Abschnitt „Entwicklung".

## Veröffentlichen

- Push auf `main` baut `latest` neu, ein Tag `vX.Y.Z` erzeugt `X.Y.Z` und `X.Y`. Das GitHub-Release dazu von Hand anlegen.
- `latest` wird montags neu gebaut und erhält so Sicherheitsupdates des Basis-Images, feste Versionen nicht.
- Reine Doku-Änderungen brauchen kein Release.

## Aufbau

- `ubl2cii-adapter/`: dünne Hülle um `en16931-ubl2cii`
- `app/`: Server, Umwandlung, Webseite (Vorlagen in `src/main/resources/pages`, Rest in `public`, ohne Framework und Build-Schritt)
- `docker-compose.yml`: Stack für Portainer, deshalb ohne `build:` und ohne relative Pfade
- `.github/smoke-test.sh`: startet das Image mit genau dieser Compose-Datei

Zwei Prozesse:

- **Server** (`App`): Webseite, Eingangsordner, Ablage. Verarbeitet selbst kein fremdes XML.
- **Arbeitsprozess** (`Worker`): `InvoiceConverter` erkennt das Format, wandelt bei Bedarf nach CII um, rendert, bettet ein und prüft. `WorkerClient` startet ihn, setzt die Zeitgrenze durch und startet ihn nach Hänger oder Speichermangel neu. Nachrichtenformat in `Protocol`.

## Stolperfallen

- **Getrennter ClassLoader:** `en16931-ubl2cii` und Mustang brauchen verschiedene Hauptversionen von `ph-commons`, `ph-ubl` und `ph-cii`. Darum lädt `Ubl2CiiBridge` den Adapter getrennt, und `app` hat keine Maven-Abhängigkeit darauf. Über die Grenze nur JDK-Typen reichen.
- **UBL nicht mit Mustang einlesen:** Der Importer verliert Zahlungsart und Lastschriftdaten (Mustang-Issue 1356).
- **CII-Eingaben bleiben byte-genau erhalten.** Nur fürs Rendern wird neu serialisiert, weil Mustang dort immer UTF-8 annimmt.
- **Umwandlung nie im Server-Prozess ausführen:** 5 MB XML reichen, um Mustang minutenlang zu beschäftigen oder den Speicher zu füllen. Threads lassen sich nicht abbrechen.
- Im `Worker` gehört die Standardausgabe dem Protokoll. Nichts dorthin schreiben.
- `ZUGFeRDVisualizer` ist nicht threadsicher und meldet Fehler nur im Protokoll. Darum läuft immer nur eine Umwandlung, und das Ergebnis wird geprüft.
- Fehler tragen zwei Texte: `getMessage()` ist immer englisch und fürs Protokoll, `userMessage()` in der eingestellten Sprache für Webseite und `.txt`. Nicht vertauschen.
- Mustang liefert die Prüfregeln in fester Sprache (EN 16931 englisch, XRechnung deutsch). `RuleTexts` übersetzt sie anhand der Regel-ID. Schlägt `RuleTextsTest` nach einem Mustang-Update fehl, sind neue Regeln zu übersetzen.
- Meldungen des XML-Parsers können Rechnungsinhalte enthalten. Ins Protokoll gehört nur ihr Code (`RuleTexts.errorCode`).
- `InvoiceException` heißt: Die Rechnung ist schuld, Datei nach `fehler`. `TemporaryException` heißt: Störung, Datei bleibt liegen.
- PDFs erst fertig schreiben, dann umbenennen. Andere Programme überwachen den Ausgabeordner oft.
- Mustang lässt beim Anheben von ZUGFeRD 1.0 unerlaubte Angaben stehen, `removeZugferd1Leftovers` entfernt sie. EXTENDED bleibt trotzdem oft ungültig.
- Der Header `X-Filename` bei `/api/convert` ist zugleich der Schutz gegen Uploads durch fremde Webseiten (CORS-Preflight). Nicht durch ein normales Formular ersetzen.
- Ohne `TENANTS` und `APP_LANGUAGE` muss sich alles verhalten wie in v1.0.0. Intern gibt es dann genau einen `Tenant` ohne Namen.
- Fehlende Ausgabeordner einer Firma nie selbst anlegen: Bei fehlendem Netzlaufwerk lägen die PDFs sonst unbemerkt lokal.
- Paperless löscht PDFs sofort aus dem Ausgabeordner, danach ist der Name wieder frei. Darum hält `OutputStore` die neuesten im Speicher, und eine alte ID darf nie das neue PDF liefern.
- `Language` gilt für den ganzen Prozess. Der Arbeitsprozess bekommt sie als Argument.
- Adressen in den Vorlagen relativ halten (`{{base}}`), damit Firmenlinks und Reverse Proxys mit Unterpfad funktionieren.
- `/data/input` im Dockerfile nicht anlegen: Der Eingangsordner ist nur aktiv, wenn es ihn gibt.
