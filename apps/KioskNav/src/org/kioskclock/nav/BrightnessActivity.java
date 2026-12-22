package org.kioskclock.nav;

import android.app.Activity;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Brightness popup. Handles com.android.intent.action.SHOW_BRIGHTNESS_DIALOG, which Settings'
 * "Brightness level" entry starts; on stock Android SystemUI provides it, and this firmware has no
 * SystemUI, so Settings crashed. Writes the normal system settings (WRITE_SETTINGS is granted to
 * preinstalled apps), so Android's own display/auto-brightness logic does the rest.
 * Looks like the quick panel's brightness row.
 */
public class BrightnessActivity extends Activity {
    static final int MIN = 5, MAX = 255;
    private TextView auto;
    private SeekBar bar;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setGravity(Gravity.TOP);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setDimAmount(0.3f);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(24, 20, 24, 20);
        root.setBackground(Ui.round(Ui.PANEL, 32));

        bar = Slider.create(this, Icon.SUN, MAX - MIN);
        bar.setProgress(Math.max(0, get(Settings.System.SCREEN_BRIGHTNESS, 102) - MIN));
        bar.setOnSeekBarChangeListener(new BrightnessListener(this));
        root.addView(bar, new LinearLayout.LayoutParams(0, Slider.HEIGHT, 1f));

        auto = Ui.text(this, "Auto", 16, Ui.TEXT);
        auto.setGravity(Gravity.CENTER);
        auto.setOnClickListener(v -> {
            boolean on = !isAuto();
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    on ? Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC : Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Sound.toggle(this, on);
            paint();
        });
        Ui.give(auto);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(104, Slider.HEIGHT);
        ap.setMargins(12, 0, 0, 0);
        root.addView(auto, ap);
        paint();

        setContentView(root);
        getWindow().setLayout(740, WindowManager.LayoutParams.WRAP_CONTENT);
    }

    private void paint() {
        boolean a = isAuto();
        auto.setTextColor(a ? Ui.ON_ACCENT : Ui.TEXT);
        auto.setBackground(Ui.ripple(Ui.round(a ? Ui.ACCENT : Ui.SURFACE, Slider.HEIGHT / 2f), Slider.HEIGHT / 2f));
        Slider.dim(bar, a);
    }

    int get(String key, int def) { return Settings.System.getInt(getContentResolver(), key, def); }

    boolean isAuto() { return get(Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC; }

    void setBrightness(int progress) {
        Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, progress + MIN);
    }

    /** Static nested on purpose (d8 34.0.0 + javac 21 inner-class issue, see build_apps.sh). */
    private static final class BrightnessListener implements SeekBar.OnSeekBarChangeListener {
        private final BrightnessActivity a;
        BrightnessListener(BrightnessActivity a) { this.a = a; }
        // Manual: follow the finger. Auto: Android treats a brightness change as a "short-term"
        // nudge of the adaptive curve, so send one value on release (as SystemUI does), not dozens.
        @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) { if (fromUser && !a.isAuto()) a.setBrightness(p); }
        @Override public void onStartTrackingTouch(SeekBar s) { }
        @Override public void onStopTrackingTouch(SeekBar s) { if (a.isAuto()) a.setBrightness(s.getProgress()); }
    }
}
