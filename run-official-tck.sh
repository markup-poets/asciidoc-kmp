#!/usr/bin/env bash
# Run the OFFICIAL Eclipse AsciiDoc TCK harness against this implementation.
# This is the source of truth for conformance; the Gradle jvmTest fixture replay
# is only a fast inner development loop.
#
# Usage: ./run-official-tck.sh
# Env:   TCK_ADAPTER_LOCATIONS=false   omit source locations (compared leniently)
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
TCK_DIR="$ROOT_DIR/tck-quality-testing/official-tck/repository"
ADAPTER_JAR="$ROOT_DIR/tck-adapter/build/libs/tck-adapter-all.jar"

# Prefer a user-local node install if node is not already on the PATH.
if ! command -v node >/dev/null 2>&1; then
  for d in "$HOME"/.local/opt/node-*/bin; do
    [ -d "$d" ] && PATH="$d:$PATH" && break
  done
fi
if ! command -v node >/dev/null 2>&1; then
  echo "ERROR: Node.js >= 20 is required for the official TCK harness." >&2
  echo "Install it from https://nodejs.org or via your package manager / nvm." >&2
  exit 1
fi
NODE_MAJOR="$(node --version | sed 's/^v\([0-9]*\).*/\1/')"
if [ "$NODE_MAJOR" -lt 20 ]; then
  echo "ERROR: Node.js >= 20 required, found $(node --version)." >&2
  exit 1
fi

if [ ! -d "$TCK_DIR/tests" ]; then
  "$ROOT_DIR/scripts/sync-official-tck.sh"
fi
if [ ! -d "$TCK_DIR/harness/node_modules" ]; then
  (cd "$TCK_DIR/harness" && npm ci --no-audit --no-fund)
fi

"$ROOT_DIR/scripts/build-tck-adapter.sh"

echo "Running official AsciiDoc TCK (commit $(git -C "$TCK_DIR" rev-parse --short HEAD))..." >&2
OUTPUT="$(mktemp)"
trap 'rm -f "$OUTPUT"' EXIT
STATUS=0
(cd "$TCK_DIR" && node harness/bin/asciidoc-tck.js cli \
  --adapter-command "env TCK_ADAPTER_LOCATIONS=${TCK_ADAPTER_LOCATIONS:-true} java -jar $ADAPTER_JAR") \
  | tee "$OUTPUT" || STATUS=$?

# The gate: every case of the pinned TCK ran and passed, and the documentation
# states the same numbers. A harness that finds no cases also exits with 0, so
# the exit code alone is not enough.
summary() { sed -n "s/^ℹ $1 \([0-9][0-9]*\)$/\1/p" "$OUTPUT" | tail -1; }
antora() { sed -n "s/^ *$1: '\(.*\)'.*/\1/p" "$ROOT_DIR/docs/antora.yml" | head -1; }
RAN="$(summary tests)"; PASSED="$(summary pass)"; FAILED="$(summary fail)"; SKIPPED="$(summary skipped)"
CASES="$(find "$TCK_DIR/tests" -name '*-input.adoc' | wc -l | tr -d ' ')"
PIN="$(tr -d '[:space:]' < "$ROOT_DIR/tck-quality-testing/official-tck/tck-pin.txt")"
HEAD_COMMIT="$(git -C "$TCK_DIR" rev-parse HEAD)"

problems=()
[ "$STATUS" -eq 0 ] || problems+=("the harness exited with code $STATUS")
[ -n "$RAN" ] && [ -n "$PASSED" ] || problems+=("no summary found in the harness output")
[ "$HEAD_COMMIT" = "$PIN" ] || problems+=("TCK checkout is at $HEAD_COMMIT, tck-pin.txt says $PIN (run ./scripts/sync-official-tck.sh)")
[ "${RAN:-0}" = "$CASES" ] || problems+=("${RAN:-0} tests ran, the pinned TCK has $CASES cases")
[ "${PASSED:-0}" = "$CASES" ] || problems+=("${PASSED:-0} of $CASES cases passed (${FAILED:-?} failed, ${SKIPPED:-?} skipped)")
[ "$(antora tck-commit)" = "$PIN" ] || problems+=("docs/antora.yml tck-commit is $(antora tck-commit), tck-pin.txt says $PIN")
[ "$(antora tck-total)" = "$CASES" ] || problems+=("docs/antora.yml tck-total is $(antora tck-total), the pinned TCK has $CASES cases")
[ "$(antora tck-passing)" = "${PASSED:-0}" ] || problems+=("docs/antora.yml tck-passing is $(antora tck-passing), ${PASSED:-0} passed")
[ "$(antora tck-failing)" = "${FAILED:-0}" ] || problems+=("docs/antora.yml tck-failing is $(antora tck-failing), ${FAILED:-0} failed")
[ "$(antora tck-skipped)" = "${SKIPPED:-0}" ] || problems+=("docs/antora.yml tck-skipped is $(antora tck-skipped), ${SKIPPED:-0} skipped")

if [ "${#problems[@]}" -gt 0 ]; then
  echo "" >&2
  echo "OFFICIAL TCK GATE FAILED:" >&2
  for problem in "${problems[@]}"; do echo "  - $problem" >&2; done
  exit 1
fi
echo "Official TCK gate: $PASSED of $CASES cases pass at $PIN; docs/antora.yml agrees." >&2
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  echo "Official AsciiDoc TCK: **$PASSED of $CASES** cases pass (TCK commit \`$PIN\`)." >> "$GITHUB_STEP_SUMMARY"
fi
