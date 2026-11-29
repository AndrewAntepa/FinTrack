#!/usr/bin/env bash
#
# FinTrack PostgreSQL backup.
#
# Creates a gzip-compressed plain SQL dump from the `db` container and keeps
# the last RETENTION_DAYS days. Safe to run repeatedly: every run creates a
# new timestamped file and never overwrites an existing backup.
#
# Optionally copies the fresh dump to an external location:
#   - cloud via rclone (RCLONE_REMOTE, e.g. yadisk:FinTrack/backups)
#   - mounted USB disk (EXTERNAL_BACKUP_DIR, e.g. /mnt/usb/fintrack-backups)
#
# Usage:   ./scripts/backup.sh
# Cron:    see scripts/backup-cron.example
#
# Optional environment (also read from server/.env when not exported):
#   BACKUP_DIR              default: $HOME/fintrack-backups
#   RETENTION_DAYS          default: 30
#   COMPOSE_FILES           default: "-f docker-compose.yml -f docker-compose.offline.yml"
#   RCLONE_REMOTE           default: empty (external cloud copy disabled)
#   EXTERNAL_BACKUP_DIR     default: empty (external directory copy disabled)
#   EXTERNAL_RETENTION_DAYS default: 30 (days kept in external destinations)
#
# Exit codes:
#   0  local backup created (and external copies, if configured, succeeded)
#   1  local backup failed
#   2  local backup created, but an external copy failed or is unavailable

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${SERVER_DIR}"

ENV_FILE="${SERVER_DIR}/.env"

# Reads a single KEY=value pair from an env file without sourcing it, so
# special characters in DATABASE_URL or secrets never reach the shell parser.
read_env_value() {
    local key="$1"
    local file="$2"
    local line value=""

    if [[ ! -f "${file}" ]]; then
        return 0
    fi

    while IFS= read -r line || [[ -n "${line}" ]]; do
        line="${line%$'\r'}"
        line="${line#"${line%%[![:space:]]*}"}"
        case "${line}" in
            "${key}="*)
                value="${line#*=}"
                ;;
        esac
    done < "${file}"

    if [[ "${#value}" -ge 2 ]]; then
        case "${value}" in
            \"*\") value="${value:1:${#value}-2}" ;;
            \'*\') value="${value:1:${#value}-2}" ;;
        esac
    fi

    printf '%s' "${value}"
}

if [[ -f "${ENV_FILE}" ]]; then
    if [[ -z "${RCLONE_REMOTE:-}" ]]; then
        RCLONE_REMOTE="$(read_env_value RCLONE_REMOTE "${ENV_FILE}")"
    fi
    if [[ -z "${EXTERNAL_BACKUP_DIR:-}" ]]; then
        EXTERNAL_BACKUP_DIR="$(read_env_value EXTERNAL_BACKUP_DIR "${ENV_FILE}")"
    fi
    if [[ -z "${EXTERNAL_RETENTION_DAYS:-}" ]]; then
        EXTERNAL_RETENTION_DAYS="$(read_env_value EXTERNAL_RETENTION_DAYS "${ENV_FILE}")"
    fi
fi

BACKUP_DIR="${BACKUP_DIR:-${HOME}/fintrack-backups}"
RETENTION_DAYS="${RETENTION_DAYS:-30}"
COMPOSE_FILES="${COMPOSE_FILES:--f docker-compose.yml -f docker-compose.offline.yml}"
RCLONE_REMOTE="${RCLONE_REMOTE:-}"
EXTERNAL_BACKUP_DIR="${EXTERNAL_BACKUP_DIR:-}"
EXTERNAL_RETENTION_DAYS="${EXTERNAL_RETENTION_DAYS:-30}"

# Word splitting is intentional: COMPOSE_FILES contains "-f file" pairs.
# shellcheck disable=SC2206
COMPOSE=(docker compose ${COMPOSE_FILES})

log() {
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] $*"
}

warn() {
    echo "[$(date '+%Y-%m-%d %H:%M:%S')] WARNING: $*" >&2
}

