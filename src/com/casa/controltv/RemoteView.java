package com.casa.controltv;

import android.content.Context;
import android.graphics.Canvas;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** El control en pantalla: traduce toques en pulsaciones cortas, largas o repetidas. */
final class RemoteView extends View {
    interface Listener {
        void onTap(int key);
        void onHoldStart(int key);
        void onHoldEnd(int key);
        void onMicDown();
        void onMicUp();
    }

    private static final int HOLD_MS = 450, REPEAT_MS = 110;

    final RemoteRenderer renderer = new RemoteRenderer();
    private final Listener listener;
    private boolean holding;

    private final Runnable holdOrRepeat = new Runnable() {
        @Override public void run() {
            int k = renderer.pressed;
            if (repeats(k)) {
                listener.onTap(k);
                postDelayed(this, REPEAT_MS);
            } else {
                holding = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                listener.onHoldStart(k);
            }
        }
    };

    RemoteView(Context c, Listener l) {
        super(c);
        listener = l;
        setContentDescription("Control remoto");
    }

    private static boolean repeats(int k) {
        return (k >= RemoteRenderer.UP && k <= RemoteRenderer.RIGHT)
                || k == RemoteRenderer.VOL_UP || k == RemoteRenderer.VOL_DOWN;
    }

    private static boolean holds(int k) {
        return k == RemoteRenderer.OK || k == RemoteRenderer.BACK
                || k == RemoteRenderer.HOME || k == RemoteRenderer.POWER;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        renderer.resize(w, h);
    }

    @Override protected void onDraw(Canvas c) {
        renderer.draw(c);
    }

    @Override protected void onDetachedFromWindow() {
        release(false);
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                int k = renderer.hit(e.getX(), e.getY());
                if (k == RemoteRenderer.NONE) return false;
                renderer.pressed = k;
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (k == RemoteRenderer.MIC) listener.onMicDown();
                else if (repeats(k)) listener.onTap(k); // sale al tocar, sin esperar a que levantes el dedo
                if (repeats(k) || holds(k)) postDelayed(holdOrRepeat, HOLD_MS);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                release(true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                release(false);
                return true;
            default:
                return true;
        }
    }

    private void release(boolean tap) {
        removeCallbacks(holdOrRepeat);
        int k = renderer.pressed;
        renderer.pressed = RemoteRenderer.NONE;
        if (k == RemoteRenderer.NONE) return;
        if (k == RemoteRenderer.MIC) listener.onMicUp();
        else if (holding) listener.onHoldEnd(k);
        else if (tap && !repeats(k)) listener.onTap(k);
        holding = false;
        invalidate();
    }
}
