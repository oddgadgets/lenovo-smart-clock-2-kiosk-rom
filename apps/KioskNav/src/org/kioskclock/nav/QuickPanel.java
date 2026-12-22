package org.kioskclock.nav;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.IntConsumer;

/**
 * Swipe-down quick panel (this firmware has no SystemUI quick settings):
 *   brightness (+ Auto), speaker volume, dock light (only while docked) as pill sliders;
 *   tiles Wi-Fi · Bluetooth · Night light · Screen off · Clock (the ROM's settings);
 *   a "Microphone off" line while the mic switch mutes.
 * Closes on a tap outside, a swipe up on it, or after 12 s untouched. No hidden long-press actions:
 * restarting and Android Settings live in Clock settings → System, behind a confirmation.
 * Privileged actions go to ClockBridge via org.kioskclock.bridge.CONTROL (signature permission).
 */
final class QuickPanel {
    private static final int WIDTH = 760;
    private static final long AUTO_HIDE_MS = 12_000;
    static final String CONTROL = "org.kioskclock.bridge.CONTROL";
    static final String BRIDGE = "org.kioskclock.bridge";

    private final NavService svc;
    final ClockSettings settings;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hide = this::hide;
    private final LinearLayout root;
    private final Overlay overlay;
    private SeekBar brightness, volume, light;
    private TextView auto, status;
    private View lightRow;
    private Tile wifi, bt, night, off, clock;
    private Snackbar snackbar;
    private float downY = Float.NaN;

