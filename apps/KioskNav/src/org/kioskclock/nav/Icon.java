package org.kioskclock.nav;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * The ROM's icon set, drawn as vectors on a 24-unit grid (the Material grid) with one 2-unit
 * line weight, so every icon matches and stays crisp. Replaces emoji and text glyphs, which this
 * firmware's fonts draw in mixed styles (colour emoji next to plain symbols, a rune for Bluetooth).
 */
final class Icon extends Drawable {
    static final int SUN = 1, VOLUME = 2, VOLUME_OFF = 3, LIGHT = 4, WIFI = 5, WIFI_OFF = 6, BLUETOOTH = 7,
            MOON = 8, POWER = 9, GEAR = 10, BACK = 11, HOME = 12, MUSIC = 13, PLAY = 14, PAUSE = 15, PREV = 16,
            NEXT = 17, CLOSE = 18, MIC = 19, MIC_OFF = 20, CHEVRON = 21, CHEVRON_DOWN = 22, RESTART = 23,
            PHONE = 24, SWIPE = 25, TAP = 26, HOUSE = 27, TV = 28, CHECK = 29, ARROW_BACK = 30, INFO = 31,
            ANDROID = 32;

    private final int kind;
    private final int size;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    Icon(int kind, int color, int sizePx) {
        this.kind = kind;
        this.size = sizePx;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeWidth(2f);
        solid.setStyle(Paint.Style.FILL_AND_STROKE);
        solid.setStrokeJoin(Paint.Join.ROUND);
        solid.setStrokeWidth(1.2f);
        setColor(color);
    }

    void setColor(int color) {
        line.setColor(color);
        solid.setColor(color);
        invalidateSelf();
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int a) { line.setAlpha(a); solid.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter cf) { line.setColorFilter(cf); solid.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float u = Math.min(b.width(), b.height()) / 24f;
        c.save();
        c.translate(b.left + (b.width() - 24 * u) / 2f, b.top + (b.height() - 24 * u) / 2f);
        c.scale(u, u);
        draw(c, kind);
        c.restore();
    }

