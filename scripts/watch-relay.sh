#!/bin/bash
# Fails when the relay is down or logs many errors (docs/online.md, "Relay watch").
#   scripts/watch-relay.sh [url]
set -uo pipefail
URL="${1:-https://krida-relay.ardeman.com}/v1/health"
MAX_PROBLEMS="${MAX_PROBLEMS:-10}"   # in half an hour
TRIES="${TRIES:-4}"
WAIT="${WAIT:-20}"

# A deploy or a short network fault is not an outage, so only the last try counts.
for ((i = 1; i <= TRIES; i++)); do
  body="$(curl -sS -m 15 -w '\n%{http_code}' "$URL" 2>&1)"
  status="${body##*$'\n'}"
  body="${body%$'\n'*}"
  [ "$status" = 200 ] && break
  [ "$i" -lt "$TRIES" ] && sleep "$WAIT"
done
if [ "$status" != 200 ]; then
  echo "::error title=Relay mati::Relay tidak menjawab dengan benar (HTTP $status): ${body:0:300}"
  exit 1
fi
problems="$(sed -nE 's/.*"problems":([0-9]+).*/\1/p' <<< "$body")"
if [ -z "$problems" ]; then
  echo "::error title=Relay aneh::Jawaban tidak dikenal: ${body:0:300}"
  exit 1
fi
if [ "$problems" -ge "$MAX_PROBLEMS" ]; then
  echo "::error title=Error relay melonjak::$problems error dalam 30 menit terakhir. Lihat Workers > krida-relay > Observability."
  exit 1
fi
echo "Relay OK, $problems error dalam 30 menit terakhir."
