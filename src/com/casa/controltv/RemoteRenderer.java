package com.casa.controltv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

/** Dibuja el control y dice qué tecla hay en cada punto. Medidas en unidades propias (582 x 960). */
final class RemoteRenderer {
    static final int NONE = 0, UP = 1, DOWN = 2, LEFT = 3, RIGHT = 4, OK = 5, BACK = 6, MIC = 7, HOME = 8,
            MUTE = 9, YOUTUBE = 10, NETFLIX = 11, POWER = 12, INPUT = 13, VOL_UP = 14, VOL_DOWN = 15;

    static final int BACKGROUND = 0xFF12161C;
    static final int ACCENT = 0xFFF2B45A;
    private static final int BODY = 0xFF232A34, KEY = 0xFF36404E, PRESSED = 0xFF5A6A80, INK = 0xFFEDEFF2;

    private static final float W = 582, H = 960, X0 = 106; // X0: borde izquierdo del cuerpo
    private static final float PAD_X = X0 + 185, PAD_Y = 172, PAD_R = 156, OK_R = 62;
    private static final float COL1 = X0 + 91, COL2 = X0 + 279, KEY_R = 64, SMALL_R = 46;
    private static final float ROW1 = 418, ROW2 = 568, ROW3 = 718, ROW4 = 858;
    private static final float VOL_L = X0 + 370 + 16, VOL_R = VOL_L + 82, VOL_T = 60, VOL_B = 284;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float scale = 1, dx, dy;

    int pressed = NONE;
    boolean listening;
    int led = Color.GRAY;

    RemoteRenderer() {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(6);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    }

    void resize(int w, int h) {
        scale = Math.min(w / W, h / H);
        dx = (w - W * scale) / 2;
        dy = (h - H * scale) / 2;
    }

    int hit(float px, float py) {
        float x = (px - dx) / scale, y = (py - dy) / scale;
        float rx = x - PAD_X, ry = y - PAD_Y;
        double d = Math.hypot(rx, ry);
        if (d <= OK_R + 4) return OK;
        if (d <= PAD_R + 12 && x < X0 + 372) {
            if (Math.abs(rx) > Math.abs(ry)) return rx < 0 ? LEFT : RIGHT;
            return ry < 0 ? UP : DOWN;
        }
        if (x > VOL_L - 8 && y > VOL_T - 20 && y < VOL_B + 20) {
            return y < (VOL_T + VOL_B) / 2 ? VOL_UP : VOL_DOWN;
        }
        if (near(x, y, COL1, ROW1, KEY_R)) return BACK;
        if (near(x, y, COL2, ROW1, KEY_R)) return MIC;
        if (near(x, y, COL1, ROW2, KEY_R)) return HOME;
        if (near(x, y, COL2, ROW2, KEY_R)) return MUTE;
        if (near(x, y, COL1, ROW3, KEY_R)) return YOUTUBE;
        if (near(x, y, COL2, ROW3, KEY_R)) return NETFLIX;
        if (near(x, y, COL1, ROW4, SMALL_R)) return POWER;
        if (near(x, y, COL2, ROW4, SMALL_R)) return INPUT;
        return NONE;
    }

    private static boolean near(float x, float y, float cx, float cy, float r) {
        return Math.hypot(x - cx, y - cy) <= r + 10;
    }

    void draw(Canvas c) {
        c.save();
        c.translate(dx, dy);
        c.scale(scale, scale);

        fill.setColor(BODY);
        c.drawRoundRect(new RectF(X0, 0, X0 + 370, H), 120, 120, fill);

        drawPad(c);
        drawVolume(c);

        key(c, BACK, COL1, ROW1, KEY_R);
        line(c, COL1 + 22, ROW1, COL1 - 22, ROW1);
        poly(c, false, COL1 - 4, ROW1 - 18, COL1 - 22, ROW1, COL1 - 4, ROW1 + 18);

        drawMic(c);

        key(c, HOME, COL1, ROW2, KEY_R);
        poly(c, false, COL1 - 24, ROW2 - 2, COL1, ROW2 - 24, COL1 + 24, ROW2 - 2);
        poly(c, false, COL1 - 16, ROW2 - 6, COL1 - 16, ROW2 + 21, COL1 + 16, ROW2 + 21, COL1 + 16, ROW2 - 6);

        key(c, MUTE, COL2, ROW2, KEY_R);
        poly(c, true, COL2 - 26, ROW2 - 8, COL2 - 16, ROW2 - 8, COL2 - 2, ROW2 - 21,
                COL2 - 2, ROW2 + 21, COL2 - 16, ROW2 + 8, COL2 - 26, ROW2 + 8);
        line(c, COL2 + 11, ROW2 - 8, COL2 + 27, ROW2 + 8);
        line(c, COL2 + 27, ROW2 - 8, COL2 + 11, ROW2 + 8);

        key(c, YOUTUBE, COL1, ROW3, KEY_R);
        label(c, "YouTube", COL1, ROW3, 25);
        key(c, NETFLIX, COL2, ROW3, KEY_R);
        label(c, "Netflix", COL2, ROW3, 25);

        key(c, POWER, COL1, ROW4, SMALL_R);
        line.setColor(INK);
        c.drawArc(new RectF(COL1 - 18, ROW4 - 16, COL1 + 18, ROW4 + 20), -50, 280, false, line);
        line(c, COL1, ROW4 - 22, COL1, ROW4 - 2);

        key(c, INPUT, COL2, ROW4, SMALL_R);
        poly(c, false, COL2 - 19, ROW4 - 9, COL2 - 19, ROW4 - 18, COL2 + 21, ROW4 - 18,
                COL2 + 21, ROW4 + 18, COL2 - 19, ROW4 + 18, COL2 - 19, ROW4 + 9);
        line(c, COL2 - 22, ROW4, COL2 + 7, ROW4);
        poly(c, false, COL2 - 1, ROW4 - 8, COL2 + 7, ROW4, COL2 - 1, ROW4 + 8);

        fill.setColor(led);
        c.drawRoundRect(new RectF(PAD_X - 15, ROW4 - 5, PAD_X + 15, ROW4 + 5), 5, 5, fill);
        c.restore();
    }

