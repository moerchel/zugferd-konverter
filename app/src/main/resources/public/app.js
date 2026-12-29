"use strict";

const $ = (id) => document.getElementById(id);
const PROFILES = {
  XRECHNUNG: "XRechnung", EN16931: "EN 16931", EXTENDED: "Extended", "EXTENDED-CTC-FR": "Extended CTC FR",
  BASIC: "Basic", BASICWL: "Basic WL", MINIMUM: "Minimum",
};

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

// Texte, die erst im Browser entstehen. Alle anderen setzt der Server ein (Text.java).
const TEXTS = {
  de: {
    locale: "de-DE",
    day: (year, month, day) => day + "." + month + "." + year,
    folder: "Ablage: ",
    converted: " umgewandelt",
    notConverted: " nicht umgewandelt: ",
    serverError: "Der Server meldet Fehler ",
    unreachable: "Der Server ist nicht erreichbar oder die Datei nicht lesbar.",
    failed: "Nicht umgewandelt",
    running: "Läuft …",
    waiting: "Wartet",
    invalid: "Prüfung mit Fehlern",
    validWithNotes: "Gültig mit Hinweisen",
    valid: "Gültig",
    from: "aus ",
    oneMessage: "1 Meldung der Prüfung",
    messages: " Meldungen der Prüfung",
    error: "Fehler: ",
    note: "Hinweis: ",
  },
  en: {
    locale: "en-GB",
    // Mit Monatsnamen, sonst wären Tag und Monat verwechselbar
    day: (year, month, day) => Number(day) + " " + (MONTHS[month - 1] || month) + " " + year,
    folder: "Output folder: ",
    converted: " converted",
    notConverted: " not converted: ",
    serverError: "The server reports error ",
    unreachable: "The server cannot be reached or the file cannot be read.",
    failed: "Not converted",
    running: "Running …",
    waiting: "Waiting",
    invalid: "Validation errors",
    validWithNotes: "Valid with notes",
    valid: "Valid",
    from: "from ",
    oneMessage: "1 validation message",
    messages: " validation messages",
    error: "Error: ",
    note: "Note: ",
  },
};
const T = TEXTS[document.documentElement.lang];

// Dateien dieses Seitenaufrufs. state: "wartet" | "laeuft" | "fertig" | "fehler"
const items = [];
let selected = null;
let running = false;

document.body.classList.add("empty");

fetch("api/info").then((r) => r.json()).then((info) => {
  $("folder").textContent = T.folder + info.outputDir;
}).catch(() => {});

$("files").addEventListener("change", (event) => {
  add(event.target.files);
  event.target.value = "";
});

// Auf der ganzen Seite annehmen, sonst öffnet der Browser eine daneben abgelegte Datei
let depth = 0;
const hasFiles = (event) => event.dataTransfer && [...event.dataTransfer.types].includes("Files");
addEventListener("dragenter", (event) => {
  if (hasFiles(event)) { event.preventDefault(); depth++; $("drop").classList.add("over"); }
});
addEventListener("dragover", (event) => { if (hasFiles(event)) event.preventDefault(); });
addEventListener("dragleave", (event) => {
  if (hasFiles(event) && --depth <= 0) { depth = 0; $("drop").classList.remove("over"); }
});
addEventListener("drop", (event) => {
  if (!hasFiles(event)) return;
  event.preventDefault();
  depth = 0;
  $("drop").classList.remove("over");
  add(event.dataTransfer.files);
});

function add(files) {
  const added = [...files].map((file) => ({ file, name: file.name, state: "wartet" }));
  if (!added.length) return;
  // Ein neuer Durchgang ersetzt den alten, solange nichts mehr läuft
  if (!running) items.length = 0;
  items.push(...added);
  selected = added[0];
  document.body.classList.remove("empty");
  render();
  if (!running) work();
}

