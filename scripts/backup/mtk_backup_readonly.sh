#!/usr/bin/env bash
# Stage 1 — READ-ONLY full backup via MediaTek BROM (mtkclient), in ONE BROM session.
#
# Only READ commands are generated (printgpt, gpt, rf, rl). The script refuses to run if the
# generated command list contains anything else, and refuses to overwrite an existing backup.
#
# Usage:  I_APPROVE_BROM_READ=yes scripts/backup/mtk_backup_readonly.sh <backup-root>
# Then:   clock unplugged from power, pogo USB cable attached to the Mac,
#         hold BOTH volume keys and plug in power. mtkclient connects and runs everything.
set -euo pipefail
REPO="$(cd "$(dirname "$0")/../.." && pwd)"
ROOT="${1:?usage: $0 <backup-root>}"
[ "${I_APPROVE_BROM_READ:-}" = "yes" ] || { echo "Set I_APPROVE_BROM_READ=yes after reviewing docs/BACKUP_AND_RECOVERY.md"; exit 1; }
MTK="${MTK:-/opt/homebrew/bin/mtk}"
ROOT="$(cd "$ROOT" && pwd)"
DEST="$ROOT/$(date +%Y%m%d-%H%M%S)-1.2.2.627"
[ -e "$DEST" ] && { echo "$DEST exists — refusing to overwrite"; exit 1; }
mkdir -p "$DEST/partitions" "$DEST/hw" "$DEST/gpt" "$DEST/logs"
case "$DEST" in *" "*) echo "Path contains spaces; mtkclient script mode can't handle that"; exit 1;; esac

SCRIPT="$DEST/logs/mtk_script.txt"
cat > "$SCRIPT" <<EOF
printgpt
gpt $DEST/gpt
rf $DEST/hw/boot1.bin --parttype boot1
rf $DEST/hw/boot2.bin --parttype boot2
rl $DEST/partitions --skip userdata
reset
EOF
# Safety: only read commands (and the final reset) are allowed.
if grep -vE '^(printgpt|gpt |rf |rl |reset$)' "$SCRIPT" | grep -q .; then
  echo "Refusing: script contains a non-read command"; cat "$SCRIPT"; exit 1
fi

{ echo "mtkclient: $($MTK --help 2>&1 | grep -m1 'MTK Flash' || true)"; echo "python: $(python3 --version)"; echo "host: $(uname -a)"; date -u; } > "$DEST/logs/environment.txt"
echo "$DEST" > "$ROOT/.last_read_dir"   # the read in progress; it becomes "the" backup only after verification
echo "Backup dir: $DEST"
echo "Waiting for the clock in BROM mode (power unplugged: hold BOTH volume keys, plug power in, hold ~10 s)..."
cd "$DEST/logs"
# Full output to the log; on screen without mtkclient's false "Failed to dump" alarms (scripts/lib/mtk_quiet.py).
set +e; $MTK script "$SCRIPT" 2>&1 | tee "$DEST/logs/mtk_output.txt" | python3 -I -u "$REPO/scripts/lib/mtk_quiet.py"; set -e

# mtkclient can crash or exit 0 without reading anything: only a read with the big partitions counts.
give_back() { [ "$(id -u)" = "0" ] && [ -n "${SUDO_USER:-}" ] && chown -R "$SUDO_USER" "$@" || true; }
if [ ! -s "$DEST/partitions/super.bin" ] || [ ! -s "$DEST/partitions/proinfo.bin" ]; then
  give_back "$DEST"; mv "$DEST" "$DEST.failed"
  echo
  echo "BACKUP FAILED. Nothing was written to the clock (the backup only reads). Kept for diagnosis: $DEST.failed"
  if tr '\r' '\n' < "$DEST.failed/logs/mtk_output.txt" | grep -q "USBError"; then
    echo "The clock dropped off USB during the read. Unplug its power and the pogo cable, wait 10 s, re-seat the"
    echo "pogo cable firmly (straight into the Mac, no hub), keep the clock still, and run ./clockrom.sh backup again."
  else
    echo "mtkclient didn't finish (see the lines above). Unplug the clock's power, wait 10 s and run ./clockrom.sh backup again."
  fi
  exit 2
fi

echo "Hashing..."
( cd "$DEST" && find . -type f \( -name '*.bin' -o -name '*.img' \) | sort | xargs shasum -a 256 > SHA256SUMS )
# macOS needs sudo to detach the CDC driver from the BROM device; hand files back to the user.
give_back "$DEST" "$ROOT/.last_read_dir"
echo "Read finished: $DEST. Next it is checked (scripts/backup/verify_backup.py); only a backup that passes is used."
