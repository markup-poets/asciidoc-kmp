#!/usr/bin/env bash
# Build the TCK adapter jar (tck-adapter/build/libs/tck-adapter-all.jar).
#
# On CI the very first repository lookup of a Gradle run fails now and then, and
# Gradle then reports the first plugin as "not found" without saying why. So a
# failed build is tried again, and the retries log the repository errors Gradle
# otherwise hides.
set -uo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ATTEMPTS="${TCK_ADAPTER_BUILD_ATTEMPTS:-3}"
cd "$ROOT_DIR"

echo "Building TCK adapter..." >&2
./gradlew -q :tck-adapter:shadowJar && exit 0

LOG="$(mktemp)"
trap 'rm -f "$LOG"' EXIT
attempt=2
while [ "$attempt" -le "$ATTEMPTS" ]; do
  echo "Build failed; attempt $attempt of $ATTEMPTS in 20 seconds..." >&2
  sleep 20
  if ./gradlew --info :tck-adapter:shadowJar > "$LOG" 2>&1; then
    echo "Build succeeded on attempt $attempt." >&2
    exit 0
  fi
  echo "Repository errors in the Gradle log of attempt $attempt:" >&2
  grep -E "Could not (GET|HEAD|resolve|get resource)|timed out|[Tt]imeout|Connection (reset|refused)|response status|Too Many Requests|What went wrong" -A1 "$LOG" | head -40 >&2
  attempt=$((attempt + 1))
done
echo "Building the TCK adapter failed $ATTEMPTS times." >&2
exit 1
