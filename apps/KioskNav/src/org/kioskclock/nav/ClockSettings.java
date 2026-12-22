package org.kioskclock.nav;

import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The ROM's own settings (quick panel → Clock). Every setting shows its control on its own row,
 * nothing to open first: up to four choices are a segmented control (one tap changes it), longer
 * lists show the current value and open a picker. Actions are plain rows; anything with
 * consequences (restart) or a lot to show (token, QR code) opens a small dialog.
 * Same keys as Home Assistant's selects (ClockBridge HTTP API) and adb; every change applies
 * live, and changes made elsewhere show here at once.
 * Drawn as a full-screen accessibility overlay, not an Activity: Kiosk Satellite brings itself back
 * to the front within seconds and would cover an Activity. Closes with the back arrow, the nav bar's
 * Back / Home, after 2 minutes untouched, or when an alarm rings (NavService.yieldScreen).
 * Writes Settings.Global, which needs WRITE_SECURE_SETTINGS (granted to KioskNav by ClockBridge at boot).
 */
final class ClockSettings {
    private static final String[][] STYLE = {{"dot", "Dot"}, {"dot_quiet", "Dot, no message"}, {"google", "Badge"},
            {"pill", "Pill"}, {"edge", "Edge line"}, {"banner", "Message only"}, {"hidden", "Hidden"}};
    private static final String[][] COLOR = {{"#D93025", "Red"}, {"#F29900", "Amber"}, {"#FFFFFF", "White"},
            {"#66FFFFFF", "Dim"}};
    private static final String[][] SIZE = {{"10", "Small"}, {null, "Normal"}, {"22", "Large"}};
    private static final String[][] ALARM_TAP = {{"alarm_snooze", "Snooze"}, {"alarm_stop", "Stop"}, {"none", "Nothing"}};
    private static final String[][] MEDIA = {{null, "Automatic"}, {"manual", "From the bar"}, {"off", "Off"}};
    private static final String[][] TAP_SPEED = {{"300", "Fast"}, {null, "Normal"}, {"700", "Relaxed"}};
    private static final String[][] WAKE = {{null, "Off"}, {"dock", "Dock light"}, {"ha", "Lamps"}, {"both", "Both"}};
    private static final String[][] WAKE_MIN = {{"10", "10 min"}, {null, "20 min"}, {"30", "30 min"}, {"45", "45 min"}};
    private static final String[][] WAKE_MAX = {{"3", "Low"}, {"6", "Medium"}, {null, "Full"}};
    private static final String[][] SOUNDS = {{null, "On"}, {"0", "Off"}};
    static final String[][] HOLD_OPTIONS = {{"voice", "Voice assistant"}, {"play_pause", "Play / pause"},
            {"mute", "Mute speaker"}, {"dock_light", "Dock light"}, {"night_light", "Night light"},
            {"screen_off", "Screen off"}, {"screen_toggle", "Screen on / off"}, {"alarm_snooze", "Snooze alarm"},
            {"alarm_stop", "Stop alarm"}, {"ha_event", "Home Assistant only"}, {"none", "Nothing"}};

    /** The on-screen name of a setting's value. */
    static String label(String[][] options, String value) {
        for (String[] o : options) if (o[0] != null && o[0].equalsIgnoreCase(value)) return o[1];
        return value == null ? "" : value;
    }

    private static final long IDLE_MS = 120_000;
    /** Up to this many choices: a segmented control on the row; more: a picker. */
    private static final int SEGMENTS_MAX = 4;
    private static final int SEGMENT_H = 52;
    private static final String SMARTTUBE = "org.smarttube.stable", EXTRA_STATE = "kioskclock_extra_smarttube";

    private final NavService svc;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable idle = this::hide;
    private Overlay overlay;
    private Root root;
    private LinearLayout list;
    private boolean wide;
    private View dialog;
    private final List<ContentObserver> observers = new ArrayList<>();
    private Setting micColor, micSize, wakeMinutes, wakeMax;

