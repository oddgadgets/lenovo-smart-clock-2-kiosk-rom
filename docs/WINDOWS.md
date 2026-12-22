# Windows (WSL 2) — untested

The scripts are written for macOS and Linux. On Windows they run inside **WSL 2** (a Linux system built into Windows). Nobody has flashed a clock this way yet: if it works or fails for you, please open an issue.

## Set up
1. In PowerShell (as administrator): `wsl --install -d Ubuntu`, restart, open *Ubuntu*.
2. Install [usbipd-win](https://github.com/dorssel/usbipd-win/releases) on Windows (it passes USB devices to WSL).
3. In Ubuntu: clone this repository into your Linux home folder (not `/mnt/c`: much faster, and file permissions work), then `./clockrom.sh doctor --install`.

Building (`./clockrom.sh build`) needs no USB and works like on Linux.

## Backup and flash: pass the clock's USB to WSL
The clock shows up as a new USB device each time it enters download mode, so attach it **with auto-attach**, before you start:

1. Use the same USB port every time (the BUSID belongs to the port).
2. Put the clock in download mode once to find it: clock fully off, hold **both volume keys** and plug the pogo cable and power in. In PowerShell (administrator) run `usbipd list` within a few seconds: the clock is the *MediaTek* entry (`0e8d:0003`). Note its BUSID (e.g. `2-3`), then unplug the clock again.
3. `usbipd bind --busid 2-3` (once), then leave this running: `usbipd attach --wsl --auto-attach --busid 2-3`
4. In Ubuntu: `./clockrom.sh backup` (or `flash`) and follow it.

If the clock never appears in Ubuntu (`lsusb`), or mtkclient times out while it reconnects, use a Linux live USB stick (Ubuntu "Try Ubuntu") instead: everything then works as on Linux.
