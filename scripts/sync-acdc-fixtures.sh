#!/usr/bin/env bash
# Build the acdc image at the pinned commit and copy the generated test cases to
# tck-quality-testing/acdc/tests (gitignored). Needs Docker.
#
# acdc (https://github.com/nlopes/acdc, by Norberto Lopes, MIT OR Apache-2.0) is
# third-party: it is compiled and run only inside the image, and nothing of it is
# committed to this repository. tck-quality-testing/acdc/README.md has the details.
#
#   ./scripts/sync-acdc-fixtures.sh            cases for the pinned commit (acdc-pin.txt)
#   ACDC_COMMIT=<full sha> ./scripts/...       one-off override, pin file untouched
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ACDC_DIR="$ROOT_DIR/tck-quality-testing/acdc"
COMMIT="${ACDC_COMMIT:-$(tr -d '[:space:]' < "$ACDC_DIR/acdc-pin.txt")}"
IMAGE="markup-poet/acdc-fixtures:${COMMIT:0:12}"

if ! command -v docker >/dev/null 2>&1; then
  echo "ERROR: Docker is required to build acdc and generate its test cases." >&2
  exit 1
fi

echo "Building $IMAGE (acdc at $COMMIT)..." >&2
docker build --build-arg "ACDC_COMMIT=$COMMIT" -t "$IMAGE" "$ACDC_DIR" >&2

container="$(docker create "$IMAGE")"
trap 'docker rm -f "$container" >/dev/null' EXIT
rm -rf "$ACDC_DIR/tests"
docker cp "$container:/acdc/tests" "$ACDC_DIR/tests"
for file in ORIGIN LICENSE not-exported.txt; do
  docker cp "$container:/acdc/$file" "$ACDC_DIR/tests/$file"
done

echo "acdc cases are in $ACDC_DIR/tests:" >&2
cat "$ACDC_DIR/tests/ORIGIN" >&2
