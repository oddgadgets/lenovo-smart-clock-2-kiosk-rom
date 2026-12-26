# Second clock, from stock: run log

A log of flashing a second Smart Clock 2 from stock firmware with `clockrom.sh`, as a first-time user would, started 2026-12-22. It's the raw material for rewriting the tutorial (README → Quick start, FLASHING.md, BACKUP_AND_RECOVERY.md): what was done, what showed on screen, what was confusing, and what changed because of it. No serials, IDs or other identity data from either clock appear here.

**Setup:** MacBook Pro (macOS), mtkclient 1.6.3 (Homebrew), the same pogo-pin USB cable as for clock 1. Clock 2: never flashed, stock firmware, storage chip eMMC `8GTF4R` (clock 1: `08A391`).

## Before starting: the script assumed one clock

Found by reading the script, before anything touched clock 2.

| Problem | Effect on clock 2 | Fix |
|---|---|---|
| `flash` chose *first flash* or *update* by "has this computer flashed before?" | Clock 2 would have got an **update**: no unlock, no wipe, so a locked clock with a ROM it can't verify (won't boot; recoverable) | Done per clock: each backup is matched to its clock by the identity partition (`proinfo`), and the rehearsal and first flash are recorded in `backups/clocks/` |
| The rehearsal was skipped if it ever passed on this computer | Clock 2's write path untested | Rehearsal per clock |
| `flash` didn't check which backup the build came from | A build from clock 1's backup could go onto clock 2 | `flash` refuses a build made from another clock's backup |
| The backup's second-read check took *any* earlier backup | Clock 2 compared with clock 1: identity partitions "differ" | Compares only backups of the same clock (and never a backup with itself, see below) |

## Step 1: tools

```
./clockrom.sh doctor
```
Output: `All tools present.` Nothing to note.

## Step 2: backup (read-only)

```
./clockrom.sh backup
```
Type `backup`, enter the Mac password, then: power unplugged, hold both volume keys, plug power in.

### Attempt 1: USB dropped at the start
- The clock connected, then vanished the moment mtkclient started its code on the clock (*"Jumping to extensions"* → `USBError(19, 'No such device')`), followed by a Python crash.
- **Confusing:** the only output was a traceback. The script also told the user to "hold Vol+" while `clockrom.sh` says both keys.
- **Worse:** the empty folder had already been recorded as *the* backup (`backups/.last_backup_dir`), hiding clock 1's real one.
- **Cause:** pogo contact. Attempt 2 got past the same point with nothing changed but re-seating the cable.

### Attempt 2: dropped in the middle of `super`
- The identity partitions read fine, then `USBError(5)` about 7% into `super` (192 MB of 2.9 GB), and a crash.
- **Confusing:** every partition printed a red *"Failed to dump partition …"*, including the ones that worked. Clock 1's successful backup showed the same 30 times. Cause: a bug in mtkclient 1.6.3 (its read returns an empty value on success, which the caller treats as failure; a real failure looks the same).
- **Worse:** the script's own check (file not empty) accepted the truncated read and recorded it as the backup. The full verification did fail it (`super: 192086016 bytes, GPT says 2873094144`), but by then a `build` would have used it.
- Also found: the second-read check compared the new backup **with itself** (full vs relative path), which is why the broken `super` showed `MATCH`.
- Read speed was the same as clock 1 (median ~3.6 MB/s), so not a speed problem: the contact slipped again.

### What changed after attempts 1 and 2
- A read becomes the backup only after the full check passes: every partition at its GPT size, and a second read identical when there is one. A failed read is renamed `….failed`, with plain advice. Nothing else points at it.
- The whole-chip read at the end (`full_user.bin`) is gone: it crashed on both clocks, it adds personal (encrypted) data, and the per-partition reads already cover everything but userdata.
- mtkclient's false alarms are hidden on screen (`scripts/lib/mtk_quiet.py`); the log keeps the full output.
- Messages say "both volume keys" everywhere.
- Tested with a stand-in for mtkclient: a cut-off read is rejected, a complete one accepted, and a second run compares with the first good backup.

