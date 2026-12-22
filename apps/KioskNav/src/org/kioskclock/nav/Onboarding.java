package org.kioskclock.nav;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.Inet4Address;

/**
 * First-boot tour: the edge controls (this firmware has no SystemUI, so nobody would guess them),
 * the hardware gestures as currently set, and finishing setup from a phone (a QR code for Kiosk
 * Satellite's setup page). Shown once (kioskclock_onboarded=1), again from Clock settings →
 * System → Show the tour. Three cards: Next / Done, Skip. The last card updates when Wi-Fi connects.
 */
final class Onboarding {
    static final String DONE = "kioskclock_onboarded";

    private final NavService svc;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Overlay overlay;
    private LinearLayout card;
    private int page;
    private Net net;
    /** Left for Android's Wi-Fi screen from the last page: come back with the QR code once connected. */
    private boolean awayForWifi;
    private final Runnable giveUpWifi = () -> { awayForWifi = false; stopWatching(); };

    Onboarding(NavService svc) {
        this.svc = svc;
        this.wm = svc.getSystemService(WindowManager.class);
    }

    static boolean done(NavService svc) { return "1".equals(Settings.Global.getString(svc.getContentResolver(), DONE)); }

    void show() {
        cancelWifiWait();
        page = 0;
        if (overlay == null || !overlay.isShown()) build();
        render(false);
    }

    boolean isShown() { return overlay != null && overlay.isShown(); }

    void hide() {
        cancelWifiWait();
        stopWatching();
        if (overlay != null) overlay.hide();
    }

    private void finish() {
        hide();
        try { Settings.Global.putString(svc.getContentResolver(), DONE, "1"); }
        catch (SecurityException ignored) { }   // shown again next boot; harmless
    }

    private void build() {
        if (overlay != null) overlay.remove();
        svc.wake();
        FrameLayout scrim = new FrameLayout(svc);
        scrim.setBackgroundColor(Ui.SCRIM);
        card = new LinearLayout(svc);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(40, 30, 36, 24);
        card.setBackground(Ui.round(0xFF2A2B2E, 36));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(700, 404, Gravity.CENTER);   // one height: Next stays put
        scrim.addView(card, cp);
        overlay = new Overlay(wm, scrim, Ui.overlay(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.NOT_FOCUSABLE, Gravity.CENTER)).scale(0.94f).timing(240, 160).onRemoved(svc::modalChanged);
        overlay.show();
        svc.modalChanged();
    }

    private void render(boolean animate) {
        if (card == null) return;
        String ip = ipAddress(svc);
        card.removeAllViews();
        int[] icons = {Icon.SWIPE, Icon.TAP, Icon.PHONE};
        String[] titles = {"Swipe from the edges", "Buttons and taps", "Finish on your phone"};

        LinearLayout top = new LinearLayout(svc);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.icon(svc, icons[page], Ui.ACCENT, 40), new LinearLayout.LayoutParams(48, 48));
        TextView title = Ui.text(svc, titles[page], 23, Ui.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(18, 0, 0, 0);
        top.addView(title);
        card.addView(top);

        LinearLayout content = new LinearLayout(svc);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 18, 0, 0);
        if (page == 0) {
            content.addView(line(Icon.CHEVRON_DOWN, "Down from the top: quick settings"));
            content.addView(line(Icon.HOME, "Up from the bottom: Back and Home"));
        } else if (page == 1) {
            content.addView(line(Icon.TAP, "Ringing: tap the top to " + lower(ring("kioskclock_alarm_tap_single", "alarm_snooze"))
                    + ", double tap to " + lower(ring("kioskclock_alarm_tap_double", "alarm_stop"))));
            content.addView(line(Icon.VOLUME, "Hold Vol +: " + lower(hold("kioskclock_hold_volume_up", "voice"))
                    + ". Hold Vol −: " + lower(hold("kioskclock_hold_volume_down", "dock_light"))));
            content.addView(line(Icon.GEAR, "Change them: quick settings → Clock"));
        } else if (ip == null) {
            content.addView(line(Icon.WIFI_OFF, "Connect the clock to Wi-Fi first"));
            watchNetwork();
        } else {
            stopWatching();
            String url = "http://" + ip + ":2324";
            LinearLayout row = new LinearLayout(svc);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(new QrView(svc, url, 168));
            TextView t = Ui.text(svc, "1. Scan it: Kiosk Satellite's setup opens. Connect it to Home Assistant.\n\n"
                    + "2. Home Assistant then finds the clock. Tap Allow here when it asks.\n\n" + url, 15, Ui.TEXT_DIM);
            t.setPadding(24, 0, 0, 0);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            content.addView(row);
        }
        card.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(svc);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(0, 22, 0, 0);
        bottom.addView(dots(), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        boolean last = page == 2;
        if (last && ip == null) {
            bottom.addView(Ui.button(svc, "Wi-Fi", false, v -> {
                // Keep watching: the tour comes back on this page with the QR code once connected.
                awayForWifi = true;
                handler.postDelayed(giveUpWifi, 15 * 60_000L);
                if (overlay != null) overlay.hide();
                try { svc.startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (RuntimeException ignored) { }
            }));
        } else if (!last) {
            bottom.addView(Ui.button(svc, "Skip", false, v -> finish()));
        }
        TextView next = Ui.button(svc, last ? "Done" : "Next", true, v -> {
            if (last) finish(); else { page++; render(true); }
        });
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.setMargins(14, 0, 0, 0);
        bottom.addView(next, np);
        card.addView(bottom);

        if (animate) {
            content.setAlpha(0f);
            content.setTranslationX(40);
            content.animate().alpha(1f).translationX(0).setDuration(220).start();
        }
    }

    private LinearLayout line(int icon, String text) {
        LinearLayout l = new LinearLayout(svc);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0, 6, 0, 6);
        l.addView(Ui.icon(svc, icon, Ui.TEXT_DIM, 26), new LinearLayout.LayoutParams(34, 34));
        TextView t = Ui.text(svc, text, 16, 0xFFE8EAED);
        t.setPadding(16, 0, 0, 0);
        l.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return l;
    }

