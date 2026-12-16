#!/usr/bin/env bash
# Smoke test of the running stack, through Traefik:
#   1. the three public URLs answer;
#   2. the backend allows the two frontend origins and nothing else (CORS);
#   3. the ping reaches the database.
#
# Requests go to 127.0.0.1 with an explicit Host header, so the result does not depend on how
# this machine resolves *.localhost.
set -uo pipefail

cd "$(dirname "$0")/.."
[ -f .env ] || { echo "no .env; run 'make setup' first" >&2; exit 2; }
set -a; . ./.env; set +a

port="${TRAEFIK_HTTP_PORT:-80}"
suffix="${URL_PORT_SUFFIX:-}"
base="http://127.0.0.1:${port}"
api_origin="http://${AUTHORING_API_HOST}${suffix}"
authoring_origin="http://${AUTHORING_HOST}${suffix}"
experience_origin="http://${EXPERIENCE_HOST}${suffix}"

failures=0
pass() { echo "  ok    $1"; }
fail() { echo "  FAIL  $1"; failures=$((failures + 1)); }
check() { if [ "$2" = "$3" ]; then pass "$1"; else fail "$1 (expected '$3', got '$2')"; fi; }

# Prints the value of one response header (lower-cased name), empty if absent.
header() { tr -d '\r' | awk -F': ' -v h="$1" 'tolower($1) == h { print $2 }' | tail -n 1; }

expected_suffix=""; [ "$port" = "80" ] || expected_suffix=":${port}"
echo "Configuration"
check "URL_PORT_SUFFIX matches TRAEFIK_HTTP_PORT" "$suffix" "$expected_suffix"

echo "Frontends"
for pair in "tool_authoring_frontend=${AUTHORING_HOST}" "tool_experience=${EXPERIENCE_HOST}"; do
  name="${pair%%=*}"; host="${pair#*=}"
  body="$(curl -s -m 10 -H "Host: ${host}" -w '\n%{http_code}' "${base}/")"
  check "${name}: http://${host}${suffix}/ answers 200" "${body##*$'\n'}" "200"
  if grep -q '<div id="app">' <<<"$body"; then pass "${name}: serves the app shell"; else fail "${name}: no app shell in the response"; fi
done

echo "Backend"
body="$(curl -s -m 10 -H "Host: ${AUTHORING_API_HOST}" -w '\n%{http_code}' "${base}/api/v1/ping")"
check "${api_origin}/api/v1/ping answers 200" "${body##*$'\n'}" "200"
if grep -q '"database":"PostgreSQL' <<<"$body"; then pass "ping reports the PostgreSQL version"; else fail "ping does not report a PostgreSQL version: ${body%$'\n'*}"; fi
status="$(curl -s -m 10 -o /dev/null -H "Host: ${AUTHORING_API_HOST}" -w '%{http_code}' "${base}/actuator/health")"
check "actuator health answers 200" "$status" "200"

echo "CORS"
for origin in "$authoring_origin" "$experience_origin"; do
  headers="$(curl -s -m 10 -o /dev/null -D - -H "Host: ${AUTHORING_API_HOST}" -H "Origin: ${origin}" "${base}/api/v1/ping")"
  check "GET from ${origin} is allowed" "$(header access-control-allow-origin <<<"$headers")" "$origin"

  headers="$(curl -s -m 10 -o /dev/null -D - -X OPTIONS -H "Host: ${AUTHORING_API_HOST}" -H "Origin: ${origin}" \
    -H 'Access-Control-Request-Method: GET' -H 'Access-Control-Request-Headers: authorization' "${base}/api/v1/ping")"
  check "preflight from ${origin} is allowed" "$(header access-control-allow-origin <<<"$headers")" "$origin"
  check "preflight from ${origin} allows Authorization" "$(header access-control-allow-headers <<<"$headers")" "authorization"
done

headers="$(curl -s -m 10 -o /dev/null -D - -w 'status: %{http_code}\n' -H "Host: ${AUTHORING_API_HOST}" -H 'Origin: http://evil.localhost' "${base}/api/v1/ping")"
check "GET from an unknown origin is rejected" "$(header status <<<"$headers")" "403"
check "unknown origin gets no allow-origin header" "$(header access-control-allow-origin <<<"$headers")" ""

echo
if [ "$failures" -eq 0 ]; then echo "smoke test passed"; else echo "smoke test FAILED: ${failures} check(s)"; exit 1; fi