    private void drawPad(Canvas c) {
        fill.setColor(KEY);
        c.drawCircle(PAD_X, PAD_Y, PAD_R, fill);
        float start = pressed == RIGHT ? -45 : pressed == DOWN ? 45 : pressed == LEFT ? 135 : 225;
        if (pressed >= UP && pressed <= RIGHT) {
            fill.setColor(PRESSED);
            c.drawArc(new RectF(PAD_X - PAD_R, PAD_Y - PAD_R, PAD_X + PAD_R, PAD_Y + PAD_R), start, 90, true, fill);
        }
        float a = 112, s = 13, h = 8;
        poly(c, false, PAD_X - s, PAD_Y - a + h, PAD_X, PAD_Y - a - h, PAD_X + s, PAD_Y - a + h);
        poly(c, false, PAD_X - s, PAD_Y + a - h, PAD_X, PAD_Y + a + h, PAD_X + s, PAD_Y + a - h);
        poly(c, false, PAD_X - a + h, PAD_Y - s, PAD_X - a - h, PAD_Y, PAD_X - a + h, PAD_Y + s);
        poly(c, false, PAD_X + a - h, PAD_Y - s, PAD_X + a + h, PAD_Y, PAD_X + a - h, PAD_Y + s);
        fill.setColor(BODY);
        c.drawCircle(PAD_X, PAD_Y, OK_R + 7, fill);
        fill.setColor(pressed == OK ? PRESSED : KEY);
        c.drawCircle(PAD_X, PAD_Y, OK_R, fill);
        label(c, "OK", PAD_X, PAD_Y, 34);
    }

    private void drawVolume(Canvas c) {
        float mid = (VOL_T + VOL_B) / 2, cx = (VOL_L + VOL_R) / 2;
        fill.setColor(KEY);
        c.drawRoundRect(new RectF(VOL_L, VOL_T, VOL_R, VOL_B), 41, 41, fill);
        if (pressed == VOL_UP || pressed == VOL_DOWN) {
            fill.setColor(PRESSED);
            c.drawCircle(cx, pressed == VOL_UP ? VOL_T + 41 : VOL_B - 41, 41, fill);
        }
        line(c, cx - 14, VOL_T + 45, cx + 14, VOL_T + 45);
        line(c, cx, VOL_T + 31, cx, VOL_T + 59);
        line(c, cx - 14, VOL_B - 45, cx + 14, VOL_B - 45);
        label(c, "VOL", cx, mid, 22);
    }

    private void drawMic(Canvas c) {
        boolean on = listening || pressed == MIC;
        fill.setColor(on ? 0xFFFFD795 : ACCENT);
        c.drawCircle(COL2, ROW1, KEY_R, fill);
        int ink = 0xFF2A1F0C;
        fill.setColor(ink);
        c.drawRoundRect(new RectF(COL2 - 10, ROW1 - 30, COL2 + 10, ROW1 + 8), 10, 10, fill);
        line.setColor(ink);
        c.drawArc(new RectF(COL2 - 20, ROW1 - 23, COL2 + 20, ROW1 + 17), 0, 180, false, line);
        c.drawLine(COL2, ROW1 + 17, COL2, ROW1 + 28, line);
        if (listening) {
            line.setColor(ACCENT);
            c.drawCircle(COL2, ROW1, KEY_R + 9, line);
        }
    }

    private void key(Canvas c, int id, float x, float y, float r) {
        fill.setColor(pressed == id ? PRESSED : KEY);
        c.drawCircle(x, y, r, fill);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2) {
        line.setColor(INK);
        c.drawLine(x1, y1, x2, y2, line);
    }

    private void poly(Canvas c, boolean solid, float... p) {
        Path path = new Path();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        if (solid) path.close();
        line.setColor(INK);
        fill.setColor(INK);
        c.drawPath(path, solid ? fill : line);
    }

    private void label(Canvas c, String s, float x, float y, float size) {
        text.setColor(INK);
        text.setTextSize(size);
        c.drawText(s, x, y + size * 0.36f, text);
    }
}
