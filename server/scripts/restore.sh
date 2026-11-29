#!/usr/bin/env bash
#
# FinTrack PostgreSQL restore.
#
# Restores a gzip-compressed plain SQL dump created by backup.sh. The restore
# overwrites the current database: the API container is stopped, the public
# schema is recreated, and the dump is piped into psql with ON_ERROR_STOP=1.
#
# Usage:   ./scripts/restore.sh ~/fintrack-backups/fintrack_20261124_030000.sql.gz
#
# The confirmation prompt can be skipped for automation (dangerous):
#   FORCE=1 ./scripts/restore.sh <path>

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${SERVER_DIR}"

if [[ $# -ne 1 ]]; then
    echo "Usage: $0 <path-to-backup.sql.gz>" >&2
    exit 2
fi

dump_file="$1"
if [[ ! -f "${dump_file}" ]]; then
    echo "ERROR: backup file not found: ${dump_file}" >&2
    exit 1
fi

if ! gzip -t "${dump_file}" 2>/dev/null; then
    echo "ERROR: ${dump_file} is not a valid gzip archive" >&2
    exit 1
fi

COMPOSE_FILES="${COMPOSE_FILES:--f docker-compose.yml -f docker-compose.offline.yml}"
# shellcheck disable=SC2206
COMPOSE=(docker compose ${COMPOSE_FILES})

log() {
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*"
}

log "backup file: ${dump_file}"

if [[ "${FORCE:-0}" != "1" ]]; then
    read -r -p "This will overwrite data in the database. Continue? (y/N) " answer
    case "${answer}" in
        y|Y|yes|YES) ;;
        *)
            log "aborted"
            exit 0
            ;;
    esac
fi

api_was_running=0
if [[ -n "$("${COMPOSE[@]}" ps --status running -q api 2>/dev/null)" ]]; then
    api_was_running=1
    log "stopping api to avoid concurrent writes"
    "${COMPOSE[@]}" stop api
fi

restart_api() {
    if [[ "${api_was_running}" -eq 1 ]]; then
        log "starting api"
        "${COMPOSE[@]}" start api
    fi
}
trap restart_api EXIT

log "resetting public schema"
"${COMPOSE[@]}" exec -T db psql -U fintrack -d fintrack -v ON_ERROR_STOP=1 \
    -c 'DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA public;'

log "restoring data"
gunzip -c "${dump_file}" | "${COMPOSE[@]}" exec -T db psql -U fintrack -d fintrack -v ON_ERROR_STOP=1

log "restore completed successfully"
