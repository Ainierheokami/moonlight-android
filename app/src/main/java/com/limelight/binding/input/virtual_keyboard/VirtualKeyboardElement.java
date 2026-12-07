/**
 * Created by Karim Mreisi.
 */

package com.limelight.binding.input.virtual_keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.GestureDetector;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import org.json.JSONException;
import org.json.JSONObject;

import com.limelight.R;
import com.limelight.heokami.GameGridLines;
import com.limelight.heokami.VirtualKeyboardMenu;

public abstract class VirtualKeyboardElement extends View {

    public int elementId;
    public int layer;
    public String vk_code;
    public String text;
    public int icon;
    public float radius;
    public int opacity;
    public ButtonType buttonType = ButtonType.Button;
    public JSONObject buttonData;
    public Boolean isHide = false;
    public int group = -1;
    private int pressedLeft;
    private int pressedTop;
    private boolean edgeCollapsed = false;
    private int edgeCollapsedSide = VirtualKeyboard.EDGE_NONE;
    private int visibilityBeforeEdgeCollapse = VISIBLE;



    protected VirtualKeyboard virtualKeyboard;


    private final Paint paint = new Paint();

    public int normalColor = 0xF0888888;
    public int pressedColor = 0xF00000FF;
    private final int configMoveColor = 0xF0FF0000;
    private final int configResizeColor = 0xF0FF00FF;
    private final int configSettingsColor = 0xF090e494;
    private final int configSelectedColor = 0xF000FF00;

    protected int startSize_x;
    protected int startSize_y;

    float position_pressed_x = 0;
    float position_pressed_y = 0;

    private enum Mode {
        Normal,
        Resize,
        Move,
        Settings,
        NewSettings
    }

    public enum ButtonType {
        Button(R.string.button_type_button),
        HotKeys(R.string.button_type_hot_keys),
        JoyStick(R.string.button_type_joystick),
        TouchPad(R.string.button_type_touch_pad),
        MouseWheel(R.string.button_type_mouse_wheel),
        RightClickModifier(R.string.button_type_right_click_modifier);

        @StringRes
        private final int displayNameRes;

        ButtonType(@StringRes int displayNameRes) {
            this.displayNameRes = displayNameRes;
        }

        public String getDisplayName(Context context) {
            return context.getString(displayNameRes);
        }
    }

    private Mode currentMode = Mode.Normal;

    // 网格吸附
    protected GameGridLines gridLines;
    public void setGridLines(GameGridLines gridLines) {
        this.gridLines = gridLines;
    }

    private int snapToGrid(int value, int gridSize) {
        if (gridSize == 0) return value; // 避免除以 0
        int gridValue = value / gridSize; // 计算 value 位于哪个网格单元格
        int offset = value - gridValue * gridSize; // 计算 value 与最近的网格线的偏移量
        if (Math.abs(offset) < gridLines.getSnapThreshold() && gridLines.getVisibility() == View.VISIBLE ) { // 判断偏移量是否小于阈值
            return gridValue * gridSize; // 吸附到最近的网格线
        } else {
            return value; // 不吸附
        }
    }

