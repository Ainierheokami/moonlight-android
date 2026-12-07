package com.limelight.binding.input.virtual_keyboard;

import com.limelight.R;
import android.content.Context;
import android.util.DisplayMetrics;
import android.util.Log;
import com.limelight.heokami.MacroEditor;
import com.limelight.heokami.VirtualKeyboardVkCode;
import com.limelight.binding.input.touch.TouchMouseButtonOverride;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.preferences.PreferenceConfiguration;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Objects;

/**
 * Builds the keyboard's elements (buttons, touch pads, sticks, triggers, pads) with the
 * listeners that send their input. Moved out of VirtualKeyboardConfigurationLoader, which keeps
 * saving and loading.
 */
public final class VirtualKeyboardElementFactory {
    private VirtualKeyboardElementFactory() {}

    // The default controls are specified using a grid of 128*72 cells at 16:9
    private static int screenScale(int units, int height) {
        return (int) (((float) height / (float) 72) * (float) units);
    }

    public static DigitalButton createDigitalButton(
            final VirtualKeyboard virtualKeyboard,
            final Context context,
            final int elementId, // 唯一标识
            final short vk_code, // 按键
            final int layer, // 层
            final String text, // 文本
            final int icon, // 图标
            final VirtualKeyboardElement.ButtonType buttonType,
            final JSONObject buttonData
    ) {

        DigitalButton button = new DigitalButton(virtualKeyboard, context, elementId, layer);

        button.setText(text);
        button.setIcon(icon);
        button.setVkCode(""+vk_code);
        button.setType(buttonType);
        button.setButtonData(buttonData);

        switch (buttonType) {
            case Button:
                button.addDigitalButtonListener(new DigitalButton.DigitalButtonListener() {
                    @Override
                    public void onClick() {
                        if (vk_code == 0) return;
                        VirtualKeyboard.KeyboardInputContext inputContext = virtualKeyboard.getKeyboardInputContext();
                        inputContext.modifier |= VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(vk_code);
                        virtualKeyboard.sendDownKey(vk_code);
                    }

                    @Override
                    public void onLongClick() {
                        if (vk_code == 0) return;
                        VirtualKeyboard.KeyboardInputContext inputContext =
                                virtualKeyboard.getKeyboardInputContext();
                        inputContext.modifier |= VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(vk_code);

                        virtualKeyboard.sendDownKey(vk_code);
                    }

                    @Override
                    public void onRelease() {
                        if (vk_code == 0) return;
                        VirtualKeyboard.KeyboardInputContext inputContext =
                                virtualKeyboard.getKeyboardInputContext();
                        inputContext.modifier &= (byte) ~VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(vk_code);

                        virtualKeyboard.sendUpKey(vk_code);
                    }
                });
                break;
            case HotKeys:
                // --- BUGFIX: 修复宏无法保存、无法执行最新宏的问题 ---
                // 为 MacroEditor 提供一个回调，用于在宏数据变化时更新按钮的 buttonData
                // 同时，将宏的执行逻辑移到 onClick/onLongClick 内部，确保每次都执行最新的宏
                button.addDigitalButtonListener(new DigitalButton.DigitalButtonListener() {
                    @Override
                    public void onClick() {
                        // 在每次点击时都创建一个新的、临时的 MacroEditor 实例来执行宏。
                        // 这可以确保总是使用最新的 buttonData。
                        // 因为只用于执行，所以监听器传入 null。
                        MacroEditor runner = new MacroEditor(context, button.buttonData, null);
                        runner.runMacroAction(virtualKeyboard);
                    }

                    @Override
                    public void onLongClick() {
                        // 同样，长按时也创建一个新实例来执行。
                        MacroEditor runner = new MacroEditor(context, button.buttonData, null);
                        runner.runMacroAction(virtualKeyboard);
                    }

                    @Override
                    public void onRelease() {
                        // 对于宏按钮，通常在释放时不需要执行任何操作。
                    }
                });
                break;
            case JoyStick:
                button.addDigitalButtonListener(new DigitalButton.DigitalButtonListener() {
                    @Override
                    public void onClick() {
                        Log.d("vk", "onClick"+ vk_code);
                        VirtualKeyboard.ControllerInputContext inputContext = virtualKeyboard.getControllerInputContext();
                        inputContext.inputMap |= vk_code;
                        virtualKeyboard.sendControllerInputContext();
                    }

                    @Override
                    public void onLongClick() {
                        Log.d("vk", "onLongClick"+ vk_code);
                        VirtualKeyboard.ControllerInputContext inputContext = virtualKeyboard.getControllerInputContext();
                        inputContext.inputMap |= 0;
                        virtualKeyboard.sendControllerInputContext();
                    }

                    @Override
                    public void onRelease() {
                        Log.d("vk", "onRelease"+ vk_code);
                        VirtualKeyboard.ControllerInputContext inputContext = virtualKeyboard.getControllerInputContext();
                        inputContext.inputMap &= (short) ~vk_code;
                        inputContext.inputMap &= ~0;
                        virtualKeyboard.sendControllerInputContext();
                    }
                });
                break;
            case RightClickModifier:
                button.setText(text == null || text.isEmpty() ? context.getString(com.limelight.R.string.virtual_keyboard_right_click_modifier_label) : text);
                button.addDigitalButtonListener(new DigitalButton.DigitalButtonListener() {
                    private boolean nextTouchMode() {
                        return button.buttonData != null && button.buttonData.optBoolean("RIGHT_CLICK_NEXT_TOUCH", false);
                    }

                    @Override
                    public void onClick() {
                        if (nextTouchMode()) {
                            TouchMouseButtonOverride.requestRightClick();
                        }
                        else {
                            TouchMouseButtonOverride.holdRightClick();
                        }
                    }

                    @Override
                    public void onLongClick() {
                    }

                    @Override
                    public void onRelease() {
                        if (!nextTouchMode()) {
                            TouchMouseButtonOverride.releaseRightClick();
                        }
                    }
                });
                break;
            default:
                // 默认行为：不做特殊处理
                break;
        }

        return button;
    }

