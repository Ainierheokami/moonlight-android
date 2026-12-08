package com.limelight.utils;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayList;

/**
 * The in-activity surface shared by app-owned dialogs and toasts.
 *
 * <p>Keeping both layers in the same view hierarchy is intentional. Android dialogs created
 * with {@code Dialog(Activity)} are separate windows and cannot be reliably covered by another
 * application window. App-owned dialogs therefore use this container too, with the toast layer
 * always added after the dialog layer.</p>
 */
public final class OverlayContainer extends FrameLayout {
    private static final int DIM_COLOR = 0x66000000;
    private static final int DIALOG_HORIZONTAL_MARGIN_DP = 20;
    private static final int DEFAULT_DIALOG_MAX_WIDTH_DP = 560;

    private final FrameLayout dialogLayer;
    private final FrameLayout toastLayer;
    private final ArrayList<DialogEntry> dialogEntries = new ArrayList<>();
    private View dimView;

    public OverlayContainer(Context context) {
        super(context);

        setClipChildren(false);
        setClipToPadding(false);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        dialogLayer = new FrameLayout(context);
        dialogLayer.setClipChildren(false);
        dialogLayer.setClipToPadding(false);
        dialogLayer.setClickable(false);
        addView(dialogLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        toastLayer = new FrameLayout(context);
        toastLayer.setClipChildren(false);
        toastLayer.setClipToPadding(false);
        toastLayer.setClickable(false);
        addView(toastLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        toastLayer.bringToFront();
    }

    /**
     * Adds an app-owned dialog below the toast layer.
     *
     * @param dialogView the already inflated dialog content
     * @param maxWidthDp maximum width of the dialog content
     * @param cancelable whether the back key may invoke {@code onBackPressed}
     * @param onBackPressed callback for a cancelable back press
     */
    public DialogHandle addDialogView(View dialogView, int maxWidthDp,
                                      boolean cancelable, Runnable onBackPressed) {
        return addDialogView(dialogView, maxWidthDp, 0, cancelable, onBackPressed);
    }

    public DialogHandle addDialogView(View dialogView, int maxWidthDp, int maxHeightDp,
                                      boolean cancelable, boolean cancelOnTouchOutside,
                                      Runnable onDismiss) {
        return addDialogViewInternal(dialogView, maxWidthDp, maxHeightDp, cancelable,
                cancelOnTouchOutside, onDismiss);
    }

    /**
     * Adds a dialog with an optional fixed maximum height. A fixed height is useful for large
     * editor panels that already contain their own scrolling child.
     */
    public DialogHandle addDialogView(View dialogView, int maxWidthDp, int maxHeightDp,
                                      boolean cancelable, Runnable onBackPressed) {
        return addDialogViewInternal(dialogView, maxWidthDp, maxHeightDp, cancelable,
                false, onBackPressed);
    }

    private DialogHandle addDialogViewInternal(View dialogView, int maxWidthDp, int maxHeightDp,
                                               boolean cancelable, boolean cancelOnTouchOutside,
                                               Runnable onDismiss) {
        return addDialogViewInternal(dialogView, maxWidthDp, maxHeightDp, cancelable,
                cancelOnTouchOutside, onDismiss, true,
                android.view.Gravity.CENTER, 0, 0);
    }

    /**
     * Adds a non-dimming, freely positioned overlay view to the same layer used by dialogs.
     * This is used for app-owned floating panels that used to be implemented with a separate
     * {@code Dialog} window.
     */
    public DialogHandle addOverlayView(View overlayView, int widthPx, int heightPx,
                                       int leftPx, int topPx, boolean cancelable,
                                       Runnable onBackPressed) {
        return addDialogViewInternal(overlayView, widthPx, heightPx, cancelable,
                false, onBackPressed, false,
                android.view.Gravity.TOP | android.view.Gravity.START, leftPx, topPx);
    }

    /**
     * Adds a full-screen app-owned dialog to the unified overlay hierarchy.
     * Unlike an Android {@code Dialog}, this view remains in the Activity's decor hierarchy,
     * so the toast layer can always be rendered above it.
     */
    public DialogHandle addFullScreenDialogView(View dialogView, boolean cancelable,
                                                boolean cancelOnTouchOutside,
                                                Runnable onDismiss) {
        return addDialogViewInternal(dialogView, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, cancelable, cancelOnTouchOutside,
                onDismiss, true, android.view.Gravity.TOP | android.view.Gravity.START, 0, 0);
    }

    private DialogHandle addDialogViewInternal(View dialogView, int width, int height,
                                               boolean cancelable, boolean cancelOnTouchOutside,
                                               Runnable onDismiss, boolean dimBehind, int gravity,
                                               int leftMargin, int topMargin) {
        if (dialogView == null) {
            throw new IllegalArgumentException("dialogView must not be null");
        }
        if (dialogView.getParent() != null) {
            throw new IllegalStateException("dialogView already has a parent");
        }

        if (dimBehind) {
            ensureDimView();
        }

        if (gravity == android.view.Gravity.CENTER) {
            width = calculateDialogWidth(width <= 0 ? DEFAULT_DIALOG_MAX_WIDTH_DP : width);
            height = calculateDialogHeight(height);
        }
        else {
            // MATCH_PARENT (a full-screen page) is negative too: keep it, only 0 means "fit".
            if (width != ViewGroup.LayoutParams.MATCH_PARENT) {
                width = width <= 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : width;
            }
            if (height != ViewGroup.LayoutParams.MATCH_PARENT) {
                height = height <= 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : height;
            }
        }
        FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(
                width,
                height,
                gravity);
        layoutParams.leftMargin = leftMargin;
        layoutParams.topMargin = topMargin;
        dialogView.setClickable(true);
        dialogView.setFocusable(true);
        dialogView.setFocusableInTouchMode(true);
        dialogView.setElevation(dp(16));

        // Non-modal floating panels are hosted next to this container (below it) instead of
        // inside it. This container covers the whole screen, so if it owned a pointer that is
        // held on a panel (e.g. holding Alt on the floating keyboard), any further pointer that
        // lands inside its bounds would be assigned to it too and never reach the stream view.
        // Hosting the panel directly keeps the touch target limited to the panel's own bounds.
        ViewGroup host = dialogLayer;
        if (!dimBehind && getParent() instanceof ViewGroup) {
            host = (ViewGroup) getParent();
            host.addView(dialogView, Math.max(0, host.indexOfChild(this)), layoutParams);
        }
        else {
            dialogLayer.addView(dialogView, layoutParams);
        }

        DialogEntry entry = new DialogEntry(dialogView, host, cancelable, cancelOnTouchOutside,
                onDismiss, dimBehind);
        dialogEntries.add(entry);

        setFocusableInTouchMode(true);
        requestFocus();
        bringToFront();
        toastLayer.bringToFront();
        DialogHandle handle = new DialogHandle(this, entry);
        entry.handle = handle;
        return handle;
    }

    /** True if (x, y) in decor coordinates is on a visible non-modal floating panel. */
    public boolean isFloatingPanelAt(float x, float y) {
        android.graphics.Rect rect = new android.graphics.Rect();
        for (DialogEntry entry : dialogEntries) {
            if (entry.dimBehind || entry.view.getVisibility() != View.VISIBLE
                    || entry.view.getParent() != entry.host) {
                continue;
            }
            entry.view.getHitRect(rect);
            if (rect.contains((int) x, (int) y)) {
                return true;
            }
        }
        return false;
    }

    /** Adds or replaces the single currently visible toast view. */
    public void setToastView(View toastView) {
        if (toastView == null) {
            clearToastView(null);
            return;
        }
        if (toastView.getParent() != null) {
            throw new IllegalStateException("toastView already has a parent");
        }

        toastLayer.removeAllViews();
        FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        int horizontalMargin = dp(16);
        layoutParams.leftMargin = horizontalMargin;
        layoutParams.rightMargin = horizontalMargin;
        layoutParams.bottomMargin = dp(48);
        toastLayer.addView(toastView, layoutParams);
        toastLayer.bringToFront();
    }

    /** Removes the toast if it is the current child, or all toast children when expected is null. */
    public void clearToastView(View expected) {
        if (expected == null) {
            toastLayer.removeAllViews();
            return;
        }
        if (expected.getParent() == toastLayer) {
            toastLayer.removeView(expected);
        }
    }

    public boolean hasToastView() {
        return toastLayer.getChildCount() > 0;
    }

    public boolean hasDialogs() {
        return !dialogEntries.isEmpty();
    }

    private void removeDialog(DialogHandle handle) {
        if (handle == null || handle.owner != this || handle.entry == null) {
            return;
        }

        DialogEntry entry = handle.entry;
        if (!dialogEntries.remove(entry)) {
            handle.entry = null;
            return;
        }

        if (entry.view.getParent() == entry.host) {
            entry.host.removeView(entry.view);
        }
        handle.entry = null;

        if (!hasDimDialog()) {
            if (dimView != null && dimView.getParent() == dialogLayer) {
                dialogLayer.removeView(dimView);
            }
        }

        if (dialogEntries.isEmpty()) {
            clearFocus();
            setFocusableInTouchMode(false);
        }
        else {
            setFocusableInTouchMode(true);
            requestFocus();
        }
    }

    private void ensureDimView() {
        if (dimView == null) {
            dimView = new View(getContext());
            dimView.setBackground(new ColorDrawable(DIM_COLOR));
            dimView.setClickable(true);
            dimView.setFocusable(false);
            dimView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (dialogEntries.isEmpty()) {
                        return;
                    }

                    DialogEntry entry = dialogEntries.get(dialogEntries.size() - 1);
                    if (!entry.cancelOnTouchOutside) {
                        return;
                    }
                    if (entry.onBackPressed != null) {
                        entry.onBackPressed.run();
                    }
                    else if (entry.handle != null) {
                        entry.handle.remove();
                    }
                }
            });
        }
        if (dimView.getParent() != dialogLayer) {
            dialogLayer.addView(dimView, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    private boolean hasDimDialog() {
        for (DialogEntry entry : dialogEntries) {
            if (entry.dimBehind) {
                return true;
            }
        }
        return false;
    }

    private int calculateDialogWidth(int maxWidthDp) {
        int availableWidth = getResources().getDisplayMetrics().widthPixels
                - (2 * dp(DIALOG_HORIZONTAL_MARGIN_DP));
        return Math.max(dp(240), Math.min(dp(maxWidthDp), availableWidth));
    }

    private int calculateDialogHeight(int maxHeightDp) {
        if (maxHeightDp <= 0) {
            return ViewGroup.LayoutParams.WRAP_CONTENT;
        }

        int availableHeight = getResources().getDisplayMetrics().heightPixels
                - (2 * dp(DIALOG_HORIZONTAL_MARGIN_DP));
        return Math.max(dp(160), Math.min(dp(maxHeightDp), availableHeight));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    /**
     * Back from the activity (the key went to the stream, not to a focused dialog): the top modal
     * dialog gets it. Returns false when none is open.
     */
    public boolean handleBack() {
        // Only modal dialogs and pages; floating panels (touch test, floating keyboard) stay open
        // and leave Back to the stream.
        for (int i = dialogEntries.size() - 1; i >= 0; i--) {
            DialogEntry entry = dialogEntries.get(i);
            if (!entry.dimBehind) {
                continue;
            }
            if (entry.cancelable && entry.onBackPressed != null) {
                entry.onBackPressed.run();
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && !dialogEntries.isEmpty()) {
            DialogEntry entry = dialogEntries.get(dialogEntries.size() - 1);
            if (event.getAction() == KeyEvent.ACTION_UP
                    && entry.cancelable && entry.onBackPressed != null) {
                entry.onBackPressed.run();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    public static final class DialogHandle {
        private final OverlayContainer owner;
        private DialogEntry entry;

        private DialogHandle(OverlayContainer owner, DialogEntry entry) {
            this.owner = owner;
            this.entry = entry;
        }

        public void remove() {
            owner.removeDialog(this);
        }

        public boolean isShowing() {
            return entry != null && entry.view.getParent() == entry.host;
        }

        /** Updates a freely positioned overlay view without creating another Window. */
        public void updateLayout(int widthPx, int heightPx, int leftPx, int topPx) {
            owner.updateLayout(this, widthPx, heightPx, leftPx, topPx);
        }
    }

    private void updateLayout(DialogHandle handle, int widthPx, int heightPx,
                              int leftPx, int topPx) {
        if (handle == null || handle.owner != this || handle.entry == null) {
            return;
        }

        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams)
                handle.entry.view.getLayoutParams();
        params.width = widthPx <= 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : widthPx;
        params.height = heightPx <= 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : heightPx;
        params.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        params.leftMargin = leftPx;
        params.topMargin = topPx;
        handle.entry.view.setLayoutParams(params);
    }

    private static final class DialogEntry {
        private final View view;
        private final ViewGroup host;
        private final boolean cancelable;
        private final boolean cancelOnTouchOutside;
        private final Runnable onBackPressed;
        private final boolean dimBehind;
        private DialogHandle handle;

        private DialogEntry(View view, ViewGroup host, boolean cancelable,
                            boolean cancelOnTouchOutside, Runnable onBackPressed,
                            boolean dimBehind) {
            this.view = view;
            this.host = host;
            this.cancelable = cancelable;
            this.cancelOnTouchOutside = cancelOnTouchOutside;
            this.onBackPressed = onBackPressed;
            this.dimBehind = dimBehind;
        }
    }
}
