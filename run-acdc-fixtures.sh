#!/usr/bin/env bash
# Run the THIRD-PARTY acdc test cases against this implementation and record the
# result of every case. This is not the official AsciiDoc TCK (./run-official-tck.sh).
#
# The cases come from acdc (https://github.com/nlopes/acdc, by Norberto Lopes,
# MIT OR Apache-2.0), generated in a Docker image at the commit in
# tck-quality-testing/acdc/acdc-pin.txt. See tck-quality-testing/acdc/README.md.
#
# Usage:
#   ./run-acdc-fixtures.sh            run and compare with the committed results;
#                                     fails if any case changed (better or worse)
#   ./run-acdc-fixtures.sh --update   run and rewrite the committed results and the
#                                     docs page generated from them (commit both)
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
ACDC_DIR="$ROOT_DIR/tck-quality-testing/acdc"
TCK_DIR="$ROOT_DIR/tck-quality-testing/official-tck/repository"
ADAPTER_JAR="$ROOT_DIR/tck-adapter/build/libs/tck-adapter-all.jar"
RESULTS="$ACDC_DIR/results.tsv"
DOCS_PARTIAL="$ROOT_DIR/docs/modules/ROOT/partials/acdc-results.adoc"

UPDATE=false
[ "${1:-}" = "--update" ] && UPDATE=true

if ! command -v node >/dev/null 2>&1; then
  echo "ERROR: Node.js is required (the cases are loaded with the official TCK harness)." >&2
  exit 1
fi
# The official harness supplies the test loader and the comparison rules.
[ -d "$TCK_DIR/harness" ] || "$ROOT_DIR/scripts/sync-official-tck.sh"
PIN="$(tr -d '[:space:]' < "$ACDC_DIR/acdc-pin.txt")"
if [ ! -f "$ACDC_DIR/tests/ORIGIN" ] || ! grep -q "^commit: $PIN\$" "$ACDC_DIR/tests/ORIGIN"; then
  "$ROOT_DIR/scripts/sync-acdc-fixtures.sh"
fi

echo "Building TCK adapter..." >&2
(cd "$ROOT_DIR" && ./gradlew -q :tck-adapter:shadowJar)

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# Two runs: source locations left out (the structure alone) and included (the adapter's
# default, as in the official TCK run). Both results are recorded for every case.
for locations in false true; do
  echo "Running acdc cases (acdc commit ${PIN:0:12}, locations=$locations)..." >&2
  node "$ACDC_DIR/run-cases.mjs" \
    --harness "$TCK_DIR" \
    --tests "$ACDC_DIR/tests" \
    --adapter-command "env TCK_ADAPTER_LOCATIONS=$locations java -jar $ADAPTER_JAR" \
    --results "$WORK/locations-$locations.tsv" >&2
done

node "$ACDC_DIR/report.mjs" \
  --structure "$WORK/locations-false.tsv" \
  --with-locations "$WORK/locations-true.tsv" \
  --origin "$ACDC_DIR/tests/ORIGIN" \
  --not-exported "$ACDC_DIR/tests/not-exported.txt" \
  --results "$WORK/results.tsv" \
  --docs "$WORK/acdc-results.adoc" \
  --summary "$WORK/summary.md"

cat "$WORK/summary.md"
[ -n "${GITHUB_STEP_SUMMARY:-}" ] && cat "$WORK/summary.md" >> "$GITHUB_STEP_SUMMARY"
# For CI: keep the fresh results so they can be downloaded when they differ.
if [ -n "${ACDC_RESULTS_OUT:-}" ]; then
  mkdir -p "$ACDC_RESULTS_OUT"
  cp "$WORK/results.tsv" "$WORK/acdc-results.adoc" "$ACDC_RESULTS_OUT/"
fi

if [ "$UPDATE" = true ]; then
  cp "$WORK/results.tsv" "$RESULTS"
  cp "$WORK/acdc-results.adoc" "$DOCS_PARTIAL"
  echo "Updated $RESULTS and $DOCS_PARTIAL — commit both." >&2
  exit 0
fi

status=0
if ! diff -u "$RESULTS" "$WORK/results.tsv" > "$WORK/results.diff"; then
  echo >&2
  echo "ERROR: the acdc case results differ from the committed tck-quality-testing/acdc/results.tsv:" >&2
  grep -E '^[+-][^+-]' "$WORK/results.diff" | head -60 >&2
  status=1
fi
if ! diff -q "$DOCS_PARTIAL" "$WORK/acdc-results.adoc" >/dev/null; then
  echo "ERROR: docs/modules/ROOT/partials/acdc-results.adoc is not the page generated from these results." >&2
  status=1
fi
if [ "$status" -ne 0 ]; then
  echo "A case that got worse is a regression: fix it. If the change is intended (a case now" >&2
  echo "passes, or its first difference moved), run ./run-acdc-fixtures.sh --update and commit." >&2
fi
exit "$status"