    protected VirtualKeyboardElement(VirtualKeyboard virtualKeyboard, Context context, int elementId, int layer){
        super(context);
        this.virtualKeyboard = virtualKeyboard;
        this.elementId = elementId;
        this.layer = layer;
        this.text = "";
        this.icon = -1;
        this.vk_code = "";
        this.radius = 10f;
        this.opacity = 85;
        try {
            this.buttonData = new JSONObject("{}");
        }catch (JSONException e){
            Log.e("heokami", e.toString(), e);
        }
        gestureDetector = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                // 必须重写 onDown() 方法，否则其他手势检测无效
                actionEnableMove();
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                // 单击事件
                Log.d("Gesture", "Single Tap");
                actionEnableMove();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                // 双击事件
                Log.d("Gesture", "Double Tap");
                actionEnableSettings();
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                // 长按事件
                Log.d("Gesture", "Long Press");
                actionEnableResize();
            }
        });
    }

    protected void moveGroupElement(int pressed_x, int pressed_y, int x, int y) {
        if (currentMode != Mode.Move || !virtualKeyboard.groupMove) {
            return;
        }
        for (VirtualKeyboardElement element : virtualKeyboard.getElements()) {
            if (group != -1 && element.group == group && element.elementId != elementId) {
                element.moveElementNoMax(pressed_x, pressed_y, x, y);
            }
        }
    }

    protected void moveElement(int pressed_x, int pressed_y, int x, int y) {
        int newPos_x = (int) getX() + x - pressed_x;
        int newPos_y = (int) getY() + y - pressed_y;

        // 吸附逻辑
        newPos_x = snapToGrid(newPos_x, gridLines.getCellWidth());
        newPos_y = snapToGrid(newPos_y, gridLines.getCellHeight());

        Log.d("vk", "吸附："+newPos_x+","+newPos_y+"cell:"+gridLines.getCellWidth()+","+gridLines.getCellHeight());

        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) getLayoutParams();

        //边界检测
        FrameLayout parent = (FrameLayout)getParent();

        int maxX = parent.getWidth() - getWidth();
        int maxY = parent.getHeight() - getHeight();

        layoutParams.leftMargin = Math.max(0, Math.min(newPos_x, maxX));
        layoutParams.topMargin = Math.max(0, Math.min(newPos_y, maxY));
        layoutParams.rightMargin = 0;
        layoutParams.bottomMargin = 0;

        requestLayout();
        moveGroupElement(pressed_x, pressed_y, x , y);
    }

    protected void moveElementNoMax(int pressed_x, int pressed_y, int x, int y) {
        int newPos_x = (int) getX() + x - pressed_x;
        int newPos_y = (int) getY() + y - pressed_y;

        // 吸附逻辑
        newPos_x = snapToGrid(newPos_x, gridLines.getCellWidth());
        newPos_y = snapToGrid(newPos_y, gridLines.getCellHeight());

        Log.d("vk", "吸附："+newPos_x+","+newPos_y+"cell:"+gridLines.getCellWidth()+","+gridLines.getCellHeight());

        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) getLayoutParams();

        layoutParams.leftMargin = newPos_x;
        layoutParams.topMargin = newPos_y;
        layoutParams.rightMargin = 0;
        layoutParams.bottomMargin = 0;

        requestLayout();
        moveGroupElement(pressed_x, pressed_y, x , y);
    }

    protected void resizeElement(int pressed_x, int pressed_y, int width, int height) {
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) getLayoutParams();

        int newHeight = height + (startSize_y - pressed_y);
        int newWidth = width + (startSize_x - pressed_x);

        // 吸附逻辑 - 宽度和高度都需要吸附
        newWidth = snapToGrid(newWidth, gridLines.getCellWidth());
        newHeight = snapToGrid(newHeight, gridLines.getCellHeight());

        Log.d("vk", "resize吸附："+newWidth+","+newHeight+"cell:"+gridLines.getCellWidth()+","+gridLines.getCellHeight());

        layoutParams.height = Math.max(20, newHeight); // 保证最小尺寸
        layoutParams.width = Math.max(20, newWidth);   // 保证最小尺寸

        requestLayout();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        onElementDraw(canvas);

        if (currentMode != Mode.Normal) {
            paint.setColor(configSelectedColor);
            paint.setStrokeWidth(getDefaultStrokeWidth());
            paint.setStyle(Paint.Style.STROKE);

            canvas.drawRect(paint.getStrokeWidth(), paint.getStrokeWidth(),
                    getWidth()-paint.getStrokeWidth(), getHeight()-paint.getStrokeWidth(),
                    paint);
        }

        super.onDraw(canvas);
    }

    /*
    protected void actionShowNormalColorChooser() {
        AmbilWarnaDialog colorDialog = new AmbilWarnaDialog(getContext(), normalColor, true, new AmbilWarnaDialog.OnAmbilWarnaListener() {
            @Override
            public void onCancel(AmbilWarnaDialog dialog)
            {}

            @Override
            public void onOk(AmbilWarnaDialog dialog, int color) {
                normalColor = color;
                invalidate();
            }
        });
        colorDialog.show();
    }

    protected void actionShowPressedColorChooser() {
        AmbilWarnaDialog colorDialog = new AmbilWarnaDialog(getContext(), normalColor, true, new AmbilWarnaDialog.OnAmbilWarnaListener() {
            @Override
            public void onCancel(AmbilWarnaDialog dialog) {
            }

            @Override
            public void onOk(AmbilWarnaDialog dialog, int color) {
                pressedColor = color;
                invalidate();
            }
        });
        colorDialog.show();
    }
    */

    protected void actionEnableMove() {
        currentMode = Mode.Move;
    }

    protected void actionEnableResize() {
        currentMode = Mode.Resize;
    }

    protected void actionEnableSettings() {
        currentMode = Mode.Settings;
        Context context = getContext();
        new com.limelight.heokami.editor.ButtonEditor(context, virtualKeyboard, this, null).show();
    }

    protected void actionCancel() {
        currentMode = Mode.Normal;
        invalidate();
    }

    public boolean shouldHandleEdgeHideGestureEvent(MotionEvent event) {
        return virtualKeyboard.handleEdgeHideGesture(this, (int) (getX() + event.getX()), (int) (getY() + event.getY()));
    }

    protected int getDefaultColor() {
        // 编辑模式不改变按钮本身颜色，由遮罩与提示承担视觉反馈
        if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.NewSettingButtons) {
            return normalColor;
        }
        if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.MoveButtons)
            return configMoveColor;
        else if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.ResizeButtons)
            return configResizeColor;
        else if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.SettingsButtons)
            return configSettingsColor;
        else
            return normalColor;
    }

    protected int getDefaultStrokeWidth() {
        DisplayMetrics screen = getResources().getDisplayMetrics();
        return (int)(screen.heightPixels*0.004f);
    }

    public int getLeftMargin() {
        return ((FrameLayout.LayoutParams) getLayoutParams()).leftMargin;
    }

    public int getTopMargin() {
        return ((FrameLayout.LayoutParams) getLayoutParams()).topMargin;
    }

    protected GestureDetector gestureDetector;
    public GestureDetector getGestureDetector() {

        return gestureDetector;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // Ignore secondary touches on controls
        //
        // NB: We can get an additional pointer down if the user touches a non-StreamView area
        // while also touching an OSC control, even if that pointer down doesn't correspond to
        // an area of the OSC control.
        if (event.getActionIndex() != 0 &&
                buttonType != ButtonType.TouchPad &&
                buttonType != ButtonType.RightClickModifier) {
            return true;
        }

        if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.Active) {
            if (virtualKeyboard.shouldHandleEdgeHideGesture(this)) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        virtualKeyboard.handleEdgeHideGestureDown(
                                (int) (getX() + event.getX()),
                                (int) (getY() + event.getY()));
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (shouldHandleEdgeHideGestureEvent(event)) {
                            MotionEvent cancelEvent = MotionEvent.obtain(event);
                            cancelEvent.setAction(MotionEvent.ACTION_CANCEL);
                            onElementTouchEvent(cancelEvent);
                            cancelEvent.recycle();
                            virtualKeyboard.handleEdgeHideGestureEnd();
                            return true;
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        virtualKeyboard.handleEdgeHideGestureEnd();
                        break;
                    default:
                        break;
                }
            }
            return onElementTouchEvent(event);
        }
        else if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.NewSettingButtons) {
            getGestureDetector().onTouchEvent(event);
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                position_pressed_x = event.getX();
                position_pressed_y = event.getY();
                startSize_x = getWidth();
                startSize_y = getHeight();
                pressedLeft = getLeftMargin();
                pressedTop = getTopMargin();

                virtualKeyboard.onEditElementPressed(this);
                if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.MoveButtons){
                    actionEnableMove();
                }
                else if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.ResizeButtons) {
                    actionEnableResize();
                }
                else if (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.SettingsButtons){
                    actionEnableSettings();
                }

                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                switch (currentMode) {
                    case Move: {
                        moveElement(
                                (int) position_pressed_x,
                                (int) position_pressed_y,
                                (int) event.getX(),
                                (int) event.getY());
                        break;
                    }
                    case Resize: {
                        resizeElement(
                                (int) position_pressed_x,
                                (int) position_pressed_y,
                                (int) event.getX(),
                                (int) event.getY());
                        break;
                    }
                    case Settings: {
//                        Context context = getContext();
//                        VirtualKeyboardMenu virtualKeyboardMenu = new VirtualKeyboardMenu(context);
//                        virtualKeyboardMenu.showMenu();
                        break;
                    }
                    case Normal: {
                        break;
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP: {
                actionCancel();
                // Only a real move or resize is an undo step; a tap that selects is not.
                if (getLeftMargin() != pressedLeft || getTopMargin() != pressedTop
                        || getLayoutParams().width != startSize_x || getLayoutParams().height != startSize_y) {
                    virtualKeyboard.addHistory();
                }
                virtualKeyboard.onEditElementReleased(this);
                return true;
            }
            default: {
            }
        }
        return true;
    }

    abstract protected void onElementDraw(Canvas canvas);

    abstract public boolean onElementTouchEvent(MotionEvent event);

    public void setText(String text) {
        this.text = text;
        invalidate();
    }

    public void setIcon(int id) {
        this.icon = id;
        invalidate();
    }

    public void setLayer(int layer) {
        this.layer = layer;
        invalidate();
    }

    public void setVkCode(String vk_code) {
        this.vk_code = vk_code;
        invalidate();
    }

    public void setRadius(float radius) {
        this.radius = radius;
        invalidate();
    }

    public void setColors(int normalColor, int pressedColor) {
        this.normalColor = normalColor;
        this.pressedColor = pressedColor;
        invalidate();
    }

    public void setType(ButtonType type) {
        this.buttonType = type;
    }

    public void setOpacity(int opacity) {
        int hexOpacity = opacity * 255 / 100;
        this.opacity = opacity;
        this.normalColor = (hexOpacity << 24) | (normalColor & 0x00FFFFFF);
        this.pressedColor = (hexOpacity << 24) | (pressedColor & 0x00FFFFFF);
        invalidate();
    }
    public void setButtonData(JSONObject button_data) {
        this.buttonData = button_data;
    }

    public boolean isEdgeHideEnabled() {
        try {
            return buttonData != null
                    && buttonData.has("EDGE_HIDE_ENABLED")
                    && buttonData.getBoolean("EDGE_HIDE_ENABLED");
        } catch (JSONException e) {
            return false;
        }
    }

    public int getEdgeHideThresholdDp() {
        return getButtonDataInt("EDGE_HIDE_THRESHOLD_DP", 5, 4, 240);
    }

    public int getEdgeHideEdgeZoneDp() {
        return getButtonDataInt("EDGE_HIDE_EDGE_ZONE_DP", 100, 8, 240);
    }

    public int getEdgeRevealHotZoneDp() {
        return getButtonDataInt("EDGE_REVEAL_HOT_ZONE_DP", 100, 8, 160);
    }

    public int getEdgeRevealSwipeThresholdDp() {
        return getButtonDataInt("EDGE_REVEAL_SWIPE_THRESHOLD_DP", 16, 4, 160);
    }

    public int getEdgeRevealTouchSizeDp() {
        return getButtonDataInt("EDGE_REVEAL_TOUCH_SIZE_DP", 100, 24, 240);
    }

    public boolean isEdgeHotZonePreviewEnabled() {
        try {
            return buttonData != null
                    && buttonData.has("EDGE_HOT_ZONE_PREVIEW_ENABLED")
                    && buttonData.getBoolean("EDGE_HOT_ZONE_PREVIEW_ENABLED");
        } catch (JSONException e) {
            return false;
        }
    }

    private int getButtonDataInt(String key, int defaultValue, int minValue, int maxValue) {
        try {
            if (buttonData != null && buttonData.has(key)) {
                return Math.max(minValue, Math.min(maxValue, buttonData.getInt(key)));
            }
        } catch (JSONException ignored) {}
        return defaultValue;
    }

    public boolean isEdgeCollapsed() {
        return edgeCollapsed;
    }

    public int getEdgeCollapsedSide() {
        return edgeCollapsedSide;
    }

    public void setEdgeCollapsed(int edge) {
        edgeCollapsed = true;
        edgeCollapsedSide = edge;
        visibilityBeforeEdgeCollapse = getVisibility();
    }

    public void clearEdgeCollapsed() {
        edgeCollapsed = false;
        edgeCollapsedSide = VirtualKeyboard.EDGE_NONE;
        setVisibility(isHide ? GONE : visibilityBeforeEdgeCollapse);
        invalidate();
    }

    public void setHide(Boolean isHide) {
        this.isHide = isHide;
        if (edgeCollapsed) {
            return;
        }
        if (isHide) {
            this.setVisibility(GONE);
        }else {
            this.setVisibility(VISIBLE);
        }
        invalidate();
    }

    public void setGroup(int group) {
        this.group = group;
        invalidate();
    }

    protected final float getPercent(float value, float percent) {
        return value / 100 * percent;
    }

    protected final int getCorrectWidth() {
        return getWidth() > getHeight() ? getHeight() : getWidth();
    }


    public JSONObject getConfiguration() throws JSONException {
        JSONObject configuration = new JSONObject();

        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) getLayoutParams();

        configuration.put("LEFT", layoutParams.leftMargin);
        configuration.put("TOP", layoutParams.topMargin);
        configuration.put("WIDTH", layoutParams.width);
        configuration.put("HEIGHT", layoutParams.height);
        configuration.put("TEXT", text);
        configuration.put("ICON", icon);
        configuration.put("LAYER", layer);
        configuration.put("VK_CODE", vk_code);
        configuration.put("RADIUS", radius);
        configuration.put("OPACITY", opacity);
        configuration.put("NORMAL_COLOR", normalColor);
        configuration.put("PRESSED_COLOR", pressedColor);
        configuration.put("TYPE", buttonType.toString());
        configuration.put("BUTTON_DATA", buttonData);
        configuration.put("IS_HIDE", isHide);
        configuration.put("GROUP", group);

        return configuration;
    }

    public void loadConfiguration(JSONObject configuration) throws JSONException {
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) getLayoutParams();

        layoutParams.leftMargin = configuration.getInt("LEFT");
        layoutParams.topMargin = configuration.getInt("TOP");
        layoutParams.width = configuration.getInt("WIDTH");
        layoutParams.height = configuration.getInt("HEIGHT");
        setText(configuration.getString("TEXT"));
        setIcon(configuration.getInt("ICON"));
        setLayer(configuration.getInt("LAYER"));
        setVkCode(configuration.getString("VK_CODE"));
        setRadius(configuration.getInt("RADIUS"));
        setColors(configuration.getInt("NORMAL_COLOR"), configuration.getInt("PRESSED_COLOR"));
        setType(ButtonType.valueOf(configuration.getString("TYPE")));
        setButtonData(configuration.getJSONObject("BUTTON_DATA"));
        edgeCollapsed = false;
        edgeCollapsedSide = VirtualKeyboard.EDGE_NONE;

        try {
            setHide(configuration.getBoolean("IS_HIDE"));
            setGroup(configuration.getInt("GROUP"));
            setOpacity(configuration.getInt("OPACITY")); // 必须放在颜色设置之后，因为颜色设置会改变透明度
            // 等待布局完成恢复隐藏
            ViewTreeObserver vto = getViewTreeObserver();
            vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    setVisibility(isHide ? GONE : VISIBLE);
                    getViewTreeObserver().removeOnGlobalLayoutListener(this);
                }
            });
        }catch (JSONException e){
            Log.e("heokami", e.toString(), e);
        }

        requestLayout();
    }
}