async function work() {
  running = true;
  for (let item; (item = items.find((i) => i.state === "wartet"));) {
    item.state = "laeuft";
    render();
    await convert(item);
    $("status").textContent = item.name + (item.state === "fertig" ? T.converted : T.notConverted + item.error);
    render();
  }
  running = false;
}

async function convert(item) {
  try {
    const response = await fetch("api/convert", {
      method: "POST",
      headers: { "Content-Type": "application/xml", "X-Filename": encodeURIComponent(item.name) },
      body: item.file,
    });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(data.error || T.serverError + response.status + ".");
    item.result = data;
    item.state = "fertig";
  } catch (error) {
    item.state = "fehler";
    item.error = error instanceof TypeError ? T.unreachable : error.message;
  }
  item.file = null;
}

function render() {
  $("batch").hidden = items.length < 2;
  $("list").replaceChildren(...items.map(listEntry));

  const state = selected.state;
  $("pending").hidden = state !== "wartet" && state !== "laeuft";
  $("failure").hidden = state !== "fehler";
  $("result").hidden = state !== "fertig";
  $("pending-name").textContent = selected.name;
  if (state === "fehler") {
    $("failure-name").textContent = selected.name;
    $("failure-text").textContent = selected.error;
  }
  if (state === "fertig") showResult(selected.result);
}

function listEntry(item) {
  const button = document.createElement("button");
  button.type = "button";
  button.setAttribute("aria-current", String(item === selected));
  const name = document.createElement("span");
  name.textContent = item.name;
  const badge = document.createElement("span");
  const [text, kind] = item.state === "fertig" ? verdict(item.result)
    : item.state === "fehler" ? [T.failed, "error"]
    : item.state === "laeuft" ? [T.running, ""] : [T.waiting, ""];
  badge.className = "badge " + kind;
  badge.textContent = text;
  button.append(name, badge);
  button.addEventListener("click", () => {
    selected = item;
    render();
    $("list").children[items.indexOf(item)].firstChild.focus();
  });
  const li = document.createElement("li");
  li.append(button);
  return li;
}

function verdict(result) {
  if (!result.valid) return [T.invalid, "error"];
  return result.messages.length ? [T.validWithNotes, "warn"] : [T.valid, "ok"];
}

function showResult(result) {
  const url = "api/documents/" + encodeURIComponent(result.id) + "/pdf";
  // Nur bei Wechsel laden, sonst flackert die Vorschau während weitere Dateien laufen
  if ($("preview").dataset.url === url) return;
  $("preview").dataset.url = url;
  // Browser-Anzeige ohne Seitenleiste und auf Breite angepasst
  $("preview").src = url + "#navpanes=0&view=FitH";
  $("download").href = url + "?download=1";

  const [text, kind] = verdict(result);
  $("valid").textContent = text;
  $("valid").className = "badge " + kind;
  $("converted").hidden = !result.convertedFrom;
  $("converted").textContent = T.from + result.convertedFrom;

  const invoice = result.invoice;
  for (const field of ["number", "seller", "buyer"]) $(field).textContent = invoice[field] || "–";
  $("date").textContent = day(invoice.date) || "–";
  $("profile").textContent = PROFILES[invoice.profile] || invoice.profile;
  $("total").textContent = money(invoice.total, invoice.currency);
  $("stored").textContent = result.fileName;

  $("messages").hidden = !result.messages.length;
  $("messages").open = !result.valid;
  $("messages-title").textContent = result.messages.length === 1 ? T.oneMessage : result.messages.length + T.messages;
  $("messages-list").replaceChildren(...result.messages.map((message) => {
    const li = document.createElement("li");
    li.textContent = (message.error ? T.error : T.note) + message.text;
    return li;
  }));
}

function day(value) {
  const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  return parts ? T.day(parts[1], parts[2], parts[3]) : value;
}

function money(value, currency) {
  if (!value || Number.isNaN(Number(value))) return value || "–";
  try {
    return new Intl.NumberFormat(T.locale, { style: "currency", currency }).format(Number(value));
  } catch {
    return value + " " + currency;
  }
}