    private void draw(Canvas c, int k) {
        path.reset();
        switch (k) {
            case SUN:
                c.drawCircle(12, 12, 4, line);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    float cx = (float) Math.cos(a), cy = (float) Math.sin(a);
                    c.drawLine(12 + 7 * cx, 12 + 7 * cy, 12 + 9.5f * cx, 12 + 9.5f * cy, line);
                }
                break;
            case VOLUME:
            case VOLUME_OFF:
                path.moveTo(3.5f, 9.5f); path.lineTo(7, 9.5f); path.lineTo(11.5f, 5.5f);
                path.lineTo(11.5f, 18.5f); path.lineTo(7, 14.5f); path.lineTo(3.5f, 14.5f); path.close();
                c.drawPath(path, solid);
                if (k == VOLUME) {
                    arc(c, 12, 12, 3.8f, -50, 100);
                    arc(c, 12, 12, 7.8f, -52, 104);
                } else {
                    c.drawLine(15.5f, 9.5f, 20.5f, 14.5f, line);
                    c.drawLine(20.5f, 9.5f, 15.5f, 14.5f, line);
                }
                break;
            case LIGHT:
                path.moveTo(9, 17.5f); path.lineTo(9, 15.7f);
                path.cubicTo(7.2f, 14.5f, 6, 12.6f, 6, 10.5f);
                r.set(6, 4.5f, 18, 16.5f); path.arcTo(r, 180, 180, false);
                path.cubicTo(18, 12.6f, 16.8f, 14.5f, 15, 15.7f);
                path.lineTo(15, 17.5f); path.close();
                c.drawPath(path, line);
                c.drawLine(9.5f, 20.6f, 14.5f, 20.6f, line);
                break;
            case WIFI:
            case WIFI_OFF: {
                int full = line.getAlpha();
                if (k == WIFI_OFF) line.setAlpha(full * 2 / 5);
                arc(c, 12, 18.5f, 4, 225, 90);
                arc(c, 12, 18.5f, 8, 225, 90);
                arc(c, 12, 18.5f, 12.3f, 225, 90);
                int fa = solid.getAlpha();
                if (k == WIFI_OFF) solid.setAlpha(fa * 2 / 5);
                c.drawCircle(12, 18.5f, 1.3f, solid);
                solid.setAlpha(fa);
                line.setAlpha(full);
                if (k == WIFI_OFF) c.drawLine(4, 4, 20, 20, line);
                break;
            }
            case BLUETOOTH:
                path.moveTo(6.5f, 7.5f); path.lineTo(17, 16.5f); path.lineTo(12, 21);
                path.lineTo(12, 3); path.lineTo(17, 7.5f); path.lineTo(6.5f, 16.5f);
                c.drawPath(path, line);
                break;
            case MOON: {
                Path a = new Path(), m = new Path();
                a.addCircle(11.5f, 12.5f, 8.5f, Path.Direction.CW);
                m.addCircle(17.5f, 7, 7, Path.Direction.CW);
                a.op(m, Path.Op.DIFFERENCE);
                c.drawPath(a, line);
                break;
            }
            case POWER:
                arc(c, 12, 13, 7.5f, 305, 290);
                c.drawLine(12, 3.5f, 12, 11, line);
                break;
            case GEAR: {
                for (int i = 0; i < 8; i++) {
                    double t = Math.PI / 4 * i;
                    pt(i == 0, t - Math.toRadians(15), 7);
                    pt(false, t - Math.toRadians(9), 9.6);
                    pt(false, t + Math.toRadians(9), 9.6);
                    pt(false, t + Math.toRadians(15), 7);
                }
                path.close();
                c.drawPath(path, line);
                c.drawCircle(12, 12, 3, line);
                break;
            }
            case BACK:
                path.moveTo(16, 5); path.lineTo(7, 12); path.lineTo(16, 19); path.close();
                c.drawPath(path, line);
                break;
            case HOME:
                c.drawCircle(12, 12, 7, line);
                break;
            case MUSIC:
                c.drawCircle(7.5f, 17.5f, 2.6f, solid);
                c.drawCircle(16.5f, 15.5f, 2.6f, solid);
                c.drawLine(10.1f, 17.5f, 10.1f, 6, line);
                c.drawLine(19.1f, 15.5f, 19.1f, 4, line);
                Paint beam = new Paint(line);
                beam.setStrokeWidth(3);
                c.drawLine(10.1f, 6, 19.1f, 4, beam);
                break;
            case PLAY:
                path.moveTo(8, 5.5f); path.lineTo(18.5f, 12); path.lineTo(8, 18.5f); path.close();
                c.drawPath(path, solid);
                break;
            case PAUSE:
                r.set(6.5f, 5.5f, 10, 18.5f); c.drawRoundRect(r, 1, 1, solid);
                r.set(14, 5.5f, 17.5f, 18.5f); c.drawRoundRect(r, 1, 1, solid);
                break;
            case PREV:
                r.set(5.5f, 6, 7.5f, 18); c.drawRoundRect(r, 1, 1, solid);
                path.moveTo(18.5f, 6); path.lineTo(9.5f, 12); path.lineTo(18.5f, 18); path.close();
                c.drawPath(path, solid);
                break;
            case NEXT:
                r.set(16.5f, 6, 18.5f, 18); c.drawRoundRect(r, 1, 1, solid);
                path.moveTo(5.5f, 6); path.lineTo(14.5f, 12); path.lineTo(5.5f, 18); path.close();
                c.drawPath(path, solid);
                break;
            case CLOSE:
                c.drawLine(6.5f, 6.5f, 17.5f, 17.5f, line);
                c.drawLine(17.5f, 6.5f, 6.5f, 17.5f, line);
                break;
            case MIC:
            case MIC_OFF:
                r.set(9, 3, 15, 14); c.drawRoundRect(r, 3, 3, line);
                arc(c, 12, 11, 6.5f, 10, 160);
                c.drawLine(12, 17.5f, 12, 21, line);
                if (k == MIC_OFF) c.drawLine(4, 4, 20, 20, line);
                break;
            case CHEVRON:
                path.moveTo(9.5f, 6); path.lineTo(15.5f, 12); path.lineTo(9.5f, 18);
                c.drawPath(path, line);
                break;
            case CHEVRON_DOWN:
                path.moveTo(6, 9.5f); path.lineTo(12, 15.5f); path.lineTo(18, 9.5f);
                c.drawPath(path, line);
                break;
            case RESTART:
                arc(c, 12, 12.5f, 7.5f, 300, 300);                 // gap at the top, ends upper left
                path.moveTo(4.6f, 5.5f); path.lineTo(8.3f, 6); path.lineTo(6.8f, 9.4f);   // head, pointing on
                c.drawPath(path, line);
                break;
            case PHONE:
                r.set(7, 2.5f, 17, 21.5f); c.drawRoundRect(r, 2.5f, 2.5f, line);
                c.drawLine(10.5f, 18.3f, 13.5f, 18.3f, line);
                break;
            case SWIPE:
                r.set(3, 4.5f, 21, 19.5f); c.drawRoundRect(r, 2.5f, 2.5f, line);
                c.drawLine(12, 8, 12, 16, line);
                path.moveTo(9.5f, 10.3f); path.lineTo(12, 7.8f); path.lineTo(14.5f, 10.3f);
                path.moveTo(9.5f, 13.7f); path.lineTo(12, 16.2f); path.lineTo(14.5f, 13.7f);
                c.drawPath(path, line);
                break;
            case TAP:
                c.drawCircle(12, 12, 2.6f, solid);
                c.drawCircle(12, 12, 6.5f, line);
                int ta = line.getAlpha();
                line.setAlpha(ta / 2);
                c.drawCircle(12, 12, 10, line);
                line.setAlpha(ta);
                break;
            case HOUSE:
                path.moveTo(3.5f, 11.5f); path.lineTo(12, 4); path.lineTo(20.5f, 11.5f);
                path.moveTo(6, 9.5f); path.lineTo(6, 20); path.lineTo(18, 20); path.lineTo(18, 9.5f);
                c.drawPath(path, line);
                c.drawCircle(12, 14, 1.6f, solid);
                break;
            case TV:
                r.set(3, 5, 21, 17); c.drawRoundRect(r, 2, 2, line);
                c.drawLine(8.5f, 20.5f, 15.5f, 20.5f, line);
                break;
            case CHECK:
                path.moveTo(5, 12.5f); path.lineTo(10, 17.5f); path.lineTo(19, 7);
                c.drawPath(path, line);
                break;
            case ARROW_BACK:
                c.drawLine(19, 12, 5.5f, 12, line);
                path.moveTo(11, 6); path.lineTo(5, 12); path.lineTo(11, 18);
                c.drawPath(path, line);
                break;
            case INFO:
                c.drawCircle(12, 12, 9, line);
                c.drawLine(12, 11, 12, 16.5f, line);
                c.drawCircle(12, 7.8f, 1.1f, solid);
                break;
            case ANDROID:
                r.set(5, 9, 19, 19); c.drawRoundRect(r, 2, 2, line);
                arc(c, 12, 9, 6, 180, 180);
                c.drawCircle(9.5f, 6.5f, 0.9f, solid);
                c.drawCircle(14.5f, 6.5f, 0.9f, solid);
                break;
            default:
                break;
        }
    }

    private void pt(boolean first, double angle, double radius) {
        float x = (float) (12 + radius * Math.cos(angle)), y = (float) (12 + radius * Math.sin(angle));
        if (first) path.moveTo(x, y); else path.lineTo(x, y);
    }

    private void arc(Canvas c, float cx, float cy, float rad, float start, float sweep) {
        r.set(cx - rad, cy - rad, cx + rad, cy + rad);
        c.drawArc(r, start, sweep, false, line);
    }
}
