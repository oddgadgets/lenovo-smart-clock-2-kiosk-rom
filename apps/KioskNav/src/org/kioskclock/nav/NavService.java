package org.kioskclock.nav;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

/**
 * Edge strips + swipe-up navigation bar for a device without SystemUI, and the owner of every
 * other KioskNav overlay. Back and Home use performGlobalAction, which system_server handles by
 * injecting key events, so they work without SystemUI. Recents is intentionally absent (it needs
 * SystemUI). While a Kiosk Satellite alarm, timer or voice session starts, every KioskNav screen
 * gets out of the way and a black screen wakes, so Snooze / Stop are never covered.
 */
public class NavService extends AccessibilityService {
    private static final int STRIP_PX = 12;      // touch strip height at the screen edges
    private static final int BAR_PX = 76;        // button bar height
    private static final int SWIPE_PX = 30;      // distance from the edge that opens the bar / panel
    private static final long AUTO_HIDE_MS = 4000;
    private static final String KS = "me.jxl.kiosk_satellite.event.";
    /** Kiosk Satellite events after which the alarm / timer / assistant owns the screen. */
    static final String[] KS_TAKES_SCREEN = {"ALARM_RINGING", "ALARM_SUNRISE", "VS_TIMER_FINISHED", "VS_STARTED", "INTERCOM_RINGING"};

    private WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private View strip, topStrip;
    private Overlay bar;
    private ImageView mediaButton;
    private final Runnable hideBar = this::hideBar;

    private Overlay volume;
    private View volumeFill;
    private ImageView volumeIcon;
    private final Runnable hideVolume = () -> { if (volume != null) volume.hide(); };

    private QuickPanel panel;
    private MicIndicator micIndicator;
    private Blackout blackout;
    private PairPrompt pairPrompt;
    private Onboarding onboarding;
    private MediaUi media;
    private AlarmButtons alarmButtons;
    private final java.util.List<BroadcastReceiver> receivers = new java.util.ArrayList<>();

    @Override
    protected void onServiceConnected() {
        wm = getSystemService(WindowManager.class);
        blackout = new Blackout(this);
        blackout.recover();
        addStrips();
        buildBar();
        buildVolume();
        receive(new VolumeReceiver(this), null, VolumeReceiver.ACTION, VolumeReceiver.SYSTEM);
        panel = new QuickPanel(this);
        receive(new DockReceiver(panel), null, DockReceiver.ACTION);
        micIndicator = new MicIndicator(this);
        StyleObserver styleObserver = new StyleObserver(micIndicator);
        for (String key : new String[]{MicIndicator.SETTING, MicIndicator.COLOR, MicIndicator.SIZE}) {
            getContentResolver().registerContentObserver(Settings.Global.getUriFor(key), false, styleObserver);
        }
        receive(new MicReceiver(panel), null, MicReceiver.ACTION);
        // Mic switch position as published by ClockBridge (survives KioskNav restarts).
        MutedObserver muted = new MutedObserver(this, panel, micIndicator);
        getContentResolver().registerContentObserver(Settings.Global.getUriFor(MutedObserver.KEY), false, muted);
        muted.apply(false);
        receive(new ScreenReceiver(this), "org.kioskclock.permission.CONTROL", ScreenReceiver.ACTION);
        pairPrompt = new PairPrompt(this);
        receive(pairPrompt, "org.kioskclock.permission.CONTROL", PairPrompt.ACTION);
        media = new MediaUi(this);
        media.start();
        onboarding = new Onboarding(this);
        // First boot: give Kiosk Satellite a moment to come up, then show the tour once.
        if (!Onboarding.done(this)) handler.postDelayed(onboarding::show, 15_000);
        alarmButtons = new AlarmButtons(this);
        receive(alarmButtons, "org.kioskclock.permission.CONTROL", AlarmButtons.ACTION);
        String[] busy = new String[KS_TAKES_SCREEN.length];
        for (int i = 0; i < busy.length; i++) busy[i] = KS + KS_TAKES_SCREEN[i];
        receive(new Busy(this), null, busy);
        // adb / test hook: am broadcast -a org.kioskclock.nav.SHOW --es what panel (shell holds DUMP)
        receive(new Show(this), android.Manifest.permission.DUMP, Show.ACTION);
    }

