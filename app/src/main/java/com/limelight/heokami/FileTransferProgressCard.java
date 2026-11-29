package com.limelight.heokami;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.R;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * A file transfer shown over the stream as a black capsule at the top, in the spirit of iOS's Dynamic
 * Island, in black, white and greys only: a progress ring with the direction, what is being copied, bytes
 * done, speed (averaged over the last few seconds) and time left, and a close button that cancels. It
 * springs open when a transfer starts; when it ends the ring becomes a check (or a mark) and the capsule
 * folds away after a moment.
 *
 * Updates may come from any thread at any rate; they are coalesced and drawn at most every
 * {@link #FRAME_MS} on the UI thread.
 */
public final class FileTransferProgressCard {
    public enum Direction { RECEIVE, SEND }

    private static final long FRAME_MS = 120;
    private static final long SPEED_WINDOW_MS = 3000;
    private static final long HIDE_AFTER_MS = 3500;

    // Black, white and greys (iOS dark materials and label colours).
    private static final int CAPSULE = Color.argb(242, 12, 12, 13);
    private static final int HAIRLINE = Color.argb(28, 255, 255, 255);
    private static final int LABEL = Color.WHITE;
    private static final int LABEL_SECONDARY = Color.argb(153, 235, 235, 245);
    private static final int LABEL_TERTIARY = Color.argb(92, 235, 235, 245);
    private static final int BUTTON = Color.argb(255, 44, 44, 46);

    private final Activity activity;
    private final Runnable onCancel;

    private FrameLayout capsule;
    private LinearLayout content;
    private ProgressRingView ring;
    private TextView title;
    private TextView subtitle;
    private LinearLayout stats;
    private TextView speed;
    private TextView remaining;
    private TextView close;

    private final Object lock = new Object();
    private Direction direction;
    private long loaded;
    private long total;
    private int filesDone = -1;
    private int fileCount = -1;
    private String current;
    private boolean framePending;
    private boolean finished;
    private final ArrayDeque<long[]> samples = new ArrayDeque<>(); // {time, loaded}
    private final Runnable hideRunnable = this::hide;

    public FileTransferProgressCard(Activity activity, Runnable onCancel) {
        this.activity = activity;
        this.onCancel = onCancel;
    }

    /** A transfer starts: the capsule springs open. */
    public void start(Direction direction, long total) {
        synchronized (lock) {
            this.direction = direction;
            this.loaded = 0;
            this.total = total;
            this.filesDone = -1;
            this.fileCount = -1;
            this.current = null;
            this.finished = false;
            samples.clear();
        }
        activity.runOnUiThread(() -> {
            ensureViews();
            capsule.removeCallbacks(hideRunnable);
            ring.reset();
            ring.setUpward(direction == Direction.SEND);
            stats.setVisibility(View.VISIBLE);
            close.setText("✕");
            drawFrame();
            if (capsule.getVisibility() != View.VISIBLE || capsule.getAlpha() < 1f) {
                capsule.animate().cancel();
                capsule.setVisibility(View.VISIBLE);
                capsule.setAlpha(0f);
                capsule.setScaleX(0.4f);
                capsule.setScaleY(0.7f);
                content.setAlpha(0f);
                capsule.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(420)
                        .setInterpolator(new OvershootInterpolator(1.1f)).start();
                content.animate().alpha(1f).setStartDelay(140).setDuration(220).start();
            }
        });
    }

    /** Progress, from any thread. `filesDone`/`fileCount` -1 when unknown. */
    public void update(long loaded, long total, int filesDone, int fileCount, String current) {
        boolean schedule;
        synchronized (lock) {
            if (finished) {
                return;
            }
            this.loaded = loaded;
            this.total = total;
            if (fileCount >= 0) {
                this.filesDone = filesDone;
                this.fileCount = fileCount;
            }
            if (current != null) {
                this.current = current;
            }
            long now = SystemClock.elapsedRealtime();
            samples.addLast(new long[]{now, loaded});
            while (samples.size() > 2 && now - samples.peekFirst()[0] > SPEED_WINDOW_MS) {
                samples.removeFirst();
            }
            schedule = !framePending;
            framePending = true;
        }
        if (schedule) {
            activity.runOnUiThread(() -> {
                ensureViews();
                capsule.postDelayed(() -> {
                    synchronized (lock) {
                        framePending = false;
                    }
                    drawFrame();
                }, FRAME_MS);
            });
        }
    }

    /** The transfer ended: a check (or a mark) with `message`, then the capsule folds away. */
    public void finish(boolean success, String message, String detail) {
        synchronized (lock) {
            finished = true;
            if (success && total > 0) {
                loaded = total;
            }
        }
        activity.runOnUiThread(() -> {
            ensureViews();
            if (success) {
                ring.showDone();
            } else {
                ring.showFailed();
            }
            title.setText(message);
            subtitle.setText(detail != null ? detail : "");
            subtitle.setVisibility(detail != null ? View.VISIBLE : View.GONE);
            stats.setVisibility(View.GONE);
            capsule.setVisibility(View.VISIBLE);
            capsule.setAlpha(1f);
            content.setAlpha(1f);
            capsule.removeCallbacks(hideRunnable);
            capsule.postDelayed(hideRunnable, success ? HIDE_AFTER_MS : HIDE_AFTER_MS * 2);
        });
    }

    public boolean isShowing() {
        return capsule != null && capsule.getVisibility() == View.VISIBLE;
    }

    public void hide() {
        activity.runOnUiThread(() -> {
            if (capsule == null || capsule.getVisibility() != View.VISIBLE) {
                return;
            }
            capsule.removeCallbacks(hideRunnable);
            content.animate().alpha(0f).setStartDelay(0).setDuration(120).start();
            capsule.animate().alpha(0f).scaleX(0.4f).scaleY(0.7f).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> capsule.setVisibility(View.GONE)).start();
        });
    }

    // ---- drawing (UI thread) ----

    private void drawFrame() {
        long loaded;
        long total;
        int done;
        int count;
        String current;
        Direction direction;
        long bytesPerSecond = 0;
        synchronized (lock) {
            if (finished || this.direction == null) {
                return;
            }
            loaded = this.loaded;
            total = this.total;
            done = this.filesDone;
            count = this.fileCount;
            current = this.current;
            direction = this.direction;
            if (samples.size() >= 2) {
                long[] first = samples.peekFirst();
                long[] last = samples.peekLast();
                long dt = last[0] - first[0];
                if (dt >= 300) {
                    bytesPerSecond = (last[1] - first[1]) * 1000 / dt;
                }
            }
        }
        if (direction == Direction.RECEIVE) {
            title.setText(count > 1
                    ? activity.getString(R.string.file_transfer_card_receiving_count, Math.min(done + 1, count), count)
                    : activity.getString(R.string.file_transfer_card_receiving));
        } else {
            title.setText(R.string.file_transfer_card_sending);
        }
        String amount = activity.getString(R.string.file_transfer_card_amount,
                Formatter.formatShortFileSize(activity, loaded), Formatter.formatShortFileSize(activity, total));
        // The file's own name (its folder path would be cut in the middle); then bytes done.
        String name = current != null ? current.substring(current.lastIndexOf('/') + 1) : null;
        subtitle.setText(name != null ? name + "  ·  " + amount : amount);
        subtitle.setVisibility(View.VISIBLE);
        ring.setProgress(total > 0 ? (float) loaded / total : 0f);

        if (bytesPerSecond > 0) {
            speed.setText(activity.getString(R.string.file_transfer_card_speed,
                    Formatter.formatShortFileSize(activity, bytesPerSecond)));
            long left = total > loaded ? (total - loaded) / bytesPerSecond : 0;
            remaining.setText(activity.getString(R.string.file_transfer_card_remaining, formatDuration(left)));
        } else {
            speed.setText(total > 0 ? String.format(Locale.ROOT, "%d%%", loaded * 100 / total) : "");
            remaining.setText(R.string.file_transfer_card_waiting);
        }
    }

    private static String formatDuration(long seconds) {
        if (seconds >= 3600) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60);
        }
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    // ---- views ----

    private void ensureViews() {
        if (capsule != null) {
            return;
        }
        capsule = new FrameLayout(activity);
        GradientDrawable background = new GradientDrawable();
        background.setColor(CAPSULE);
        background.setStroke(Math.max(1, dp(0.5f)), HAIRLINE);
        background.setCornerRadius(dp(32));
        capsule.setBackground(background);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            capsule.setElevation(dp(14));
        }
        // Touches on the capsule stay on it instead of reaching the stream underneath.
        capsule.setClickable(true);
        capsule.setVisibility(View.GONE);

        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(14), dp(12), dp(12), dp(12));

        ring = new ProgressRingView(activity);
        content.addView(ring, new LinearLayout.LayoutParams(dp(36), dp(36)));

        LinearLayout labels = new LinearLayout(activity);
        labels.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelsParams.leftMargin = dp(12);
        content.addView(labels, labelsParams);

        title = label(15, LABEL, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(title);
        subtitle = label(12.5f, LABEL_SECONDARY, false);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = dp(1);
        labels.addView(subtitle, subtitleParams);

        stats = new LinearLayout(activity);
        stats.setOrientation(LinearLayout.VERTICAL);
        stats.setGravity(Gravity.END);
        LinearLayout.LayoutParams statsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsParams.leftMargin = dp(12);
        content.addView(stats, statsParams);
        speed = label(13.5f, LABEL, true);
        speed.setGravity(Gravity.END);
        stats.addView(speed);
        remaining = label(11.5f, LABEL_TERTIARY, false);
        remaining.setGravity(Gravity.END);
        stats.addView(remaining);

        close = label(12, LABEL_SECONDARY, true);
        close.setGravity(Gravity.CENTER);
        GradientDrawable closeBackground = new GradientDrawable();
        closeBackground.setShape(GradientDrawable.OVAL);
        closeBackground.setColor(BUTTON);
        close.setBackground(closeBackground);
        close.setContentDescription(activity.getString(R.string.file_transfer_card_cancel));
        close.setOnClickListener(v -> {
            boolean done;
            synchronized (lock) {
                done = finished;
            }
            if (done) {
                hide();
            } else if (onCancel != null) {
                onCancel.run();
            }
        });
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(dp(28), dp(28));
        closeParams.leftMargin = dp(12);
        content.addView(close, closeParams);

        capsule.addView(content);

        int width = Math.min(dp(380), activity.getResources().getDisplayMetrics().widthPixels - dp(32));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.topMargin = dp(12);
        ((ViewGroup) activity.findViewById(android.R.id.content)).addView(capsule, params);
    }

    private TextView label(float sp, int color, boolean medium) {
        TextView view = new TextView(activity);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            view.setFontFeatureSettings("tnum"); // tabular digits: numbers don't jitter as they change
            view.setLetterSpacing(-0.01f);
        }
        return view;
    }

    private int dp(float value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}
