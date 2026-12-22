package org.kioskclock.nav;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * "Home Assistant wants to connect" prompt for pairing (org.kioskclock.nav.PAIR from ClockBridge,
 * extras id, code, name; signature-permission protected). Chimes so someone nearby notices,
 * dims the screen behind it (nothing else to tap by mistake), shows the code to compare and a
 * countdown. The answer goes back as a CONTROL broadcast cmd=pair_answer. Closes by itself when
 * the request expires.
 */
final class PairPrompt extends BroadcastReceiver {
    static final String ACTION = "org.kioskclock.nav.PAIR";
    private static final long TIMEOUT_MS = 120_000;

    private final NavService svc;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::hide;
    private final Runnable countdown = this::countdown;
    private Overlay overlay;
    private TextView left;
    private long until;

    PairPrompt(NavService svc) {
        this.svc = svc;
        this.wm = svc.getSystemService(WindowManager.class);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        String id = i.getStringExtra("id"), code = i.getStringExtra("code"), name = i.getStringExtra("name");
        if (id == null || code == null || code.length() < 4) return;
        show(id, code, name == null || name.isEmpty() ? "Home Assistant" : name);
    }

    private void show(String id, String code, String name) {
        if (overlay != null) overlay.remove();
        handler.removeCallbacks(timeout);
        svc.wake();
        FrameLayout scrim = new FrameLayout(svc);
        scrim.setBackgroundColor(Ui.SCRIM);
        LinearLayout box = new LinearLayout(svc);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(40, 30, 40, 26);
        box.setBackground(Ui.round(0xFF2A2B2E, 36));

        box.addView(Ui.icon(svc, Icon.HOUSE, Ui.ACCENT, 44), new LinearLayout.LayoutParams(52, 52));
        TextView title = center(Ui.text(svc, name + " wants to connect", 21, Ui.TEXT));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 10, 0, 0);
        box.addView(title);
        TextView sub = center(Ui.text(svc, "Allow only if it shows this code too", 15, Ui.TEXT_DIM));
        sub.setPadding(0, 4, 0, 8);
        box.addView(sub);
        TextView big = center(Ui.text(svc, code.charAt(0) + " " + code.charAt(1) + " " + code.charAt(2) + " " + code.charAt(3), 46, Ui.TEXT));
        big.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        box.addView(big);
        left = center(Ui.text(svc, "", 13, Ui.TEXT_FAINT));
        left.setPadding(0, 0, 0, 16);
        box.addView(left);

        LinearLayout row = new LinearLayout(svc);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(Ui.button(svc, "Deny", false, v -> answer(id, false)), weight());
        row.addView(Ui.button(svc, "Allow", true, v -> answer(id, true)), weight());
        box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scrim.addView(box, new FrameLayout.LayoutParams(620, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        overlay = new Overlay(wm, scrim, Ui.overlay(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.NOT_FOCUSABLE, Gravity.CENTER)).scale(0.92f).timing(240, 160).onRemoved(svc::modalChanged);
        overlay.show();
        svc.modalChanged();
        Sound.chime(svc);
        until = android.os.SystemClock.uptimeMillis() + TIMEOUT_MS;
        handler.postDelayed(timeout, TIMEOUT_MS);
        countdown();
    }

    private void countdown() {
        handler.removeCallbacks(countdown);
        if (overlay == null || !overlay.isShown()) return;
        long s = Math.max(0, (until - android.os.SystemClock.uptimeMillis() + 999) / 1000);
        left.setText(String.format(java.util.Locale.ROOT, "Closes in %d:%02d", s / 60, s % 60));
        handler.postDelayed(countdown, 1000);
    }

    private void answer(String id, boolean allow) {
        svc.sendBroadcast(new Intent(QuickPanel.CONTROL).setPackage(QuickPanel.BRIDGE)
                .putExtra("cmd", "pair_answer").putExtra("id", id).putExtra("allow", allow),
                "org.kioskclock.permission.CONTROL");
        Sound.toggle(svc, allow);
        hide();
        if (allow) new Snackbar(svc).show(Icon.CHECK, "Allowed: Home Assistant is connecting");
    }

    boolean isShown() { return overlay != null && overlay.isShown(); }

    void hide() {
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(countdown);
        if (overlay != null) overlay.hide();
    }

    private static TextView center(TextView t) { t.setGravity(Gravity.CENTER); return t; }

    private static LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(10, 0, 10, 0);
        return lp;
    }
}
