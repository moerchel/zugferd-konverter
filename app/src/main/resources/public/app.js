"use strict";

const $ = (id) => document.getElementById(id);
const PROFILES = {
  XRECHNUNG: "XRechnung", EN16931: "EN 16931", EXTENDED: "Extended", "EXTENDED-CTC-FR": "Extended CTC FR",
  BASIC: "Basic", BASICWL: "Basic WL", MINIMUM: "Minimum",
};

// Dateien dieses Seitenaufrufs. state: "wartet" | "laeuft" | "fertig" | "fehler"
const items = [];
let selected = null;
let running = false;

document.body.classList.add("empty");

fetch("api/info").then((r) => r.json()).then((info) => {
  $("folder").textContent = "Ablage: " + info.outputDir;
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
    $("status").textContent = item.name + (item.state === "fertig" ? " umgewandelt" : " nicht umgewandelt: " + item.error);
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
    if (!response.ok) throw new Error(data.error || "Der Server meldet Fehler " + response.status + ".");
    item.result = data;
    item.state = "fertig";
  } catch (error) {
    item.state = "fehler";
    item.error = error instanceof TypeError ? "Der Server ist nicht erreichbar oder die Datei nicht lesbar." : error.message;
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
    : item.state === "fehler" ? ["Nicht umgewandelt", "error"]
    : item.state === "laeuft" ? ["Läuft …", ""] : ["Wartet", ""];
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
  if (!result.valid) return ["Prüfung mit Fehlern", "error"];
  return result.messages.length ? ["Gültig mit Hinweisen", "warn"] : ["Gültig", "ok"];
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
  $("converted").textContent = "aus " + result.convertedFrom;

  const invoice = result.invoice;
  for (const field of ["number", "seller", "buyer"]) $(field).textContent = invoice[field] || "–";
  $("date").textContent = invoice.date.replace(/^(\d{4})-(\d{2})-(\d{2})$/, "$3.$2.$1") || "–";
  $("profile").textContent = PROFILES[invoice.profile] || invoice.profile;
  $("total").textContent = money(invoice.total, invoice.currency);
  $("stored").textContent = result.fileName;

  $("messages").hidden = !result.messages.length;
  $("messages").open = !result.valid;
  $("messages-title").textContent = result.messages.length === 1 ? "1 Meldung der Prüfung" : result.messages.length + " Meldungen der Prüfung";
  $("messages-list").replaceChildren(...result.messages.map((message) => {
    const li = document.createElement("li");
    li.textContent = (message.error ? "Fehler: " : "Hinweis: ") + message.text;
    return li;
  }));
}

function money(value, currency) {
  if (!value || Number.isNaN(Number(value))) return value || "–";
  try {
    return new Intl.NumberFormat("de-DE", { style: "currency", currency }).format(Number(value));
  } catch {
    return value + " " + currency;
  }
}