    private static TouchPad createTouchPad(
            final VirtualKeyboard virtualKeyboard,
            final Context context,
            final int elementId,
            final int layer,
            final VirtualKeyboardElement.ButtonType buttonType,
            final JSONObject buttonData
    ){
        TouchPad touchPad = new RelativeTouchPad(virtualKeyboard, context, elementId, layer);
        touchPad.setType(buttonType);
        touchPad.setButtonData(buttonData);
        return touchPad;
    }

    private static TouchPad createMouseWheelPad(
            final VirtualKeyboard virtualKeyboard,
            final Context context,
            final int elementId,
            final int layer,
            final VirtualKeyboardElement.ButtonType buttonType,
            final JSONObject buttonData
    ){
        TouchPad touchPad = new MouseWheelPad(virtualKeyboard, context, elementId, layer);
        touchPad.setType(buttonType);
        touchPad.setButtonData(buttonData);
        return touchPad;
    }

    private static DigitalButton createLeftTrigger(
            final VirtualKeyboard virtualKeyboard,
            final Context context,
            final int elementId,
            final int layer,
            final String vkCode,
            final VirtualKeyboardElement.ButtonType buttonType,
            final JSONObject buttonData) {
        LeftTrigger trigger = new LeftTrigger(virtualKeyboard, context, elementId, layer);
        trigger.setType(buttonType);
        trigger.setButtonData(buttonData);
        trigger.setVkCode(vkCode);
        trigger.setText("LT");
        return trigger;
    }

    private static DigitalButton createRightTrigger(
            final VirtualKeyboard virtualKeyboard,
            final Context context,
            final int elementId,
            final int layer,
            final String vkCode,
            final VirtualKeyboardElement.ButtonType buttonType,
            final JSONObject buttonData) {
        RightTrigger trigger = new RightTrigger(virtualKeyboard, context, elementId, layer);
        trigger.setType(buttonType);
        trigger.setButtonData(buttonData);
        trigger.setVkCode(vkCode);
        trigger.setText("RT");
        return trigger;
    }

    private static AnalogStick createLeftStick(
            final VirtualKeyboard virtualKeyboard,
            final Context context,
            final int elementId,
            final int layer,
            final String vkCode,
            final VirtualKeyboardElement.ButtonType buttonType,
            final JSONObject buttonData) {
        LeftAnalogStick analogStick = new LeftAnalogStick(virtualKeyboard, context, elementId, layer);
        analogStick.setType(buttonType);
        analogStick.setButtonData(buttonData);
        analogStick.setVkCode(vkCode);
        return analogStick;
    }