timestamp="$(date +%Y%m%d_%H%M%S)"
destination="${BACKUP_DIR}/fintrack_${timestamp}.sql.gz"
temp_file="${destination}.tmp.$$"

mkdir -p "${BACKUP_DIR}"

cleanup() {
    rm -f "${temp_file}"
}
trap cleanup EXIT

log "starting backup: ${destination}"

# Pipefail above makes this fail if pg_dump fails, even though gzip succeeds.
# The dump is written to a temp file and moved into place only on success, so
# an interrupted run never leaves a half-written backup behind.
if ! "${COMPOSE[@]}" exec -T db pg_dump -U fintrack fintrack | gzip > "${temp_file}"; then
    log "ERROR: pg_dump or gzip failed, backup was not created" >&2
    exit 1
fi

if [[ ! -s "${temp_file}" ]]; then
    log "ERROR: dump is empty, backup was not created" >&2
    exit 1
fi

mv "${temp_file}" "${destination}"

size="$(du -h "${destination}" | cut -f1)"
log "backup created: ${destination}, size: ${size}"

deleted="$(find "${BACKUP_DIR}" -maxdepth 1 -type f -name 'fintrack_*.sql.gz' \
    -mtime +"${RETENTION_DAYS}" -print -delete | wc -l | tr -d ' ')"

if [[ "${deleted}" != "0" ]]; then
    log "removed ${deleted} backup(s) older than ${RETENTION_DAYS} days"
fi

# ---------------------------------------------------------------------------
# External copies (optional). The local dump above is always kept, even when
# every external destination fails.
# ---------------------------------------------------------------------------

external_failed=0

if [[ -n "${RCLONE_REMOTE}" ]]; then
    if ! command -v rclone >/dev/null 2>&1; then
        warn "rclone is not installed; cloud copy to ${RCLONE_REMOTE} skipped"
        external_failed=1
    else
        log "copying backup to rclone remote: ${RCLONE_REMOTE}"
        if rclone copy "${destination}" "${RCLONE_REMOTE}"; then
            log "cloud copy created: ${RCLONE_REMOTE}/$(basename "${destination}")"

            if rclone delete --min-age "${EXTERNAL_RETENTION_DAYS}d" "${RCLONE_REMOTE}"; then
                log "removed cloud backups older than ${EXTERNAL_RETENTION_DAYS} days"
            else
                warn "could not clean old backups in ${RCLONE_REMOTE}"
                external_failed=1
            fi
        else
            warn "rclone copy to ${RCLONE_REMOTE} failed (network, auth or remote error)"
            external_failed=1
        fi
    fi
fi

if [[ -n "${EXTERNAL_BACKUP_DIR}" ]]; then
    if [[ ! -d "${EXTERNAL_BACKUP_DIR}" ]]; then
        warn "external backup directory is missing or not mounted: ${EXTERNAL_BACKUP_DIR}"
        external_failed=1
    elif [[ ! -w "${EXTERNAL_BACKUP_DIR}" ]]; then
        warn "external backup directory is not writable: ${EXTERNAL_BACKUP_DIR}"
        external_failed=1
    else
        log "copying backup to external directory: ${EXTERNAL_BACKUP_DIR}"
        if cp -p "${destination}" "${EXTERNAL_BACKUP_DIR}/"; then
            log "external copy created: ${EXTERNAL_BACKUP_DIR}/$(basename "${destination}")"

            if find "${EXTERNAL_BACKUP_DIR}" -maxdepth 1 -type f \
                -name 'fintrack_*.sql.gz' -mtime +"${EXTERNAL_RETENTION_DAYS}" -delete; then
                log "removed external backups older than ${EXTERNAL_RETENTION_DAYS} days"
            else
                warn "could not clean old backups in ${EXTERNAL_BACKUP_DIR}"
                external_failed=1
            fi
        else
            warn "copy to ${EXTERNAL_BACKUP_DIR} failed"
            external_failed=1
        fi
    fi
fi

if [[ "${external_failed}" -ne 0 ]]; then
    warn "local backup ${destination} is safe, but at least one external copy failed"
    exit 2
fi

exit 0
