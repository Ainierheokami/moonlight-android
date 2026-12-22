package com.limelight.heokami;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.limelight.Game;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.utils.OverlayContainer;
import com.limelight.utils.OverlayManager;

/**
 * A small floating mouse over the stream: a trackpad with left / middle / right buttons, in a panel that is
 * dragged by its grabber and remembers where it was left. Touches outside it still reach the stream.
 *
 * Trackpad: one finger moves the pointer (with a little acceleration and the menu's touchpad sensitivity),
 * a tap clicks, tap then hold drags, a two-finger tap right-clicks and a two-finger drag scrolls.
 * The buttons are held for as long as they are pressed, so a finger on "left" plus one on the pad drags too;
 * dragging the middle button up or down scrolls.
 *
 * The gear in the header shows sliders for the panel's opacity and width; both are remembered.
 */
public final class FloatingMouseOverlay implements OverlayManager.LifecycleListener {
    private static final String PREFS = "floating_mouse_prefs";
    private static final String KEY_LEFT = "left";
    private static final String KEY_TOP = "top";
    private static final String KEY_WIDTH = "width_dp";
    private static final String KEY_OPACITY = "opacity_percent";
    private static final int DEFAULT_WIDTH_DP = 248;
    private static final int MIN_WIDTH_DP = 180;
    private static final int MAX_WIDTH_DP = 560;
    private static final int HEIGHT_DP = 212;
    /** The opacity and width sliders, shown under the header by its gear. */
    private static final int SETTINGS_HEIGHT_DP = 76;
    private static final int MIN_OPACITY = 20;
    private static final long TAP_MS = 220;
    private static final long DOUBLE_TAP_MS = 280;
    private static final long TWO_FINGER_TAP_MS = 320;
    /** High-resolution wheel units (120 per notch) per pixel of finger travel. */
    private static final float SCROLL_PER_PX = 2.5f;

    private static FloatingMouseOverlay active;

    private final Game game;
    private final SharedPreferences prefs;
    private final float density;
    private OverlayContainer.DialogHandle handle;
    private View root;
    private TextView hint;
    private View settings;
    private int widthDp;
    private int opacityPercent;
    private int leftPx;
    private int topPx;
    private final boolean[] held = new boolean[6];

    public static void toggle(Game game) {
        if (active != null && active.game == game && active.isShowing()) {
            active.dismiss();
            return;
        }
        if (active != null) {
            active.dismiss();
        }
        FloatingMouseOverlay overlay = new FloatingMouseOverlay(game);
        if (overlay.show()) {
            active = overlay;
        }
    }

    public static void dismiss(Game game) {
        if (active != null && active.game == game) {
            active.dismiss();
        }
    }

    private FloatingMouseOverlay(Game game) {
        this.game = game;
        this.prefs = game.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.density = game.getResources().getDisplayMetrics().density;
        this.widthDp = clamp(prefs.getInt(KEY_WIDTH, DEFAULT_WIDTH_DP), MIN_WIDTH_DP, MAX_WIDTH_DP);
        this.opacityPercent = clamp(prefs.getInt(KEY_OPACITY, 100), MIN_OPACITY, 100);
    }

    private boolean isShowing() {
        return handle != null && handle.isShowing();
    }

    private boolean show() {
        root = buildPanel();
        int width = panelWidth();
        int height = panelHeight();
        int[] area = areaSize();
        int savedLeft = prefs.getInt(KEY_LEFT, Integer.MIN_VALUE);
        int savedTop = prefs.getInt(KEY_TOP, Integer.MIN_VALUE);
        // First time: bottom right, where a right thumb rests.
        leftPx = savedLeft != Integer.MIN_VALUE ? savedLeft : area[0] - width - dp(24);
        topPx = savedTop != Integer.MIN_VALUE ? savedTop : area[1] - height - dp(24);
        leftPx = clamp(leftPx, 0, Math.max(0, area[0] - width));
        topPx = clamp(topPx, 0, Math.max(0, area[1] - height));

        OverlayManager manager = OverlayManager.getInstance();
        manager.initialize(game);
        handle = manager.showOverlay(game, root, width, height, leftPx, topPx, true, this::dismiss);
        if (handle == null) {
            root = null;
            return false;
        }
        manager.addLifecycleListener(this);
        root.setAlpha(0f);
        root.setScaleX(0.92f);
        root.setScaleY(0.92f);
        root.animate().alpha(opacityPercent / 100f).scaleX(1f).scaleY(1f).setDuration(180).start();
        return true;
    }