### Attempt 3: cable secured
- Clean output (the false alarms were hidden), but slower than clock 1: about 1.2 MB/s instead of 3.6, falling to 0.5.
- Dropped again (`USBError(None, 'Other error')`) about 3% into `super`.
- **Confusing:** after the long read the script asked for the Mac password again (`sudo chown`), with no explanation. macOS forgets sudo after 5 minutes, and the chown is redundant: the backup script already hands the files back. Fixed: it now asks only if a file in the new backup still belongs to root (none did in this run).
- **Pattern after three drops:** different points each time, speed falling with each attempt, while the same cable and Mac read clock 1 fine. That points at the contact on clock 2's pogo pads (dirt or oxidation, alignment), not at the cable or mtkclient.
- The check rejected the read and renamed it `….failed`; clock 1's backup stayed current.
- Next: clean the pads with isopropyl alcohol, check pin alignment, try another USB port, watch the speed (3–4 MB/s = good contact).

### Attempt 4: pins cleaned → BACKUP OK
- Cleaned the clock's pogo pads and the cable's spring pins with isopropyl alcohol, let them dry, used another USB port.
- Read speed stayed at ~3.7 MB/s (median, max 8.9), the same as clock 1. No USB errors, `super` complete in ~14 minutes.
- `BACKUP OK`: all 27 partitions at their GPT size (userdata skipped by design); recognised as a different clock from clock 1; folder made read-only; no second password prompt.
- Firmware read from the backup: **1.2.2.627**, and system, vendor and product are byte-identical to clock 1's, which independently confirms the `super` read.
- **Lesson:** three failed reads were dirty pogo contacts. Cleaning the pads fixed it at once.

### Second read (for the byte-for-byte comparison)
- One attempt was cut off when the cable got tripped: the check rejected it and kept it as `….failed`, with nothing else pointing at it. The new check working as intended, in real life.
- The next attempt: `BACKUP OK … and a second read`, all 27 partitions identical between the two reads (identity partitions included), same clock.

### Off-site copy
- Both clocks' backups packed with `scripts/backup/pack_backup.sh --plain` (7 × ≤90 MB parts, ~550 MB per clock), each unpacked again and checked byte for byte, then pushed to a private GitHub repository.
- The first version of the script asked for a passphrase (encryption); for a private repository that was more friction than use, so encryption became optional.

## Step 3: build (Mac only)

```
./clockrom.sh build
```
- No `--webview` needed: the WebView verified for clock 1 was still in `rom/prebuilt` and reused (the README's quick start makes it look required every time).
- Fetched and verified Kiosk Satellite 2026.12.32 and Simple Keyboard 6.9; firmware check OK (1.2.2.627); own apps built from source (1.2.0); signed with the same key as clock 1. About 5 minutes. Ends with `Built. Next: ./clockrom.sh flash`.
- Found while checking the log: `build_rom.sh` ran the privileged-permission check with `|| true`, so a real failure (which makes Android refuse to boot) would have been ignored. All three apps passed; a failed check now stops the build.

## For the tutorial rewrite
*Applied 2026-12-26 in README → Quick start (numbered steps with what success looks like, cleaning the contacts, copy off, `--webview` only once) and FLASHING.md (a plain step-by-step section above the technical details). The flash step now also hides mtkclient's false alarms and ends with `WRITE OK`.*

- **Say up front how fragile the pogo contact is.** Both failures were the contact. Secure the cable (rubber band or tape) so the pins press steadily, plug straight into the computer, and don't touch the clock during the read. That's the single most useful tip.
- **Tell people how to judge the contact before waiting 40 minutes:** the read speed. Clock 1 read at 3–7 MB/s; under ~1.5 MB/s the contact is poor and a drop is likely, so stop, clean the pads and re-seat.
- **Cleaning the pogo pads and pins** (isopropyl alcohol on a swab, check every spring pin springs back evenly, let it dry) belongs in the preparation steps, before the first read. On clock 2 it was the difference between three failures and a clean read.
- **No surprise password prompts** after a long read.
- **Give realistic times.** "~15 minutes" can be 40 when the link is slow; say that slow is fine and only a drop matters.
- **Say what success looks like:** `BACKUP OK`, the folder made read-only, and a reminder to copy it off the computer.
- **One clear BROM sequence everywhere:** power unplugged → hold both volume keys → plug power in → keep holding ~10 s. Earlier texts differed.
- **A section for "a second clock"**, now that the script supports it (`backup` → `build` → `flash`; `BACKUP=…` for an earlier clock).
- **Hide tool noise; show our verdict.** The user should only need to read our lines (`BACKUP OK`, `BACKUP FAILED: …`), not mtkclient's.
- **Running it twice** (second read compared byte for byte) is worth recommending for the first backup of a clock.
- **`--webview` is only needed once** (or to update WebView); say so in the quick start.
- **Copy the backup off the computer** as a step of its own, with the pack command, not a side remark.
