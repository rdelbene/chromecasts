package com.casa.controltv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

/** Dibuja el control y dice qué tecla hay en cada punto. Medidas en unidades propias (390 x 700). */
final class RemoteRenderer {
    static final int NONE = 0, UP = 1, DOWN = 2, LEFT = 3, RIGHT = 4, OK = 5, BACK = 6, HOME = 7,
            POWER = 8, YOUTUBE = 9;

    static final int BACKGROUND = 0xFF12161C;
    static final int ACCENT = 0xFFF2B45A;
    private static final int BODY = 0xFF232A34, KEY = 0xFF36404E, PRESSED = 0xFF5A6A80, INK = 0xFFEDEFF2;

    private static final float W = 390, H = 700, X0 = 10; // X0: borde izquierdo del cuerpo
    private static final float PAD_X = X0 + 185, PAD_Y = 172, PAD_R = 156, OK_R = 62;
    private static final float COL1 = X0 + 91, COL2 = X0 + 279, KEY_R = 64;
    private static final float ROW1 = 418, ROW2 = 568, LED_Y = 664;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float scale = 1, dx, dy;

    int pressed = NONE;
    int led = Color.GRAY;
    boolean youtube = true; // por Bluetooth no se pueden abrir apps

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
        if (near(x, y, COL1, ROW1, KEY_R)) return BACK;
        if (near(x, y, COL2, ROW1, KEY_R)) return HOME;
        if (near(x, y, COL1, ROW2, KEY_R)) return POWER;
        if (youtube && near(x, y, COL2, ROW2, KEY_R)) return YOUTUBE;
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

        key(c, BACK, COL1, ROW1, KEY_R);
        line(c, COL1 + 22, ROW1, COL1 - 22, ROW1);
        poly(c, COL1 - 4, ROW1 - 18, COL1 - 22, ROW1, COL1 - 4, ROW1 + 18);

        key(c, HOME, COL2, ROW1, KEY_R);
        poly(c, COL2 - 24, ROW1 - 2, COL2, ROW1 - 24, COL2 + 24, ROW1 - 2);
        poly(c, COL2 - 16, ROW1 - 6, COL2 - 16, ROW1 + 21, COL2 + 16, ROW1 + 21, COL2 + 16, ROW1 - 6);

        key(c, POWER, COL1, ROW2, KEY_R);
        line.setColor(INK);
        c.drawArc(new RectF(COL1 - 23, ROW2 - 20, COL1 + 23, ROW2 + 26), -50, 280, false, line);
        line(c, COL1, ROW2 - 28, COL1, ROW2 - 2);

        if (youtube) {
            key(c, YOUTUBE, COL2, ROW2, KEY_R);
            label(c, "YouTube", COL2, ROW2, 25);
        }

        fill.setColor(led);
        c.drawRoundRect(new RectF(PAD_X - 15, LED_Y - 5, PAD_X + 15, LED_Y + 5), 5, 5, fill);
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
        poly(c, PAD_X - s, PAD_Y - a + h, PAD_X, PAD_Y - a - h, PAD_X + s, PAD_Y - a + h);
        poly(c, PAD_X - s, PAD_Y + a - h, PAD_X, PAD_Y + a + h, PAD_X + s, PAD_Y + a - h);
        poly(c, PAD_X - a + h, PAD_Y - s, PAD_X - a - h, PAD_Y, PAD_X - a + h, PAD_Y + s);
        poly(c, PAD_X + a - h, PAD_Y - s, PAD_X + a + h, PAD_Y, PAD_X + a - h, PAD_Y + s);
        fill.setColor(BODY);
        c.drawCircle(PAD_X, PAD_Y, OK_R + 7, fill);
        fill.setColor(pressed == OK ? PRESSED : KEY);
        c.drawCircle(PAD_X, PAD_Y, OK_R, fill);
        label(c, "OK", PAD_X, PAD_Y, 34);
    }

    private void key(Canvas c, int id, float x, float y, float r) {
        fill.setColor(pressed == id ? PRESSED : KEY);
        c.drawCircle(x, y, r, fill);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2) {
        line.setColor(INK);
        c.drawLine(x1, y1, x2, y2, line);
    }

    private void poly(Canvas c, float... p) {
        Path path = new Path();
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
        line.setColor(INK);
        c.drawPath(path, line);
    }

    private void label(Canvas c, String s, float x, float y, float size) {
        text.setColor(INK);
        text.setTextSize(size);
        c.drawText(s, x, y + size * 0.36f, text);
    }
}