    private static AnalogStick createRightStick(
            final VirtualKeyboard virtualKeyboard,
            final Context context,
            final int elementId,
            final int layer,
            final String vkCode,
            final VirtualKeyboardElement.ButtonType buttonType,
            final JSONObject buttonData) {
        RightAnalogStick analogStick = new RightAnalogStick(virtualKeyboard, context, elementId, layer);
        analogStick.setType(buttonType);
        analogStick.setButtonData(buttonData);
        analogStick.setVkCode(vkCode);
        return analogStick;
    }


    private static DigitalPad createDigitalPad(
            final VirtualKeyboard virtualKeyboard,
            final Context context,
            final int elementId,
            final int layer,
            final String vkCode,
            final VirtualKeyboardElement.ButtonType buttonType,
            final JSONObject buttonData
    ) {
        DigitalPad digitalPad = new DigitalPad(virtualKeyboard, context, elementId, layer);
        digitalPad.setType(buttonType);
        digitalPad.setButtonData(buttonData);
        digitalPad.setVkCode(vkCode);

        // 使用匿名内部类，可以在其中维护状态
        DigitalPad.DigitalPadListener listener = new DigitalPad.DigitalPadListener() {
            // 添加一个字段来存储上一次的方向状态，初始为 0
            private int previousDirection = 0;

            @Override
            public void onDirectionChange(int direction){
                try {
                    // 只处理 VK_CODE 相关的逻辑，因为用户的问题集中在这里
                    if (buttonData != null && (buttonData.has("LEFT_VK_CODE") || buttonData.has("RIGHT_VK_CODE") || buttonData.has("UP_VK_CODE") || buttonData.has("DOWN_VK_CODE") )) {
                        VirtualKeyboard.KeyboardInputContext inputContext = virtualKeyboard.getKeyboardInputContext();

                        // 处理 LEFT 方向
                        if (buttonData.has("LEFT_VK_CODE") && !buttonData.getString("LEFT_VK_CODE").isEmpty()){
                            short leftVKCode = Short.parseShort(buttonData.getString("LEFT_VK_CODE"));
                            boolean currentLeft = (direction & DigitalPad.DIGITAL_PAD_DIRECTION_LEFT) != 0;
                            boolean previousLeft = (previousDirection & DigitalPad.DIGITAL_PAD_DIRECTION_LEFT) != 0;

                            if (currentLeft && !previousLeft) { // LEFT 从未按变为按下
                                inputContext.modifier |= VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(leftVKCode);
                                virtualKeyboard.sendDownKey(leftVKCode);
                            } else if (!currentLeft && previousLeft) { // LEFT 从按下变为未按
                                inputContext.modifier &= (byte) ~VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(leftVKCode);
                                virtualKeyboard.sendUpKey(leftVKCode);
                            }
                        }

                        // 处理 RIGHT 方向 (逻辑同上)
                        if (buttonData.has("RIGHT_VK_CODE") && !buttonData.getString("RIGHT_VK_CODE").isEmpty()) {
                            short rightVKCode = Short.parseShort(buttonData.getString("RIGHT_VK_CODE"));
                            boolean currentRight = (direction & DigitalPad.DIGITAL_PAD_DIRECTION_RIGHT) != 0;
                            boolean previousRight = (previousDirection & DigitalPad.DIGITAL_PAD_DIRECTION_RIGHT) != 0;

                            if (currentRight && !previousRight) { // RIGHT 从未按变为按下
                                inputContext.modifier |= VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(rightVKCode);
                                virtualKeyboard.sendDownKey(rightVKCode);
                            } else if (!currentRight && previousRight) { // RIGHT 从按下变为未按
                                inputContext.modifier &= (byte) ~VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(rightVKCode);
                                virtualKeyboard.sendUpKey(rightVKCode);
                            }
                        }

                        // 处理 UP 方向 (逻辑同上)
                        if (buttonData.has("UP_VK_CODE") && !buttonData.getString("UP_VK_CODE").isEmpty()){
                            short upVKCode = Short.parseShort(buttonData.getString("UP_VK_CODE"));
                            boolean currentUp = (direction & DigitalPad.DIGITAL_PAD_DIRECTION_UP) != 0;
                            boolean previousUp = (previousDirection & DigitalPad.DIGITAL_PAD_DIRECTION_UP) != 0;

                            if (currentUp && !previousUp) { // UP 从未按变为按下
                                inputContext.modifier |= VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(upVKCode);
                                virtualKeyboard.sendDownKey(upVKCode);
                            } else if (!currentUp && previousUp) { // UP 从按下变为未按
                                inputContext.modifier &= (byte) ~VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(upVKCode);
                                virtualKeyboard.sendUpKey(upVKCode);
                            }
                        }

                        // 处理 DOWN 方向 (逻辑同上)
                        if (buttonData.has("DOWN_VK_CODE") && !buttonData.getString("DOWN_VK_CODE").isEmpty()) {
                            short downVKCode = Short.parseShort(buttonData.getString("DOWN_VK_CODE"));
                            boolean currentDown = (direction & DigitalPad.DIGITAL_PAD_DIRECTION_DOWN) != 0;
                            boolean previousDown = (previousDirection & DigitalPad.DIGITAL_PAD_DIRECTION_DOWN) != 0;

                            if (currentDown && !previousDown) { // DOWN 从未按变为按下
                                inputContext.modifier |= VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(downVKCode);
                                virtualKeyboard.sendDownKey(downVKCode);
                            } else if (!currentDown && previousDown) { // DOWN 从按下变为未按
                                inputContext.modifier &= (byte) ~VirtualKeyboardVkCode.INSTANCE.replaceSpecialKeys(downVKCode);
                                virtualKeyboard.sendUpKey(downVKCode);
                            }
                        }

                        // 在处理完所有方向后，更新上一次的方向状态
                        previousDirection = direction;

                    } else {
                        // Controller 输入的处理保持不变，因为它似乎是通过更新状态并发送一次性包来工作的
                        VirtualKeyboard.ControllerInputContext inputContext = virtualKeyboard.getControllerInputContext();

                        // 重置 inputMap，只设置当前按下的方向
                        inputContext.inputMap = 0; // 清除所有方向标志

                        if ((direction & DigitalPad.DIGITAL_PAD_DIRECTION_LEFT) != 0) {
                            inputContext.inputMap |= ControllerPacket.LEFT_FLAG;
                        }
                        if ((direction & DigitalPad.DIGITAL_PAD_DIRECTION_RIGHT) != 0) {
                            inputContext.inputMap |= ControllerPacket.RIGHT_FLAG;
                        }
                        if ((direction & DigitalPad.DIGITAL_PAD_DIRECTION_UP) != 0) {
                            inputContext.inputMap |= ControllerPacket.UP_FLAG;
                        }
                        if ((direction & DigitalPad.DIGITAL_PAD_DIRECTION_DOWN) != 0) {
                            inputContext.inputMap |= ControllerPacket.DOWN_FLAG;
                        }

                        // 每次方向变化时发送一次 controller 输入上下文
                        virtualKeyboard.sendControllerInputContext();

                        // 对于 Controller 模式，也更新 previousDirection，虽然在这个逻辑分支中它没有被使用，
                        // 但如果将来需要基于状态变化进行更精细的控制，保留它是有益的。
                        previousDirection = direction;
                    }

                } catch (JSONException e){
                    Log.e("heokami", e.toString(), e);
                } catch (Exception e) {
                    Log.e("heokami", e.toString(), e);
                }
            }
        };

        digitalPad.addDigitalPadListener(listener);


        return digitalPad;
    }

