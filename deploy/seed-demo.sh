#!/usr/bin/env bash
# Replaces the localhost-based seed clients with ones that use the Docker service names.
set -euo pipefail
GATEWAY="${GATEWAY:-http://localhost:8080}"
: "${ADMIN_API_KEY:?set ADMIN_API_KEY}"
auth=(-H "X-Admin-Key: ${ADMIN_API_KEY}" -H "Content-Type: application/json")

# On a fresh database the migration seeds clients 1 and 2, which point at localhost.
curl -s -o /dev/null -X DELETE "${auth[@]}" "${GATEWAY}/admin/clients/1" || true
curl -s -o /dev/null -X DELETE "${auth[@]}" "${GATEWAY}/admin/clients/2" || true

curl -s -X POST "${auth[@]}" "${GATEWAY}/admin/clients" \
  -d '{"name":"service-a","pathPrefix":"/a","baseUrl":"http://service-a:8081"}'; echo
curl -s -X POST "${auth[@]}" "${GATEWAY}/admin/clients" \
  -d '{"name":"service-b","pathPrefix":"/b","baseUrl":"http://service-b:8082"}'; echo