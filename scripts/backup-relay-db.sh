#!/bin/bash
# Encrypted copy of the relay database on this Mac (docs/backup.md).
#   scripts/backup-relay-db.sh                    export, check, encrypt, drop copies over 60 days
#   scripts/backup-relay-db.sh --open <file> <out.sql>    decrypt a copy
# The passphrase is the Keychain item "krida-relay-backup". The copies hold personal data:
# never put a decrypted one in the repo, which is public, or in CI.
set -euo pipefail
umask 077

DIR="${KRIDA_BACKUP_DIR:-$HOME/KridaBackups}"
# Run monthly, this keeps every copy under the 90 days in the privacy policy.
KEEP_DAYS=60
RELAY="$(cd "$(dirname "$0")/../relay" && pwd)"

KRIDA_BACKUP_PASS="${KRIDA_BACKUP_PASS:-$(security find-generic-password -s krida-relay-backup -w 2>/dev/null || true)}"
export KRIDA_BACKUP_PASS
if [ -z "$KRIDA_BACKUP_PASS" ]; then
  echo "No passphrase. Set it once (docs/backup.md):" >&2
  echo "  security add-generic-password -a krida -s krida-relay-backup -w" >&2
  exit 1
fi
decrypt() { openssl enc -d -aes-256-cbc -pbkdf2 -iter 600000 -pass env:KRIDA_BACKUP_PASS -in "$1" | gunzip; }

if [ "${1:-}" = "--open" ]; then
  [ $# -eq 3 ] || { echo "usage: $0 --open <file> <out.sql>" >&2; exit 2; }
  [ ! -e "$3" ] || { echo "$3 already exists" >&2; exit 1; }
  case "$(cd "$(dirname "$3")" && pwd)/" in
    "$(dirname "$RELAY")"/*) echo "Not inside the repo: it is public." >&2; exit 1 ;;
  esac
  decrypt "$2" > "$3" || { rm -f "$3"; echo "Wrong passphrase or damaged file." >&2; exit 1; }
  echo "$3"
  exit 0
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
if [ -n "${KRIDA_BACKUP_SOURCE:-}" ]; then
  cp "$KRIDA_BACKUP_SOURCE" "$work/krida.sql" # a ready export, for trying the script
else
  (cd "$RELAY" && npx wrangler d1 export krida --remote --skip-confirmation --output "$work/krida.sql" < /dev/null > "$work/log" 2>&1) \
    || { tail -5 "$work/log" >&2; exit 1; }
fi

# A copy counts only if it loads.
sqlite3 -bail "$work/check.db" < "$work/krida.sql" > /dev/null
[ "$(sqlite3 "$work/check.db" 'PRAGMA integrity_check')" = ok ] || { echo "The export is damaged." >&2; exit 1; }
tables="$(sqlite3 "$work/check.db" "SELECT COUNT(*) FROM sqlite_master WHERE type='table'")"
users="$(sqlite3 "$work/check.db" 'SELECT COUNT(*) FROM users')"

mkdir -p "$DIR"
file="$DIR/krida-$(date -u +%Y%m%dT%H%M%SZ).sql.gz.enc"
gzip -9 < "$work/krida.sql" | openssl enc -aes-256-cbc -pbkdf2 -iter 600000 -salt -pass env:KRIDA_BACKUP_PASS -out "$work/out.enc"
decrypt "$work/out.enc" | cmp - "$work/krida.sql"
mv "$work/out.enc" "$file"
find "$DIR" -maxdepth 1 -name 'krida-*.sql.gz.enc' -mtime +"$KEEP_DAYS" -delete
echo "$file: $tables tables, $users accounts"
