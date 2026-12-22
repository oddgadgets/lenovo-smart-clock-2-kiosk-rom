package org.kioskclock.nav;

import android.view.View;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;

/**
 * One overlay window with an enter and exit animation (a short slide plus fade, or a scale for
 * cards). Safe to show while it's closing, to hide twice, or to hide something never shown, so
 * callers don't track window state themselves.
 */
final class Overlay {
    private final WindowManager wm;
    final View view;
    final WindowManager.LayoutParams lp;
    private boolean added, closing;
    private float dx, dy, scale = 1f;
    private long inMs = 200, outMs = 150;
    private Runnable onRemoved;

    Overlay(WindowManager wm, View view, WindowManager.LayoutParams lp) {
        this.wm = wm;
        this.view = view;
        this.lp = lp;
    }

    /** Where it comes from / goes to (pixels), e.g. (0, -40) for something dropping in from the top. */
    Overlay slide(float dx, float dy) { this.dx = dx; this.dy = dy; return this; }

    /** Grows in from this scale (cards and prompts). */
    Overlay scale(float s) { this.scale = s; return this; }

    Overlay timing(long inMs, long outMs) { this.inMs = inMs; this.outMs = outMs; return this; }

    Overlay onRemoved(Runnable r) { this.onRemoved = r; return this; }

    boolean isShown() { return added && !closing; }

    void show() {
        if (added && !closing) return;
        if (!added) {
            wm.addView(view, lp);
            added = true;
            view.setTranslationX(dx);
            view.setTranslationY(dy);
            view.setScaleX(scale);
            view.setScaleY(scale);
            view.setAlpha(0f);
        }
        closing = false;
        view.animate().cancel();
        view.animate().translationX(0).translationY(0).scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(inMs).setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    void hide() {
        if (!added || closing) return;
        closing = true;
        view.animate().cancel();
        view.animate().translationX(dx).translationY(dy).scaleX(scale).scaleY(scale).alpha(0f)
                .setDuration(outMs).setInterpolator(new AccelerateInterpolator()).withEndAction(this::remove).start();
    }

    /** Gone at once, no animation (service shutting down, screen going black). */
    void remove() {
        view.animate().cancel();
        if (added) {
            try { wm.removeView(view); } catch (RuntimeException ignored) { }
        }
        boolean was = added;
        added = false;
        closing = false;
        if (was && onRemoved != null) onRemoved.run();
    }

    void update() {
        if (added) {
            try { wm.updateViewLayout(view, lp); } catch (RuntimeException ignored) { }
        }
    }
}
