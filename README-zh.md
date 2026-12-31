# 🎮 Moonlight Android - AinierHeokami 高级定制版 (AinierHeokami Edition)

> 🇨🇳 简体中文 | [🇬🇧 English](README.md)

[![Android Platform](https://img.shields.io/badge/Platform-Android_5.0%2B-brightgreen.svg?style=flat-square)](https://developer.android.com)
[![Gradle Build](https://img.shields.io/badge/Gradle-9.4.1-blue.svg?style=flat-square)](https://gradle.org)
[![NDK Version](https://img.shields.io/badge/NDK-28.2-orange.svg?style=flat-square)](https://developer.android.com/ndk)
[![License](https://img.shields.io/badge/License-GPL_v3-red.svg?style=flat-square)](LICENSE.txt)

> **✨ AinierHeokami 定制版**：基于官方 Moonlight Android 客户端深度重构与高级扩展的串流神器。专为极致玩家和高度定制需求打造，融入了精简性能监控、强力虚拟键盘宏与自定义映射、长按阻尼防误触微交互、以及系统级安全备份机制，给您带来丝滑、可深度定制的跨平台云端游戏体验。

---

## 📥 下载

*   **[正式版](https://github.com/Ainierheokami/moonlight-android/releases/latest)**：日常使用推荐。
*   **[预发布版](https://github.com/Ainierheokami/moonlight-android/releases)**：标有 Pre-release，更早用上新功能，但测试较少。

普通使用请下载 `release` 包；`debug` 包用于排查问题，可以和 `release` 包同时安装。应用内可在设置里检查更新，并选择跟随正式版或预发布版（12.1-heokami-20261222.1435 起）。GitHub 下载慢时，可在"下载线路"里选择第三方免费加速，下载后会校验文件 [测试]。

---

## 🚀 核心功能 (Key Features)

标有 **[基地版]** 的功能需要主机运行 [Foundation Sunshine（基地版）](https://github.com/AlkaidLab/foundation-sunshine)，标有 **[测试]** 的功能目前只在预发布版中提供。

### 🖥️ 多屏幕与主机显示器
*   **切换串流屏幕** [基地版]：串流中直接切到主机的另一块屏幕或虚拟显示器。
*   **一键切屏** [基地版] [测试]：给虚拟键盘按键加上"切换串流屏幕"，可每次询问、切到下一个，或固定某一块屏幕。
*   **自动码率** [基地版] [测试]：网络变差时自动降低码率，恢复后再升回来。默认关闭。
*   **隐藏主机实体屏** [基地版] [测试]：串流时熄灭电脑屏幕，或显示一张隐私图片。需要 Windows 上的基地版 2026.12 或更新版本。
*   **显示缩放 (DPI)** [基地版]：在手机上调整主机屏幕的 DPI，按主机保存。

### ⌨️ 虚拟键盘、宏与快捷键
*   **可视化编辑**：拖动移动、拖角缩放，按键外观实时预览，支持编组和批量显示/隐藏。
*   **宏**：用时间线编排按键、组合键、延迟和各种控制，拖动排序。
*   **多套布局**：布局可绑定到某台电脑或某个游戏，长按电脑或游戏即可设置 [测试]。
*   **悬浮键盘和悬浮鼠标**：悬浮鼠标可调透明度和宽度 [测试]。
*   **自定义快捷键**：在串流菜单里一键发送。

### 🔗 连接与网络
*   **自动重连**：断线后自动重试；当前地址没有应答时，会尝试这台电脑的其他地址，例如从 Wi-Fi 切到移动数据时。
*   **连接界面** [测试]：显示连接进度、当前阶段和重试倒计时，可随时取消；断网时等网络恢复后立即重连。
*   **EasyTier 组网**：内置 EasyTier，在外也能连回家里的主机，不占用系统 VPN。
*   **线路页**：查看主机的各个地址，并固定使用其中一个。

### 🌙 后台串流
*   **保持连接**：切到后台后串流不断开，可继续播放声音。
*   **省电**：画面不可见时暂停解码，并请求支持的主机降低码率。
*   **定时断开**：可分别设置后台断开时间和无操作断开时间。

### 🎙️ 音频、麦克风与手柄
*   **麦克风** [基地版]：把手机麦克风传给主机，可随时静音并显示音量。静音时会释放麦克风，不影响通话和语音输入 [测试]。
*   **音频缓冲** [测试]：低延迟、均衡、流畅优先三档，适应不同设备和外接屏。
*   **DualSense** [基地版]：可将手柄报告为 DualSense，并显示灯效。

### 📋 剪贴板与文件
*   **剪贴板同步** [基地版]：手机和主机之间同步文字与图片。
*   **文件传输** [基地版]：手机和主机互传文件。

### 🌈 HDR
*   **HDR 格式** [基地版] [测试]：除 HDR10 外，还支持 HDR10+、杜比视界、HLG 和 HDR Vivid，可自动选择或手动指定。需要支持 HDR 的屏幕，性能面板会显示实际使用的格式。

### 📊 性能面板与串流菜单
*   **性能面板**：显示帧率、码率、延迟等信息，内容和样式可用模板自定义。
*   **串流菜单**：串流中调整码率、音量、触摸模式，切换虚拟手柄和键盘，保存和应用多套预设。
*   **长按断开**：长按才会断开，配有震动和颜色渐变，避免误触。
*   **触摸测试**：在串流界面里查看触摸和手势如何被识别，便于排查问题。

### 💾 备份与还原
*   **完整备份**：把设置、主机列表、键盘布局和快捷键导出为一个文件。
*   **跨设备还原**：配对信息可用密码保护，换手机后导入。

---

## ⚡ 快速开始（编译）

各个仓库之间的关系（本仓库、`moonlight-common-c` 子模块、EasyTier、Releases）见 [.docs/00-仓库与依赖关系.md](.docs/00-仓库与依赖关系.md)。

全新克隆即可直接编译，除了 Android SDK 之外不需要仓库以外的任何东西。

### 前置条件
1.  **JDK 17 或更新版本**（Android Studio 自带的 JBR 即可）。
2.  **Android SDK**，`compileSdk 36.1`。接受 SDK 许可后，Gradle（AGP 9.2）会在首次编译时自动安装 NDK `28.2.13676358` 和构建工具。
3.  在 `local.properties` 里写 `sdk.dir`，或设置 `ANDROID_HOME`（用 Android Studio 打开会自动生成 `local.properties`）。

### 步骤
1.  **连同子模块克隆**（`moonlight-common-c` 用的是本 fork 的版本，不是上游）：
    ```bash
    git clone --recursive https://github.com/Ainierheokami/moonlight-android.git
    cd moonlight-android
    # 已有的克隆：git submodule sync --recursive && git submodule update --init --recursive
    ```
2.  **下载 EasyTier 库**（可选，推荐）。`libheokami_easytier.so` 不在 git 里，这个脚本会下载与当前提交匹配的预编译版本：
    *   Linux / macOS：`scripts/fetch-easytier.sh`
    *   Windows：`powershell -ExecutionPolicy Bypass -File scripts\fetch-easytier.ps1`

    不下载也能正常编译和串流，只是 EasyTier 组网不可用。想自己编译这个库，见 `native/easytier-bridge/build.sh`。
3.  **编译**（非 Root 版）：
    *   Linux / macOS：`./gradlew assembleNonRootDebug`（或 `assembleNonRootRelease`）
    *   Windows：`.\gradlew.bat assembleNonRootDebug`

    APK 输出在 `app/build/outputs/apk/nonRoot/<debug|release>/`。

### Release 签名（可选）
设置了下面四个环境变量时，Release 包用你的密钥签名，否则用 debug 密钥：
`MOONLIGHT_RELEASE_STORE_FILE`、`MOONLIGHT_RELEASE_STORE_PASSWORD`、`MOONLIGHT_RELEASE_KEY_ALIAS`、`MOONLIGHT_RELEASE_KEY_PASSWORD`。
每次编译请用同一把密钥，否则需要重新配对主机。

---

## 👥 贡献者与致谢 (Credits)

*   **项目定制与重构**：[ainierheokami](https://github.com/ainierheokami)
*   **官方上游核心客户端**：[Moonlight Stream Team](https://github.com/moonlight-stream)
*   **经典 GameMenu 菜单参考**：[kmreisi](https://github.com/kmreisi/limelight-android)
*   **基地版主机端**：[AlkaidLab/foundation-sunshine](https://github.com/AlkaidLab/foundation-sunshine)
*   **内置组网**：[EasyTier](https://github.com/EasyTier/EasyTier)

---

> **⚠️ 免责声明**：本定制版软件仅供个人学习、交流及云游戏串流技术研究使用。请在遵守当地法律法规的前提下合理使用。