    private void receive(BroadcastReceiver r, String permission, String... actions) {
        IntentFilter f = new IntentFilter();
        for (String a : actions) f.addAction(a);
        registerReceiver(r, f, permission, null);
        receivers.add(r);
    }

    // ---- what other parts call ----------------------------------------------------------------

    void showTour() { if (onboarding != null) onboarding.show(); }

    void showPanel() { hideBar(); panel.show(); }

    void showSettings() { hideBar(); panel.dismiss(); panel.settings.show(); }

    void blackout() {
        hideBar();
        panel.dismiss();
        panel.settings.hide();
        if (media != null) { media.closeFull(); media.onMedia(null); }
        blackout.on();
        if (media != null) media.refresh();
    }

    void wake() { blackout.off(); if (media != null) media.refresh(); }

    boolean isBlack() { return blackout != null && blackout.isOn(); }

    /** A screen that needs the whole display (prompt, tour, settings): the mini player keeps away. */
    boolean modalShown() {
        return (pairPrompt != null && pairPrompt.isShown()) || (onboarding != null && onboarding.isShown())
                || (panel != null && panel.settings.isShown());
    }

    /** Called when a modal screen opens or closes. */
    void modalChanged() { if (media != null) media.refresh(); }

    /** An alarm, timer, call or the voice assistant takes the screen: clear ours and wake it. */
    void yieldScreen() {
        hideBar();
        if (panel != null) { panel.dismiss(); panel.settings.hide(); }
        if (onboarding != null) onboarding.hide();
        wake();
    }

