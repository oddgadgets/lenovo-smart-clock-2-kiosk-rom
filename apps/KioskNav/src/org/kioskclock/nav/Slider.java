package org.kioskclock.nav;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.widget.SeekBar;

/**
 * A thick pill slider with its icon inside (as on current Android and smart displays): one big
 * touch target per row instead of an icon, a thin track and a small thumb. A plain SeekBar
 * underneath, so dragging and tapping work as usual.
 */
final class Slider {
    static final int HEIGHT = 52;

    private Slider() { }

    static SeekBar create(Context c, int iconKind, int max) {
        SeekBar s = new SeekBar(c);
        s.setMax(max);
        s.setThumb(null);
        s.setSplitTrack(false);
        s.setPadding(0, 0, 0, 0);
        s.setMinHeight(HEIGHT);
        s.setMaxHeight(HEIGHT);
        s.setMinimumHeight(HEIGHT);
        s.setProgressDrawable(new Track(new Icon(iconKind, Ui.ON_ACCENT, 26)));
        s.setBackground(null);
        return s;
    }

    /** Swaps the icon (e.g. speaker → muted speaker at 0). */
    static void icon(SeekBar s, int iconKind) {
        Drawable d = s.getProgressDrawable();
        if (d instanceof Track) ((Track) d).setIcon(new Icon(iconKind, Ui.ON_ACCENT, 26));
    }

    /** Dimmed look (e.g. brightness while Auto steers it): still usable. */
    static void dim(SeekBar s, boolean dim) {
        Drawable d = s.getProgressDrawable();
        if (d instanceof Track) ((Track) d).setDim(dim);
    }

    private static final class Track extends Drawable {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private Icon icon;

        Track(Icon icon) {
            this.icon = icon;
            track.setColor(Ui.SURFACE);
            fill.setColor(Ui.ACCENT);
        }

        void setIcon(Icon i) { icon = i; invalidateSelf(); }

        void setDim(boolean dim) { fill.setColor(dim ? 0xFF7C8EAD : Ui.ACCENT); invalidateSelf(); }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float h = b.height(), rad = h / 2f;
            r.set(b.left, b.top, b.right, b.bottom);
            c.drawRoundRect(r, rad, rad, track);
            float w = h + (b.width() - h) * (getLevel() / 10000f);
            r.set(b.left, b.top, b.left + w, b.bottom);
            c.drawRoundRect(r, rad, rad, fill);
            int is = 26, ix = (int) (b.left + (h - is) / 2f), iy = (int) (b.top + (h - is) / 2f);
            icon.setBounds(ix, iy, ix + is, iy + is);
            icon.draw(c);
        }

        @Override protected boolean onLevelChange(int level) { invalidateSelf(); return true; }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
