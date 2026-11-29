#!/usr/bin/env bash
#
# Publishes the local FinTrack API (127.0.0.1:18080) to the tailnet only.
#
# With docker-compose.offline.yml the API is bound to 127.0.0.1:18080, so the
# LAN cannot reach it. Tailscale Serve forwards TCP port 18080 from the
# Tailscale interface to 127.0.0.1:18080, preserving the existing client URL:
#
#   http://100.64.0.10:18080/api/v1/
#
# Run as a user that can use sudo and is logged in to Tailscale:
#
#   cd ~/fintrack/server
#   chmod +x deploy/install-tailscale-serve.sh
#   ./deploy/install-tailscale-serve.sh
#
# Idempotent: re-running updates the same TCP mapping.

set -euo pipefail

LOCAL_PORT="${LOCAL_PORT:-18080}"
TAILSCALE_PORT="${TAILSCALE_PORT:-18080}"

log() {
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*"
}

fail() {
    log "ERROR: $*" >&2
    exit 1
}

if [[ "${EUID}" -eq 0 ]]; then
    fail "run as your normal user; the script calls sudo only for tailscale serve"
fi

command -v tailscale >/dev/null 2>&1 || fail "tailscale is not installed (https://tailscale.com/download)"

log "checking Tailscale status"
if ! tailscale status >/dev/null 2>&1; then
    fail "tailscale status failed; run 'sudo tailscale up' first"
fi

tailscale_ip="$(tailscale ip -4 | head -n 1 || true)"
if [[ -z "${tailscale_ip}" ]]; then
    fail "no Tailscale IPv4 address; log in with 'sudo tailscale up'"
fi
log "Tailscale IPv4: ${tailscale_ip}"

if ! tailscale serve --help 2>&1 | grep -q -- '--tcp'; then
    fail "this Tailscale version has no 'serve --tcp' support; update the Tailscale client"
fi

if command -v curl >/dev/null 2>&1; then
    if curl -fsS "http://127.0.0.1:${LOCAL_PORT}/healthz" >/dev/null 2>&1; then
        log "local API is reachable on 127.0.0.1:${LOCAL_PORT}"
    else
        log "WARNING: local API is not reachable on 127.0.0.1:${LOCAL_PORT}; start the stack first"
    fi
fi

log "configuring tailscale serve: tcp/${TAILSCALE_PORT} -> 127.0.0.1:${LOCAL_PORT}"
if ! sudo tailscale serve --bg --yes --tcp="${TAILSCALE_PORT}" "tcp://127.0.0.1:${LOCAL_PORT}"; then
    fail "tailscale serve failed; check 'tailscale status' and Tailscale ACLs"
fi

log "current Tailscale Serve configuration:"
tailscale serve status || true

cat <<EOF

Теперь сервер доступен только через Tailscale.
Порт ${TAILSCALE_PORT} слушается на 127.0.0.1 и опубликован в tailnet через tailscale serve;
для локальной сети он закрыт.

Проверить:
  curl http://${tailscale_ip}:${TAILSCALE_PORT}/healthz
  tailscale serve status

Отключить:
  sudo tailscale serve --tcp=${TAILSCALE_PORT} off
EOF
