#!/usr/bin/env bash
# Timing of this project's TCK adapter next to acdc's, on the same generated documents.
#
# acdc (https://github.com/nlopes/acdc, by Norberto Lopes, MIT OR Apache-2.0) is a
# third-party AsciiDoc parser written in Rust. It runs from the Docker image that
# scripts/sync-acdc-fixtures.sh builds at the commit in tck-quality-testing/acdc/acdc-pin.txt.
# Both tools get the same request on stdin (the adapter interface of the official TCK)
# and print the ASG as JSON; both run in a Linux container on this machine.
#
# What is measured, as the median of several runs:
#   command    wall time of one adapter process per document. For this project that is
#              `java -jar`, so it includes JVM start-up and code that is not compiled yet.
#   in-process time of one more request inside a JVM that has already handled the same
#              request several times. Only measured for this project.
#
# The numbers describe one machine at one moment. They are not a benchmark suite and
# say nothing about the correctness of either tool.
#
# Usage: scripts/compare-timing.sh [runs]      (default 11; needs Docker and python3)
set -euo pipefail

RUNS="${1:-11}"
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
TIMING_DIR="$ROOT_DIR/tck-quality-testing/timing"
PIN="$(tr -d '[:space:]' < "$ROOT_DIR/tck-quality-testing/acdc/acdc-pin.txt")"
ACDC_IMAGE="markup-poet/acdc-fixtures:${PIN:0:12}"
JAVA_IMAGE="${JAVA_IMAGE:-eclipse-temurin:17-jre}"
ADAPTER_JAR="$ROOT_DIR/tck-adapter/build/libs/tck-adapter-all.jar"

command -v docker >/dev/null 2>&1 || { echo "ERROR: Docker is required." >&2; exit 1; }
docker image inspect "$ACDC_IMAGE" >/dev/null 2>&1 || "$ROOT_DIR/scripts/sync-acdc-fixtures.sh" >&2
"$ROOT_DIR/scripts/build-tck-adapter.sh" >&2

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/requests" "$WORK/out"
python3 "$TIMING_DIR/generate-documents.py" "$WORK/requests" > "$WORK/sizes.txt"

acdc() { docker run --rm -i -v "$WORK:/work:ro" -v "$TIMING_DIR:/timing:ro" --entrypoint "$1" "$ACDC_IMAGE" "${@:2}"; }
ours() { docker run --rm -i -v "$WORK:/work:ro" -v "$TIMING_DIR:/timing:ro" -v "$ADAPTER_JAR:/adapter.jar:ro" "$JAVA_IMAGE" "$@"; }

echo "Checking that both adapters give the same result..." >&2
for request in "$WORK"/requests/*.json; do
  name="$(basename "$request" .json)"
  acdc acdc tck < "$request" > "$WORK/out/$name.acdc.json"
  ours java -jar /adapter.jar < "$request" > "$WORK/out/$name.ours.json"
  python3 "$TIMING_DIR/check-same-result.py" "$WORK/out/$name.acdc.json" "$WORK/out/$name.ours.json" \
    || { echo "ERROR: the two adapters give different results for $name; not timing different work." >&2; exit 1; }
done

echo "Timing ($RUNS runs each)..." >&2
acdc bash /timing/time-command.sh "$RUNS" acdc tck > "$WORK/acdc.txt"
ours bash /timing/time-command.sh "$RUNS" java -jar /adapter.jar > "$WORK/ours.txt"
ours java -cp /adapter.jar org.markup.poet.tck.adapter.TimingMainKt 15 "$RUNS" \
  /work/requests/0-minimal.json /work/requests/1-10kB.json /work/requests/2-100kB.json /work/requests/3-1MB.json \
  > "$WORK/warm.txt"

echo "Measured with \`scripts/compare-timing.sh\` on $(date -u +%Y-%m-%d): $(uname -sm), Docker $(docker version --format '{{.Server.Version}}'), \`$JAVA_IMAGE\`."
echo "acdc at commit \`$PIN\`, asciidoc-kmp at \`$(git -C "$ROOT_DIR" rev-parse --short HEAD)\`. Median of $RUNS runs, in milliseconds."
echo
echo '[cols="2,>1,>2,>2,>2",options="header"]'
echo '|==='
echo '|Document |Size (bytes) |acdc, command |asciidoc-kmp, command (`java -jar`) |asciidoc-kmp, in-process (warm JVM)'
while read -r label size; do
  value() { awk -v name="$label.json" '$1 == name { print $2 }' "$1"; }
  printf '|%s |%s |%s |%s |%.1f\n' "${label#*-}" "$size" "$(value "$WORK/acdc.txt")" "$(value "$WORK/ours.txt")" "$(value "$WORK/warm.txt")"
done < "$WORK/sizes.txt"
echo '|==='
