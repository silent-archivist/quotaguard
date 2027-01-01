#!/usr/bin/env bash
# Run from the repository root after building the JAR and image.
set -euo pipefail
work=$(mktemp -d "$PWD/target/smoke.XXXXXX")
export QG_KEY_FILE="$work/public.pem" QG_REDIS_FILE="$work/redis-uri"
export QG_ISSUER=https://issuer.example QG_AUDIENCE=quotaguard
export QG_QUOTA_KEY=smoke QG_LIMIT=3 QG_WINDOW_MS=1000
cat > "$work/test.yaml" <<'YAML'
services:
  quotaguard:
    image: quotaguard:phase8-check
    ports: !override
      - "127.0.0.1::8080"
    depends_on: [redis]
  redis:
    image: redis:7.4-alpine
YAML
compose=(docker compose -p "qg-smoke-$$" -f compose.prod.yaml -f "$work/test.yaml")
cleanup() {
  "${compose[@]}" down -v
  rm -f "$work/private.pem" "$work/public.pem" "$work/redis-uri" "$work/test.yaml"
  rmdir "$work"
}
trap cleanup EXIT
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$work/private.pem" 2>/dev/null
openssl pkey -in "$work/private.pem" -pubout -out "$QG_KEY_FILE"
printf 'redis://redis:6379' > "$QG_REDIS_FILE"
chmod 644 "$QG_KEY_FILE" "$QG_REDIS_FILE"
"${compose[@]}" up -d --no-build
base="http://$("${compose[@]}" port quotaguard 8080)"
for attempt in {1..30}; do
  if curl -fs --max-time 2 "$base/actuator/health" | grep -q '"status":"UP"'; then
    break
  fi
  if [[ "$attempt" = 30 ]]; then
    "${compose[@]}" logs --tail=12 quotaguard
    exit 1
  fi
  sleep 1
done

base64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }
token() {
  local header payload
  header=$(printf '{"alg":"RS256","typ":"JWT"}' | base64url)
  payload=$(printf '{"iss":"%s","aud":"%s","sub":"smoke","exp":%s,"scope":"%s"}' \
    "$QG_ISSUER" "$QG_AUDIENCE" "$(($(date +%s) + 120))" "$1" | base64url)
  printf '%s.%s.' "$header" "$payload"
  printf '%s.%s' "$header" "$payload" | openssl dgst -sha256 -sign "$work/private.pem" | base64url
}
permit() {
  curl -sS -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' \
    -d '{"quotaKey":"smoke"}' "$@" "$base/api/v1/permits/acquire"
}
test "$(permit)" = 401
test "$(permit -H "Authorization: Bearer $(token quota:other)")" = 403
auth="Authorization: Bearer $(token quota:smoke)"
test "$(permit -H "$auth")" = 503
sleep 1.2
test "$(permit -H "$auth")" = 200
curl -fsS -H "Authorization: Bearer $(token metrics.read)" "$base/actuator/prometheus" \
  | grep 'quotaguard_permits_total{outcome="granted"} 1' >/dev/null
echo "Production smoke check passed"
