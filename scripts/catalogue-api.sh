#!/usr/bin/env bash
# Keeps a tracked copy of the Catalogue's OpenAPI document, so that a change of the live API shows
# up as a diff and this tool can follow it.
#
#   scripts/catalogue-api.sh check    compare the live document with the tracked copy (exit 1 if it differs)
#   scripts/catalogue-api.sh update   replace the tracked copy with the live document
#
# The document is stored with sorted keys and fixed indentation, so a diff shows real changes only.
# The endpoint is public: no token is sent. Needs curl and python3.
set -euo pipefail

cd "$(dirname "$0")/.."
[ -f .env ] || { echo "no .env; run 'make setup' first" >&2; exit 2; }
set -a; . ./.env; set +a

tracked="docs/catalogue_integration/catalogue-openapi.json"
live="$(mktemp)"; trap 'rm -f "$live"' EXIT

curl -fsS -m 30 "${CATALOGUE_BASE_URL}/v3/api-docs" \
  | python3 -c 'import json,sys; json.dump(json.load(sys.stdin), sys.stdout, indent=2, sort_keys=True, ensure_ascii=False); print()' > "$live"

case "${1:-check}" in
  update)
    cp "$live" "$tracked"
    echo "updated ${tracked}; review it with 'git diff' and commit it together with the changes it calls for"
    ;;
  check)
    if diff -u "$tracked" "$live" > /dev/null; then
      echo "the Catalogue API matches ${tracked}"
    else
      diff -u --label tracked --label live "$tracked" "$live" || true
      echo
      echo "the Catalogue API CHANGED. Check the endpoints this tool uses (docs/catalogue_integration/catalogue-api.md),"
      echo "adapt code and docs, then run 'make catalogue-api-update' and commit."
      exit 1
    fi
    ;;
  *) echo "usage: $0 [check|update]" >&2; exit 2 ;;
esac