    ClockSettings(NavService svc) { this.svc = svc; this.wm = svc.getSystemService(WindowManager.class); }

    boolean isShown() { return overlay != null && overlay.isShown(); }

    void show() {
        if (isShown()) return;
        if (overlay != null) overlay.remove();
        root = new Root(this);
        root.setBackgroundColor(Ui.BG);
        // Name and control side by side on the clock's wide screen; stacked if it's ever narrow.
        wide = svc.getResources().getDisplayMetrics().widthPixels >= 640;

        ScrollView scroll = new ScrollView(svc);
        list = new LinearLayout(svc);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(28, 0, 28, 40);
        scroll.addView(list);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        sp.topMargin = 68;
        root.addView(scroll, sp);

        LinearLayout header = new LinearLayout(svc);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.BG);
        header.setElevation(4);
        ImageView back = Ui.iconButton(svc, Icon.ARROW_BACK, Ui.TEXT, 30, v -> hide());
        back.setContentDescription("Close");
        header.addView(back, new LinearLayout.LayoutParams(68, 68));
        TextView title = Ui.text(svc, "Clock settings", 22, Ui.TEXT);
        title.setPadding(8, 0, 0, 0);
        header.addView(title);
        root.addView(header, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 68));

        dialog = null;
        build();
        overlay = new Overlay(wm, root, Ui.overlay(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.NOT_FOCUSABLE, Gravity.TOP)).slide(0, 40).timing(220, 160).onRemoved(this::cleanUp);
        overlay.show();
        svc.modalChanged();
        svc.raiseStrips();
        touched();
    }

    void hide() {
        handler.removeCallbacks(idle);
        if (overlay != null) overlay.hide();
    }

    /** Nav bar Back: close an open picker or dialog first, then the screen. */
    void back() {
        if (dialog != null) closeDialog(); else hide();
    }

    void touched() {
        handler.removeCallbacks(idle);
        handler.postDelayed(idle, IDLE_MS);
    }

    private void cleanUp() {
        svc.modalChanged();
        for (ContentObserver o : observers) svc.getContentResolver().unregisterContentObserver(o);
        observers.clear();
        dialog = null;
    }

    // ---- content ------------------------------------------------------------------------------

    private void build() {
        group("Microphone");
        choice("kioskclock_mic_indicator", "Mute indicator", STYLE, "dot", "Shows while the mic switch is on mute");
        micColor = choice("kioskclock_mic_color", "Colour", COLOR, "#D93025", null);
        micSize = choice("kioskclock_mic_size", "Size", SIZE, null, null);
        showMicDetails();

        group("Buttons and taps");
        choice("kioskclock_hold_volume_up", "Hold Vol +", HOLD_OPTIONS, "voice", null);
        choice("kioskclock_hold_volume_down", "Hold Vol −", HOLD_OPTIONS, "dock_light", null);
        choice("kioskclock_tap_single", "Tap on top", HOLD_OPTIONS, "none", "A firm tap on the top of the clock");
        choice("kioskclock_tap_double", "Double tap on top", HOLD_OPTIONS, "none", null);
        choice("kioskclock_alarm_tap_single", "Tap while ringing", ALARM_TAP, "alarm_snooze", "A timer stops instead of snoozing");
        choice("kioskclock_alarm_tap_double", "Double tap while ringing", ALARM_TAP, "alarm_stop", null);
        choice("kioskclock_double_tap_ms", "Double-tap speed", TAP_SPEED, null, "Relaxed: easier, but single taps react later");

        group("Media");
        choice(MediaUi.SETTING, "Pop-up player", MEDIA, null, "Small player at the bottom while music plays");

        group("Wake-up light");
        choice("kioskclock_wake_light", "Before an alarm", WAKE, null, "Pick the lamps in Home Assistant");
        wakeMinutes = choice("kioskclock_wake_minutes", "Fade length", WAKE_MIN, null, null);
        wakeMax = choice("kioskclock_wake_max", "Dock light up to", WAKE_MAX, null, null);
        showWakeDetails();

        group("Extras");
        smartTube();

        group("Home Assistant");
        homeAssistant();

        group("System");
        choice(Sound.SETTING, "Touch sounds", SOUNDS, null, null);
        action("Show the tour", null, () -> { hide(); svc.showTour(); });
        action("Android settings", "Wi-Fi, date and time, apps", () -> {
            hide();
            try { svc.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (RuntimeException ignored) { }
        });
        action("Restart the clock", null, this::confirmRestart);
        info("Version", "KioskNav " + version(svc.getPackageName()) + " · ClockBridge " + version(QuickPanel.BRIDGE));
    }

    /** Colour and size mean nothing while the indicator is hidden. */
    private void showMicDetails() {
        boolean on = !"hidden".equals(get("kioskclock_mic_indicator"));
        if (micColor != null) micColor.view.setVisibility(on ? View.VISIBLE : View.GONE);
        if (micSize != null) micSize.view.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void showWakeDetails() {
        String w = get("kioskclock_wake_light");
        boolean on = w != null && !"off".equals(w);
        boolean dock = "dock".equals(w) || "both".equals(w);
        if (wakeMinutes != null) wakeMinutes.view.setVisibility(on ? View.VISIBLE : View.GONE);
        if (wakeMax != null) wakeMax.view.setVisibility(dock ? View.VISIBLE : View.GONE);
    }

    private void group(String name) {
        TextView t = Ui.text(svc, name.toUpperCase(java.util.Locale.ROOT), 13, Ui.ACCENT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, 26, 0, 4);
        list.addView(t);
    }

    /** A row: name (and a short hint) on the left, its control on the right (or below on a narrow screen). */
    private LinearLayout row(String title, String hint, View control, float controlWeight) {
        LinearLayout r = new LinearLayout(svc);
        r.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        r.setGravity(wide ? Gravity.CENTER_VERTICAL : Gravity.START);
        r.setPadding(0, 10, 0, 10);
        r.setMinimumHeight(76);
        LinearLayout texts = new LinearLayout(svc);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(svc, title, 17, Ui.TEXT));
        if (hint != null) {
            TextView h = Ui.text(svc, hint, 13, Ui.TEXT_FAINT);
            h.setPadding(0, 2, 12, 0);
            texts.addView(h);
        }
        if (wide) {
            r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f - controlWeight));
            if (control != null) r.addView(control, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, controlWeight));
        } else {
            r.addView(texts);
            if (control != null) {
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cp.topMargin = 8;
                r.addView(control, cp);
            }
        }
        list.addView(r);
        return r;
    }

    /** A setting with fixed choices: segmented control, or the current value opening a picker. */
    private Setting choice(String key, String title, String[][] options, String def, String hint) {
        Setting s = new Setting(this, key, options, def, title);
        s.view = row(title, hint, s.control, options.length <= SEGMENTS_MAX ? 0.58f : 0.45f);
        s.paint();
        ContentObserver o = new Watch(this, s);
        svc.getContentResolver().registerContentObserver(Settings.Global.getUriFor(key), false, o);
        observers.add(o);
        return s;
    }

    private void action(String title, String hint, Runnable run) {
        ImageView chevron = new ImageView(svc);
        chevron.setImageDrawable(new Icon(Icon.CHEVRON, Ui.TEXT_FAINT, 24));
        chevron.setScaleType(ImageView.ScaleType.FIT_END);
        LinearLayout r = row(title, hint, wide ? chevron : null, 0.15f);
        r.setBackground(Ui.ripple(Ui.round(0x00000000, 16), 16));
        r.setOnClickListener(v -> { Sound.tick(svc); touched(); run.run(); });
    }

    private void info(String title, String value) {
        TextView v = Ui.text(svc, value, 15, Ui.TEXT_DIM);
        v.setGravity(wide ? Gravity.END : Gravity.START);
        row(title, null, v, 0.6f);
    }

    private TextView pillButton(String text, boolean primary, View.OnClickListener click) {
        TextView b = Ui.button(svc, text, primary, click);
        b.setSingleLine(true);
        return b;
    }

    // ---- dialogs (inside this screen, so the strips and alarms still behave) --------------------

    /** A card over the settings with a dimmed background; a tap outside or Back closes it. */
    private LinearLayout openDialog(String title) {
        closeDialog();
        FrameLayout scrim = new FrameLayout(svc);
        scrim.setBackgroundColor(Ui.SCRIM);
        scrim.setOnClickListener(v -> closeDialog());
        LinearLayout card = new LinearLayout(svc);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(32, 26, 32, 22);
        card.setBackground(Ui.round(0xFF2A2B2E, 28));
        card.setClickable(true);   // taps on the card don't close it
        TextView t = Ui.text(svc, title, 20, Ui.TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, 12);
        card.addView(t);
        int w = Math.min(600, svc.getResources().getDisplayMetrics().widthPixels - 48);
        scrim.addView(card, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        scrim.setElevation(20);   // above the header (which has elevation), not under it
        root.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        scrim.animate().alpha(1f).setDuration(160).start();
        card.animate().scaleX(1f).scaleY(1f).setDuration(200).start();
        dialog = scrim;
        return card;
    }

    private void closeDialog() {
        View d = dialog;
        if (d == null) return;
        dialog = null;
        d.animate().alpha(0f).setDuration(130).withEndAction(() -> { if (root != null) root.removeView(d); }).start();
    }

    private LinearLayout dialogButtons(LinearLayout card) {
        LinearLayout b = new LinearLayout(svc);
        b.setGravity(Gravity.END);
        b.setPadding(0, 18, 0, 0);
        card.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private static LinearLayout.LayoutParams gap() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(12, 0, 0, 0);
        return p;
    }

    /** Picker for a long list: one choice per line, the current one marked; picking closes it. */
    void openPicker(Setting s) {
        LinearLayout card = openDialog(s.title);
        LinearLayout items = new LinearLayout(svc);
        items.setOrientation(LinearLayout.VERTICAL);
        String cur = s.current();
        for (String[] o : s.options) {
            boolean sel = s.selected(o, cur);
            LinearLayout line = new LinearLayout(svc);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(16, 0, 12, 0);
            line.setMinimumHeight(56);
            line.setBackground(Ui.ripple(Ui.round(sel ? 0xFF394457 : 0x00000000, 14), 14));
            TextView t = Ui.text(svc, o[1], 17, sel ? Ui.ACCENT : Ui.TEXT);
            if (sel) t.setTypeface(Typeface.DEFAULT_BOLD);
            line.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            ImageView check = new ImageView(svc);
            if (sel) check.setImageDrawable(new Icon(Icon.CHECK, Ui.ACCENT, 24));
            line.addView(check, new LinearLayout.LayoutParams(32, 32));
            line.setOnClickListener(v -> {
                if (s.pick(o[0])) handler.postDelayed(this::closeDialog, 160);   // the check lands first
            });
            items.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        ScrollView sv = new ScrollView(svc);
        sv.addView(items);
        int maxH = svc.getResources().getDisplayMetrics().heightPixels - 170;   // title + padding still fit
        card.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.min(maxH, s.options.length * 56)));
    }

    private void confirmRestart() {
        LinearLayout card = openDialog("Restart the clock?");
        card.addView(Ui.text(svc, "It's back in about a minute. Alarms still ring after that.", 15, Ui.TEXT_DIM));
        LinearLayout b = dialogButtons(card);
        b.addView(pillButton("Cancel", false, v -> closeDialog()));
        TextView go = pillButton("Restart", true, v -> {
            if (!Ui.installed(svc, QuickPanel.BRIDGE)) { closeDialog(); new Snackbar(svc).show(Ui.NO_BRIDGE); return; }
            hide();
            svc.sendBroadcast(new Intent(QuickPanel.CONTROL).setPackage(QuickPanel.BRIDGE).putExtra("cmd", "reboot"),
                    "org.kioskclock.permission.CONTROL");
        });
        go.setBackground(Ui.ripple(Ui.round(Ui.DANGER, 60), 60));
        b.addView(go, gap());
    }

    // ---- Extras -------------------------------------------------------------------------------

    private TextView tubeState;
    private LinearLayout tubeButton;

    private void smartTube() {
        tubeButton = new LinearLayout(svc);
        tubeButton.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout r = row("SmartTube", "YouTube for the clock; cast to it from the YouTube app", tubeButton, 0.42f);
        tubeState = Ui.text(svc, "", 13, Ui.TEXT_DIM);
        ((LinearLayout) r.getChildAt(0)).addView(tubeState);
        paintTube();
        ContentObserver o = new Watch(this, null);
        svc.getContentResolver().registerContentObserver(Settings.Global.getUriFor(EXTRA_STATE), false, o);
        observers.add(o);
    }

    void paintTube() {
        if (tubeButton == null) return;
        String state = get(EXTRA_STATE);
        boolean installed = Ui.installed(svc, SMARTTUBE);
        boolean busy = !installed && state != null && state.startsWith("installing");
        boolean failed = !installed && state != null && state.startsWith("failed");
        tubeState.setText(installed ? "Installed" : busy ? "Installing… (about 25 MB)"
                : failed ? "Didn't install: " + state.substring(Math.min(state.length(), 8)).trim() : "Not installed");
        tubeState.setTextColor(failed ? Ui.DANGER : Ui.TEXT_DIM);
        tubeState.setMaxLines(2);
        tubeState.setEllipsize(TextUtils.TruncateAt.END);
        tubeButton.removeAllViews();
        if (installed) {
            tubeButton.addView(pillButton("Open", true, v -> {
                android.content.pm.PackageManager pm = svc.getPackageManager();
                Intent i = pm.getLeanbackLaunchIntentForPackage(SMARTTUBE);
                if (i == null) i = pm.getLaunchIntentForPackage(SMARTTUBE);
                if (i == null) return;
                hide();
                svc.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }));
        } else if (!busy) {
            tubeButton.addView(pillButton(failed ? "Try again" : "Install", true, v -> {
                if (!Ui.installed(svc, QuickPanel.BRIDGE)) { new Snackbar(svc).show(Ui.NO_BRIDGE); return; }
                if (Onboarding.ipAddress(svc) == null) { new Snackbar(svc).show(Icon.WIFI_OFF, "Connect the clock to Wi-Fi first"); return; }
                svc.sendBroadcast(new Intent(QuickPanel.CONTROL).setPackage(QuickPanel.BRIDGE)
                        .putExtra("cmd", "extra_install").putExtra("id", "smarttube"), "org.kioskclock.permission.CONTROL");
                set(EXTRA_STATE, "installing");
                paintTube();
            }));
        }
    }

    // ---- Home Assistant -----------------------------------------------------------------------

    private void homeAssistant() {
        String ip = Onboarding.ipAddress(svc);
        info("Clock address", ip == null ? "Not on Wi-Fi" : ip + " · port 8765");
        action("Set up Kiosk Satellite", ip == null ? "Connect to Wi-Fi first" : "QR code for your phone", () -> {
            String now = Onboarding.ipAddress(svc);
            if (now == null) { new Snackbar(svc).show(Icon.WIFI_OFF, "Connect the clock to Wi-Fi first"); return; }
            showQr("http://" + now + ":2324");
        });
        action("API token", "Only to add the clock by hand", this::showToken);
    }

    private void showQr(String url) {
        LinearLayout card = openDialog("Set up Kiosk Satellite");
        LinearLayout r = new LinearLayout(svc);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(new QrView(svc, url, 220));
        TextView t = Ui.text(svc, "Scan with your phone. Kiosk Satellite's setup opens: connect it to Home Assistant there.\n\n" + url,
                15, Ui.TEXT_DIM);
        t.setPadding(24, 0, 0, 0);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(r);
        dialogButtons(card).addView(pillButton("Done", true, v -> closeDialog()));
    }

    private void showToken() {
        LinearLayout card = openDialog("API token");
        card.addView(Ui.text(svc, "Home Assistant normally pairs by itself (tap Allow when it asks). Spaces don't matter.",
                14, Ui.TEXT_DIM));
        TextView shown = Ui.text(svc, "…", 22, Ui.TEXT);
        shown.setTypeface(Typeface.MONOSPACE);
        shown.setPadding(0, 16, 0, 0);
        card.addView(shown);
        dialogButtons(card).addView(pillButton("Done", true, v -> closeDialog()));
        Intent i = new Intent(QuickPanel.CONTROL).setPackage(QuickPanel.BRIDGE).putExtra("cmd", "token");
        svc.sendOrderedBroadcast(i, "org.kioskclock.permission.CONTROL", new TokenResult(shown), null, 0, null, null);
    }

    /** Groups of four for reading off the screen; the HA integration ignores the spaces. */
    static String group4(String t) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i += 4) {
            if (i > 0) sb.append(i % 16 == 0 ? '\n' : ' ');
            sb.append(t, i, Math.min(t.length(), i + 4));
        }
        return sb.toString();
    }

    private static final class TokenResult extends android.content.BroadcastReceiver {
        private final TextView into;
        TokenResult(TextView into) { this.into = into; }
        @Override
        public void onReceive(Context c, Intent i) {
            String t = getResultData();
            boolean none = t == null || t.isEmpty();
            into.setText(none ? "The clock service didn't answer. Restart the clock and try again." : group4(t));
            into.setTypeface(none ? Typeface.DEFAULT : Typeface.MONOSPACE);
            into.setTextSize(none ? 15 : 22);
        }
    }

    // ---- helpers ------------------------------------------------------------------------------

    private String get(String key) { return Settings.Global.getString(svc.getContentResolver(), key); }

    private boolean set(String key, String value) {
        try {
            Settings.Global.putString(svc.getContentResolver(), key, value);
            return true;
        } catch (SecurityException e) {
            new Snackbar(svc).show("Can't change settings yet. Restart the clock once.");
            return false;
        }
    }

    private String version(String pkg) {
        try { return svc.getPackageManager().getPackageInfo(pkg, 0).versionName; }
        catch (Exception e) { return "not installed"; }
    }

    /** One choice setting and its control (segments, or a value button that opens the picker). */
    private static final class Setting {
        final ClockSettings owner;
        final String key, def, title;
        final String[][] options;
        final LinearLayout control;
        final boolean segmented;
        View view;

        Setting(ClockSettings owner, String key, String[][] options, String def, String title) {
            this.owner = owner;
            this.key = key;
            this.options = options;
            this.def = def;
            this.title = title;
            segmented = options.length <= SEGMENTS_MAX;
            control = new LinearLayout(owner.svc);
            control.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        }

        String current() {
            String cur = Settings.Global.getString(owner.svc.getContentResolver(), key);
            return cur == null ? def : cur;
        }

        boolean selected(String[] o, String cur) {
            return o[0] == null ? cur == null || cur.isEmpty() : o[0].equalsIgnoreCase(cur == null ? "" : cur);
        }

        String currentLabel() {
            String cur = current();
            for (String[] o : options) if (selected(o, cur)) return o[1];
            return cur == null ? options[0][1] : cur;
        }

        void paint() {
            control.removeAllViews();
            String cur = current();
            Context c = owner.svc;
            if (segmented) {
                // All choices visible, equal widths; one tap changes it.
                LinearLayout seg = new LinearLayout(c);
                seg.setPadding(4, 4, 4, 4);
                seg.setBackground(Ui.round(Ui.SURFACE, 30));
                for (String[] o : options) {
                    boolean sel = selected(o, cur);
                    TextView t = Ui.text(c, o[1], 15, sel ? Ui.ON_ACCENT : Ui.TEXT);
                    t.setGravity(Gravity.CENTER);
                    t.setPadding(6, 0, 6, 0);
                    t.setMaxLines(2);
                    if (sel) t.setTypeface(Typeface.DEFAULT_BOLD);
                    t.setBackground(Ui.ripple(Ui.round(sel ? Ui.ACCENT : 0x00000000, 26), 26));
                    t.setContentDescription(title + ": " + o[1] + (sel ? ", selected" : ""));
                    t.setOnClickListener(v -> pick(o[0]));
                    seg.addView(t, new LinearLayout.LayoutParams(0, SEGMENT_H, 1f));   // fixed height: auto-size needs bounds
                }
                control.addView(seg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                seg.addOnLayoutChangeListener((v, l, t0, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) fit(seg); });
            } else {
                // The current value; tap to pick another.
                LinearLayout b = new LinearLayout(c);
                b.setGravity(Gravity.CENTER_VERTICAL);
                b.setPadding(22, 0, 14, 0);
                b.setMinimumHeight(52);
                b.setBackground(Ui.ripple(Ui.round(Ui.SURFACE, 26), 26));
                TextView t = Ui.text(c, currentLabel(), 15, Ui.TEXT);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                b.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                ImageView arrow = new ImageView(c);
                arrow.setImageDrawable(new Icon(Icon.CHEVRON_DOWN, Ui.TEXT_DIM, 22));
                b.addView(arrow, new LinearLayout.LayoutParams(30, 30));
                b.setContentDescription(title + ": " + currentLabel());
                b.setOnClickListener(v -> { Sound.tick(c); owner.touched(); owner.openPicker(this); });
                Ui.give(b);
                control.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }

        /** One text size for every segment: the largest (15 sp down to 11) at which all labels fit on one line. */
        private static void fit(LinearLayout seg) {
            float sp = 15;
            for (; sp > 11; sp -= 0.5f) {
                boolean all = true;
                for (int i = 0; i < seg.getChildCount() && all; i++) {
                    TextView t = (TextView) seg.getChildAt(i);
                    android.text.TextPaint p = new android.text.TextPaint(t.getPaint());
                    p.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp,
                            t.getResources().getDisplayMetrics()));
                    all = p.measureText(t.getText().toString()) <= t.getWidth() - t.getPaddingLeft() - t.getPaddingRight();
                }
                if (all) break;
            }
            final float size = sp;
            seg.post(() -> { for (int i = 0; i < seg.getChildCount(); i++) ((TextView) seg.getChildAt(i)).setTextSize(size); });
        }

        boolean pick(String value) {
            owner.touched();
            if (!owner.set(key, value)) return false;
            Sound.tick(owner.svc);
            changed();
            return true;
        }

        void changed() {
            paint();
            if ("kioskclock_wake_light".equals(key)) owner.showWakeDetails();
            if ("kioskclock_mic_indicator".equals(key)) owner.showMicDetails();
        }
    }

    private static final class Watch extends ContentObserver {
        private final ClockSettings owner;
        private final Setting setting;
        Watch(ClockSettings owner, Setting setting) { super(owner.handler); this.owner = owner; this.setting = setting; }
        @Override public void onChange(boolean self) { if (setting != null) setting.changed(); else owner.paintTube(); }
    }

    /** Root that notices every touch (keeps the screen open while someone is using it). */
    private static final class Root extends FrameLayout {
        private final ClockSettings owner;
        Root(ClockSettings owner) { super(owner.svc); this.owner = owner; }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { owner.touched(); return super.dispatchTouchEvent(e); }
    }
}
