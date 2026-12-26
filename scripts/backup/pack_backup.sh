#!/usr/bin/env bash
# Pack a clock backup for safe keeping elsewhere (another disk, a private git repository):
# tar (backup folder + its manifest) → zstd → AES-256 with a passphrase you choose → 90 MB parts,
# then decrypt it all again and check it byte for byte against the original before saying OK.
#
#   scripts/backup/pack_backup.sh [--plain] <backup-dir> <out-dir>
#
# --plain: no encryption (for a place only you can read, such as your own private repository); parts are
# then <backup>.tar.zst.part-*. The identity partitions are readable by anyone who gets the files.
#
# Writes <out-dir>/<backup>.tar.zst.enc.part-aa, -ab, …, SHA256SUMS (of the parts) and <backup>.tar.sha256
# (of the unencrypted tar, to check a restore). The passphrase is asked here, hidden, and never stored:
# keep it in your password manager; without it the backup can't be opened.
# Restore: see docs/BACKUP_AND_RECOVERY.md → "Packed copies".
set -euo pipefail
PLAIN=0; [ "${1:-}" = "--plain" ] && { PLAIN=1; shift; }
SRC="${1:?usage: $0 <backup-dir> <out-dir>}"; OUT="${2:?usage: $0 <backup-dir> <out-dir>}"
SRC="$(cd "$SRC" && pwd)"; NAME="$(basename "$SRC")"; PARENT="$(dirname "$SRC")"
[ -f "$PARENT/$NAME.MANIFEST.tsv" ] || { echo "No $NAME.MANIFEST.tsv next to the backup: only verified backups are packed."; exit 1; }
case "$NAME" in *.failed) echo "$NAME is a failed read, not a backup."; exit 1;; esac
command -v zstd >/dev/null || { echo "zstd is missing (macOS: brew install zstd)"; exit 1; }
ls "$OUT/$NAME".tar.zst*.part-* >/dev/null 2>&1 && { echo "$OUT already has a packed $NAME; not overwriting it."; exit 1; }
CIPHER=(-aes-256-cbc -pbkdf2 -iter 600000 -md sha256)
EXT=tar.zst.enc; [ $PLAIN = 1 ] && EXT=tar.zst
lock()   { if [ $PLAIN = 1 ]; then cat; else openssl enc "${CIPHER[@]}" -salt -pass env:KC_PACK_PASS; fi; }
unlock() { if [ $PLAIN = 1 ]; then cat; else openssl enc -d "${CIPHER[@]}" -pass env:KC_PACK_PASS; fi; }

if [ $PLAIN = 0 ]; then
printf 'Passphrase for %s (hidden; at least 12 characters): ' "$NAME"; read -rs P1; echo
printf 'Same passphrase again: '; read -rs P2; echo
[ "$P1" = "$P2" ] || { echo "The two don't match. Nothing was written."; exit 1; }
[ ${#P1} -ge 12 ] || { echo "Too short. Nothing was written."; exit 1; }
export KC_PACK_PASS="$P1"; unset P1 P2
fi
mkdir -p "$OUT"; OUT="$(cd "$OUT" && pwd)"

tarstream() { COPYFILE_DISABLE=1 tar -C "$PARENT" -cf - "$NAME" "$NAME.MANIFEST.tsv"; }
echo "1/3 Hashing the backup…"
TAR_SHA=$(tarstream | shasum -a 256 | cut -d' ' -f1)
echo "2/3 Compressing$([ $PLAIN = 0 ] && echo " and encrypting") (a few minutes)…"
tarstream | zstd -q -T0 -10 | lock | split -b 90m - "$OUT/$NAME.$EXT.part-"
echo "$TAR_SHA  $NAME.tar" > "$OUT/$NAME.tar.sha256"
( cd "$OUT" && shasum -a 256 "$NAME.$EXT".part-* >> SHA256SUMS )
echo "3/3 Checking: unpacking everything again…"
GOT=$(cat "$OUT/$NAME.$EXT".part-* | unlock | zstd -q -d | shasum -a 256 | cut -d' ' -f1)
unset KC_PACK_PASS 2>/dev/null || true
if [ "$GOT" != "$TAR_SHA" ]; then
  echo "PACK NOT OK: the unpacked copy differs from the backup. Delete $OUT/$NAME.* and run this again."; exit 2
fi
n=$(ls "$OUT/$NAME.$EXT".part-* | wc -l | tr -d ' '); size=$(cat "$OUT/$NAME.$EXT".part-* | wc -c)
echo "PACK OK: $n parts, $((size / 1048576)) MB, unpacks to exactly the backup.$([ $PLAIN = 0 ] && echo " Keep the passphrase safe.")"