    private View dots() {
        LinearLayout d = new LinearLayout(svc);
        d.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < 3; i++) {
            View dot = new View(svc);
            boolean on = i == page;
            dot.setBackground(Ui.round(on ? Ui.ACCENT : Ui.SURFACE_HI, 6));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(on ? 28 : 12, 12);
            p.setMargins(0, 0, 10, 0);
            d.addView(dot, p);
        }
        return d;
    }

    private String hold(String key, String def) {
        String v = Settings.Global.getString(svc.getContentResolver(), key);
        return ClockSettings.label(ClockSettings.HOLD_OPTIONS, v == null ? def : v);
    }

    private String ring(String key, String def) {
        String v = Settings.Global.getString(svc.getContentResolver(), key);
        if (v == null) v = def;
        return v.equals("none") ? "do nothing" : ClockSettings.label(ClockSettings.HOLD_OPTIONS, v).replace(" alarm", "");
    }

    /** "Voice assistant" → "voice assistant" mid-sentence; names ("Home Assistant only") stay as they are. */
    private static String lower(String s) {
        if (s.isEmpty() || s.startsWith("Home Assistant")) return s;
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    // ---- Wi-Fi arriving while the last card is up --------------------------------------------

    private void watchNetwork() {
        if (net != null) return;
        net = new Net(this);
        try { svc.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(net); }
        catch (RuntimeException e) { net = null; }
    }

    private void stopWatching() {
        if (net == null) return;
        try { svc.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(net); } catch (RuntimeException ignored) { }
        net = null;
    }

    private static final class Net extends ConnectivityManager.NetworkCallback {
        private final Onboarding o;
        Net(Onboarding o) { this.o = o; }
        @Override public void onLinkPropertiesChanged(Network n, android.net.LinkProperties lp) {
            o.handler.post(o::networkChanged);
        }
    }

    private void networkChanged() {
        if (page != 2 || ipAddress(svc) == null) return;
        if (overlay != null && overlay.isShown()) { render(true); return; }
        if (!awayForWifi || svc.isBlack()) return;
        cancelWifiWait();
        build();          // back from Wi-Fi settings: straight to the QR code
        render(true);
        Sound.chime(svc);
    }

    private void cancelWifiWait() {
        awayForWifi = false;
        handler.removeCallbacks(giveUpWifi);
    }

    static String ipAddress(android.content.Context ctx) {
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            android.net.LinkProperties lp = cm.getLinkProperties(cm.getActiveNetwork());
            if (lp == null) return null;
            for (android.net.LinkAddress a : lp.getLinkAddresses()) {
                if (a.getAddress() instanceof Inet4Address) return a.getAddress().getHostAddress();
            }
        } catch (RuntimeException ignored) { }
        return null;
    }
}
