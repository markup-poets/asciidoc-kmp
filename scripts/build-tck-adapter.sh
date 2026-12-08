#!/usr/bin/env bash
# Build the TCK adapter jar (tck-adapter/build/libs/tck-adapter-all.jar).
#
# On CI the very first repository lookup of a Gradle run fails now and then, and
# Gradle then reports the first plugin as "not found" without saying why. So a
# failed build is tried again, and the retries log what the repositories answered,
# which Gradle otherwise hides.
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
  # --refresh-dependencies: Gradle remembers a failed lookup, so a plain retry repeats it.
  if ./gradlew --info --stacktrace --refresh-dependencies :tck-adapter:shadowJar > "$LOG" 2>&1; then
    echo "Build succeeded on attempt $attempt." >&2
    exit 0
  fi
  echo "Repository lines in the Gradle log of attempt $attempt:" >&2
  grep -E "Resource missing|Failed to get resource|Could not (GET|HEAD|resolve|get resource)|status code|timed out|[Tt]imeout|Connection (reset|refused)|disabled|Caused by|Exception:|What went wrong" "$LOG" \
    | cut -c1-300 | sort | uniq -c | sort -rn | head -40 >&2
  echo "Repository answers seen from this machine:" >&2
  for url in \
    https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/multiplatform/org.jetbrains.kotlin.multiplatform.gradle.plugin/maven-metadata.xml \
    https://dl.google.com/dl/android/maven2/com/android/kotlin/multiplatform/library/com.android.kotlin.multiplatform.library.gradle.plugin/maven-metadata.xml; do
    curl -s -o /dev/null -m 20 -w "  %{http_code} in %{time_total}s from %{remote_ip}: $url\n" "$url" >&2 || echo "  no answer: $url" >&2
  done
  attempt=$((attempt + 1))
done
echo "Building the TCK adapter failed $ATTEMPTS times." >&2
exit 1
