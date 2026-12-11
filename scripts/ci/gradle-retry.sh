#!/usr/bin/env bash
# Runs a Gradle task and retries it (up to 3 tries) only when the failure is a
# download error from a Maven repository (HTTP 429/5xx, timeouts). Real build
# or test failures are not retried.
set -uo pipefail
for attempt in 1 2 3; do
  log=$(mktemp)
  ./gradlew --no-daemon "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  if [ "$status" -eq 0 ]; then exit 0; fi
  if ! grep -qE 'Received status code (429|5[0-9][0-9])|Could not (GET|HEAD|download) |Read timed out|Connection reset|Remote host terminated' "$log"; then
    exit "$status"
  fi
  echo "::warning::Download error from a repository (try $attempt), retrying in $((attempt * 45)) s"
  sleep $((attempt * 45))
done
exit "$status"
