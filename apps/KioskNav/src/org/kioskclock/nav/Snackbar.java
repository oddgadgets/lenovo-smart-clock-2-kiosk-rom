package org.kioskclock.nav;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

/** Short confirmation at the top of the screen: drops in, fades out. Optional icon. */
final class Snackbar {
    private static final long SHOW_MS = 2800;
    private final Context ctx;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hide = this::hide;
    private Overlay shown;

    Snackbar(Context ctx) {
        this.ctx = ctx;
        this.wm = ctx.getSystemService(WindowManager.class);
    }

    void show(String text) { show(0, text); }

    void show(int iconKind, String text) {
        if (shown != null) shown.remove();
        TextView t = Ui.text(ctx, text, 17, Ui.TEXT);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(iconKind == 0 ? 30 : 22, 14, 30, 14);
        t.setMaxWidth(720);
        if (iconKind != 0) {
            t.setCompoundDrawablesRelativeWithIntrinsicBounds(new Icon(iconKind, Ui.TEXT, 26), null, null, null);
            t.setCompoundDrawablePadding(12);
        }
        t.setBackground(Ui.round(0xF0303134, 100));
        WindowManager.LayoutParams p = Ui.overlay(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Ui.NOT_FOCUSABLE | Ui.NOT_TOUCHABLE, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        p.y = 20;
        shown = new Overlay(wm, t, p).slide(0, -24).timing(180, 220);
        shown.show();
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, SHOW_MS);
    }

    void hide() {
        handler.removeCallbacks(hide);
        if (shown != null) shown.hide();
    }
}
