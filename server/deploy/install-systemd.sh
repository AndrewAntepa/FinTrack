#!/usr/bin/env bash
#
# Installs the FinTrack systemd unit so the Docker Compose stack starts on boot.
#
# Run as the normal user that owns ~/fintrack and is a member of the docker
# group (do NOT run the whole script with sudo; it uses sudo only where needed):
#
#   cd ~/fintrack/server
#   chmod +x deploy/install-systemd.sh
#   ./deploy/install-systemd.sh
#
# Idempotent: safe to re-run after changing the unit or moving the checkout.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
UNIT_SOURCE="${SCRIPT_DIR}/fintrack.service"
UNIT_TARGET="/etc/systemd/system/fintrack.service"
SERVICE_NAME="fintrack.service"

log() {
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*"
}

fail() {
    log "ERROR: $*" >&2
    exit 1
}

if [[ "${EUID}" -eq 0 ]]; then
    fail "run as your normal user (member of the docker group), not as root"
fi

RUN_USER="$(id -un)"
RUN_GROUP="$(id -gn)"
log "installing ${SERVICE_NAME} for user ${RUN_USER}:${RUN_GROUP}"
log "server directory: ${SERVER_DIR}"

[[ -f "${UNIT_SOURCE}" ]] || fail "unit template not found: ${UNIT_SOURCE}"
[[ -f "${SERVER_DIR}/docker-compose.yml" ]] || fail "docker-compose.yml not found in ${SERVER_DIR}"
[[ -f "${SERVER_DIR}/docker-compose.offline.yml" ]] || fail "docker-compose.offline.yml not found in ${SERVER_DIR}"
[[ -f "${SERVER_DIR}/.env" ]] || fail ".env not found in ${SERVER_DIR}; copy .env.example and fill it first"

command -v docker >/dev/null 2>&1 || fail "docker is not installed"
docker compose version >/dev/null 2>&1 || fail "docker compose v2 is not available"

if ! docker info >/dev/null 2>&1; then
    fail "user ${RUN_USER} cannot access Docker; add the user to the docker group and re-login"
fi

log "rendering unit for ${SERVER_DIR}"
tmp_unit="$(mktemp)"
trap 'rm -f "${tmp_unit}"' EXIT
sed \
    -e "s|^WorkingDirectory=.*|WorkingDirectory=${SERVER_DIR}|" \
    -e "s|^User=user$|User=${RUN_USER}|" \
    -e "s|^Group=user$|Group=${RUN_GROUP}|" \
    "${UNIT_SOURCE}" > "${tmp_unit}"

log "installing ${UNIT_TARGET}"
sudo install -m 0644 "${tmp_unit}" "${UNIT_TARGET}"

log "reloading systemd"
sudo systemctl daemon-reload

log "enabling ${SERVICE_NAME} on boot"
sudo systemctl enable "${SERVICE_NAME}"

log "restarting ${SERVICE_NAME}"
sudo systemctl restart "${SERVICE_NAME}"

if ! sudo systemctl is-active --quiet "${SERVICE_NAME}"; then
    log "service is not active; recent logs:" >&2
    sudo journalctl -u "${SERVICE_NAME}" --no-pager -n 50 >&2 || true
    fail "${SERVICE_NAME} failed to start"
fi

sudo systemctl --no-pager --full status "${SERVICE_NAME}" || true

cat <<EOF

Сервер будет автозапускаться при загрузке.
Проверить: systemctl status fintrack
Остановить: sudo systemctl stop fintrack
Логи: sudo journalctl -u fintrack -f
EOF
