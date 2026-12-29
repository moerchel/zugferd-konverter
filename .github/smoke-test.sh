#!/usr/bin/env bash
# Startet das Image mit docker-compose.yml und prüft Webseite, Umwandlung und Eingangsordner.
set -euo pipefail

image=$1
cd "$(dirname "$0")/.."
work=$(mktemp -d)
mkdir "$work/output" "$work/input"
export OUTPUT_PATH="$work/output" INPUT_PATH="$work/input" HOST_PORT=18080
PUID=$(id -u) PGID=$(id -g)
export PUID PGID IMAGE_TAG=smoke TIMEOUT_SECONDS=20
docker tag "$image" ghcr.io/moerchel/zugferd-konverter:smoke

url=http://localhost:$HOST_PORT
samples=app/src/test/resources/samples
trap 'docker compose logs; docker compose down; rm -rf "$work"' EXIT

docker compose up -d --pull never
for _ in $(seq 60); do
  [ "$(docker inspect -f '{{.State.Health.Status}}' zugferd-konverter)" = healthy ] && break
  sleep 1
done
curl -fsS "$url/health"
page=$(curl -fsS "$url/")
grep -q 'ZUGFeRD-Konverter' <<<"$page"

for name in xrechnung-ubl-lastschrift xrechnung-cii facturx-en16931; do
  echo "Webseite: $name"
  # B%C3%BCro = Büro: prüft zugleich Umlaute in Dateinamen
  answer=$(curl -fsS -H "X-Filename: B%C3%BCro-$name.xml" --data-binary "@$samples/$name.xml" "$url/api/convert")
  grep -q '"valid":true' <<<"$answer"
  [ "$(head -c 5 "$work/output/Büro-${name}_Lesekopie.pdf")" = '%PDF-' ]
done

echo "Übergroße Rechnung wird abgebrochen, danach geht es normal weiter"
python3 - "$samples/facturx-en16931.xml" "$work/riesig.xml" <<'PY'
import sys
xml = open(sys.argv[1], encoding="utf-8").read()
open(sys.argv[2], "w", encoding="utf-8").write(xml.replace("<ram:Content>", "<ram:Content>" + "A" * 5_000_000, 1))
PY
status=$(curl -sS -o /dev/null -w '%{http_code}' -H 'X-Filename: riesig.xml' --data-binary "@$work/riesig.xml" "$url/api/convert")
[ "$status" = 422 ]
answer=$(curl -fsS -H 'X-Filename: danach.xml' --data-binary "@$samples/xrechnung-cii.xml" "$url/api/convert")
grep -q '"valid":true' <<<"$answer"

echo "Eingangsordner"
cp "$samples/xrechnung-ubl.xml" "$work/input/"
for _ in $(seq 40); do
  [ -f "$work/input/verarbeitet/xrechnung-ubl.xml" ] && break
  sleep 1
done
test -f "$work/input/verarbeitet/xrechnung-ubl.xml"
test -s "$work/output/xrechnung-ubl_Lesekopie.pdf"
echo "Alles in Ordnung"
