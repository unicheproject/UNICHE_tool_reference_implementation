#!/usr/bin/env bash
# Keeps tracked copies of the platform services' OpenAPI documents, so that a change of a live API
# shows up as a diff and this tool can follow it.
#
#   scripts/api-snapshot.sh <catalogue|repository> check    compare live with the tracked copy (exit 1 if it differs)
#   scripts/api-snapshot.sh <catalogue|repository> update   replace the tracked copy with the live document
#
# catalogue:  generated JSON; stored with sorted keys and fixed indentation, so a diff shows real
#             changes only. Needs python3.
# repository: hand-written YAML; stored byte for byte, because its comments and order are stable
#             and worth keeping.
# Both documents are public: no token is sent. Needs curl.
set -euo pipefail

cd "$(dirname "$0")/.."
[ -f .env ] || { echo "no .env; run 'make setup' first" >&2; exit 2; }
set -a; . ./.env; set +a

api="${1:-}"; action="${2:-check}"
live="$(mktemp)"; trap 'rm -f "$live"' EXIT

case "$api" in
  catalogue)
    name="Catalogue"
    tracked="docs/catalogue_integration/catalogue-openapi.json"
    uses="docs/catalogue_integration/catalogue-api.md"
    : "${CATALOGUE_BASE_URL:?CATALOGUE_BASE_URL is not set in .env (see .env.example)}"
    curl -fsS -m 30 "${CATALOGUE_BASE_URL}/v3/api-docs" \
      | python3 -c 'import json,sys; json.dump(json.load(sys.stdin), sys.stdout, indent=2, sort_keys=True, ensure_ascii=False); print()' > "$live"
    ;;
  repository)
    name="Repository"
    tracked="docs/repository_integration/repository-openapi.yaml"
    uses="docs/repository_integration/repository-api.md"
    : "${REPOSITORY_OPENAPI_URL:?REPOSITORY_OPENAPI_URL is not set in .env (see .env.example)}"
    curl -fsS -m 30 "${REPOSITORY_OPENAPI_URL}" > "$live"
    # An error page served with status 200 must never replace the copy.
    grep -q '^openapi:' "$live" || { echo "${REPOSITORY_OPENAPI_URL} did not return an OpenAPI document" >&2; exit 2; }
    ;;
  *) echo "usage: $0 <catalogue|repository> [check|update]" >&2; exit 2 ;;
esac

case "$action" in
  update)
    cp "$live" "$tracked"
    echo "updated ${tracked}; review it with 'git diff' and commit it together with the changes it calls for"
    ;;
  check)
    if diff -u "$tracked" "$live" > /dev/null; then
      echo "the ${name} API matches ${tracked}"
    else
      diff -u --label tracked --label live "$tracked" "$live" || true
      echo
      echo "the ${name} API CHANGED. Check the endpoints this tool uses (${uses}),"
      echo "adapt code and docs, then run 'make ${api}-api-update' and commit."
      exit 1
    fi
    ;;
  *) echo "usage: $0 <catalogue|repository> [check|update]" >&2; exit 2 ;;
esac
