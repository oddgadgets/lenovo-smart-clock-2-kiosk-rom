package org.kioskclock.nav;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A QR code on a white card with the quiet zone scanners need. Draws nothing if the text doesn't fit. */
final class QrView extends View {
    private final Qr qr;
    private final int px;
    private final Paint ink = new Paint(), paper = new Paint(Paint.ANTI_ALIAS_FLAG);

    QrView(Context c, String text, int sizePx) {
        super(c);
        qr = Qr.encode(text);
        px = sizePx;
        ink.setColor(0xFF000000);
        paper.setColor(0xFFFFFFFF);
        setContentDescription("QR code: " + text);
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(px, px); }

    @Override
    protected void onDraw(Canvas c) {
        if (qr == null) return;
        c.drawRoundRect(0, 0, px, px, 12, 12, paper);
        int modules = qr.size + 6;                       // 3-module quiet zone each side
        float m = (float) px / modules;
        for (int y = 0; y < qr.size; y++)
            for (int x = 0; x < qr.size; x++)
                if (qr.get(x, y)) c.drawRect((x + 3) * m, (y + 3) * m, (x + 4) * m + 0.5f, (y + 4) * m + 0.5f, ink);
    }
}