    /** Full-screen overlays (settings) are added after the strips: put the strips back on top. */
    void raiseStrips() {
        for (View v : new View[]{strip, topStrip}) {
            if (v == null) continue;
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) v.getLayoutParams();
            try { wm.removeView(v); wm.addView(v, lp); } catch (RuntimeException ignored) { }
        }
    }

    // ---- edge strips --------------------------------------------------------------------------

    private void addStrips() {
        strip = new View(this);
        strip.setBackgroundColor(Color.TRANSPARENT);
        strip.setOnTouchListener(new StripTouch(+1, this::showBar));
        wm.addView(strip, Ui.overlay(ViewGroup.LayoutParams.MATCH_PARENT, STRIP_PX,
                Ui.NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, Gravity.BOTTOM));
        topStrip = new View(this);
        topStrip.setBackgroundColor(Color.TRANSPARENT);
        topStrip.setOnTouchListener(new StripTouch(-1, this::showPanel));
        wm.addView(topStrip, Ui.overlay(ViewGroup.LayoutParams.MATCH_PARENT, STRIP_PX,
                Ui.NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, Gravity.TOP));
    }

    /**
     * Fires once the finger has moved SWIPE_PX away from the edge: direction +1 = upward (bottom
     * strip), -1 = downward (top strip).
     * Static nested on purpose: d8 34.0.0 crashes on javac 21 output for non-static inner classes.
     */
    private static final class StripTouch implements View.OnTouchListener {
        private final int direction;
        private final Runnable onSwipe;
        private float downY;
        private boolean fired;

        StripTouch(int direction, Runnable onSwipe) { this.direction = direction; this.onSwipe = onSwipe; }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downY = e.getRawY();
                fired = false;
            } else if (action == MotionEvent.ACTION_MOVE && !fired && (downY - e.getRawY()) * direction > SWIPE_PX) {
                fired = true;
                onSwipe.run();
            }
            return true;
        }
    }

    // ---- nav bar ------------------------------------------------------------------------------

    private void buildBar() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.round(0xE6000000, 28, 28, 0, 0));
        row.addView(navButton(Icon.BACK, "Back", this::back), slot());
        row.addView(navButton(Icon.HOME, "Home", this::home), slot());
        // Third slot: ♫ (media controls) while something plays; otherwise empty, keeping Home centred.
        mediaButton = navButton(Icon.MUSIC, "Now playing", () -> { hideBar(); if (media != null) media.openFull(); });
        mediaButton.setVisibility(View.INVISIBLE);
        row.addView(mediaButton, slot());
        row.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { hideBar(); return true; }
            return false;
        });
        bar = new Overlay(wm, row, Ui.overlay(ViewGroup.LayoutParams.MATCH_PARENT, BAR_PX,
                Ui.NOT_FOCUSABLE | Ui.WATCH_OUTSIDE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, Gravity.BOTTOM))
                .slide(0, BAR_PX).timing(180, 140);
    }

    private ImageView navButton(int icon, String label, Runnable action) {
        ImageView b = Ui.iconButton(this, icon, Color.WHITE, 34, v -> action.run());
        b.setContentDescription(label);
        return b;
    }

    private static LinearLayout.LayoutParams slot() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, BAR_PX - 12, 1f);
        p.setMargins(40, 0, 40, 0);
        return p;
    }

    /** Back closes our own full-screen settings first; otherwise it's Android's Back. */
    private void back() {
        hideBar();
        if (panel.settings.isShown()) { panel.settings.back(); return; }
        performGlobalAction(GLOBAL_ACTION_BACK);
    }

    private void home() {
        hideBar();
        panel.settings.hide();
        if (media != null) media.closeFull();
        performGlobalAction(GLOBAL_ACTION_HOME);
    }

    private void showBar() {
        if (mediaButton != null) mediaButton.setVisibility(media != null && media.available() ? View.VISIBLE : View.INVISIBLE);
        bar.show();
        handler.removeCallbacks(hideBar);
        handler.postDelayed(hideBar, AUTO_HIDE_MS);
    }

    private void hideBar() {
        handler.removeCallbacks(hideBar);
        if (bar != null) bar.hide();
    }

    // ---- volume pill (there is no SystemUI volume dialog on this firmware) ---------------------

    private static final int VOL_W = 340, VOL_H = 48, VOL_TRACK = 252;

    private void buildVolume() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(16, 0, 20, 0);
        box.setBackground(Ui.round(0xE6202124, VOL_H / 2f));
        volumeIcon = new ImageView(this);
        box.addView(volumeIcon, new LinearLayout.LayoutParams(30, 30));
        FrameLayout track = new FrameLayout(this);
        track.setBackground(Ui.round(Ui.SURFACE, 5));
        volumeFill = new View(this);
        volumeFill.setBackground(Ui.round(Color.WHITE, 5));
        track.addView(volumeFill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(VOL_TRACK, 10);
        tp.setMargins(14, 0, 0, 0);
        box.addView(track, tp);
        WindowManager.LayoutParams lp = Ui.overlay(VOL_W, VOL_H, Ui.NOT_FOCUSABLE | Ui.NOT_TOUCHABLE,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.y = 22;
        volume = new Overlay(wm, box, lp).slide(0, -20).timing(150, 250);
    }

    void showVolume(int percent) {
        volumeIcon.setImageDrawable(new Icon(percent == 0 ? Icon.VOLUME_OFF : Icon.VOLUME, Color.WHITE, 30));
        int target = Math.max(0, VOL_TRACK * percent / 100);
        boolean wasShown = volume.isShown();
        volume.show();
        FrameLayout.LayoutParams fl = (FrameLayout.LayoutParams) volumeFill.getLayoutParams();
        if (!wasShown || fl.width < 0) { fl.width = target; volumeFill.setLayoutParams(fl); }
        else {
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofInt(fl.width, target);
            va.setDuration(120);
            va.addUpdateListener(a -> {
                FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) volumeFill.getLayoutParams();
                p.width = (int) a.getAnimatedValue();
                volumeFill.setLayoutParams(p);
            });
            va.start();
        }
        handler.removeCallbacks(hideVolume);
        handler.postDelayed(hideVolume, 1500);
    }

    // ---- observers and receivers --------------------------------------------------------------

    /** Settings.Global kioskclock_mic_muted (1 = switch on mute, 0 = mic on), written by ClockBridge. */
    private static final class MutedObserver extends android.database.ContentObserver {
        static final String KEY = "kioskclock_mic_muted";
        private final Context ctx;
        private final QuickPanel panel;
        private final MicIndicator indicator;
        private String last;
        MutedObserver(Context ctx, QuickPanel panel, MicIndicator indicator) {
            super(new Handler(Looper.getMainLooper())); this.ctx = ctx; this.panel = panel; this.indicator = indicator;
        }
        @Override public void onChange(boolean selfChange) { apply(true); }
        void apply(boolean announce) {
            String v = Settings.Global.getString(ctx.getContentResolver(), KEY);
            if (v == null || v.equals(last)) return;
            last = v;
            boolean m = "1".equals(v);
            panel.onMic(m);
            indicator.set(m, announce);
        }
    }

    /** Live switch of the mic indicator style (settings put global kioskclock_mic_indicator ...). */
    private static final class StyleObserver extends android.database.ContentObserver {
        private final MicIndicator indicator;
        StyleObserver(MicIndicator indicator) { super(new Handler(Looper.getMainLooper())); this.indicator = indicator; }
        @Override public void onChange(boolean selfChange) { indicator.restyle(); }
    }

    /** Kiosk Satellite: an alarm, timer, intercom call or the assistant starts. */
    private static final class Busy extends BroadcastReceiver {
        private final NavService svc;
        Busy(NavService svc) { this.svc = svc; }
        @Override public void onReceive(Context c, Intent i) { svc.yieldScreen(); }
    }

    /**
     * Opens a screen for testing and screenshots (only adb / system: needs DUMP).
     * what = panel | bar | settings | tour | volume (extra percent) | snackbar (extra text) | pair
     *        | blackout | wake | media_demo | media_off
     */
    private static final class Show extends BroadcastReceiver {
        static final String ACTION = "org.kioskclock.nav.SHOW";
        private final NavService svc;
        Show(NavService svc) { this.svc = svc; }
        @Override
        public void onReceive(Context c, Intent i) {
            String what = String.valueOf(i.getStringExtra("what"));
            switch (what) {
                case "panel": svc.showPanel(); break;
                case "bar": svc.showBar(); break;
                case "settings": svc.showSettings(); break;
                case "tour": svc.showTour(); break;
                case "volume": svc.showVolume(i.getIntExtra("percent", 60)); break;
                case "snackbar": new Snackbar(svc).show(Icon.CHECK, String.valueOf(i.getStringExtra("text"))); break;
                case "pair": svc.pairPrompt.onReceive(c, new Intent().putExtra("id", "test").putExtra("code", "4821")
                        .putExtra("name", "Home Assistant")); break;
                case "blackout": svc.blackout(); break;
                case "wake": svc.wake(); break;
                case "media_demo": svc.media.demo(true); break;
                case "media_off": svc.media.demo(false); break;
                case "alarm": svc.yieldScreen(); break;
                default: break;
            }
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Kiosk Satellite opening a window (voice UI after the wake word, alarm, notification
        // overlay) lifts the manual black screen, so voice works while it's black.
        if (blackout != null && blackout.isOn() && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && "me.jxl.kiosk_satellite".contentEquals(String.valueOf(event.getPackageName()))) {
            wake();
        }
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        for (BroadcastReceiver r : receivers) {
            try { unregisterReceiver(r); } catch (IllegalArgumentException ignored) { }
        }
        if (bar != null) bar.remove();
        if (volume != null) volume.remove();
        if (micIndicator != null) micIndicator.destroy();
        if (pairPrompt != null) pairPrompt.hide();
        if (onboarding != null) onboarding.hide();
        if (media != null) media.stop();
        if (blackout != null) blackout.off();
        if (panel != null) { panel.dismiss(); panel.settings.hide(); }
        for (View v : new View[]{topStrip, strip}) {
            if (v != null) { try { wm.removeView(v); } catch (RuntimeException ignored) { } }
        }
        super.onDestroy();
    }
}