    QuickPanel(NavService svc) {
        this.svc = svc;
        this.settings = new ClockSettings(svc);
        root = new PanelRoot(svc);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 18, 24, 10);
        root.setBackground(Ui.round(Ui.PANEL, 0, 0, 32, 32));
        root.setOnTouchListener(this::onPanelTouch);
        build();
        overlay = new Overlay(svc.getSystemService(android.view.WindowManager.class), root,
                Ui.overlay(WIDTH, ViewGroup.LayoutParams.WRAP_CONTENT, Ui.NOT_FOCUSABLE | Ui.WATCH_OUTSIDE,
                        Gravity.TOP | Gravity.CENTER_HORIZONTAL)).slide(0, -60).timing(220, 160);
    }

    /** Outside tap closes; a swipe up on the panel closes; any touch keeps it open. */
    private boolean onPanelTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_OUTSIDE: hide(); return true;
            case MotionEvent.ACTION_DOWN: downY = e.getRawY(); restartTimer(); return true;
            case MotionEvent.ACTION_MOVE:
                if (Float.isNaN(downY)) downY = ((PanelRoot) root).startY();
                float dy = e.getRawY() - downY;
                if (dy < 0) root.setTranslationY(dy);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean close = !Float.isNaN(downY) && e.getRawY() - downY < -50;
                downY = Float.NaN;
                if (close) hide();
                else root.animate().translationY(0).setDuration(150).start();
                return true;
            default: return false;
        }
    }

    private void build() {
        // Brightness + Auto
        LinearLayout r1 = row();
        brightness = Slider.create(svc, Icon.SUN, BrightnessActivity.MAX - BrightnessActivity.MIN);
        brightness.setContentDescription("Brightness");
        brightness.setOnSeekBarChangeListener(new Seek(this, p -> { if (!isAuto()) putBrightness(p); },
                p -> { if (isAuto()) putBrightness(p); }));
        r1.addView(brightness, grow());
        auto = Ui.text(svc, "Auto", 16, Ui.TEXT);
        auto.setGravity(Gravity.CENTER);
        auto.setContentDescription("Automatic brightness");
        auto.setOnClickListener(v -> {
            boolean on = !isAuto();
            Settings.System.putInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    on ? Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC : Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Sound.toggle(svc, on);
            refresh();
            restartTimer();
        });
        Ui.give(auto);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(104, Slider.HEIGHT);
        ap.setMargins(12, 0, 0, 0);
        r1.addView(auto, ap);
        root.addView(r1);

        // Speaker volume: the same beep as the volume buttons when you let go
        LinearLayout r2 = row();
        AudioManager am = svc.getSystemService(AudioManager.class);
        volume = Slider.create(svc, Icon.VOLUME, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volume.setContentDescription("Volume");
        volume.setOnSeekBarChangeListener(new Seek(this, p -> {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0);
            Slider.icon(volume, p == 0 ? Icon.VOLUME_OFF : Icon.VOLUME);
        }, p -> beep()));
        r2.addView(volume, grow());
        root.addView(r2);

        // Dock light (only while the clock sits on its dock)
        LinearLayout r3 = row();
        light = Slider.create(svc, Icon.LIGHT, 10);
        light.setContentDescription("Dock light");
        light.setOnSeekBarChangeListener(new Seek(this, p -> { },
                p -> control(new Intent(CONTROL).putExtra("cmd", "light").putExtra("level", p))));
        r3.addView(light, grow());
        lightRow = r3;
        lightRow.setVisibility(View.GONE);
        root.addView(r3);

        // Tiles
        LinearLayout r4 = new LinearLayout(svc);
        r4.setPadding(0, 6, 0, 0);
        wifi = new Tile(this, "Wi-Fi", v -> openSettings(Settings.ACTION_WIFI_SETTINGS));
        bt = new Tile(this, "Bluetooth", v -> pairMode());
        night = new Tile(this, "Night light", v -> {
            boolean on = !isNight();
            if (!control(new Intent(CONTROL).putExtra("cmd", "night").putExtra("on", on))) return;
            Sound.toggle(svc, on);
            night.paint(Icon.MOON, on ? "On" : "Off", on);   // shown at once, confirmed by the refresh
            handler.postDelayed(this::refresh, 500);
        });
        off = new Tile(this, "Screen off", v -> { hide(); svc.blackout(); });
        clock = new Tile(this, "Clock", v -> { hide(); settings.show(); });
        for (Tile t : new Tile[]{wifi, bt, night, off, clock}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 124, 1f);
            lp.setMargins(5, 0, 5, 0);
            r4.addView(t.view, lp);
        }
        root.addView(r4);

        status = Ui.text(svc, "  Microphone off", 14, Ui.DANGER);
        status.setCompoundDrawablesRelativeWithIntrinsicBounds(new Icon(Icon.MIC_OFF, Ui.DANGER, 22), null, null, null);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(10, 12, 10, 2);
        status.setVisibility(View.GONE);
        root.addView(status);

        // Handle: says "this pulls back up"
        View handle = new View(svc);
        handle.setBackground(Ui.round(Ui.SURFACE_HI, 4));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(56, 6);
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.setMargins(0, 12, 0, 0);
        root.addView(handle, hp);
    }

    // ---- show / hide --------------------------------------------------------------------------

    boolean isShown() { return overlay.isShown(); }

    void show() {
        refresh();
        svc.sendBroadcast(new Intent(CONTROL).putExtra("cmd", "query").setPackage(BRIDGE), "org.kioskclock.permission.CONTROL");   // silent: no ClockBridge just means no dock state
        root.setTranslationY(0);
        overlay.show();
        restartTimer();
    }

    void hide() {
        handler.removeCallbacks(hide);
        overlay.hide();
    }

    /** Gone at once (screen off, alarm, service ending). */
    void dismiss() {
        handler.removeCallbacks(hide);
        overlay.remove();
    }

    void restartTimer() {
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, AUTO_HIDE_MS);
    }

    /** Hardware mic switch (null = unknown): a line in the panel while it mutes. */
    void onMic(Boolean muted) {
        status.setVisibility(Boolean.TRUE.equals(muted) ? View.VISIBLE : View.GONE);
    }

    /** ClockBridge's org.kioskclock.bridge.DOCK_STATE broadcast. */
    void onDockState(boolean valid, int level) {
        lightRow.setVisibility(valid ? View.VISIBLE : View.GONE);
        if (valid && !light.isPressed()) light.setProgress(level);
    }

    // ---- state --------------------------------------------------------------------------------

    void refresh() {
        if (!brightness.isPressed()) brightness.setProgress(Math.max(0, Settings.System.getInt(svc.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS, 102) - BrightnessActivity.MIN));
        boolean a = isAuto();
        auto.setTextColor(a ? Ui.ON_ACCENT : Ui.TEXT);
        auto.setBackground(Ui.ripple(Ui.round(a ? Ui.ACCENT : Ui.SURFACE, Slider.HEIGHT / 2f), Slider.HEIGHT / 2f));
        Slider.dim(brightness, a);
        AudioManager am = svc.getSystemService(AudioManager.class);
        int vol = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (!volume.isPressed()) volume.setProgress(vol);
        Slider.icon(volume, vol == 0 || am.isStreamMute(AudioManager.STREAM_MUSIC) ? Icon.VOLUME_OFF : Icon.VOLUME);

        ConnectivityManager cm = svc.getSystemService(ConnectivityManager.class);
        NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
        boolean wifiUp = nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        boolean wifiOn = true;
        try { wifiOn = svc.getApplicationContext().getSystemService(android.net.wifi.WifiManager.class).isWifiEnabled(); }
        catch (RuntimeException ignored) { }
        wifi.paint(wifiUp ? Icon.WIFI : Icon.WIFI_OFF, wifiUp ? "Connected" : wifiOn ? "Not connected" : "Off", wifiUp);

        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        String btState = "Unavailable";
        boolean btOn = false;
        if (ad != null) try {
            int st = ad.getState();
            btOn = st == BluetoothAdapter.STATE_ON;
            boolean connected = btOn && (ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.A2DP) == BluetoothAdapter.STATE_CONNECTED
                    || ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET) == BluetoothAdapter.STATE_CONNECTED
                    || ad.getProfileConnectionState(11 /* A2DP_SINK */) == BluetoothAdapter.STATE_CONNECTED);
            boolean visible = btOn && ad.getScanMode() == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE;
            btState = st == BluetoothAdapter.STATE_TURNING_ON ? "Turning on…"
                    : st == BluetoothAdapter.STATE_TURNING_OFF ? "Turning off…"
                    : connected ? "Connected" : visible ? "Pairing…" : btOn ? "Tap to pair" : "Off";
        } catch (RuntimeException e) {
            btState = "Unavailable";
        }
        bt.paint(Icon.BLUETOOTH, btState, btOn);
        boolean nightOn = isNight();
        night.paint(Icon.MOON, nightOn ? "On" : "Off", nightOn);
        off.paint(Icon.POWER, "Tap to wake", false);
        clock.paint(Icon.GEAR, "Settings", false);
    }

    private boolean isAuto() {
        return Settings.System.getInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    }

    private boolean isNight() { return Settings.Secure.getInt(svc.getContentResolver(), "night_display_activated", 0) != 0; }

    private void putBrightness(int p) {
        Settings.System.putInt(svc.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, p + BrightnessActivity.MIN);
    }

    /** Android's own volume beep, at the new level (like the hardware buttons), unless music plays. */
    private void beep() {
        AudioManager am = svc.getSystemService(AudioManager.class);
        if (am.isMusicActive() || am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) return;
        try {
            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 60);
            handler.postDelayed(tg::release, 250);
        } catch (RuntimeException ignored) { }
    }

    private static final int VISIBLE_S = 120;
    private int pairTries;

    /** Bluetooth speaker: turn Bluetooth on if needed and become discoverable for 2 minutes. */
    private void pairMode() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) { snack("This clock has no Bluetooth"); return; }
        Sound.tick(svc);
        if (!a.isEnabled()) {
            a.enable();
            pairTries = 0;
            bt.paint(Icon.BLUETOOTH, "Turning on…", true);
            handler.postDelayed(this::pairWhenOn, 500);
        } else {
            makeVisible(a);
        }
        handler.postDelayed(this::refresh, 300);
    }

    private void pairWhenOn() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) return;
        if (a.getState() == BluetoothAdapter.STATE_ON) { makeVisible(a); return; }
        if (++pairTries < 20) handler.postDelayed(this::pairWhenOn, 500);
        else { snack("Bluetooth didn't turn on"); refresh(); }
    }

    private void makeVisible(BluetoothAdapter a) {
        boolean ok;
        try {   // privileged (BLUETOOTH_PRIVILEGED): no "make visible?" dialog
            ok = (Boolean) a.getClass().getMethod("setScanMode", int.class, int.class)
                    .invoke(a, BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE, VISIBLE_S);
        } catch (Exception e) {
            ok = false;
        }
        if (!ok) {   // fall back to Android's own confirmation dialog
            hide();
            svc.startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, VISIBLE_S).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        snack("On your phone, pick \"" + a.getName() + "\" (2 min)");
        handler.postDelayed(this::refresh, 300);
        handler.postDelayed(this::refresh, VISIBLE_S * 1000L + 500);
    }

    private void snack(String s) {
        if (snackbar == null) snackbar = new Snackbar(svc);
        snackbar.show(s);
    }

    /** Sends a command to ClockBridge; false (with a message) when it isn't installed. */
    private boolean control(Intent i) {
        restartTimer();
        if (!Ui.installed(svc, BRIDGE)) { snack(Ui.NO_BRIDGE); return false; }
        svc.sendBroadcast(i.setPackage(BRIDGE), "org.kioskclock.permission.CONTROL");
        return true;
    }

    /** Takes over a clear upward drag that starts on a tile or slider, so swipe-up-to-close works anywhere. */
    static final class PanelRoot extends LinearLayout {
        private final int slop;
        private float x0, y0;
        PanelRoot(Context c) { super(c); slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop() * 2; }
        float startY() { return y0; }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: x0 = e.getRawX(); y0 = e.getRawY(); return false;
                case MotionEvent.ACTION_MOVE:
                    float dy = e.getRawY() - y0, dx = Math.abs(e.getRawX() - x0);
                    return dy < -slop && -dy > dx * 1.5f;
                default: return false;
            }
        }
    }

    private void openSettings(String action) {
        hide();
        try {
            svc.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            snack("Android Settings isn't available");
        }
    }

    // ---- small view helpers -------------------------------------------------------------------

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(svc);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0, 6, 0, 6);
        return l;
    }

    private static LinearLayout.LayoutParams grow() {
        return new LinearLayout.LayoutParams(0, Slider.HEIGHT, 1f);
    }

    /** Android-style tile: icon, name and state; filled while on. Colour changes fade. */
    private static final class Tile {
        final LinearLayout view;
        private final android.widget.ImageView icon;
        private final TextView state;
        private final TextView name;
        private Boolean on;
        private int kind;

        Tile(QuickPanel panel, String label, View.OnClickListener click) {
            NavService c = panel.svc;
            view = new LinearLayout(c);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setGravity(Gravity.CENTER);
            view.setPadding(6, 8, 6, 8);
            icon = new android.widget.ImageView(c);
            view.addView(icon, new LinearLayout.LayoutParams(34, 34));
            name = Ui.text(c, label, 15, Ui.TEXT);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(0, 4, 0, 0);
            name.setGravity(Gravity.CENTER);
            view.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            state = Ui.text(c, "", 12, Ui.TEXT_DIM);
            state.setSingleLine(true);
            state.setEllipsize(TextUtils.TruncateAt.END);
            state.setGravity(Gravity.CENTER);
            view.addView(state, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            view.setContentDescription(label);
            view.setOnClickListener(v -> { click.onClick(v); panel.restartTimer(); });
            Ui.give(view);
        }

        void paint(int iconKind, String stateText, boolean isOn) {
            state.setText(stateText);
            view.setContentDescription(name.getText() + ", " + stateText);
            if (on != null && on == isOn && kind == iconKind) return;
            int fg = isOn ? Ui.ON_ACCENT : Ui.TEXT;
            icon.setImageDrawable(new Icon(iconKind, fg, 34));
            name.setTextColor(fg);
            state.setTextColor(isOn ? 0xFF3C4043 : Ui.TEXT_DIM);
            int from = on == null ? (isOn ? Ui.ACCENT : Ui.SURFACE) : (on ? Ui.ACCENT : Ui.SURFACE);
            int to = isOn ? Ui.ACCENT : Ui.SURFACE;
            android.graphics.drawable.GradientDrawable bg = Ui.round(from, 26);
            view.setBackground(Ui.ripple(bg, 26));
            if (from != to) {
                android.animation.ValueAnimator va = android.animation.ValueAnimator.ofArgb(from, to);
                va.setDuration(200);
                va.addUpdateListener(an -> bg.setColor((int) an.getAnimatedValue()));
                va.start();
            }
            on = isOn;
            kind = iconKind;
        }
    }

    /** Static nested on purpose (d8 34.0.0 + javac 21 inner-class issue, see build_apps.sh). */
    private static final class Seek implements SeekBar.OnSeekBarChangeListener {
        private final QuickPanel panel;
        private final IntConsumer onChange, onRelease;
        Seek(QuickPanel panel, IntConsumer onChange, IntConsumer onRelease) {
            this.panel = panel; this.onChange = onChange; this.onRelease = onRelease;
        }
        @Override public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) { onChange.accept(p); panel.restartTimer(); } }
        @Override public void onStartTrackingTouch(SeekBar s) { panel.restartTimer(); }
        @Override public void onStopTrackingTouch(SeekBar s) { onRelease.accept(s.getProgress()); panel.restartTimer(); }
    }
}