    private void dismiss() {
        releaseAll();
        if (handle != null) {
            handle.remove();
            handle = null;
        }
        root = null;
        OverlayManager.getInstance().removeLifecycleListener(this);
        if (active == this) {
            active = null;
        }
    }

    @Override
    public void onActivityResumed(Activity activity) {
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
        if (activity == game) {
            handle = null;
            root = null;
            OverlayManager.getInstance().removeLifecycleListener(this);
            if (active == this) {
                active = null;
            }
        }
    }

    // ---- Layout ----

    private View buildPanel() {
        LinearLayout panel = new LinearLayout(game);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10), 0, dp(10), dp(10));
        panel.setBackground(rounded(Color.argb(235, 28, 28, 30), 22, Color.argb(40, 255, 255, 255)));
        panel.setElevation(dp(12));
        panel.setClickable(true); // touches on the panel's padding don't fall through to the stream

        // Header: the grabber moves the panel, the cross closes it.
        FrameLayout header = new FrameLayout(game);
        View grabber = new View(game);
        grabber.setBackground(rounded(Color.rgb(72, 72, 74), 3, 0));
        header.addView(grabber, new FrameLayout.LayoutParams(dp(36), dp(5), Gravity.CENTER));
        TextView close = new TextView(game);
        close.setText("✕");
        close.setTextColor(Color.rgb(174, 174, 178));
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> dismiss());
        TextView gear = new TextView(game);
        gear.setText("⚙\uFE0E"); // text style, not the colour emoji
        gear.setContentDescription(game.getString(R.string.floating_mouse_settings));
        gear.setTextColor(Color.rgb(174, 174, 178));
        gear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        gear.setGravity(Gravity.CENTER);
        gear.setOnClickListener(v -> toggleSettings());
        header.addView(gear, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.START | Gravity.CENTER_VERTICAL));
        header.addView(close, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.END | Gravity.CENTER_VERTICAL));
        attachMover(header);
        panel.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)));

        settings = buildSettings();
        settings.setVisibility(View.GONE);
        panel.addView(settings, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(SETTINGS_HEIGHT_DP)));

        FrameLayout padFrame = new FrameLayout(game);
        View pad = new View(game);
        pad.setBackground(rounded(Color.rgb(44, 44, 46), 14, 0));
        attachTrackpad(pad);
        padFrame.addView(pad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        hint = new TextView(game);
        hint.setText(R.string.floating_mouse_hint);
        hint.setTextColor(Color.rgb(142, 142, 147));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(0, 1.15f);
        hint.setPadding(dp(14), 0, dp(14), 0);
        FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        padFrame.addView(hint, hintParams);
        hint.setClickable(false);
        hint.setFocusable(false);
        panel.addView(padFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout buttons = new LinearLayout(game);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        rowParams.topMargin = dp(8);
        buttons.addView(mouseButton("L", MouseButtonPacket.BUTTON_LEFT, false), weighted(1f, 0));
        buttons.addView(mouseButton("↕", MouseButtonPacket.BUTTON_MIDDLE, true), weighted(0.55f, dp(8)));
        buttons.addView(mouseButton("R", MouseButtonPacket.BUTTON_RIGHT, false), weighted(1f, dp(8)));
        panel.addView(buttons, rowParams);
        return panel;
    }

    private View buildSettings() {
        LinearLayout box = new LinearLayout(game);
        box.setOrientation(LinearLayout.VERTICAL);
        addSlider(box, R.string.floating_mouse_opacity, MIN_OPACITY, 100, opacityPercent, "%", (value, released) -> {
            opacityPercent = value;
            if (root != null) {
                root.animate().cancel();
                root.setScaleX(1f);
                root.setScaleY(1f);
                root.setAlpha(value / 100f);
            }
        });
        int areaDp = Math.round(areaSize()[0] / density);
        int maxWidth = Math.max(MIN_WIDTH_DP + 1, Math.min(MAX_WIDTH_DP, areaDp));
        addSlider(box, R.string.floating_mouse_width, MIN_WIDTH_DP, maxWidth, widthDp, "", (value, released) -> {
            // On release only: a slider that grows under the finger runs away from it.
            if (released) {
                widthDp = value;
                applyBounds();
            }
        });
        return box;
    }

    private interface SliderListener {
        void onValue(int value, boolean released);
    }

    private void addSlider(LinearLayout parent, int label, int min, int max, int value, String unit, SliderListener listener) {
        LinearLayout row = new LinearLayout(game);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = sliderText(Gravity.START);
        name.setText(label);
        row.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        SeekBar bar = new SeekBar(game);
        bar.setMax(max - min);
        bar.setProgress(clamp(value, min, max) - min);
        bar.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.rgb(99, 99, 102)));
        bar.setContentDescription(game.getString(label));
        row.addView(bar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        TextView shown = sliderText(Gravity.END);
        shown.setText(clamp(value, min, max) + unit);
        row.addView(shown, new LinearLayout.LayoutParams(dp(38), ViewGroup.LayoutParams.WRAP_CONTENT));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    shown.setText((min + progress) + unit);
                    listener.onValue(min + progress, false);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                listener.onValue(min + seekBar.getProgress(), true);
                prefs.edit().putInt(KEY_WIDTH, widthDp).putInt(KEY_OPACITY, opacityPercent)
                        .putInt(KEY_LEFT, leftPx).putInt(KEY_TOP, topPx).apply();
            }
        });
        parent.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private TextView sliderText(int gravity) {
        TextView text = new TextView(game);
        text.setTextColor(Color.rgb(199, 199, 204));
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        text.setGravity(gravity);
        text.setMaxLines(1);
        return text;
    }

    private void toggleSettings() {
        settings.setVisibility(settings.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        applyBounds();
    }

    /** Applies the current size, moving the panel only as far as needed to stay on screen. */
    private void applyBounds() {
        int[] area = areaSize();
        leftPx = clamp(leftPx, 0, Math.max(0, area[0] - panelWidth()));
        topPx = clamp(topPx, 0, Math.max(0, area[1] - panelHeight()));
        if (handle != null) {
            handle.updateLayout(panelWidth(), panelHeight(), leftPx, topPx);
        }
    }

    private int panelWidth() {
        return Math.min(dp(widthDp), areaSize()[0]);
    }

    private int panelHeight() {
        boolean open = settings != null && settings.getVisibility() == View.VISIBLE;
        return dp(HEIGHT_DP + (open ? SETTINGS_HEIGHT_DP : 0));
    }

    private LinearLayout.LayoutParams weighted(float weight, int leftMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        params.leftMargin = leftMargin;
        return params;
    }

    private TextView mouseButton(String label, byte button, boolean wheel) {
        TextView view = new TextView(game);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(Color.rgb(99, 99, 102), 12, 0));
        states.addState(new int[]{}, rounded(Color.rgb(58, 58, 60), 12, 0));
        view.setBackground(states);
        if (wheel) {
            attachWheelButton(view);
        } else {
            attachHoldButton(view, button);
        }
        return view;
    }

    // ---- Touch handling ----

    @SuppressLint("ClickableViewAccessibility")
    private void attachMover(View header) {
        header.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            float downY;
            int startLeft;
            int startTop;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startLeft = leftPx;
                        startTop = topPx;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        int[] area = areaSize();
                        leftPx = clamp(startLeft + Math.round(e.getRawX() - downX), 0, Math.max(0, area[0] - panelWidth()));
                        topPx = clamp(startTop + Math.round(e.getRawY() - downY), 0, Math.max(0, area[1] - panelHeight()));
                        if (handle != null) {
                            handle.updateLayout(panelWidth(), panelHeight(), leftPx, topPx);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        prefs.edit().putInt(KEY_LEFT, leftPx).putInt(KEY_TOP, topPx).apply();
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachTrackpad(View pad) {
        final float slop = dp(8);
        pad.setOnTouchListener(new View.OnTouchListener() {
            long downTime;
            float startX;
            float startY;
            float lastX;
            float lastY;
            long lastMoveTime;
            float travel;
            int maxPointers;
            boolean scrolling;
            boolean dragging;
            long lastTapUp;
            float lastTapX;
            float lastTapY;
            float accX;
            float accY;
            float scrollAcc;
            float hScrollAcc;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        fadeHint();
                        downTime = e.getEventTime();
                        startX = lastX = e.getX();
                        startY = lastY = e.getY();
                        lastMoveTime = downTime;
                        travel = 0;
                        maxPointers = 1;
                        scrolling = false;
                        accX = accY = scrollAcc = hScrollAcc = 0;
                        // Tap, then put the finger back down: hold the left button and drag.
                        dragging = downTime - lastTapUp < DOUBLE_TAP_MS
                                && Math.hypot(startX - lastTapX, startY - lastTapY) < dp(40);
                        if (dragging) {
                            press(MouseButtonPacket.BUTTON_LEFT, true);
                        }
                        return true;
                    case MotionEvent.ACTION_POINTER_DOWN:
                        maxPointers = Math.max(maxPointers, e.getPointerCount());
                        lastX = centroidX(e);
                        lastY = centroidY(e);
                        return true;
                    case MotionEvent.ACTION_POINTER_UP: {
                        // Keep following the fingers that are left, without a jump.
                        int up = e.getActionIndex();
                        float sx = 0;
                        float sy = 0;
                        int n = 0;
                        for (int i = 0; i < e.getPointerCount(); i++) {
                            if (i != up) {
                                sx += e.getX(i);
                                sy += e.getY(i);
                                n++;
                            }
                        }
                        if (n > 0) {
                            lastX = sx / n;
                            lastY = sy / n;
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE: {
                        float x = centroidX(e);
                        float y = centroidY(e);
                        float dx = x - lastX;
                        float dy = y - lastY;
                        lastX = x;
                        lastY = y;
                        travel += (float) Math.hypot(dx, dy);
                        long now = e.getEventTime();
                        long dt = Math.max(1, now - lastMoveTime);
                        lastMoveTime = now;
                        if (e.getPointerCount() >= 2) {
                            if (travel > slop) {
                                scrolling = true;
                            }
                            if (scrolling) {
                                scroll(dx, dy);
                            }
                            return true;
                        }
                        if (scrolling) {
                            return true; // the last finger of a scroll: don't turn it into movement
                        }
                        float speed = (float) Math.hypot(dx, dy) / dt / density; // dp per ms
                        float accel = 1f + Math.max(0f, Math.min(2f, (speed - 0.25f) * 1.2f));
                        float gain = sensitivity() * accel * 1.3f;
                        accX += dx * gain;
                        accY += dy * gain;
                        int mx = (int) accX;
                        int my = (int) accY;
                        if (mx != 0 || my != 0) {
                            accX -= mx;
                            accY -= my;
                            NvConnection conn = game.getConnection();
                            if (conn != null) {
                                conn.sendMouseMove((short) mx, (short) my);
                            }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        long duration = e.getEventTime() - downTime;
                        if (dragging) {
                            press(MouseButtonPacket.BUTTON_LEFT, false);
                            dragging = false;
                            lastTapUp = 0; // a second tap ends it; a third doesn't start another drag
                        } else if (maxPointers >= 2) {
                            if (!scrolling && travel < slop * 2 && duration < TWO_FINGER_TAP_MS) {
                                click(v, MouseButtonPacket.BUTTON_RIGHT);
                            }
                        } else if (travel < slop && duration < TAP_MS) {
                            click(v, MouseButtonPacket.BUTTON_LEFT);
                            lastTapUp = e.getEventTime();
                            lastTapX = e.getX();
                            lastTapY = e.getY();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        if (dragging) {
                            press(MouseButtonPacket.BUTTON_LEFT, false);
                            dragging = false;
                        }
                        return true;
                    default:
                        return true;
                }
            }

            private void scroll(float dx, float dy) {
                NvConnection conn = game.getConnection();
                // Content follows the fingers, like a phone (and a precision touchpad).
                if (Math.abs(dy) >= Math.abs(dx)) {
                    scrollAcc += dy * SCROLL_PER_PX / density;
                    int amount = (int) scrollAcc;
                    if (amount != 0 && conn != null) {
                        scrollAcc -= amount;
                        conn.sendMouseHighResScroll((short) amount);
                    }
                } else {
                    hScrollAcc -= dx * SCROLL_PER_PX / density;
                    int amount = (int) hScrollAcc;
                    if (amount != 0 && conn != null) {
                        hScrollAcc -= amount;
                        conn.sendMouseHighResHScroll((short) amount);
                    }
                }
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachHoldButton(View view, byte button) {
        view.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    press(button, true);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    press(button, false);
                    return true;
                default:
                    return true;
            }
        });
    }

    /** The middle button: a tap middle-clicks, dragging it up or down scrolls. */
    @SuppressLint("ClickableViewAccessibility")
    private void attachWheelButton(View view) {
        final float slop = dp(6);
        view.setOnTouchListener(new View.OnTouchListener() {
            float startY;
            float lastY;
            boolean scrolled;
            float acc;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        startY = lastY = e.getY();
                        scrolled = false;
                        acc = 0;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = e.getY() - lastY;
                        lastY = e.getY();
                        if (!scrolled && Math.abs(e.getY() - startY) > slop) {
                            scrolled = true;
                        }
                        if (scrolled) {
                            // A wheel under the thumb: pushing up scrolls up.
                            acc -= dy * SCROLL_PER_PX * 1.6f / density;
                            int amount = (int) acc;
                            NvConnection conn = game.getConnection();
                            if (amount != 0 && conn != null) {
                                acc -= amount;
                                conn.sendMouseHighResScroll((short) amount);
                            }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        v.setPressed(false);
                        if (!scrolled) {
                            click(v, MouseButtonPacket.BUTTON_MIDDLE);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    // ---- Sending ----

    private void click(View v, byte button) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        press(button, true);
        press(button, false);
    }

    private void press(byte button, boolean down) {
        if (button < 0 || button >= held.length || held[button] == down) {
            return;
        }
        held[button] = down;
        NvConnection conn = game.getConnection();
        if (conn == null) {
            LimeLog.info("Floating mouse: button " + button + (down ? " down" : " up") + " (no stream)");
            return;
        }
        if (down) {
            conn.sendMouseButtonDown(button);
        } else {
            conn.sendMouseButtonUp(button);
        }
    }

    private void releaseAll() {
        for (byte b = 1; b < held.length; b++) {
            press(b, false);
        }
    }

    // ---- Helpers ----

    private void fadeHint() {
        if (hint != null && hint.getAlpha() > 0f) {
            hint.animate().alpha(0f).setDuration(200).start();
        }
    }

    private float sensitivity() {
        return game.getTouchpadSensitivityPercent() / 100f;
    }

    private static float centroidX(MotionEvent e) {
        float sum = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            sum += e.getX(i);
        }
        return sum / e.getPointerCount();
    }

    private static float centroidY(MotionEvent e) {
        float sum = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            sum += e.getY(i);
        }
        return sum / e.getPointerCount();
    }

    private int[] areaSize() {
        OverlayContainer container = OverlayManager.getInstance().getContainer(game);
        if (container != null && container.getWidth() > 0 && container.getHeight() > 0) {
            return new int[]{container.getWidth(), container.getHeight()};
        }
        return new int[]{game.getResources().getDisplayMetrics().widthPixels,
                game.getResources().getDisplayMetrics().heightPixels};
    }

    private GradientDrawable rounded(int color, int radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) {
            d.setStroke(Math.max(1, Math.round(density * 0.75f)), strokeColor);
        }
        return d;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
