/**
 * Created by Karim Mreisi.
 */

package com.limelight.binding.input.virtual_keyboard;

import com.limelight.R;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import com.limelight.utils.AppToast;
import android.content.ClipboardManager;
import android.content.ClipData;

import com.limelight.heokami.layout.LayoutFormat;
import com.limelight.heokami.layout.LayoutProfileManager;

import org.json.JSONException;
import org.json.JSONObject;

import androidx.annotation.NonNull;

import java.util.Map;
import java.util.TreeMap;

public class VirtualKeyboardConfigurationLoader {
    public static final String OSK_PREFERENCE = "OSK";

    // 样式剪贴板：仅存放外观相关的可序列化数据（颜色/透明度/圆角/部分按钮扩展样式）
    // 说明：不包含位置、尺寸、文本、VK_CODE 等非外观属性
    private static JSONObject sAppearanceStyleClipboard = null;
    // 系统剪贴板标识（label）
    private static final String CLIPBOARD_STYLE_LABEL = "VK_APPEARANCE_STYLE_JSON";

    // 允许复制/粘贴的 buttonData 样式键集合（仅外观相关）
    private static final String[] STYLE_BUTTON_DATA_KEYS = new String[]{
            "BORDER_ENABLED",
            "BORDER_WIDTH_PX",
            "BORDER_COLOR",
            "BORDER_ALPHA",
            "TEXT_COLOR",
            "TEXT_ALPHA",
            "BG_COLOR",
            "BG_ALPHA",
            "BG_COLOR_PRESSED",
            "BG_ALPHA_PRESSED",
            "BORDER_COLOR_PRESSED",
            "BORDER_ALPHA_PRESSED",
            "TEXT_COLOR_PRESSED",
            "TEXT_ALPHA_PRESSED",
            "OVERALL_ENABLED",
            "OVERALL_COLOR",
            "OVERALL_COLOR_PRESSED",
            "OVERALL_ALPHA"
    };

    /**
     * 从元素中提取外观样式（不含位置/尺寸/文本等），用于复制到样式剪贴板
     */
    private static JSONObject extractAppearanceFromElement(@NonNull VirtualKeyboardElement element) throws JSONException {
        JSONObject style = new JSONObject();
        style.put("NORMAL_COLOR", element.normalColor);
        style.put("PRESSED_COLOR", element.pressedColor);
        style.put("OPACITY", element.opacity);
        style.put("RADIUS", element.radius);

        // 仅提取外观相关的 BUTTON_DATA 子集
        JSONObject src = element.buttonData != null ? element.buttonData : new JSONObject();
        JSONObject data = new JSONObject();
        for (String key : STYLE_BUTTON_DATA_KEYS) {
            if (src.has(key)) {
                data.put(key, src.get(key));
            }
        }
        style.put("BUTTON_DATA", data);
        return style;
    }

