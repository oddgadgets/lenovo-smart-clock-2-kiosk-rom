package org.kioskclock.nav;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * The look shared by every KioskNav screen: one palette, rounded surfaces, ripples and a small
 * press "give", so the quick panel, settings, media player, tour and prompts feel like one app.
 * Sizes are pixels for the clock's 800 x 480, 240 dpi panel.
 */
final class Ui {
    static final int BG = 0xFF202124, PANEL = 0xF5202124, SURFACE = 0xFF3C4043, SURFACE_HI = 0xFF5F6368,
            TEXT = 0xFFFFFFFF, TEXT_DIM = 0xFFBDC1C6, TEXT_FAINT = 0xFF9AA0A6,
            ACCENT = 0xFF8AB4F8, ON_ACCENT = 0xFF202124, DANGER = 0xFFF28B82, SCRIM = 0x99000000;

    private Ui() { }

    static GradientDrawable round(int color, float r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(r);
        return d;
    }

    /** Corner radii top-left, top-right, bottom-right, bottom-left. */
    static GradientDrawable round(int color, float tl, float tr, float br, float bl) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadii(new float[]{tl, tl, tr, tr, br, br, bl, bl});
        return d;
    }

    /** A background that shows a ripple where it's touched. */
    static Drawable ripple(Drawable content, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, round(0xFFFFFFFF, radius));
    }

    static TextView text(Context c, CharSequence s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    /** Pill button: primary = accent filled, otherwise a grey surface. */
    static TextView button(Context c, String label, boolean primary, View.OnClickListener click) {
        TextView b = text(c, label, 17, primary ? ON_ACCENT : TEXT);
        b.setGravity(Gravity.CENTER);
        b.setPadding(34, 16, 34, 16);
        b.setBackground(ripple(round(primary ? ACCENT : SURFACE, 60), 60));
        b.setOnClickListener(v -> { Sound.tick(c); click.onClick(v); });
        give(b);
        return b;
    }

    static ImageView icon(Context c, int kind, int color, int size) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(new Icon(kind, color, size));
        v.setScaleType(ImageView.ScaleType.CENTER);
        return v;
    }

    /** Round icon button (ripple, press give, tick). */
    static ImageView iconButton(Context c, int kind, int color, int iconSize, View.OnClickListener click) {
        ImageView v = icon(c, kind, color, iconSize);
        v.setBackground(ripple(round(0x00000000, 100), 100));
        v.setOnClickListener(x -> { Sound.tick(c); click.onClick(x); });
        give(v);
        return v;
    }

    /** Shrinks a little while pressed: the tap feels physical. Leaves clicks to the click listener. */
    static void give(View v) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) x.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).start();
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                x.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(new DecelerateInterpolator()).start();
            return false;
        });
    }

    /** Is this app installed? (ClockBridge does the clock's work; without it buttons must say so, not do nothing.) */
    static boolean installed(android.content.Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (android.content.pm.PackageManager.NameNotFoundException e) { return false; }
    }

    static final String NO_BRIDGE = "Clock service is missing. Reinstall the ROM apps.";

    /** Overlay window parameters (accessibility overlays need no SYSTEM_ALERT_WINDOW). */
    static WindowManager.LayoutParams overlay(int w, int h, int flags, int gravity) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, android.graphics.PixelFormat.TRANSLUCENT);
        p.gravity = gravity;
        return p;
    }

    static final int NOT_FOCUSABLE = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    static final int NOT_TOUCHABLE = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
    static final int WATCH_OUTSIDE = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
}
