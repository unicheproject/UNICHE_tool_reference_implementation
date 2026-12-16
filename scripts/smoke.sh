#!/usr/bin/env bash
# Smoke test of the running stack, through Traefik:
#   1. the three public URLs answer;
#   2. the backend allows the two frontend origins and nothing else (CORS);
#   3. the public ping reaches the database;
#   4. protected routes refuse a request without a valid token, and the public project routes
#      answer without one.
#
# It does not sign in: that needs a real user and a browser (QUICKSTART.md, "Sign in").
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
body="$(curl -s -m 10 -H "Host: ${AUTHORING_API_HOST}" -w '\n%{http_code}' "${base}/api/v1/public/ping")"
check "${api_origin}/api/v1/public/ping answers 200 without a token" "${body##*$'\n'}" "200"
if grep -q '"database":"PostgreSQL' <<<"$body"; then pass "ping reports the PostgreSQL version"; else fail "ping does not report a PostgreSQL version: ${body%$'\n'*}"; fi
status="$(curl -s -m 10 -o /dev/null -H "Host: ${AUTHORING_API_HOST}" -w '%{http_code}' "${base}/actuator/health")"
check "actuator health answers 200" "$status" "200"

echo "Authentication"
api() { curl -s -m 10 -o /dev/null -H "Host: ${AUTHORING_API_HOST}" "$@"; }
check "/api/v1/me without a token answers 401" "$(api -w '%{http_code}' "${base}/api/v1/me")" "401"
check "/api/v1/me with a malformed token answers 401" "$(api -w '%{http_code}' -H 'Authorization: Bearer not-a-token' "${base}/api/v1/me")" "401"
check "an unknown /api/v1 route is protected by default" "$(api -w '%{http_code}' "${base}/api/v1/does-not-exist")" "401"
headers="$(api -D - -H "Origin: ${authoring_origin}" "${base}/api/v1/me")"
check "the 401 is readable by the authoring frontend (CORS headers present)" "$(header access-control-allow-origin <<<"$headers")" "$authoring_origin"
headers="$(api -D - -X OPTIONS -H "Origin: ${authoring_origin}" -H 'Access-Control-Request-Method: GET' \
  -H 'Access-Control-Request-Headers: authorization' -w 'status: %{http_code}\n' "${base}/api/v1/me")"
check "preflight of a protected route passes without a token" "$(header status <<<"$headers")" "200"

echo "Projects"
some_id="00000000-0000-4000-8000-000000000000"
check "the organisation list needs a token" "$(api -w '%{http_code}' "${base}/api/v1/organisations")" "401"
check "a project needs a token" "$(api -w '%{http_code}' "${base}/api/v1/projects/${some_id}")" "401"
check "an upload without a token answers 401" "$(api -w '%{http_code}' -X POST -F 'file=@/dev/null' "${base}/api/v1/projects/${some_id}/assets")" "401"
check "published projects are listed without a token" "$(api -w '%{http_code}' "${base}/api/v1/public/projects")" "200"
check "an unpublished project is not found publicly" "$(api -w '%{http_code}' "${base}/api/v1/public/projects/${some_id}")" "404"
check "a Repository search needs a token" "$(api -w '%{http_code}' "${base}/api/v1/projects/${some_id}/repository/assets?q=x")" "401"
check "the asset kinds need a token" "$(api -w '%{http_code}' "${base}/api/v1/asset-kinds")" "401"
# Without a token the Repository answers 401: that is "reachable", and nothing is sent to it.
status="$(curl -s -m 10 -o /dev/null -w '%{http_code}' "${REPOSITORY_BASE_URL}/assets?limit=1")"
check "the Repository is reachable at REPOSITORY_BASE_URL" "$status" "401"
status="$(curl -s -m 10 -o /dev/null -w '%{http_code}' "${CATALOGUE_BASE_URL}/v3/api-docs")"
check "the Catalogue is reachable at CATALOGUE_BASE_URL" "$status" "200"

echo "Identity provider"
issuer="${IDP_URL}/realms/${IDP_REALM}"
discovered="$(curl -s -m 10 "${issuer}/.well-known/openid-configuration" | grep -o '"issuer":"[^"]*"' | cut -d'"' -f4)"
check "the IdP reports the configured issuer" "$discovered" "$issuer"

echo "CORS"
for origin in "$authoring_origin" "$experience_origin"; do
  headers="$(curl -s -m 10 -o /dev/null -D - -H "Host: ${AUTHORING_API_HOST}" -H "Origin: ${origin}" "${base}/api/v1/public/ping")"
  check "GET from ${origin} is allowed" "$(header access-control-allow-origin <<<"$headers")" "$origin"

  headers="$(curl -s -m 10 -o /dev/null -D - -X OPTIONS -H "Host: ${AUTHORING_API_HOST}" -H "Origin: ${origin}" \
    -H 'Access-Control-Request-Method: GET' -H 'Access-Control-Request-Headers: authorization' "${base}/api/v1/public/ping")"
  check "preflight from ${origin} is allowed" "$(header access-control-allow-origin <<<"$headers")" "$origin"
  check "preflight from ${origin} allows Authorization" "$(header access-control-allow-headers <<<"$headers")" "authorization"
done

headers="$(curl -s -m 10 -o /dev/null -D - -w 'status: %{http_code}\n' -H "Host: ${AUTHORING_API_HOST}" -H 'Origin: http://evil.localhost' "${base}/api/v1/public/ping")"
check "GET from an unknown origin is rejected" "$(header status <<<"$headers")" "403"
check "unknown origin gets no allow-origin header" "$(header access-control-allow-origin <<<"$headers")" ""

echo
if [ "$failures" -eq 0 ]; then echo "smoke test passed"; else echo "smoke test FAILED: ${failures} check(s)"; exit 1; fi