    private static final int TEST_X = 35;
    private static final int TEST_Y = 35;

    private static final int TEST_WIDTH = 10;
    private static final int TEST_HEIGHT = 5;

    public static void createElement(final VirtualKeyboard virtualKeyboard, final Context context,
                                     Integer elementId,
                                     String vkCode,
                                     String elementName,
                                     VirtualKeyboardElement.ButtonType elementType,
                                     JSONObject elementData,
                                     int elementX,
                                     int elementY,
                                     int elementWidth,
                                     int elementHeight
    ) throws JSONException {
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);
        Integer lastElementId = virtualKeyboard.getLastElementId();

        if (Objects.equals(elementId, lastElementId)){
            elementId = lastElementId + 1;
        }

        if (Objects.requireNonNull(elementType) == VirtualKeyboardElement.ButtonType.TouchPad) {
            virtualKeyboard.addElement(
                    createTouchPad(
                            virtualKeyboard,
                            context,
                            elementId,
                            1,
                            elementType,
                            elementData
                    ),
                    elementX,
                    elementY,
                    elementWidth,
                    elementHeight
            );
        }
        else if (Objects.requireNonNull(elementType) == VirtualKeyboardElement.ButtonType.MouseWheel) {
            virtualKeyboard.addElement(
                    createMouseWheelPad(
                            virtualKeyboard,
                            context,
                            elementId,
                            1,
                            elementType,
                            elementData
                    ),
                    elementX,
                    elementY,
                    elementWidth,
                    elementHeight
            );
        }
        else if (Objects.requireNonNull(elementType) == VirtualKeyboardElement.ButtonType.JoyStick) {
            if (Objects.equals(vkCode, VirtualKeyboardVkCode.JoyCode.JOY_LS.getCode())) {
                virtualKeyboard.addElement(
                        createLeftStick(
                                virtualKeyboard,
                                context,
                                elementId,
                                1,
                                vkCode,
                                elementType,
                                elementData
                        ),
                        elementX,
                        elementY,
                        elementWidth,
                        elementHeight
                );
            } else if (Objects.equals(vkCode, VirtualKeyboardVkCode.JoyCode.JOY_RS.getCode())) {
                virtualKeyboard.addElement(
                        createRightStick(
                                virtualKeyboard,
                                context,
                                elementId,
                                1,
                                vkCode,
                                elementType,
                                elementData
                        ),
                        elementX,
                        elementY,
                        elementWidth,
                        elementHeight
                );
            } else if (Objects.equals(vkCode, VirtualKeyboardVkCode.JoyCode.JOY_LT.getCode())) {
                virtualKeyboard.addElement(
                        createLeftTrigger(
                                virtualKeyboard,
                                context,
                                elementId,
                                1,
                                vkCode,
                                elementType,
                                elementData
                        ),
                        elementX,
                        elementY,
                        elementWidth,
                        elementHeight
                );
            } else if (Objects.equals(vkCode, VirtualKeyboardVkCode.JoyCode.JOY_RT.getCode())) {
                virtualKeyboard.addElement(
                        createRightTrigger(
                                virtualKeyboard,
                                context,
                                elementId,
                                1,
                                vkCode,
                                elementType,
                                elementData
                        ),
                        elementX,
                        elementY,
                        elementWidth,
                        elementHeight
                );
            } else if (Objects.equals(vkCode, VirtualKeyboardVkCode.JoyCode.JOY_PAD.getCode())) {
                virtualKeyboard.addElement(
                        createDigitalPad(
                                virtualKeyboard,
                                context,
                                elementId,
                                1,
                                vkCode,
                                elementType,
                                elementData
                        ),
                        elementX,
                        elementY,
                        elementWidth,
                        elementHeight
                );
            } else {
                int newCode = 0;
                // 支持两种表示方式：
                // 1) 文本标识（A/B/X/Y/LB/RB/BACK/START）
                // 2) 直接存储的整型位标志（历史版本保存的字符串数字，如 "4096"）
                try {
                    // 尝试将 vkCode 作为整型解析
                    int parsed = Integer.parseInt(vkCode);
                    if (parsed != 0) {
                        newCode = parsed;
                    }
                } catch (NumberFormatException ignored) {
                    // 非数字则按名称映射
                    switch (vkCode) {
                        case "A":
                            newCode = ControllerPacket.A_FLAG;
                            break;
                        case "B":
                            newCode = ControllerPacket.B_FLAG;
                            break;
                        case "X":
                            newCode = ControllerPacket.X_FLAG;
                            break;
                        case "Y":
                            newCode = ControllerPacket.Y_FLAG;
                            break;
                        case "LB":
                            newCode = ControllerPacket.LB_FLAG;
                            break;
                        case "RB":
                            newCode = ControllerPacket.RB_FLAG;
                            break;
                        case "BACK":
                            newCode = ControllerPacket.BACK_FLAG;
                            break;
                        case "START":
                            newCode = ControllerPacket.PLAY_FLAG;
                            break;
                    }
                }
                virtualKeyboard.addElement(
                        createDigitalButton(
                                virtualKeyboard,
                                context,
                                elementId,
                                (short)newCode,
                                1,
                                elementName,
                                -1,
                                elementType,
                                elementData
                        ),
                        elementX,
                        elementY,
                        elementWidth,
                        elementHeight
                );
            }
        } else {
            short buttonVkCode = 0;
            try {
                buttonVkCode = Short.parseShort(vkCode);
            }catch (Exception e){
                Log.e("heokami", e.toString(), e);
            }
            virtualKeyboard.addElement(
                    createDigitalButton(
                            virtualKeyboard,
                            context,
                            elementId,
                            buttonVkCode,
                            1,
                            elementName,
                            -1,
                            elementType,
                            elementData
                    ),
                    elementX,
                    elementY,
                    elementWidth,
                    elementHeight
            );
        }

//        virtualKeyboard.setOpacity(config.oscOpacity);
    }

    public static void addButton(final VirtualKeyboard virtualKeyboard, final Context context,
                                 Integer buttonId,
                                 String vkCode,
                                 String buttonName,
                                 VirtualKeyboardElement.ButtonType buttonType,
                                 JSONObject buttonData
    ) throws JSONException {
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        int rightDisplacement = screen.widthPixels - screen.heightPixels * 16 / 9;
        int height = screen.heightPixels;
        createElement(
                virtualKeyboard,
                context,
                buttonId,
                vkCode,
                buttonName,
                buttonType,
                buttonData,
                screenScale(TEST_X, height) + rightDisplacement,
                screenScale(TEST_Y, height),
                screenScale(TEST_WIDTH, height),
                screenScale(TEST_HEIGHT, height)
        );
    }

    /** A button the user adds while editing: like {@link #addButton}, then moved to a free spot near the middle and selected. */
    public static void addButtonByUser(final VirtualKeyboard virtualKeyboard, final Context context,
                                       Integer buttonId,
                                       String vkCode,
                                       String buttonName,
                                       VirtualKeyboardElement.ButtonType buttonType,
                                       JSONObject buttonData
    ) throws JSONException {
        addButton(virtualKeyboard, context, buttonId, vkCode, buttonName, buttonType, buttonData);
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        int height = screen.heightPixels;
        virtualKeyboard.onElementCreatedByUser(virtualKeyboard.getElementByElementId(buttonId),
                screen.widthPixels / 2 - screenScale(TEST_WIDTH, height) / 2,
                screen.heightPixels / 2 - screenScale(TEST_HEIGHT, height) / 2);
    }

    public static void copyButton(final VirtualKeyboard virtualKeyboard, final VirtualKeyboardElement element, final Context context){
        int newElementId = virtualKeyboard.getLastElementId() + 1;

        try {
            Log.d("copyButton", String.format("elementId: %s vk_code: %s text: %s buttonType: %s buttonData: %s", element.elementId, element.vk_code, element.text, element.buttonType, element.buttonData));
            Log.d("copyButton2", String.format("x: %s y: %s width: %s height: %s", element.getLeftMargin(), element.getTopMargin(), element.getWidth(), element.getHeight()));
            createElement(
                    virtualKeyboard,
                    context,
                    newElementId,
                    element.vk_code,
                    element.text,
                    element.buttonType,
                    new JSONObject(element.buttonData.toString()),
                    element.getLeftMargin() + 10,
                    element.getTopMargin(),
                    element.getWidth(),
                    element.getHeight()
            );
        }catch (JSONException e){
            Log.e("heokami", e.toString(), e);
        }
        VirtualKeyboardElement newElement = virtualKeyboard.getElementByElementId(newElementId);

        newElement.setLayer(element.layer);
        newElement.setColors(element.normalColor, element.pressedColor);
        newElement.setGroup(element.group);
        newElement.setRadius(element.radius);
        newElement.setOpacity(element.opacity);
        newElement.setHide(element.isHide);
        // Editing: next to the original instead of on top of it, and selected.
        virtualKeyboard.onElementCreatedByUser(newElement, element.getLeftMargin() + element.getWidth() + (int) (12 * context.getResources().getDisplayMetrics().density), element.getTopMargin());
    }
}
