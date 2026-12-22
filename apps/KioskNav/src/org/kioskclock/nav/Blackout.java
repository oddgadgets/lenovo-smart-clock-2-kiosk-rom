package org.kioskclock.nav;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * "Screen off" for a clock without a power key: the screen fades to black, then the backlight
 * goes to 0 under a full-screen black layer. Any touch (or a wake command from ClockBridge / Home
 * Assistant, an alarm, the voice assistant) restores the previous brightness and mode at once.
 * A real sleep (lockNow) would need a power key to wake up again.
 */
final class Blackout {
    private final Context ctx;
    private final WindowManager wm;
    private View cover;
    private int savedBrightness, savedMode;
    private boolean dimmed;

    Blackout(Context ctx) {
        this.ctx = ctx;
        this.wm = ctx.getSystemService(WindowManager.class);
    }

    boolean isOn() { return cover != null; }

    void on() {
        if (cover != null) return;
        savedBrightness = Settings.System.getInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 102);
        savedMode = Settings.System.getInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
        dimmed = false;
        cover = new View(ctx);
        cover.setBackgroundColor(Color.BLACK);
        cover.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) off();
            return true;   // swallow the wake-up tap so it doesn't press something underneath
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        wm.addView(cover, lp);
        cover.setAlpha(0f);
        View c = cover;
        c.animate().alpha(1f).setDuration(450).withEndAction(() -> { if (cover == c) backlightOff(); }).start();
    }

    private static final String SAVED = "kioskclock_blackout_restore";

    /** After a crash or update while black, the backlight would stay at 0: put it back. */
    void recover() {
        String s = Settings.Global.getString(ctx.getContentResolver(), SAVED);
        if (s == null) return;
        try {
            String[] p = s.split(",");
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Integer.parseInt(p[0]));
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Integer.parseInt(p[1]));
        } catch (RuntimeException ignored) { }
        try { Settings.Global.putString(ctx.getContentResolver(), SAVED, null); } catch (SecurityException ignored) { }
    }

    private void backlightOff() {
        dimmed = true;
        try { Settings.Global.putString(ctx.getContentResolver(), SAVED, savedBrightness + "," + savedMode); }
        catch (SecurityException ignored) { }
        Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 0);
    }

    void off() {
        if (cover == null) return;
        cover.animate().cancel();
        try { wm.removeView(cover); } catch (RuntimeException ignored) { }
        cover = null;
        if (dimmed) {
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, savedBrightness);
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, savedMode);
            try { Settings.Global.putString(ctx.getContentResolver(), SAVED, null); } catch (SecurityException ignored) { }
        }
        dimmed = false;
    }
}
