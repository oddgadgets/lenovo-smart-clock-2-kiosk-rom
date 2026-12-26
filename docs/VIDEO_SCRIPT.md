# Tutorial video: shooting script

From a stock Lenovo Smart Clock 2 to the kiosk ROM, connected to Home Assistant. One scene per step: what to show, the command, what happens, what success looks like, and what to do if it fails. The **Say** lines are suggestions, kept short.

**Only the first flash can't be redone** on a given clock: practise every other scene first, and keep the camera rolling for scene 8.

## Before you record

**You need**
- A Smart Clock 2 on stock firmware **1.2.2.627**, and its power adapter.
- The pogo-pin USB cable ([upstream guide](https://github.com/ThomasPrior/LenovoSmartClock2)). The wireless-charging dock can't flash.
- A Mac (Linux should work; Windows only through WSL 2, untested).
- Isopropyl alcohol and cotton swabs.
- About 1.5 hours (two backups at ~15 min each, build ~5 min, flash ~10 min, first boot and setup).

**Blur or crop in the edit**
- mtkclient prints this clock's unique IDs: the lines `ME_ID`, `SOC_ID` and `EMMC CID`.
- Your Mac password prompt (nothing shows as you type, but crop it anyway), the Wi-Fi password, the clock's IP address, the API token, your Home Assistant address.
- The pairing code on the clock is single-use and harmless.

**Screen setup**
- Terminal font large (⌘+ a few times), dark theme, window full screen.
- `cd` into the project before rolling, so the prompt is short.
- A second camera, or a phone on a stand, aimed at the clock for the key presses and the first boot.

## Scene 1: what we're making
**Show:** the stock clock, then a clock already running the ROM (quick panel, settings, Home Assistant dashboard).
**Say:** "We'll replace the Google software with a kiosk for Home Assistant. Your stock firmware stays backed up, so you can always go back."

## Scene 2: get the project and tools
```bash
git clone https://github.com/vibribbonee/lenovo-smart-clock-2-kiosk-rom && cd lenovo-smart-clock-2-kiosk-rom
./clockrom.sh doctor --install
```
**What happens:** checks for e2fsprogs, adb, libusb, Python and mtkclient, and installs what's missing. It asks before each install.
**Expect:** `All tools present.`
**Say:** "One script does everything. Nothing is written to the clock unless you type the word it asks for."

## Scene 3: clean the contacts
**Show (close-up):** wipe the clock's flat pogo pads and the cable's spring pins with isopropyl alcohol on a swab. Press each spring pin: they should all spring back to the same height. Let it dry for a minute or two.
**Say:** "This is the step people skip, and the main reason a backup fails. On my second clock, three reads dropped out until I cleaned the pins."

## Scene 4: download mode (show once, reuse)
**Show (close-up):** cable connected, power unplugged → hold **both volume keys** → plug in the power → keep holding for ~10 seconds.
**What happens:** the clock stays dark; it's in the chip's download mode (BROM), where it can be read and written.
**Say:** "Every step that touches the clock starts like this."

## Scene 5: backup (read-only)
```bash
./clockrom.sh backup
```
Type `backup`, enter your Mac password, then enter download mode (scene 4) when it says *Waiting for the clock*.
**What happens:** reads every partition except your personal data (userdata) into `backups/`. It only reads. About 15 minutes; the big `super` partition takes most of it.
**Watch:** the speed in the progress bar. 3–4 MB/s or more means good contact. Under ~1.5 MB/s, stop (Ctrl-C), clean and re-seat the cable, start again.
**Expect:** `BACKUP OK: 27 partitions match the GPT`, and the folder is made read-only.
**If it fails:** it says `BACKUP FAILED` or `This backup is incomplete…` and keeps the attempt as `….failed`. Nothing was written to the clock. Re-seat the cable and run it again.
**Say:** "This backup is your way back to stock. Keep the clock completely still."

## Scene 6: second backup and an off-site copy
```bash
./clockrom.sh backup
```
**Expect:** `BACKUP OK … and a second read`: both reads identical, byte for byte.
Then copy it off the computer, for example into a private folder or repository:
```bash
scripts/backup/pack_backup.sh --plain backups/<your backup> ~/clock-backups/clock-1
```
**Expect:** `PACK OK: 7 parts, … unpacks to exactly the backup.` Without `--plain` it asks for a passphrase and encrypts the copy.
**Say:** "The backup holds the clock's serial and calibration. Keep the copy private."
*(Fast-forward the second read in the edit.)*

## Scene 7: build the ROM (no clock needed)
```bash
./clockrom.sh build --webview ~/Downloads/<webview>.apk
```
**What happens:** fetches the latest Kiosk Satellite and keyboard and checks their signatures. It checks the firmware version (stops if it isn't 1.2.2.627), builds the ROM from *your* backup and signs it with a key made on your computer. About 5 minutes.
The WebView APK is only needed the first time; after that, `./clockrom.sh build` reuses it.
**Expect:** `Built. Next: ./clockrom.sh flash`, plus a reminder to back up `keys/`.
**Say:** "Your clock's own firmware is the base. We only replace the apps partition."

## Scene 8: rehearsal and flash (one take)
```bash
./clockrom.sh flash
```
1. **Rehearsal:** type `rehearsal`, enter download mode. It writes the boot logo back with its own bytes and reads it again.
   **Expect:** `REHEARSAL OK`. If not, stop here: don't flash.
2. **Flash:** it explains what happens; type `flash` (first time on this clock), then enter download mode again.
   **What happens:** erases the clock's data (a factory reset), unlocks the bootloader, writes the new system and its signature. About 10 minutes.
   **Expect:** the written partitions confirmed, then `Done.`
**If it fails:** `NOTHING WAS WRITTEN` or `INCOMPLETE` say exactly what to do; `./clockrom.sh restore` puts stock back. See docs/TROUBLESHOOTING.md.
**Say:** "This is the only step that changes the clock, and the backup can undo it."

## Scene 9: first boot
**Show (clock camera):** unplug the cable, power on.
**What happens:** an orange "unlocked" warning for ~5 seconds (normal from now on, because the bootloader is unlocked). The first boot takes a few minutes while Android sets up the new apps.
**Expect:** the tour appears.

## Scene 10: the tour
**Show:** the three pages: the edge controls (swipe down from the top: quick settings; swipe up from the bottom: Back and Home), the buttons and taps, then connecting.
**Say:** "There's no on-screen navigation, so the tour shows the edges once."

## Scene 11: Wi-Fi
**Show:** on the tour's last page tap **Wi-Fi** (or later: quick settings → Wi-Fi tile), pick your network, type the password *(blur)*.
**What happens:** the clock returns to the tour by itself once it's connected, and the last page shows a QR code. *(New in 1.2.0, not yet tried on a real clock: if it doesn't come back, swipe down → Clock → System → Show the tour.)*

## Scene 12: Kiosk Satellite
**Show:** scan the QR code with your phone. Kiosk Satellite's setup opens on the phone; connect it to Home Assistant there.
**Then on the clock** (or from the phone): Kiosk Satellite → **Microphone** → gain about **+15–20 dB** (the default is too quiet for *"OK Nabu"*). Optional: **Screensavers → Clock** with night mode, for a clock that works offline.

## Scene 13: Home Assistant
**Show:** Settings → Devices & services → the *Kiosk Clock* integration (discovered automatically, or *Add integration*). On the clock: tap **Allow** when it asks. It shows a matching code.
**Expect:** the clock's entities in Home Assistant: dock light, screen on/off, docked and phone-on-pad, mic muted, button and tap actions, mute indicator, wake-up light, touch sounds, app updates.
**Say:** "From here, the clock is a Home Assistant device."

## Scene 14: tour of the result (B-roll)
Quick settings (brightness, Wi-Fi, Bluetooth, night light), Clock settings (every option one tap), the music player and volume, a tap on top to snooze an alarm, the mute indicator.

## After recording
- Delete raw footage that shows the IDs, password or token, if it isn't blurred.
- Keep `backups/` and `keys/` safe: future updates need the same `keys/`.