    /**
     * 写入样式到系统剪贴板（文本形式，内容为 JSON）
     */
    /**
     * Copies an appearance style built elsewhere (the button settings page copies what its form
     * shows): RADIUS, optional NORMAL_COLOR / PRESSED_COLOR, and BUTTON_DATA (only style keys are kept).
     */
    public static void copyAppearanceStyleJson(@NonNull Context context, @NonNull JSONObject style) {
        try {
            JSONObject src = style.optJSONObject("BUTTON_DATA");
            JSONObject data = new JSONObject();
            if (src != null) {
                for (String key : STYLE_BUTTON_DATA_KEYS) {
                    if (src.has(key)) {
                        data.put(key, src.get(key));
                    }
                }
            }
            style.put("BUTTON_DATA", data);
            sAppearanceStyleClipboard = style;
            writeStyleToSystemClipboard(context, style);
            AppToast.makeText(context, context.getString(R.string.vk_style_copied), AppToast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e("heokami", "复制外观样式失败", e);
            AppToast.makeText(context, context.getString(R.string.vk_style_copy_failed, e.getMessage()), AppToast.LENGTH_SHORT).show();
        }
    }

    private static void writeStyleToSystemClipboard(@NonNull Context context, @NonNull JSONObject style) {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                ClipData clip = ClipData.newPlainText(CLIPBOARD_STYLE_LABEL, style.toString());
                cm.setPrimaryClip(clip);
            }
        } catch (Exception e) {
            Log.e("heokami", "写入系统剪贴板失败", e);
        }
    }

    /**
     * 从系统剪贴板尝试读取样式 JSON
     */
    private static JSONObject tryReadStyleFromSystemClipboard(@NonNull Context context) {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData data = cm.getPrimaryClip();
                if (data != null && data.getItemCount() > 0) {
                    ClipData.Item item = data.getItemAt(0);
                    CharSequence text = item.getText();
                    if (text != null) {
                        String content = text.toString();
                        // 尝试解析 JSON；校验关键字段，避免解析到非本应用内容
                        JSONObject json = new JSONObject(content);
                        if (json.has("BUTTON_DATA") || json.has("NORMAL_COLOR")) {
                            return json;
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e("heokami", "读取系统剪贴板失败", e);
        }
        return null;
    }

    /**
     * 获取当前可用的外观样式（优先系统剪贴板，其次内存剪贴板）。
     * 返回 null 表示无可用样式。
     */
    public static JSONObject getAppearanceStyleFromClipboard(@NonNull Context context) {
        JSONObject style = tryReadStyleFromSystemClipboard(context);
        if (style != null) return style;
        return sAppearanceStyleClipboard;
    }

    /**
     * 将样式 JSON 应用到指定元素（仅外观相关字段）
     */
    private static void applyAppearanceToElement(@NonNull VirtualKeyboardElement element, @NonNull JSONObject style) throws JSONException {
        if (style.has("NORMAL_COLOR") && style.has("PRESSED_COLOR")) {
            element.setColors(style.getInt("NORMAL_COLOR"), style.getInt("PRESSED_COLOR"));
        }
        if (style.has("RADIUS")) {
            // RADIUS 可能是整数或浮点，使用 double 读取后转换
            float radius = (float) style.getDouble("RADIUS");
            element.setRadius(radius);
        }
        if (style.has("OPACITY")) {
            element.setOpacity(style.getInt("OPACITY"));
        }
        // 合并外观相关的 BUTTON_DATA
        JSONObject target = element.buttonData != null ? element.buttonData : new JSONObject();
        JSONObject data = style.optJSONObject("BUTTON_DATA");
        if (data != null) {
            for (String key : STYLE_BUTTON_DATA_KEYS) {
                if (data.has(key)) {
                    target.put(key, data.get(key));
                }
            }
            element.setButtonData(target);
        }
        element.invalidate();
    }

    /**
     * 复制“外观样式”到样式剪贴板
     * 仅包含颜色、透明度、圆角、以及 buttonData 中的外观扩展字段。
     */
    public static void copyAppearanceStyle(final VirtualKeyboard virtualKeyboard,
                                           final VirtualKeyboardElement element,
                                           final Context context) {
        if (element == null) return;
        try {
            sAppearanceStyleClipboard = extractAppearanceFromElement(element);
            // 写入系统剪贴板
            writeStyleToSystemClipboard(context, sAppearanceStyleClipboard);
            AppToast.makeText(context, context.getString(R.string.vk_style_copied), AppToast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e("heokami", "复制外观样式失败", e);
            AppToast.makeText(context, context.getString(R.string.vk_style_copy_failed, e.getMessage()), AppToast.LENGTH_SHORT).show();
        }
    }

    /**
     * 将样式剪贴板中的外观样式粘贴到当前元素
     */
    public static void pasteAppearanceStyle(final VirtualKeyboard virtualKeyboard,
                                            final VirtualKeyboardElement element,
                                            final Context context) {
        if (element == null) return;
        try {
            // 优先从系统剪贴板读取；如果不可用则回退到内存剪贴板
            JSONObject style = tryReadStyleFromSystemClipboard(context);
            if (style == null) {
                if (sAppearanceStyleClipboard == null) {
                    AppToast.makeText(context, context.getString(R.string.vk_style_clipboard_empty), AppToast.LENGTH_SHORT).show();
                    return;
                }
                style = sAppearanceStyleClipboard;
            }
            applyAppearanceToElement(element, style);
            saveProfile(virtualKeyboard, context);
            AppToast.makeText(context, context.getString(R.string.vk_style_pasted), AppToast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e("heokami", "粘贴外观样式失败", e);
            AppToast.makeText(context, context.getString(R.string.vk_style_paste_failed, e.getMessage()), AppToast.LENGTH_SHORT).show();
        }
    }

    /**
     * 将“当前元素的外观样式”应用到相同组的所有元素（不含当前元素）
     */
    public static void applyAppearanceStyleToSameGroup(final VirtualKeyboard virtualKeyboard,
                                                       final VirtualKeyboardElement element,
                                                       final Context context) {
        if (element == null) return;
        if (element.group == -1) {
            AppToast.makeText(context, context.getString(R.string.vk_style_no_group), AppToast.LENGTH_SHORT).show();
            return;
        }
        try {
            JSONObject style = extractAppearanceFromElement(element);
            int groupId = element.group;
            for (VirtualKeyboardElement e : virtualKeyboard.getElements()) {
                if (e != element && e.group == groupId) {
                    applyAppearanceToElement(e, style);
                }
            }
            saveProfile(virtualKeyboard, context);
            AppToast.makeText(context, context.getString(R.string.vk_style_applied_group), AppToast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e("heokami", "应用外观样式到同组失败", e);
            AppToast.makeText(context, context.getString(R.string.vk_style_apply_group_failed, e.getMessage()), AppToast.LENGTH_SHORT).show();
        }
    }

    public static void saveProfile(final VirtualKeyboard virtualKeyboard, final Context context) {
        deleteProfile(context);
        SharedPreferences.Editor prefEditor = context.getSharedPreferences(OSK_PREFERENCE, Activity.MODE_PRIVATE).edit();
        for (VirtualKeyboardElement element : virtualKeyboard.getElements()) {
            String prefKey = ""+element.elementId;
            try {
                prefEditor.putString(prefKey, element.getConfiguration().toString());
            } catch (JSONException e) {
                Log.e("heokami", e.toString(), e);
            }
        }

        prefEditor.apply();
    }

    public static void deleteElement(final Context context, final int elementId) {
        SharedPreferences pref = context.getSharedPreferences(OSK_PREFERENCE, Activity.MODE_PRIVATE);
        if (pref.contains(String.valueOf(elementId))) {
            pref.edit().remove(String.valueOf(elementId)).apply();
        }
    }

    public static void loadFromPreferences(final VirtualKeyboard virtualKeyboard, final Context context) {
        SharedPreferences pref = context.getSharedPreferences(OSK_PREFERENCE, Activity.MODE_PRIVATE);
        Map<String, ?> keys = pref.getAll();
        TreeMap<String, Object> sortedKeys = new TreeMap<>(keys);
        // 从小到大排序，解决id和Json加载错误
        Log.d("heokami", "keys:" + keys.toString());
        try {
            for (Map.Entry<String, Object> entry : sortedKeys.entrySet()) {
                String elementId = entry.getKey();
                String jsonConfig = (String) entry.getValue();
                try {
                    Log.d("heokami", "elementId: "+ elementId + " jsonConfig: "+ jsonConfig);
                    if (jsonConfig != null){
                        JSONObject json = new JSONObject(jsonConfig);
                        Log.d("heokami", " elementId:" + elementId + " buttonName:" + json.getString("TEXT") + " vk_code:" + json.getString("VK_CODE"));
                        VirtualKeyboardElementFactory.addButton(
                                virtualKeyboard,
                                context,
                                Integer.parseInt(elementId),
                                json.getString("VK_CODE"),
                                json.getString("TEXT"),
                                VirtualKeyboardElement.ButtonType.valueOf(json.getString("TYPE")),
                                json.getJSONObject("BUTTON_DATA")
                        );
                        Log.d("heokami", "addButton -> "+ elementId);
                        // 重新加载配置
                        virtualKeyboard.getElementByElementId(Integer.parseInt(elementId)).loadConfiguration(json);
                    }
                }catch (Exception e){
                    AppToast.makeText(context, context.getString(R.string.vk_element_load_error, elementId, e.getMessage()), AppToast.LENGTH_SHORT).show();
                    Log.e("heokami", String.format("elementId %s 载入异常 \n Json: %s", elementId, jsonConfig), e);

                    Log.e("heokami", e.toString(), e);
                }
            }
        } catch (Exception e) {
            AppToast.makeText(context, context.getString(R.string.vk_load_error_reset, e.getMessage()), AppToast.LENGTH_SHORT).show();
            Log.e("heokami", e.toString(), e);
            // 报错则还原默认
            virtualKeyboard.loadDefaultLayout();
        }
    }
    public static void deleteProfile(final Context context) {
        SharedPreferences.Editor prefEditor = context.getSharedPreferences(OSK_PREFERENCE, Activity.MODE_PRIVATE).edit();
        prefEditor.clear();
        prefEditor.apply();
    }

    /**
     * The keyboard's current elements as layout text, for the editor's undo history. Only reads
     * the working copy; the stored layouts are not touched.
     */
    public static String snapshotWorkingCopy(final Context context) {
        try {
            return LayoutFormat.toJson(LayoutProfileManager.INSTANCE.workingCopy(context).read()).toString();
        } catch (JSONException e) {
            Log.e("heokami", "Unable to snapshot the keyboard layout", e);
            return null;
        }
    }

    /** Puts an undo snapshot from {@link #snapshotWorkingCopy} back as the working copy. */
    public static void restoreWorkingCopy(final Context context, final String snapshot) throws JSONException {
        LayoutProfileManager.INSTANCE.workingCopy(context).replace(LayoutFormat.readStored(snapshot));
    }
}
