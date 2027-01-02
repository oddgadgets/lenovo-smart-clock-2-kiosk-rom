# Changelog

Clocks on 1.0.1 or newer update the ROM's apps by themselves over Wi-Fi. Releases marked **flash** also change the image: rebuild and `./clockrom.sh flash` (keeps your data).

## 1.2.0 (unreleased)
The clock's own screens, redone. Updates over Wi-Fi; nothing to flash.
- **One look everywhere:** real icons instead of text symbols, pill sliders with the icon inside, rounded cards, short texts. Screens slide or fade in and out; taps give a small press and a soft tick (*Touch sounds*, on by default; off on the clock or in Home Assistant).
- **Quick settings:** five tiles with their state (Wi-Fi · Bluetooth · Night light · Screen off · Clock). Tap Wi-Fi for Wi-Fi settings. No hidden long-press actions any more: *Restart* (with a confirmation) and *Android settings* moved to **Clock → System**. Swipe up anywhere on the panel to close it.
- **Clock settings:** a back arrow at the top instead of *Done* at the bottom. Every setting shows its control right on its row: up to four choices are one tap on a segmented control; longer lists (button actions, indicator style) open a picker. Restart asks first; API token and the Kiosk Satellite QR code open in a small dialog. Follows changes from Home Assistant while open.
- **Tour:** one card per topic, shows your actual button settings, and ends with a **QR code** for Kiosk Satellite's setup page (it waits for Wi-Fi if the clock isn't connected yet). The same QR code is under **Clock → Home Assistant**.
- **Pairing prompt:** a chime, the code in large digits, a countdown; nothing else on screen can be tapped by mistake.
- **Alarms come first:** an alarm, timer, intercom or the voice assistant closes the quick panel, settings and tour, so Snooze/Stop is never covered. The mini player stays away from prompts and the tour.
- **Fixes:** the SmartTube row in settings now shows *Installing…* and refreshes when done; the screen can't stay black after a crash or update during *Screen off*; Home Assistant's token instructions said "swipe up" (it's down from the top).
- **Backup:** only a read that passes the check (every partition at its GPT size, the second read identical) becomes the backup; a broken one is kept as `….failed` with advice. The whole-chip read at the end (it crashed every time) is gone, and mtkclient's false "Failed to dump" errors are hidden on screen.
- **More than one clock:** `clockrom.sh` tells clocks apart by their backup. A second clock gets its own rehearsal and the first-flash choice (before, a Mac that had flashed one clock treated every clock as an update); a build made from another clock's backup isn't flashed; the backup check only compares reads of the same clock.
- **Windows:** `clockrom.sh` runs in WSL 2 (untested; see docs/WINDOWS.md) and says so instead of refusing.
- Home Assistant: *Touch sounds* switch; media control options match the clock's wording.
- Home Assistant wake-up light: a light that is already brighter isn't dimmed to 1 % at the start; a light you dim or switch off during the fade is left alone; one light that doesn't respond no longer stops the others.

## 1.1.2 (2026-11-27)
- The clock's apps carry the release version again (1.1.1 shipped them as 1.1.0, so Home Assistant kept offering an update). They update over Wi-Fi; nothing else changes.

## 1.1.1 (2026-11-27)
- The Kiosk Clock integration has its own icon in Home Assistant (2026.3+).
- Changelog, issue templates, contributing guide; the TODO list cleaned up.
- No changes on the clock.

## 1.1.0 (2026-11-25) — flash
- Phone volume over Bluetooth reacts in about half a second (the normal Bluetooth audio delay) instead of up to ~10 s: no more "absolute volume" handshake. The phone sets its own loudness, like most Bluetooth speakers.
- When a phone connects, the clock's own volume goes up to at least 70 % instead of starting near silent.
- The volume bar shows for every volume change (Home Assistant, Music Assistant, other apps), not only the clock's buttons.

## 1.0.3 (2026-11-25)
- Settings you change stay changed: a re-run of the setup after an update only fills in settings you never set (a chosen mute-indicator style used to reset to *dot*).
- Mini player: a swipe hides it until that music stops; *Pop-up player: On/Off* in the full player.

## 1.0.2 (2026-11-25) — flash
- Bluetooth speaker: the phone's track info (title, artist, position) reaches the clock's media controls, and play/pause/skip on the clock control the phone (AVRCP Controller instead of Target).
- Clearer instructions when a flash finds the clock still in download mode.

## 1.0.1 (2026-11-25)
- Updates work on the clock: Android 10 reported downloaded APKs as "unexpected signers", so the updaters rejected everything. Clocks on 1.0.0 need this one update by hand.

## 1.0.0 (2026-11-25) — flash
- **Home Assistant integration** (HACS): found automatically, paired by tapping *Allow* on the clock; dock light, dock/phone/mic sensors, settings, tap and button events, device triggers, diagnostics, an update entity for the clock's apps.
- **Gestures:** hold Vol + / Vol −, tap and double tap on top, each set to an action; separate taps while an alarm or timer rings (snooze / stop, works offline); adjustable double-tap speed.
- **Wake-up light:** the dock light and Home Assistant lights fade in before an alarm.
- **Media controls** for anything that plays, a **Bluetooth speaker** tile, the **SmartTube** extra (YouTube without Google services).
- **Updates over Wi-Fi** for the ROM's apps; ClockCore keeps the microphone fix in its own small app.
- First-boot tour, troubleshooting guide, FAQ, example dashboards, gesture blueprint.
- Unused stock apps disabled or removed (Cast, Assistant, Lenovo MDM and updaters, test apps).
