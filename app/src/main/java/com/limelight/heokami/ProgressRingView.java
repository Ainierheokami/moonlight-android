package com.limelight.heokami;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * A thin progress ring in the iOS download style: a faint track, a rounded arc that eases to each new value,
 * and an arrow in the middle. {@link #showDone} turns it into a filled check with a small bounce,
 * {@link #showFailed} into an exclamation mark.
 */
final class ProgressRingView extends View {
    enum State { RUNNING, DONE, FAILED }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final Path path = new Path();

    private float progress; // 0..1, as drawn
    private ValueAnimator progressAnimator;
    private float stateScale = 1f;
    private State state = State.RUNNING;
    private boolean upward;

    ProgressRingView(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(2.5f * density);
        track.setColor(Color.argb(46, 255, 255, 255));
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(2.5f * density);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(Color.WHITE);
        glyph.setStyle(Paint.Style.STROKE);
        glyph.setStrokeWidth(2f * density);
        glyph.setStrokeCap(Paint.Cap.ROUND);
        glyph.setStrokeJoin(Paint.Join.ROUND);
        glyph.setColor(Color.WHITE);
        fill.setStyle(Paint.Style.FILL);
    }

    /** Arrow up (sending) or down (receiving). */
    void setUpward(boolean upward) {
        this.upward = upward;
        state = State.RUNNING;
        stateScale = 1f;
        invalidate();
    }

    void reset() {
        if (progressAnimator != null) {
            progressAnimator.cancel();
        }
        progress = 0f;
        state = State.RUNNING;
        stateScale = 1f;
        invalidate();
    }

    void setProgress(float value) {
        float target = Math.max(0f, Math.min(1f, value));
        if (progressAnimator != null) {
            progressAnimator.cancel();
        }
        progressAnimator = ValueAnimator.ofFloat(progress, target);
        progressAnimator.setDuration(260);
        progressAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
        progressAnimator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        progressAnimator.start();
    }

    void showDone() {
        showState(State.DONE);
    }

    void showFailed() {
        showState(State.FAILED);
    }

    private void showState(State next) {
        if (progressAnimator != null) {
            progressAnimator.cancel();
        }
        state = next;
        progress = 1f;
        ValueAnimator pop = ValueAnimator.ofFloat(0.6f, 1f);
        pop.setDuration(420);
        pop.setInterpolator(new OvershootInterpolator(2.4f));
        pop.addUpdateListener(a -> {
            stateScale = (float) a.getAnimatedValue();
            invalidate();
        });
        pop.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float inset = arc.getStrokeWidth() / 2f + 1f;
        bounds.set(inset, inset, w - inset, h - inset);
        float r = Math.min(w, h) / 2f - inset;

        if (state != State.RUNNING) {
            // Monochrome: done is a white disc with a black check, failed a grey disc with a white mark.
            fill.setColor(state == State.DONE ? Color.WHITE : Color.rgb(72, 72, 74));
            canvas.save();
            canvas.scale(stateScale, stateScale, cx, cy);
            canvas.drawCircle(cx, cy, r + inset - 1f, fill);
            glyph.setColor(state == State.DONE ? Color.BLACK : Color.WHITE);
            path.reset();
            if (state == State.DONE) {
                path.moveTo(cx - r * 0.42f, cy + r * 0.02f);
                path.lineTo(cx - r * 0.1f, cy + r * 0.34f);
                path.lineTo(cx + r * 0.46f, cy - r * 0.3f);
                canvas.drawPath(path, glyph);
            } else {
                canvas.drawLine(cx, cy - r * 0.42f, cx, cy + r * 0.1f, glyph);
                canvas.drawPoint(cx, cy + r * 0.4f, glyph);
            }
            canvas.restore();
            return;
        }

        glyph.setColor(Color.WHITE);
        canvas.drawOval(bounds, track);
        if (progress > 0f) {
            canvas.drawArc(bounds, -90f, 360f * progress, false, arc);
        }
        // The arrow: a short stem with a chevron.
        float len = r * 0.46f;
        float head = r * 0.3f;
        float dir = upward ? -1f : 1f;
        canvas.drawLine(cx, cy - dir * len, cx, cy + dir * len, glyph);
        path.reset();
        path.moveTo(cx - head, cy + dir * (len - head));
        path.lineTo(cx, cy + dir * len);
        path.lineTo(cx + head, cy + dir * (len - head));
        canvas.drawPath(path, glyph);
    }
}
