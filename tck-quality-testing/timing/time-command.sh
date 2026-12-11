#!/usr/bin/env bash
# Runs inside a container. Times `<command> < request > /dev/null` for every request
# file in /work/requests and prints `<file name> <median milliseconds>` per file.
# Usage: time-command.sh <runs> <command...>
set -euo pipefail
RUNS="$1"; shift
for request in /work/requests/*.json; do
  times=()
  for _ in $(seq "$RUNS"); do
    start=$(date +%s%N)
    "$@" < "$request" > /dev/null
    end=$(date +%s%N)
    times+=($(( (end - start) / 1000 )))
  done
  median=$(printf '%s\n' "${times[@]}" | sort -n | sed -n "$(( (RUNS + 1) / 2 ))p")
  echo "$(basename "$request") $(awk "BEGIN { printf \"%.1f\", $median / 1000 }")"
done
