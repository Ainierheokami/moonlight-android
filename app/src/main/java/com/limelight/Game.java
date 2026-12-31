package com.limelight;

import com.limelight.utils.AppExecutors;
import com.limelight.heokami.BackgroundStreamMode;
import com.limelight.heokami.BackgroundStreamTimer;
import com.limelight.utils.FloatingPanelTouchRouter;
import com.limelight.binding.input.touch.TwoFingerTapDetector;
import com.limelight.heokami.hdr.HdrFormat;
import com.limelight.heokami.hdr.HdrSupport;
import com.limelight.heokami.hostdisplay.HostDisplaySelection;
import com.limelight.heokami.hostdisplay.HostDisplayStore;
import com.limelight.heokami.touchtest.TouchTestConnection;
import com.limelight.heokami.touchtest.TouchTestLog;
import com.limelight.heokami.touchtest.TouchTestPanel;

import com.limelight.binding.PlatformBinding;
import com.limelight.binding.audio.AndroidAudioRenderer;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.input.capture.InputCaptureManager;
import com.limelight.binding.input.capture.InputCaptureProvider;
import com.limelight.binding.input.touch.AbsoluteTouchContext;
import com.limelight.binding.input.touch.RelativeTouchContext;
import com.limelight.binding.input.driver.UsbDriverService;
import com.limelight.binding.input.evdev.EvdevListener;
import com.limelight.binding.input.touch.TouchContext;
import com.limelight.binding.input.virtual_controller.VirtualController;
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard;
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardConfigurationLoader;
import com.limelight.binding.video.CrashListener;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.binding.video.PerfOverlayListener;
import com.limelight.heokami.GameGridLines;
// import com.limelight.heokami.VirtualKeyboardMenu;
import com.limelight.heokami.FloatingVirtualKeyboardFragment;
import com.limelight.grid.assets.ComputerScreenshotCache;
import com.limelight.portal.PortalManagerView;
import android.app.FragmentManager;
import android.app.Fragment;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.input.ClipboardHttpProvider;
import com.limelight.nvstream.input.ClipboardSyncManager;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.GameGestures;
import com.limelight.ui.StreamView;
import com.limelight.utils.Dialog;
import com.limelight.utils.OverlayManager;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.UiHelper;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.PictureInPictureParams;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.util.Log;
import android.util.Rational;
import android.util.TypedValue;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.View.OnGenericMotionListener;
import android.view.View.OnSystemUiVisibilityChangeListener;
import android.view.View.OnTouchListener;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.view.inputmethod.InputMethodManager;
import android.window.OnBackInvokedDispatcher;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

import android.widget.GridLayout;
import android.widget.TextView;
import android.widget.ProgressBar;
import com.limelight.utils.AppToast;

import java.io.ByteArrayInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Locale;

// 2024-11-20 14:37:38 添加全屏居中
import android.view.Gravity;

// 2024-11-22 09:52:36 给精简性能显示添加圆角
import android.graphics.drawable.GradientDrawable;
import android.graphics.Color;

// 2024-11-27 17:36:10 返回菜单
import com.limelight.heokami.EdgeSwipeDetector;
import com.limelight.heokami.GameMenuHost;
import com.limelight.heokami.layout.KeyboardLayoutContext;
import com.limelight.heokami.layout.KeyboardLayoutOverlay;
import com.limelight.heokami.layout.LayoutProfileManager;
import com.limelight.heokami.GameMenu;
import com.limelight.heokami.EditMenu;

import org.json.JSONException;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Game extends Activity implements SurfaceHolder.Callback,
        OnGenericMotionListener, OnTouchListener, NvConnectionListener, EvdevListener,
        OnSystemUiVisibilityChangeListener, GameGestures, StreamView.InputCallbacks,
        PerfOverlayListener, UsbDriverService.UsbDriverStateListener, View.OnKeyListener, GameMenuHost {
    private static final Logger log = LoggerFactory.getLogger(Game.class);
    private int lastButtonState = 0;

    // Only 2 touches are supported
    private final TouchContext[] touchContextMap = new TouchContext[2];
    private long threeFingerDownTime = 0;

    private static final int REFERENCE_HORIZ_RES = 1280;
    private static final int REFERENCE_VERT_RES = 720;

    private static final int STYLUS_DOWN_DEAD_ZONE_DELAY = 100;
    private static final int STYLUS_DOWN_DEAD_ZONE_RADIUS = 20;

    private static final int STYLUS_UP_DEAD_ZONE_DELAY = 150;
    private static final int STYLUS_UP_DEAD_ZONE_RADIUS = 50;

    private static final int THREE_FINGER_TAP_THRESHOLD = 300;
    private static final int SCREENSHOT_PRECACHE_INITIAL_DELAY_MS = 3000;
    private static final int SCREENSHOT_PRECACHE_INTERVAL_MS = 5000;
    private static final int INITIAL_AUTOMATIC_RECONNECT_ATTEMPTS = 3;
    private static final int RUNTIME_AUTOMATIC_RECONNECT_ATTEMPTS = 6;
    private static final long AUTOMATIC_RECONNECT_STABLE_RESET_MS = 30000;
    private static final long FIRST_FRAME_WAIT_MS = 2500;
    /** How much longer than its delay a retry waits when the phone has no network. */
    private static final long NETWORK_WAIT_MS = 15000;
    private static final long NETWORK_WAIT_STEP_MS = 1000;
    private static final long[] AUTOMATIC_RECONNECT_DELAYS_MS = {1500, 3000, 6000, 10000, 10000, 10000};

    private ControllerHandler controllerHandler;
    private KeyboardTranslator keyboardTranslator;
    private VirtualController virtualController;
    // 虚拟键盘
    public VirtualKeyboard virtualKeyboard;

    private PreferenceConfiguration prefConfig;
    // Foundation Sunshine (基地版) microphone; does nothing with other hosts.
    private final com.limelight.heokami.mic.FoundationMicrophone foundationMicrophone =
            new com.limelight.heokami.mic.FoundationMicrophone(this);
    private SharedPreferences tombstonePrefs;

    private NvConnection conn;
    private ClipboardSyncManager clipboardSyncManager;
    /** What the last clipboard sync of this stream sent to (or got from) the host. */
    private long clipboardFingerprint;
    private long clipboardStamp = ClipboardSyncManager.NO_STAMP;
    private com.limelight.nvstream.filetransfer.FileTransferManager fileTransferManager;
    private final com.limelight.heokami.FileTransferUi fileTransferUi = new com.limelight.heokami.FileTransferUi(this);
    private AndroidAudioRenderer audioRenderer;
    /** The first connection has neither succeeded nor failed yet. */
    private boolean openingStream;
    /** The phone was on a network when this stream connected: without one, a retry cannot work. */
    private boolean connectedOverNetwork;
    private long networkWaitLeftMs;
    private boolean displayedFailureDialog = false;
    private boolean connecting = false;
    private boolean connected = false;
    private boolean autoEnterPip = false;
    private boolean surfaceCreated = false;
    private boolean attemptedConnection = false;
    private int suppressPipRefCount = 0;
    private String pcName;

    private static final String PREF_STREAM_AUDIO_GAIN_PREFIX = "stream_audio_gain_";
    private static final String PREF_STREAM_AUDIO_GAIN_GLOBAL = "stream_audio_gain_global";
    public static final int STREAM_AUDIO_GAIN_MIN_PERCENT = 50;
    public static final int STREAM_AUDIO_GAIN_MAX_PERCENT = 2000;
    public static final int STREAM_AUDIO_GAIN_DEFAULT_PERCENT = 100;
    /** Ends the stream after a period without input (null when disabled). */
    private com.limelight.heokami.IdleDisconnectMonitor idleDisconnectMonitor;
    private com.limelight.utils.OverlayAlertDialog idleWarningDialog;
    private TextView idleWarningText;

    /** Saved-DPI auto-apply and physical-display restore for this host (lazy). */
    private com.limelight.heokami.DisplayScaleSession displayScaleSession;
    /** The old connection is being torn down for a host display switch; its exit is not an error. */
    private boolean isSwitchingDisplay = false;
    /** The next connection must /launch (not /resume) so the host applies the new display selection. */
    private boolean isSwitchingDisplayForcedRelaunch = false;
    private String appName;
    private NvApp app;
    private float desiredRefreshRate;

    // 添加后台挂起相关变量
    private boolean isBackgroundSuspended = false;
    private long backgroundStartTime = 0;

    private InputCaptureProvider inputCaptureProvider;
    
    // Robust Reconnection
    private com.limelight.heokami.connection.ConnectionOverlay connectionOverlay;
    private com.limelight.heokami.reconnect.NetworkReturnWatcher networkReturnWatcher;
    private Handler disconnectHandler = new Handler();
    private static final long PENDING_CONNECTION_MESSAGE_DELAY_MS = 1000;
    private Runnable delayedSuspendRunnable;
    // Background playback: the stream stays connected while the app is in the background (video decoded
    // offscreen, audio playing, a notification to come back), like a video player.
    private boolean keepAliveServiceStarted;
    private boolean decoderParkedOffscreen;
    /** An automatic reconnect was due while there was no window: run it in surfaceCreated. */
    private boolean reconnectWhenSurfaceReady;
    private boolean activityStopped;
    private final BackgroundStreamTimer backgroundTimer = new BackgroundStreamTimer();
    // onStop hid the on-screen controller or keyboard; restoreOnscreenControlsAfterStop() shows them again.
    private boolean onscreenControlsHiddenByStop;
    // The EasyTier loopback address this stream uses, reported to EasyTier when the stream ends.
    private String easyTierStreamAddress;
    // startConnection() already found where the host answers: connect now.
    private boolean reconnectRouteChecked;
    // The search for where the host answers before a reconnect, while it runs.
    private com.limelight.heokami.reconnect.ReconnectRoute.Handle reconnectRouteCheck;
    private final Runnable keepAliveTimeoutRunnable = () -> {
        if (!isFinishing() && backgroundTimer.expired(SystemClock.elapsedRealtime())) {
            Log.i("MoonReconnect", "[Game] keep-alive: background timeout, ending the stream");
            cancelAutomaticReconnect(true);
            reconnectWhenSurfaceReady = false;
            shouldReconnectOnForeground = false;
            displayedFailureDialog = true;
            stopConnection();
            finish();
        }
    };
    private Runnable screenshotPrecacheRunnable;
    private boolean shouldReconnectOnForeground = false;
    private final Object automaticReconnectLock = new Object();
    private boolean automaticReconnectPending = false;
    private int automaticReconnectAttempt = 0;
    private int automaticReconnectGeneration = 0;
    private boolean hasEstablishedStream = false;
    private Runnable automaticReconnectRunnable;
    private Runnable automaticReconnectResetRunnable;

    private int modifierFlags = 0;
    private boolean grabbedInput = true;
    private boolean cursorVisible = false;
    private boolean waitingForAllModifiersUp = false;
    private int specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private StreamView streamView;
    // The text field the phone's keyboard types into (see HostTextInputConnection).
    private com.limelight.heokami.input.HostTextInputView keyboardInputView;
    private GameGridLines gameGridLines;
    private long lastAbsTouchUpTime = 0;
    private long lastAbsTouchDownTime = 0;
    private float lastAbsTouchUpX, lastAbsTouchUpY;
    private float lastAbsTouchDownX, lastAbsTouchDownY;

    private boolean isHidingOverlays;
    private boolean disableNonKeyboardTouch = false; // 屏蔽非虚拟键盘的触摸输入
    private TextView notificationOverlayView;
    private int requestedNotificationOverlayVisibility = View.GONE;
    private TextView performanceOverlayView;
    // 新增：分层容器
    private FrameLayout controlsOverlayContainer; // 虚拟输入（键盘/手柄）容器
    private FrameLayout menuOverlayContainer;     // 菜单（编辑/游戏）容器
    private View backgroundTouchView;
    private TextView edgeMenuDebugOverlay;
    private EdgeMenuTrailOverlay edgeMenuTrailOverlay;
    private final EdgeSwipeDetector edgeSwipeDetector = new EdgeSwipeDetector();
    private Object gameMenuBackCallback;
    private boolean gameMenuBackCallbackRegistered = false;
    private boolean pendingGameMenuWake = false;
    private int systemGestureExclusionGeneration = 0;
    private static final int EDGE_MENU_INTENT_THRESHOLD_DP = EdgeSwipeDetector.INTENT_THRESHOLD_CAP_DP;
    private static final int EDGE_MENU_SYSTEM_GESTURE_EXCLUSION_WIDTH_DP = EdgeSwipeDetector.SYSTEM_GESTURE_EXCLUSION_MIN_DP;
    private PortalManagerView portalManagerView; // 传送门管理器
    private OrientationEventListener streamRotationListener;
    private final Handler streamRotationHandler = new Handler();
    private Runnable pendingRotationSyncRunnable;
    private int lastSyncedStreamRotation = -1;

    private MediaCodecDecoderRenderer decoderRenderer;
    private boolean reportedCrash;
    private boolean screenshotCaptureRequested;

    private WifiManager.WifiLock highPerfWifiLock;
    private WifiManager.WifiLock lowLatencyWifiLock;

    private boolean connectedToUsbDriverService = false;
    private UsbDriverService.UsbDriverBinder usbDriverBinder;
    private ServiceConnection usbDriverServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
            UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) iBinder;
            usbDriverBinder = binder;
            binder.setListener(controllerHandler);
            binder.setStateListener(Game.this);
            binder.start();
            connectedToUsbDriverService = true;
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            connectedToUsbDriverService = false;
            usbDriverBinder = null;
        }
    };

    public static final String EXTRA_HOST = "Host";
    public static final String EXTRA_PORT = "Port";
    public static final String EXTRA_HTTPS_PORT = "HttpsPort";
    public static final String EXTRA_APP_NAME = "AppName";
    public static final String EXTRA_APP_ID = "AppId";
    public static final String EXTRA_UNIQUEID = "UniqueId";
    public static final String EXTRA_PC_UUID = "UUID";
    public static final String EXTRA_PC_NAME = "PcName";
    public static final String EXTRA_APP_HDR = "HDR";
    public static final String EXTRA_SERVER_CERT = "ServerCert";

    // 新增：标记是否需要恢复流
    private String lastHost;
    private int lastPort;
    private int lastHttpsPort;
    private String lastUniqueId;
    private String lastAppName;
    private int lastAppId;
    private boolean lastAppWasHdr;
    private byte[] lastServCert;

    /** Touch test: the real stream screen with no host, every input is written to a log. */
    public static final String EXTRA_TOUCH_TEST = "TouchTest";
    private static final String STATE_MIC_MUTED = "MicMuted";
    private boolean touchTestMode;
    private TwoFingerTapDetector twoFingerTapDetector;
    private TouchTestPanel touchTestPanel;
    // Edge-gesture trail and diagnostics: debug builds and the touch test.
    private boolean edgeDebug;

    public static Intent createTouchTestIntent(Context context) {
        return new Intent(context, Game.class)
                .putExtra(EXTRA_TOUCH_TEST, true)
                .putExtra(EXTRA_HOST, "127.0.0.1")
                .putExtra(EXTRA_APP_ID, 1)
                .putExtra(EXTRA_APP_NAME, context.getString(R.string.touch_test_title))
                .putExtra(EXTRA_PC_NAME, context.getString(R.string.touch_test_title));
    }

    public boolean isTouchTestMode() {
        return touchTestMode;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
    
    // 保存这些参数，以便在重新连接时使用
    private void saveConnectionParams() {
        lastHost = getIntent().getStringExtra(EXTRA_HOST);
        lastPort = getIntent().getIntExtra(EXTRA_PORT, 0);
        lastHttpsPort = getIntent().getIntExtra(EXTRA_HTTPS_PORT, 0);
        lastUniqueId = getIntent().getStringExtra(EXTRA_UNIQUEID);
        lastAppName = getIntent().getStringExtra(EXTRA_APP_NAME);
        lastAppId = getIntent().getIntExtra(EXTRA_APP_ID, 0);
        lastAppWasHdr = getIntent().getBooleanExtra(EXTRA_APP_HDR, false);
        lastServCert = getIntent().getByteArrayExtra(EXTRA_SERVER_CERT);
    }

    private void useSimplifyPerfOverlay(FrameLayout.LayoutParams params) {
        params.gravity = Gravity.TOP | Gravity.CENTER;
        // 2024-11-22 09:40:00 添加内边距
        params.setMargins(0, 4 ,0 ,0);
        int paddingDp = 8;
        int paddingPx = (int) (paddingDp * this.getResources().getDisplayMetrics().density);
        performanceOverlayView.setPadding(paddingPx, 0, paddingPx, 0);
        // 2024-11-22 09:50:41 新增圆角
        GradientDrawable roundedBackground = new GradientDrawable();
        roundedBackground.setShape(GradientDrawable.RECTANGLE);
        roundedBackground.setColor(Color.parseColor("#55000000")); // 背景颜色
        roundedBackground.setCornerRadius(10); // 圆角半径（像素）
        // roundedBackground.setStroke(0, Color.WHITE); // 可选：边框宽度和颜色
        performanceOverlayView.setBackground(roundedBackground);
        // 2024-11-22 10:10:00 调整字体大小
        performanceOverlayView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
    }

    private boolean isEdgeGameMenuGestureEnabled() {
        return prefConfig != null && prefConfig.enableGameMenuGestureWake;
    }

    private int getSwipeEdgeFromBackEvent(Object backEvent) {
        try {
            Method method = backEvent.getClass().getMethod("getSwipeEdge");
            Object value = method.invoke(backEvent);
            if (value instanceof Integer) {
                return (Integer) value;
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    private void registerGameMenuBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || gameMenuBackCallbackRegistered) {
            return;
        }
        try {
            Class<?> backInvokedCallbackClass = Class.forName("android.window.OnBackInvokedCallback");
            Class<?> backInvokedDispatcherClass = Class.forName("android.window.OnBackInvokedDispatcher");
            boolean supportsBackAnimation = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
            Class<?> backAnimationCallbackClass = supportsBackAnimation
                    ? Class.forName("android.window.OnBackAnimationCallback")
                    : null;
            Class<?>[] interfaces = supportsBackAnimation
                    ? new Class<?>[]{
                        backAnimationCallbackClass,
                        backInvokedCallbackClass
                    }
                    : new Class<?>[]{backInvokedCallbackClass};
            InvocationHandler handler = (proxy, method, args) -> {
                String name = method.getName();
                if (method.getDeclaringClass() == Object.class) {
                    if ("hashCode".equals(name)) {
                        return System.identityHashCode(proxy);
                    }
                    if ("equals".equals(name)) {
                        return args != null && args.length == 1 && proxy == args[0];
                    }
                    if ("toString".equals(name)) {
                        return "GameMenuBackCallback";
                    }
                }
                if (supportsBackAnimation && "onBackStarted".equals(name) && args != null && args.length == 1) {
                    if (isConnectionInProgress()) {
                        pendingGameMenuWake = false;
                        return null;
                    }
                    if (GameMenu.isMenuShowing() || EditMenu.isMenuShowing() || KeyboardLayoutOverlay.isShowing(Game.this)) {
                        pendingGameMenuWake = false;
                        return null;
                    }
                    if (isEdgeGameMenuGestureEnabled()) {
                        pendingGameMenuWake = false;
                        return null;
                    }
                    int edge = getSwipeEdgeFromBackEvent(args[0]);
                    pendingGameMenuWake = true;
                    showMenu(edge == 0 ? GameMenu.Side.LEFT : GameMenu.Side.RIGHT);
                    return null;
                }
                if (supportsBackAnimation && "onBackCancelled".equals(name)) {
                    pendingGameMenuWake = false;
                    return null;
                }
                if ("onBackInvoked".equals(name)) {
                    if (isConnectionInProgress()) {
                        pendingGameMenuWake = false;
                        cancelConnectingFromUser();
                        return null;
                    }
                    if (pendingGameMenuWake) {
                        pendingGameMenuWake = false;
                        return null;
                    }
                    if (GameMenu.isMenuShowing() || EditMenu.isMenuShowing() || KeyboardLayoutOverlay.isShowing(Game.this)) {
                        onBackPressed();
                    } else if (!isEdgeGameMenuGestureEnabled()) {
                        showMenu(GameMenu.Side.RIGHT);
                    }
                    return null;
                }
                return null;
            };
            gameMenuBackCallback = Proxy.newProxyInstance(Game.class.getClassLoader(), interfaces, handler);
            Object dispatcher = getOnBackInvokedDispatcher();
            Method registerMethod = backInvokedDispatcherClass.getMethod(
                    "registerOnBackInvokedCallback", int.class, backInvokedCallbackClass);
            registerMethod.invoke(dispatcher, OnBackInvokedDispatcher.PRIORITY_DEFAULT, gameMenuBackCallback);
            gameMenuBackCallbackRegistered = true;
        } catch (Exception e) {
            Log.w("GameMenu", "Unable to register predictive back callback", e);
        }
    }

    private void unregisterGameMenuBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !gameMenuBackCallbackRegistered || gameMenuBackCallback == null) {
            return;
        }
        try {
            Class<?> backInvokedCallbackClass = Class.forName("android.window.OnBackInvokedCallback");
            Method unregisterMethod = getOnBackInvokedDispatcher().getClass().getMethod(
                    "unregisterOnBackInvokedCallback", backInvokedCallbackClass);
            unregisterMethod.invoke(getOnBackInvokedDispatcher(), gameMenuBackCallback);
        } catch (Exception e) {
            Log.w("GameMenu", "Unable to unregister predictive back callback", e);
        } finally {
            gameMenuBackCallbackRegistered = false;
            gameMenuBackCallback = null;
            pendingGameMenuWake = false;
        }
    }

    @Override
    protected void onSaveInstanceState(@androidx.annotation.NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        // Android may destroy us in the background: a muted microphone must come back muted.
        outState.putBoolean(STATE_MIC_MUTED, foundationMicrophone.getMuted());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            foundationMicrophone.restoreMuted(savedInstanceState.getBoolean(STATE_MIC_MUTED, false));
        }
        // The simple performance overlay's "@mic" follows the microphone level live.
        foundationMicrophone.addListener(perfMicUpdate);

        UiHelper.setLocale(this);

        touchTestMode = getIntent().getBooleanExtra(EXTRA_TOUCH_TEST, false);
        edgeDebug = BuildConfig.DEBUG || touchTestMode;
        if (touchTestMode) {
            TouchTestLog.start();
            floatingPanelTouchRouter.setTrace(text -> logTouchTest(TouchTestLog.Category.ROUTE, null, text));
        }

        // We don't want a title bar
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        // Full-screen
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        // If we're going to use immersive mode, we want to have
        // the entire screen
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);

        // Listen for UI visibility events
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(this);

        // Change volume button behavior
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        // Inflate the content
        setContentView(R.layout.activity_game);

        gameGridLines = findViewById(R.id.gameGridLines);
        // 默认隐藏网格线
        if (gameGridLines != null){
            // 尝试加载配置
            SharedPreferences gridLinesPref = PreferenceManager.getDefaultSharedPreferences(this);
            try {
                JSONObject jsonConfig = new JSONObject(gridLinesPref.getString("gridLinesConfig", "{}"));
                gameGridLines.setConfig(jsonConfig);
            } catch (JSONException ignored){

            }
            catch (Exception e){
                Log.e("Game", "Error loading grid lines configuration", e);
            }
            gameGridLines.hide();
        }

        // This Code Author by https://github.com/moonlight-stream/moonlight-android/pull/1171/files
        // Hack: allows use keyboard by dpad or controller
        getWindow().getDecorView().findViewById(android.R.id.content).setFocusable(true);

        // Cover the stream until it is there
        connectionOverlay = new com.limelight.heokami.connection.ConnectionOverlay(this,
                getIntent().getStringExtra(EXTRA_PC_NAME), getIntent().getStringExtra(EXTRA_APP_NAME),
                getIntent().getStringExtra(EXTRA_PC_UUID), this::cancelConnectingFromUser);
        ((ViewGroup) findViewById(android.R.id.content)).addView(connectionOverlay,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        networkReturnWatcher = new com.limelight.heokami.reconnect.NetworkReturnWatcher(this, this::reconnectNow);
        connectedOverNetwork = networkReturnWatcher.hasNetwork();
        openingStream = true;
        if (!touchTestMode) {
            connectionOverlay.showStage(com.limelight.heokami.connection.ConnectionStage.LAUNCH);
            connectionOverlay.show(false);
        }

        // Read the stream preferences
        prefConfig = PreferenceConfiguration.readPreferences(this);
        tombstonePrefs = Game.this.getSharedPreferences("DecoderTombstone", 0);

        // Enter landscape unless we're on a square screen
        setPreferredOrientationForCurrentDisplay();
        scheduleCurrentDisplayRotationSync(300);

        if (prefConfig.stretchVideo || prefConfig.centerVideo || shouldIgnoreInsetsForResolution(prefConfig.width, prefConfig.height) ) {
            // Allow the activity to layout under notches if the fill-screen option
            // was turned on by the user or it's a full-screen native resolution
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
        }

        // Listen for non-touch events on the game surface
        streamView = findViewById(R.id.surfaceView);
        streamView.setOnGenericMotionListener(this);
        streamView.setOnKeyListener(this);
        streamView.setInputCallbacks(this);

        keyboardInputView = new com.limelight.heokami.input.HostTextInputView(this, new com.limelight.heokami.input.HostTextSink() {
            @Override
            public void typeText(String text) {
                typeTextOnHost(text);
            }

            @Override
            public void backspace(int count) {
                for (int i = 0; i < count; i++) {
                    pressHostKey((short) 0x8008);
                }
            }

            @Override
            public void enter() {
                pressHostKey((short) 0x800D);
            }
        });
        ((ViewGroup) findViewById(android.R.id.content)).addView(keyboardInputView, new ViewGroup.LayoutParams(1, 1));

        // 2024-11-20 14:37:38 添加全屏居中
        FrameLayout.LayoutParams streamParams = (FrameLayout.LayoutParams) streamView.getLayoutParams();
        streamParams.gravity = Gravity.CENTER;

        // Listen for touch events on the background touch view to enable trackpad mode
        // to work on areas outside of the StreamView itself. We use a separate View
        // for this rather than just handling it at the Activity level, because that
        // allows proper touch splitting, which the OSC relies upon.
        backgroundTouchView = findViewById(R.id.backgroundTouchView);
        backgroundTouchView.setOnTouchListener(this);
        updateSystemGestureExclusion(true);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Request unbuffered input event dispatching for all input classes we handle here.
            // Without this, input events are buffered to be delivered in lock-step with VBlank,
            // artificially increasing input latency while streaming.
            streamView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                    InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                    InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                    InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                    InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
            backgroundTouchView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                    InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                    InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                    InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                    InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
        }

        registerGameMenuBackCallback();

        notificationOverlayView = findViewById(R.id.notificationOverlay);

        performanceOverlayView = findViewById(R.id.performanceOverlay);
        if (edgeDebug) {
            edgeMenuTrailOverlay = new EdgeMenuTrailOverlay(this);
            edgeMenuTrailOverlay.setVisibility(View.GONE);
            edgeMenuTrailOverlay.setClickable(false);
            edgeMenuTrailOverlay.setFocusable(false);
            edgeMenuTrailOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams edgeTrailParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            ((ViewGroup) findViewById(android.R.id.content)).addView(edgeMenuTrailOverlay, edgeTrailParams);

            if (!touchTestMode) {
                edgeMenuDebugOverlay = new TextView(this);
                edgeMenuDebugOverlay.setTextColor(0xFFFFFFFF);
                edgeMenuDebugOverlay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                edgeMenuDebugOverlay.setBackgroundColor(0xAA000000);
                edgeMenuDebugOverlay.setPadding(dp(6), dp(4), dp(6), dp(4));
                edgeMenuDebugOverlay.setVisibility(View.GONE);
                FrameLayout.LayoutParams edgeDebugParams = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                edgeDebugParams.gravity = Gravity.TOP | Gravity.END;
                edgeDebugParams.topMargin = dp(12);
                edgeDebugParams.rightMargin = dp(12);
                ((ViewGroup) findViewById(android.R.id.content)).addView(edgeMenuDebugOverlay, edgeDebugParams);
            }
        }

        // 新增：获取专用容器引用
        controlsOverlayContainer = findViewById(R.id.controlsOverlayContainer);
        menuOverlayContainer = findViewById(R.id.menuOverlayContainer);
        // 若为空（理论上不会），回退至内容根布局
        if (controlsOverlayContainer == null) controlsOverlayContainer = (FrameLayout) findViewById(android.R.id.content);
        if (menuOverlayContainer == null) menuOverlayContainer = (FrameLayout) findViewById(android.R.id.content);

        // 初始化传送门管理器
        portalManagerView = new PortalManagerView(this, this);
        controlsOverlayContainer.addView(portalManagerView);

        inputCaptureProvider = InputCaptureManager.getInputCaptureProvider(this, this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            streamView.setOnCapturedPointerListener(new View.OnCapturedPointerListener() {
                @Override
                public boolean onCapturedPointer(View view, MotionEvent motionEvent) {
                    return handleMotionEvent(view, motionEvent);
                }
            });
        }

        // Warn the user if they're on a metered connection
        ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connMgr.isActiveNetworkMetered()) {
            displayTransientMessage(getResources().getString(R.string.conn_metered));
        }

        // Make sure Wi-Fi is fully powered up
        WifiManager wifiMgr = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        try {
            highPerfWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Moonlight High Perf Lock");
            highPerfWifiLock.setReferenceCounted(false);
            highPerfWifiLock.acquire();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                lowLatencyWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Moonlight Low Latency Lock");
                lowLatencyWifiLock.setReferenceCounted(false);
                lowLatencyWifiLock.acquire();
            }
        } catch (SecurityException e) {
            // Some Samsung Galaxy S10+/S10e devices throw a SecurityException from
            // WifiLock.acquire() even though we have android.permission.WAKE_LOCK in our manifest.
            LimeLog.warning(e);
        }

        appName = Game.this.getIntent().getStringExtra(EXTRA_APP_NAME);
        pcName = Game.this.getIntent().getStringExtra(EXTRA_PC_NAME);

        String host = Game.this.getIntent().getStringExtra(EXTRA_HOST);
        int port = Game.this.getIntent().getIntExtra(EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT);
        int httpsPort = Game.this.getIntent().getIntExtra(EXTRA_HTTPS_PORT, 0); // 0 is treated as unknown
        int appId = Game.this.getIntent().getIntExtra(EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID);
        String uniqueId = Game.this.getIntent().getStringExtra(EXTRA_UNIQUEID);
        boolean appSupportsHdr = Game.this.getIntent().getBooleanExtra(EXTRA_APP_HDR, false);
        byte[] derCertData = Game.this.getIntent().getByteArrayExtra(EXTRA_SERVER_CERT);

        app = new NvApp(appName != null ? appName : "app", appId, appSupportsHdr);

        X509Certificate serverCert = null;
        try {
            if (derCertData != null) {
                serverCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(derCertData));
            }
        } catch (CertificateException e) {
            LimeLog.warning(e);
        }

        if (appId == StreamConfiguration.INVALID_APP_ID) {
            finish();
            return;
        }

        // Initialize the MediaCodec helper before creating the decoder
        GlPreferences glPrefs = GlPreferences.readPreferences(this);
        MediaCodecHelper.initialize(this, glPrefs.glRenderer);

        // Check if the user has enabled HDR
        boolean willStreamHdr = shouldStreamHdr(appSupportsHdr, true);

        // Check if the user has enabled performance stats overlay
        if (prefConfig.enablePerfOverlay || prefConfig.enableSimplifyPerfOverlay) {
            performanceOverlayView.setVisibility(View.VISIBLE);
            // 2024-11-21 14:56:13 精简版性能显示
            if (prefConfig.enableSimplifyPerfOverlay) {
                FrameLayout.LayoutParams performanceOverlayViewParams = (FrameLayout.LayoutParams) performanceOverlayView.getLayoutParams();
                useSimplifyPerfOverlay(performanceOverlayViewParams);
            }
        }

        decoderRenderer = new MediaCodecDecoderRenderer(
                this,
                prefConfig,
                new CrashListener() {
                    @Override
                    public void notifyCrash(Exception e) {
                        // The MediaCodec instance is going down due to a crash
                        // let's tell the user something when they open the app again

                        // We must use commit because the app will crash when we return from this function
                        tombstonePrefs.edit().putInt("CrashCount", tombstonePrefs.getInt("CrashCount", 0) + 1).apply();
                        reportedCrash = true;
                    }
                },
                tombstonePrefs.getInt("CrashCount", 0),
                connMgr.isActiveNetworkMetered(),
                willStreamHdr,
                glPrefs.glRenderer,
                this);

        // Don't stream HDR if the decoder can't support it
        HdrFormat.Device hdrDevice = willStreamHdr ? getHdrDevice() : null;
        HdrFormat hdrFormat = willStreamHdr ? prepareHdr(hdrDevice, true) : null;
        if (willStreamHdr && hdrFormat == null) {
            willStreamHdr = false;
            AppToast.makeText(this, prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_H264 ?
                    R.string.hdr_needs_hevc : R.string.hdr_no_decoder, AppToast.LENGTH_LONG).show();
        }

        // Display a message to the user if HEVC was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC && !decoderRenderer.isHevcSupported()) {
            AppToast.makeText(this, "No HEVC decoder found", AppToast.LENGTH_LONG).show();
        }

        // Display a message to the user if AV1 was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && !decoderRenderer.isAv1Supported()) {
            AppToast.makeText(this, "No AV1 decoder found", AppToast.LENGTH_LONG).show();
        }

        // H.264 is always supported
        int supportedVideoFormats = MoonBridge.VIDEO_FORMAT_H264;
        if (decoderRenderer.isHevcSupported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265;
            if (willStreamHdr && decoderRenderer.isHevcMain10Hdr10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265_MAIN10;
            }
        }
        // The host sends HDR Vivid and Dolby Vision with HEVC only
        if (decoderRenderer.isAv1Supported() && !(willStreamHdr && hdrFormat.getNeedsHevc())) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN8;
            if (willStreamHdr && decoderRenderer.isAv1Main10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN10;
            }
        }

        int gamepadMask = ControllerHandler.getAttachedControllerMask(this);
        if (!prefConfig.multiController) {
            // Always set gamepad 1 present for when multi-controller is
            // disabled for games that don't properly support detection
            // of gamepads removed and replugged at runtime.
            gamepadMask = 1;
        }
        if (prefConfig.onscreenController || prefConfig.onscreenKeyboard) {
            // If we're using OSC, always set at least gamepad 1.
            gamepadMask |= 1;
        }

        // Set to the optimal mode for streaming
        float displayRefreshRate = prepareDisplayForRendering();
        LimeLog.info("Display refresh rate: "+displayRefreshRate);

        // If the user requested frame pacing using a capped FPS, we will need to change our
        // desired FPS setting here in accordance with the active display refresh rate.
        int roundedRefreshRate = Math.round(displayRefreshRate);
        int chosenFrameRate = prefConfig.fps;
        if (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            if (prefConfig.fps >= roundedRefreshRate) {
                if (prefConfig.fps > roundedRefreshRate + 3) {
                    // Use frame drops when rendering above the screen frame rate
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Using drop mode for FPS > Hz");
                } else if (roundedRefreshRate <= 49) {
                    // Let's avoid clearly bogus refresh rates and fall back to legacy rendering
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Bogus refresh rate: " + roundedRefreshRate);
                }
                else {
                    chosenFrameRate = roundedRefreshRate - 1;
                    LimeLog.info("Adjusting FPS target for screen to " + chosenFrameRate);
                }
            }
        }

        // Check for device-specific bitrate override
        String uuid = getIntent().getStringExtra(EXTRA_PC_UUID);
        String address = getIntent().getStringExtra(EXTRA_HOST);
        int deviceBitrate = PreferenceConfiguration.getDeviceBitrate(this, uuid, address);
        if (deviceBitrate > 0) {
            prefConfig.bitrate = deviceBitrate;
            LimeLog.info("Using device-specific bitrate: " + deviceBitrate);
        }
        if (easyTierStreamAddress == null && com.limelight.heokami.easytier.EasyTierHosts.isEasyTierAddress(address)) {
            // Through an EasyTier network: keep it up while this stream lives.
            easyTierStreamAddress = address;
            com.limelight.heokami.easytier.EasyTierHosts.onStreamStarted(this, address);
        }

        applyStreamEnhanceSuppressVideoMode();
        chosenFrameRate = Math.min(chosenFrameRate, prefConfig.fps);

        StreamConfiguration.Builder configBuilder = new StreamConfiguration.Builder()
                .setResolution(prefConfig.width, prefConfig.height)
                .setLaunchRefreshRate(prefConfig.fps)
                .setRefreshRate(chosenFrameRate)
                .setApp(app)
                .setBitrate(prefConfig.bitrate)
                .setEnableSops(prefConfig.enableSops)
                .setUseVdd(prefConfig.hostDisplay.getUseVdd())
                .setCustomScreenMode(prefConfig.hostDisplay.getScreenMode())
                .setPhysicalScreenMode(prefConfig.hostPhysicalScreen)
                .enableLocalAudioPlayback(prefConfig.playHostAudio)
                .setMaxPacketSize(1392)
                .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO) // NvConnection will perform LAN and VPN detection
                .setSupportedVideoFormats(supportedVideoFormats)
                .setAttachedGamepadMask(gamepadMask)
                .setClientRefreshRateX100((int)(displayRefreshRate * 100))
                .setAudioConfiguration(prefConfig.audioConfiguration)
                .setColorSpace(decoderRenderer.getPreferredColorSpace())
                .setColorRange(decoderRenderer.getPreferredColorRange())
                .setPersistGamepadsAfterDisconnect(!prefConfig.multiController);
        if (willStreamHdr) {
            addHdrSettings(configBuilder, hdrFormat, hdrDevice);
        }
        StreamConfiguration config = configBuilder.build();

        // Initialize the connection
        conn = touchTestMode
                ? new TouchTestConnection(getApplicationContext(), config)
                : new NvConnection(getApplicationContext(),
                new ComputerDetails.AddressTuple(host, port),
                httpsPort, uniqueId, config,
                PlatformBinding.getCryptoProvider(this), serverCert,
                prefConfig.hostDisplay.getDisplayId(), prefConfig.forceResumeCurrentSession, false);
        screenshotCaptureRequested = false;
        controllerHandler = new ControllerHandler(this, conn, this, prefConfig);
        // Foundation Sunshine DualSense output (0x5515) goes to whichever handler is current.
        com.limelight.nvstream.jni.MoonBridge.ds5OutputListener = body -> {
            ControllerHandler handler = controllerHandler;
            if (handler != null) {
                handler.handleDs5Output(body);
            }
        };
        keyboardTranslator = new KeyboardTranslator();

        InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
        inputManager.registerInputDeviceListener(keyboardTranslator, null);
        
        // Above what was added since
        connectionOverlay.bringToFront();

        // Initialize delayed suspend runnable
        delayedSuspendRunnable = new Runnable() {
            @Override
            public void run() {
                suspendConnection();
            }
        };
        screenshotPrecacheRunnable = new Runnable() {
            @Override
            public void run() {
                if (connected && !isFinishing()) {
                    cacheCurrentFrameForComputer();
                    disconnectHandler.postDelayed(this, SCREENSHOT_PRECACHE_INTERVAL_MS);
                }
            }
        };

        // Initialize touch contexts
        for (int i = 0; i < touchContextMap.length; i++) {
            if (!prefConfig.touchscreenTrackpad) {
                touchContextMap[i] = new AbsoluteTouchContext(conn, i, streamView, prefConfig.absoluteLongPressRightClick);
            }
            else {
                touchContextMap[i] = new RelativeTouchContext(conn, i,
                        REFERENCE_HORIZ_RES, REFERENCE_VERT_RES,
                        streamView, prefConfig);
            }
        }

        if (prefConfig.onscreenController) {
            // create virtual onscreen controller
            virtualController = new VirtualController(controllerHandler,
                    controlsOverlayContainer,
                    this);
            virtualController.refreshLayout();
            virtualController.show();
        }

        // Activate the keyboard layout bound to this computer/app (app > computer > default).
        // Only here, not on reconnect: a layout the user switched to mid-stream must survive it.
        LayoutProfileManager.applyForSession(this,
                getIntent().getStringExtra(EXTRA_PC_UUID),
                app != null ? app.getAppId() : StreamConfiguration.INVALID_APP_ID, appName);

        if (prefConfig.onscreenKeyboard) {
            virtualKeyboard = new VirtualKeyboard(
                    controllerHandler,
                    conn,
                    controlsOverlayContainer,
                    this);
            virtualKeyboard.refreshLayout();
            virtualKeyboard.show();
        }

        if (prefConfig.usbDriver) {
            // Start the USB driver
            bindService(new Intent(this, UsbDriverService.class),
                    usbDriverServiceConnection, Service.BIND_AUTO_CREATE);
        }

        if (!decoderRenderer.isAvcSupported()) {
            openingStream = false;

            // If we can't find an AVC decoder, we can't proceed
            Dialog.displayDialog(this, getResources().getString(R.string.conn_error_title),
                    "This device or ROM doesn't support hardware accelerated H.264 playback.", true);
            return;
        }

        // The connection will be started when the surface gets created
        streamView.getHolder().addCallback(this);

        // [新增] 显式初始化重连参数，确保在前台直接换屏时 lastHost 等参数 100% 完备
        saveConnectionParams();
    }

    private void setPreferredOrientationForCurrentDisplay() {
        Display display = getWindowManager().getDefaultDisplay();

        // Rotation sync means the phone orientation is the source of truth for
        // the Sunshine display. Let the client follow that same orientation so
        // a portrait host stream is not squeezed into a forced landscape view.
        if (prefConfig != null && prefConfig.streamEnhanceRotationSync) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
            return;
        }

        // For semi-square displays, we use more complex logic to determine which orientation to use (if any)
        if (PreferenceConfiguration.isSquarishScreen(display)) {
            int desiredOrientation = Configuration.ORIENTATION_UNDEFINED;

            // OSC doesn't properly support portrait displays, so don't use it in portrait mode by default
            if (prefConfig.onscreenController) {
                desiredOrientation = Configuration.ORIENTATION_LANDSCAPE;
            }

            // For native resolution, we will lock the orientation to the one that matches the specified resolution
            if (PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height)) {
                if (prefConfig.width > prefConfig.height) {
                    desiredOrientation = Configuration.ORIENTATION_LANDSCAPE;
                }
                else {
                    desiredOrientation = Configuration.ORIENTATION_PORTRAIT;
                }
            }

            if (desiredOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
            }
            else if (desiredOrientation == Configuration.ORIENTATION_PORTRAIT) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
            }
            else {
                // If we don't have a reason to lock to portrait or landscape, allow any orientation
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
            }
        }
        else {
            // For regular displays, we always request landscape
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // Set requested orientation for possible new screen size
        setPreferredOrientationForCurrentDisplay();

        if (virtualController != null) {
            // Refresh layout of OSC for possible new screen size
            virtualController.refreshLayout();
        }

        // 虚拟按键
        if (virtualKeyboard != null){
            if (prefConfig.onscreenKeyboard) {
                virtualKeyboard.refreshLayout();
            } else {
                // 未开启开关时保持隐藏，避免在配置变化时意外显示
                virtualKeyboard.hide();
            }
        }

        // Hide on-screen overlays in PiP mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (isInPictureInPictureMode()) {
                isHidingOverlays = true;

                if (virtualController != null) {
                    virtualController.hide();
                }

                if (virtualKeyboard != null){
                    virtualKeyboard.hide();
                }

                if (portalManagerView != null) {
                    portalManagerView.setPortalsSuppressed(true);
                }

                performanceOverlayView.setVisibility(View.GONE);
                notificationOverlayView.setVisibility(View.GONE);

                // Disable sensors while in PiP mode
                if (controllerHandler != null) {
                    controllerHandler.disableSensors();
                }

                // Update GameManager state to indicate we're in PiP (still gaming, but interruptible)
                UiHelper.notifyStreamEnteringPiP(this);
            }
            else {
                isHidingOverlays = false;

                // Restore overlays to previous state when leaving PiP

                if (virtualController != null) {
                    if (prefConfig.onscreenController) {
                        virtualController.show();
                    } else {
                        virtualController.hide();
                    }
                }

                if (virtualKeyboard != null){
                    if (prefConfig.onscreenKeyboard) {
                        virtualKeyboard.show();
                    } else {
                        virtualKeyboard.hide();
                    }
                }

                if (portalManagerView != null) {
                    portalManagerView.setPortalsSuppressed(false);
                }

                if (prefConfig.enablePerfOverlay || prefConfig.enableSimplifyPerfOverlay) {
                    performanceOverlayView.setVisibility(View.VISIBLE);
                    // 2024-11-21 14:56:13 精简版性能显示
                    if (prefConfig.enableSimplifyPerfOverlay) {
                        FrameLayout.LayoutParams performanceOverlayViewParams = (FrameLayout.LayoutParams) performanceOverlayView.getLayoutParams();
                        useSimplifyPerfOverlay(performanceOverlayViewParams);
                    }
                }

                notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);

                // Enable sensors again after exiting PiP
                if (controllerHandler != null) {
                    controllerHandler.enableSensors();
                }

                // Update GameManager state to indicate we're out of PiP (gaming, non-interruptible)
                UiHelper.notifyStreamExitingPiP(this);
            }
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private PictureInPictureParams getPictureInPictureParams(boolean autoEnter) {
        PictureInPictureParams.Builder builder =
                new PictureInPictureParams.Builder()
                        .setAspectRatio(new Rational(prefConfig.width, prefConfig.height))
                        .setSourceRectHint(new Rect(
                                streamView.getLeft(), streamView.getTop(),
                                streamView.getRight(), streamView.getBottom()));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter);
            builder.setSeamlessResizeEnabled(true);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (appName != null) {
                builder.setTitle(appName);
                if (pcName != null) {
                    builder.setSubtitle(pcName);
                }
            }
            else if (pcName != null) {
                builder.setTitle(pcName);
            }
        }

        return builder.build();
    }

    private void updatePipAutoEnter() {
        if (!prefConfig.enablePip || isFinishing() || isDestroyed()) {
            return;
        }

        boolean autoEnter = connected && suppressPipRefCount == 0;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                setPictureInPictureParams(getPictureInPictureParams(autoEnter));
            } catch (IllegalArgumentException e) {
                LimeLog.warning(e);
            }
        }
        else {
            autoEnterPip = autoEnter;
        }
    }

    public void setMetaKeyCaptureState(boolean enabled) {
        // Android has native keyboard capture support starting in API 36.1
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
            windowLayoutParams.setKeyboardCaptureEnabled(enabled);
            getWindow().setAttributes(windowLayoutParams);
            return;
        }

        // This uses custom APIs present on some Samsung devices to allow capture of
        // meta key events while streaming.
        try {
            Class<?> semWindowManager = Class.forName("com.samsung.android.view.SemWindowManager");
            Method getInstanceMethod = semWindowManager.getMethod("getInstance");
            Object manager = getInstanceMethod.invoke(null);

            if (manager != null) {
                Class<?>[] parameterTypes = new Class<?>[2];
                parameterTypes[0] = ComponentName.class;
                parameterTypes[1] = boolean.class;
                Method requestMetaKeyEventMethod = semWindowManager.getDeclaredMethod("requestMetaKeyEvent", parameterTypes);
                requestMetaKeyEventMethod.invoke(manager, this.getComponentName(), enabled);
            }
            else {
                LimeLog.warning("SemWindowManager.getInstance() returned null");
            }
        } catch (ClassNotFoundException e) {
            // 三星设备特有的API，非三星设备会抛出此异常，忽略即可
        } catch (NoSuchMethodException e) {
            // 忽略方法不存在异常
        } catch (InvocationTargetException e) {
            // 忽略调用异常
        } catch (IllegalAccessException e) {
            // 忽略访问异常
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();

        // PiP is only supported on Oreo and later, and we don't need to manually enter PiP on
        // Android S and later. On Android R, we will use onPictureInPictureRequested() instead.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (autoEnterPip) {
                try {
                    // This has thrown all sorts of weird exceptions on Samsung devices
                    // running Oreo. Just eat them and close gracefully on leave, rather
                    // than crashing.
                    enterPictureInPictureMode(getPictureInPictureParams(false));
                } catch (Exception e) {
                    LimeLog.warning(e);
                }
            }
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.R)
    public boolean onPictureInPictureRequested() {
        // Enter PiP when requested unless we're on Android 12 which supports auto-enter.
        if (autoEnterPip && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            enterPictureInPictureMode(getPictureInPictureParams(false));
        }
        return true;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        // We can't guarantee the state of modifiers keys which may have
        // lifted while focus was not on us. Clear the modifier state.
        this.modifierFlags = 0;

        if (hasFocus) {
            // Re-apply input grab state when regaining focus to ensure
            // capture is active if it should be.
            if (grabbedInput) {
                setInputGrabState(true);
            }

            // Allow controller to resume if it was paused or interrupted
            if (controllerHandler != null) {
                controllerHandler.resume();
            }

            // Android may not notify the app about clipboard changes that happened
            // while it was unfocused. Poll once when focus returns.
            if (clipboardSyncManager != null) {
                clipboardSyncManager.onFocusGained();
            }
        }

        // With Android native pointer capture, capture is lost when focus is lost,
        // so it must be requested again when focus is regained.
        inputCaptureProvider.onWindowFocusChanged(hasFocus);
        if (!hasFocus) {
            floatingPanelTouchRouter.cancelHeld(floatingPanelSink);
        }
        if (edgeDebug && edgeMenuDebugOverlay != null && !hasFocus) {
            edgeMenuDebugOverlay.setVisibility(View.GONE);
            if (edgeMenuTrailOverlay != null) {
                edgeMenuTrailOverlay.hideNow();
            }
        }
        updateSystemGestureExclusion(hasFocus && !GameMenu.isMenuShowing());
    }

    private boolean isRefreshRateEqualMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps &&
                refreshRate <= prefConfig.fps + 3;
    }

    private boolean isRefreshRateGoodMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps &&
                Math.round(refreshRate) % prefConfig.fps <= 3;
    }

    private boolean shouldIgnoreInsetsForResolution(int width, int height) {
        // Never ignore insets for non-native resolutions
        if (!PreferenceConfiguration.isNativeResolution(width, height)) {
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display display = getWindowManager().getDefaultDisplay();
            for (Display.Mode candidate : display.getSupportedModes()) {
                // Ignore insets if this is an exact match for the display resolution
                if ((width == candidate.getPhysicalWidth() && height == candidate.getPhysicalHeight()) ||
                        (height == candidate.getPhysicalWidth() && width == candidate.getPhysicalHeight())) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean mayReduceRefreshRate() {
        return prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS ||
                prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED && prefConfig.reduceRefreshRate);
    }

    private float prepareDisplayForRendering() {
        Display display = getWindowManager().getDefaultDisplay();
        WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
        float displayRefreshRate;

        // On M, we can explicitly set the optimal display mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display.Mode bestMode = display.getMode();
            boolean isNativeResolutionStream = PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height);
            boolean refreshRateIsGood = isRefreshRateGoodMatch(bestMode.getRefreshRate());
            boolean refreshRateIsEqual = isRefreshRateEqualMatch(bestMode.getRefreshRate());

            LimeLog.info("Current display mode: "+bestMode.getPhysicalWidth()+"x"+
                    bestMode.getPhysicalHeight()+"x"+bestMode.getRefreshRate());

            for (Display.Mode candidate : display.getSupportedModes()) {
                boolean refreshRateReduced = candidate.getRefreshRate() < bestMode.getRefreshRate();
                boolean resolutionReduced = candidate.getPhysicalWidth() < bestMode.getPhysicalWidth() ||
                        candidate.getPhysicalHeight() < bestMode.getPhysicalHeight();
                boolean resolutionFitsStream = candidate.getPhysicalWidth() >= prefConfig.width &&
                        candidate.getPhysicalHeight() >= prefConfig.height;

                LimeLog.info("Examining display mode: "+candidate.getPhysicalWidth()+"x"+
                        candidate.getPhysicalHeight()+"x"+candidate.getRefreshRate());

                if (candidate.getPhysicalWidth() > 4096 && prefConfig.width <= 4096) {
                    // Avoid resolutions options above 4K to be safe
                    continue;
                }

                // On non-4K streams, we force the resolution to never change unless it's above
                // 60 FPS, which may require a resolution reduction due to HDMI bandwidth limitations,
                // or it's a native resolution stream.
                if (prefConfig.width < 3840 && prefConfig.fps <= 60 && !isNativeResolutionStream) {
                    if (display.getMode().getPhysicalWidth() != candidate.getPhysicalWidth() ||
                            display.getMode().getPhysicalHeight() != candidate.getPhysicalHeight()) {
                        continue;
                    }
                }

                // Make sure the resolution doesn't regress unless if it's over 60 FPS
                // where we may need to reduce resolution to achieve the desired refresh rate.
                if (resolutionReduced && !(prefConfig.fps > 60 && resolutionFitsStream)) {
                    continue;
                }

                if (mayReduceRefreshRate() && refreshRateIsEqual && !isRefreshRateEqualMatch(candidate.getRefreshRate())) {
                    // If we had an equal refresh rate and this one is not, skip it. In min latency
                    // mode, we want to always prefer the highest frame rate even though it may cause
                    // microstuttering.
                    continue;
                }
                else if (refreshRateIsGood) {
                    // We've already got a good match, so if this one isn't also good, it's not
                    // worth considering at all.
                    if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                        continue;
                    }

                    if (mayReduceRefreshRate()) {
                        // User asked for the lowest possible refresh rate, so don't raise it if we
                        // have a good match already
                        if (candidate.getRefreshRate() > bestMode.getRefreshRate()) {
                            continue;
                        }
                    }
                    else {
                        // User asked for the highest possible refresh rate, so don't reduce it if we
                        // have a good match already
                        if (refreshRateReduced) {
                            continue;
                        }
                    }
                }
                else if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                    // We didn't have a good match and this match isn't good either, so just don't
                    // reduce the refresh rate.
                    if (refreshRateReduced) {
                        continue;
                    }
                } else {
                    // We didn't have a good match and this match is good. Prefer this refresh rate
                    // even if it reduces the refresh rate. Lowering the refresh rate can be beneficial
                    // when streaming a 60 FPS stream on a 90 Hz device. We want to select 60 Hz to
                    // match the frame rate even if the active display mode is 90 Hz.
                }

                bestMode = candidate;
                refreshRateIsGood = isRefreshRateGoodMatch(candidate.getRefreshRate());
                refreshRateIsEqual = isRefreshRateEqualMatch(candidate.getRefreshRate());
            }

            LimeLog.info("Best display mode: "+bestMode.getPhysicalWidth()+"x"+
                    bestMode.getPhysicalHeight()+"x"+bestMode.getRefreshRate());

            // Only apply new window layout parameters if we've actually changed the display mode
            if (display.getMode().getModeId() != bestMode.getModeId()) {
                // If we only changed refresh rate and we're on an OS that supports Surface.setFrameRate()
                // use that instead of using preferredDisplayModeId to avoid the possibility of triggering
                // bugs that can cause the system to switch from 4K60 to 4K24 on Chromecast 4K.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        display.getMode().getPhysicalWidth() != bestMode.getPhysicalWidth() ||
                        display.getMode().getPhysicalHeight() != bestMode.getPhysicalHeight()) {
                    // Apply the display mode change
                    windowLayoutParams.preferredDisplayModeId = bestMode.getModeId();
                    getWindow().setAttributes(windowLayoutParams);
                }
                else {
                    LimeLog.info("Using setFrameRate() instead of preferredDisplayModeId due to matching resolution");
                }
            }
            else {
                LimeLog.info("Current display mode is already the best display mode");
            }

            displayRefreshRate = bestMode.getRefreshRate();
        }
        // On L, we can at least tell the OS that we want a refresh rate
        else {
            float bestRefreshRate = display.getRefreshRate();
            for (float candidate : display.getSupportedRefreshRates()) {
                LimeLog.info("Examining refresh rate: "+candidate);

                if (candidate > bestRefreshRate) {
                    // Ensure the frame rate stays around 60 Hz for <= 60 FPS streams
                    if (prefConfig.fps <= 60) {
                        if (candidate >= 63) {
                            continue;
                        }
                    }

                    bestRefreshRate = candidate;
                }
            }

            LimeLog.info("Selected refresh rate: "+bestRefreshRate);
            windowLayoutParams.preferredRefreshRate = bestRefreshRate;
            displayRefreshRate = bestRefreshRate;

            // Apply the refresh rate change
            getWindow().setAttributes(windowLayoutParams);
        }

        // Until Marshmallow, we can't ask for a 4K display mode, so we'll
        // need to hint the OS to provide one.
        boolean aspectRatioMatch = false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            // We'll calculate whether we need to scale by aspect ratio. If not, we'll use
            // setFixedSize so we can handle 4K properly. The only known devices that have
            // >= 4K screens have exactly 4K screens, so we'll be able to hit this good path
            // on these devices. On Marshmallow, we can start changing to 4K manually but no
            // 4K devices run 6.0 at the moment.
            Point screenSize = new Point(0, 0);
            display.getSize(screenSize);

            double screenAspectRatio = ((double)screenSize.y) / screenSize.x;
            double streamAspectRatio = ((double)prefConfig.height) / prefConfig.width;
            if (Math.abs(screenAspectRatio - streamAspectRatio) < 0.001) {
                LimeLog.info("Stream has compatible aspect ratio with output display");
                aspectRatioMatch = true;
            }
        }
        
        if (prefConfig.stretchVideo || aspectRatioMatch) {
            // Set the surface to the size of the video
            streamView.getHolder().setFixedSize(prefConfig.width, prefConfig.height);
        }
        else {
            // Set the surface to scale based on the aspect ratio of the stream
            streamView.setDesiredAspectRatio((double)prefConfig.width / (double)prefConfig.height);
        }

        // Set the desired refresh rate that will get passed into setFrameRate() later
        desiredRefreshRate = displayRefreshRate;

        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            // TVs may take a few moments to switch refresh rates, and we can probably assume
            // it will be eventually activated.
            // TODO: Improve this
            return displayRefreshRate;
        }
        else {
            // Use the lower of the current refresh rate and the selected refresh rate.
            // The preferred refresh rate may not actually be applied (ex: Battery Saver mode).
            return Math.min(getWindowManager().getDefaultDisplay().getRefreshRate(), displayRefreshRate);
        }
    }

    @SuppressLint("InlinedApi")
    private final Runnable hideSystemUi = new Runnable() {
            @Override
            public void run() {
                // TODO: Do we want to use WindowInsetsController here on R+ instead of
                // SYSTEM_UI_FLAG_IMMERSIVE_STICKY? They seem to do the same thing as of S...

                // In multi-window mode on N+, we need to drop our layout flags or we'll
                // be drawing underneath the system UI.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode()) {
                    Game.this.getWindow().getDecorView().setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
                }
                else {
                    // Use immersive mode
                    Game.this.getWindow().getDecorView().setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                            View.SYSTEM_UI_FLAG_FULLSCREEN |
                            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                }
            }
    };

    private void hideSystemUi(int delay) {
        Handler h = getWindow().getDecorView().getHandler();
        if (h != null) {
            h.removeCallbacks(hideSystemUi);
            h.postDelayed(hideSystemUi, delay);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.N)
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);

        // In multi-window, we don't want to use the full-screen layout
        // flag. It will cause us to collide with the system UI.
        // This function will also be called for PiP so we can cover
        // that case here too.
        if (isInMultiWindowMode) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (decoderRenderer != null) {
                decoderRenderer.notifyVideoBackground();
            }
        }
        else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (decoderRenderer != null) {
                decoderRenderer.notifyVideoForeground();
            }
        }

        // Correct the system UI visibility flags
        hideSystemUi(50);
    }

    @Override
    protected void onDestroy() {
        cancelBackgroundTimeout();
        com.limelight.nvstream.jni.MoonBridge.ds5OutputListener = null;
        if (easyTierStreamAddress != null) {
            com.limelight.heokami.easytier.EasyTierHosts.onStreamEnded(easyTierStreamAddress);
            easyTierStreamAddress = null;
        }
        stopIdleDisconnectMonitor();
        com.limelight.heokami.bitrate.AutoBitrate.end();
        com.limelight.heokami.screen2.SecondScreenPanel.closeAny();
        if (touchTestPanel != null) {
            touchTestPanel.dismiss();
            touchTestPanel = null;
        }
        if (touchTestMode) {
            TouchTestLog.finish(this);
        }
        unregisterGameMenuBackCallback();
        cancelAutomaticReconnect(true);
        cancelReconnectRouteCheck();
        stopClipboardSync();
        stopKeepAliveService();
        super.onDestroy();
        stopScreenshotPrecache();

        if (keyboardTranslator != null) {
            InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
            inputManager.unregisterInputDeviceListener(keyboardTranslator);
            keyboardTranslator = null;
        }

        if (lowLatencyWifiLock != null) {
            lowLatencyWifiLock.release();
        }
        if (highPerfWifiLock != null) {
            highPerfWifiLock.release();
        }

        if (connectedToUsbDriverService) {
            // Unbind from the discovery service
            unbindService(usbDriverServiceConnection);
        }

        // Destroy the capture provider
        inputCaptureProvider.destroy();

        if (virtualKeyboard != null){
            VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, this);
            destroyVirtualKeyboardInstance();
            // 2024-11-20 00:01:22 退出时必须清理，否则导致下次进入时 NullPointerException
            virtualKeyboard = null;
        }
    }


    /**
     * Ends the current handler with its connection. It stays referenced, ignoring input, until the next
     * connection creates its own. Main thread.
     */
    private void releaseControllerHandler() {
        if (controllerHandler != null) {
            controllerHandler.destroy();
        }
    }

    private void suspendConnection() {
        cancelBackgroundTimeout();
        com.limelight.heokami.screen2.SecondScreenPanel.onMainStream(false);
        Log.i("MoonReconnect", "[Game] suspendConnection: full background suspension");
        com.limelight.heokami.easytier.EasyTierHosts.onConnectionPaused();
        stopKeepAliveService();
        decoderParkedOffscreen = false;
        
        isBackgroundSuspended = true;
        backgroundStartTime = System.currentTimeMillis();

        // 只有在启用后台重连功能时才设置重连标志
        if (prefConfig.backgroundReconnectEnabled) {
            shouldReconnectOnForeground = true;
            Log.i("MoonReconnect", "[Game] suspendConnection: background reconnect enabled, will attempt reconnect");
            saveConnectionParams();
        } else {
            shouldReconnectOnForeground = false;
            Log.i("MoonReconnect", "[Game] suspendConnection: background reconnect disabled, not saving connection params");
        }

        // 进入后台时，若处于虚拟键盘编辑模式，强制清理编辑遮罩，避免残留
        try {
            if (virtualKeyboard != null) {
                virtualKeyboard.hide();
            }
        } catch (Exception ignored) {}
        try {
            // The reconnect creates a new handler.
            releaseControllerHandler();

            // 完全停止连接
            if (conn != null) {
                stopClipboardSync();
                foundationMicrophone.stop();
                Log.i("MoonReconnect", "[Game] suspendConnection: conn.stop()");
                conn.stop();
            }

            // 清理解码器
            if (decoderRenderer != null) {
                Log.i("MoonReconnect", "[Game] suspendConnection: decoderRenderer.cleanup()");
                decoderRenderer.cleanup();
            }

            Log.i("MoonReconnect", "[Game] suspendConnection: UiHelper.notifyStreamEnteringPiP");
            UiHelper.notifyStreamEnteringPiP(this);
        } catch (Exception e) {
            Log.e("MoonReconnect", "[Game] suspendConnection: exception during background suspension: " + e.getMessage());
            LimeLog.warning(e);
        }
        
        // 确保遮罩层保持显示（因为已经断开），直到Resume时淡出
        connectionOverlay.show(false);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.getBooleanExtra("keep_alive_return", false)) {
            // Back from the keep-alive notification: the stream's own launch intent stays.
            Log.i("MoonReconnect", "[Game] onNewIntent: back from the keep-alive notification");
            return;
        }
        Log.i("MoonReconnect", "[Game] onNewIntent: updating intent");
        setIntent(intent);
    }

    @Override
    protected void onPause() {
        currentGameInstance = null;
        synchronized (automaticReconnectLock) {
            if (automaticReconnectPending && !isFinishing()) {
                // Screen off or another app while a reconnect waited: keep it for when we're back.
                reconnectWhenSurfaceReady = true;
            }
        }
        cancelAutomaticReconnect(true);
        if (cancelReconnectRouteCheck() && !isFinishing()) {
            // Looking for the host while the window goes away: look again when it is back, rather
            // than connect in the background.
            connecting = false;
            reconnectWhenSurfaceReady = true;
        }
        if (streamRotationListener != null) {
            streamRotationListener.disable();
        }
        if (pendingRotationSyncRunnable != null) {
            streamRotationHandler.removeCallbacks(pendingRotationSyncRunnable);
        }
        Log.i("MoonReconnect", "[Game] onPause: isFinishing=" + isFinishing() + ", connected=" + connected + ", connecting=" + connecting);

        if (isFinishing()) {
            captureLastFrameForComputer();
            Log.i("MoonReconnect", "[Game] onPause: stopping controller and input");
            releaseControllerHandler();
            setInputGrabState(false);
            
            // 如果正在结束，立即执行挂起逻辑（虽然 onStop 也会处理，但为了安全）
            // 注意：isFinishing的时候通常不需要suspend，而是直接销毁，但这里我们保留部分原有逻辑结构
            // 原逻辑在 isFinishing 为 false 时才进入 suspend。
            // 此时我们不调用 suspendConnection，因为 Activity 要销毁了，onStop 会调用 stopConnection。
        } else if (touchTestMode) {
            // Nothing to suspend: the test has no host connection.
            logTouchTest(TouchTestLog.Category.INFO, null, "activity paused");
        } else if (canKeepAliveInBackground()) {
            // A paused activity can still be visible in split screen or PiP. Wait for onStop.
            Log.i("MoonReconnect", "[Game] onPause: keeping the stream alive");
        } else {
            // Robust Reconnection: 延迟挂起
            Log.i("MoonReconnect", "[Game] onPause: scheduling delayed suspension");
            
            // 显示遮罩并淡入
            if (connected) {
                connectionOverlay.showPaused();
            }
            
            // 500ms 后执行挂起
            disconnectHandler.postDelayed(delayedSuspendRunnable, 500);
        }
        super.onPause();
    }

    private void cancelBackgroundTimeout() {
        disconnectHandler.removeCallbacks(keepAliveTimeoutRunnable);
        backgroundTimer.cancel();
    }

    private void enterBackgroundPlayback() {
        if (!canKeepAliveInBackground() || isFinishing() || isBackgroundSuspended || conn == null) {
            return;
        }
        cancelBackgroundTimeout();
        int minutes = prefConfig.backgroundDisconnectMinutes;
        if (minutes > 0) {
            backgroundTimer.start(SystemClock.elapsedRealtime(), minutes);
            disconnectHandler.postDelayed(keepAliveTimeoutRunnable, minutes * 60_000L);
        }
        if (prefConfig.backgroundStreamMode != BackgroundStreamMode.OFF) {
            stopScreenshotPrecache();
            com.limelight.heokami.easytier.EasyTierHosts.onConnectionPaused();
            conn.setBackgroundStreamMode(prefConfig.backgroundStreamMode);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        activityStopped = false;
        // Handler delays exclude deep sleep. Check the deadline before restoring playback.
        keepAliveTimeoutRunnable.run();
        cancelBackgroundTimeout();
        if (!isFinishing() && !isBackgroundSuspended && connected && conn != null
                && conn.isBackgroundPowerSaving()) {
            decoderRenderer.resetStatsAfterBackground();
            conn.setBackgroundStreamMode(BackgroundStreamMode.OFF);
            if (!decoderParkedOffscreen) {
                com.limelight.heokami.easytier.EasyTierHosts.onConnectionResumed();
            }
            startScreenshotPrecache();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        activityStopped = true;
        enterBackgroundPlayback();

        Dialog.closeDialogs();

        if (virtualController != null) {
            virtualController.hide();
            onscreenControlsHiddenByStop = true;
        }
        if (virtualKeyboard != null){
            // 与 onPause 保持一致：进入后台时确保强制退出编辑模式并清理遮罩
            virtualKeyboard.hide();
            onscreenControlsHiddenByStop = true;
        }

        // 修改：只有在真正结束Activity时才断开连接
        if (conn != null && isFinishing()) {
            int videoFormat = decoderRenderer.getActiveVideoFormat();

            displayedFailureDialog = true;
            stopConnection();

            if (prefConfig.enableLatencyToast) {
                int averageEndToEndLat = decoderRenderer.getAverageEndToEndLatency();
                int averageDecoderLat = decoderRenderer.getAverageDecoderLatency();
                String message = null;
                if (averageEndToEndLat > 0) {
                    message = getResources().getString(R.string.conn_client_latency)+" "+averageEndToEndLat+" ms";
                    if (averageDecoderLat > 0) {
                        message += " ("+getResources().getString(R.string.conn_client_latency_hw)+" "+averageDecoderLat+" ms)";
                    }
                }
                else if (averageDecoderLat > 0) {
                    message = getResources().getString(R.string.conn_hardware_latency)+" "+averageDecoderLat+" ms";
                }

                // Add the video codec to the post-stream toast
                if (message != null) {
                    message += " [";

                    if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                        message += "H.264";
                    }
                    else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
                        message += "HEVC";
                    }
                    else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
                        message += "AV1";
                    }
                    else {
                        message += "UNKNOWN";
                    }

                    if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0) {
                        message += " HDR";
                    }

                    message += "]";
                }

                if (message != null) {
                    AppToast.makeText(this, message, AppToast.LENGTH_LONG).show();
                }
            }

            // Clear the tombstone count if we terminated normally
            if (!reportedCrash && tombstonePrefs.getInt("CrashCount", 0) != 0) {
                tombstonePrefs.edit()
                        .putInt("CrashCount", 0)
                        .putInt("LastNotifiedCrashCount", 0)
                        .apply();
            }
            
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerGameMenuBackCallback();
        setupStreamRotationSync();
        
        // 停止之前的挂起计划
        disconnectHandler.removeCallbacks(delayedSuspendRunnable);
        // A reconnect that waited for us; when the window was kept, surfaceCreated won't come.
        if (streamView != null) {
            runDeferredReconnect(streamView.getHolder());
        }
        restoreOnscreenControlsAfterStop();
        
        // 恢复界面：如果是快速恢复（未真正挂起连接且未处于连接中），则立即淡出遮罩层
        // 如果是后台挂起（需要重连）或正在连接中，则保持遮罩层，直到连接建立后（connectionStarted）再淡出
        if (!isBackgroundSuspended && connected) {
            connectionOverlay.reveal();
        }
        
        if (portalManagerView != null) {
            portalManagerView.onResume();
        }
        currentGameInstance = this;
        Log.i("MoonReconnect", "[Game] onResume: isBackgroundSuspended=" + isBackgroundSuspended + ", shouldReconnectOnForeground=" + shouldReconnectOnForeground);
        
        // 检查后台重连功能是否启用
        if (!prefConfig.backgroundReconnectEnabled) {
            Log.i("MoonReconnect", "[Game] onResume: background reconnect disabled, not attempting reconnect");
            return;
        }
        
        if (isBackgroundSuspended && backgroundStartTime > 0) {
            long backgroundDuration = System.currentTimeMillis() - backgroundStartTime;
            // 将分钟转换为毫秒
            long timeoutMs = prefConfig.backgroundReconnectTimeout * 60 * 1000L;
            Log.i("MoonReconnect", "[Game] onResume: backgroundDuration=" + backgroundDuration + "ms, timeout=" + timeoutMs + "ms (" + prefConfig.backgroundReconnectTimeout + " minutes)");
            
            // 如果超时时间为0，表示永不超时
            if (prefConfig.backgroundReconnectTimeout > 0 && backgroundDuration > timeoutMs) {
                Log.i("MoonReconnect", "[Game] onResume: duration exceeded, disconnecting");
                stopConnection();
                finish();
                return;
            }
        }
        
        if (isBackgroundSuspended && shouldReconnectOnForeground) {
            Log.i("MoonReconnect", "[Game] onResume: need to reconnect");
            
            // 如果Surface仍然有效（Activity没有销毁View），则surfaceCreated/Changed可能不会被调用
            // 所以我们这里手动检查并触发连接
            if (streamView != null && streamView.getHolder() != null && streamView.getHolder().getSurface().isValid()) {
                Log.i("MoonReconnect", "[Game] onResume: surface valid, starting connection immediately");
                if (lastHost != null) {
                    startConnection(streamView.getHolder());
                    isBackgroundSuspended = false;
                    shouldReconnectOnForeground = false;
                    backgroundStartTime = 0;
                } else {
                     Log.e("MoonReconnect", "[Game] onResume: lastHost is null, cannot reconnect");
                     isBackgroundSuspended = false;
                     shouldReconnectOnForeground = false;
                     // Consider finishing or showing error?
                     finish();
                     return;
                }
            } else {
                Log.i("MoonReconnect", "[Game] onResume: surface invalid, waiting for surfaceCreated/Changed");
            }
            
            UiHelper.notifyStreamExitingPiP(this);
            // displayTransientMessage(getResources().getString(R.string.conn_resumed));
        }
    }

    private void setInputGrabState(boolean grab) {
        // Grab/ungrab the mouse cursor
        if (grab && !isFinishing() && !isDestroyed()) {
            inputCaptureProvider.enableCapture();

            // Enabling capture may hide the cursor again, so
            // we will need to show it again.
            if (cursorVisible) {
                inputCaptureProvider.showCursor();
            }
        }
        else {
            inputCaptureProvider.disableCapture();
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab);

        grabbedInput = grab;
    }

    private final Runnable toggleGrab = new Runnable() {
        @Override
        public void run() {
            setInputGrabState(!grabbedInput);
        }
    };

    // Returns true if the key stroke was consumed
    private boolean handleSpecialKeys(int androidKeyCode, boolean down) {
        int modifierMask = 0;
        int nonModifierKeyCode = KeyEvent.KEYCODE_UNKNOWN;

        if (androidKeyCode == KeyEvent.KEYCODE_CTRL_LEFT ||
            androidKeyCode == KeyEvent.KEYCODE_CTRL_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_CTRL;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
                 androidKeyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_SHIFT;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_ALT_LEFT ||
                 androidKeyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_ALT;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_META_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_META_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_META;
        }
        else {
            nonModifierKeyCode = androidKeyCode;
        }

        if (down) {
            this.modifierFlags |= modifierMask;
        }
        else {
            this.modifierFlags &= ~modifierMask;
        }

        // Handle the special combos on the key up
        if (waitingForAllModifiersUp || specialKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
            if (specialKeyCode == androidKeyCode) {
                // If this is a key up for the special key itself, eat that because the host never saw the original key down
                return true;
            }
            else if (modifierFlags != 0) {
                // While we're waiting for modifiers to come up, eat all key downs and allow all key ups to pass
                return down;
            }
            else {
                // When all modifiers are up, perform the special action
                switch (specialKeyCode) {
                    // Toggle input grab
                    case KeyEvent.KEYCODE_Z:
                        Handler h = getWindow().getDecorView().getHandler();
                        if (h != null) {
                            h.postDelayed(toggleGrab, 250);
                        }
                        break;

                    // Quit
                    case KeyEvent.KEYCODE_Q:
                        finish();
                        break;

                    // Toggle cursor visibility
                    case KeyEvent.KEYCODE_C:
                        if (!grabbedInput) {
                            inputCaptureProvider.enableCapture();
                            grabbedInput = true;
                        }
                        cursorVisible = !cursorVisible;
                        if (cursorVisible) {
                            inputCaptureProvider.showCursor();
                        } else {
                            inputCaptureProvider.hideCursor();
                        }
                        break;

                    default:
                        break;
                }

                // Reset special key state
                specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
                waitingForAllModifiersUp = false;
            }
        }
        // Check if Ctrl+Alt+Shift is down when a non-modifier key is pressed
        else if ((modifierFlags & (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT)) ==
                (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT) &&
                (down && nonModifierKeyCode != KeyEvent.KEYCODE_UNKNOWN)) {
            switch (androidKeyCode) {
                case KeyEvent.KEYCODE_Z:
                case KeyEvent.KEYCODE_Q:
                case KeyEvent.KEYCODE_C:
                    // Remember that a special key combo was activated, so we can consume all key
                    // events until the modifiers come up
                    specialKeyCode = androidKeyCode;
                    waitingForAllModifiersUp = true;
                    return true;

                default:
                    // This isn't a special combo that we consume on the client side
                    return false;
            }
        }

        // Not a special combo
        return false;
    }

    // We cannot simply use modifierFlags for all key event processing, because
    // some IMEs will not generate real key events for pressing Shift. Instead
    // they will simply send key events with isShiftPressed() returning true,
    // and we will need to send the modifier flag ourselves.
    private byte getModifierState(KeyEvent event) {
        // Start with the global modifier state to ensure we cover the case
        // detailed in https://github.com/moonlight-stream/moonlight-android/issues/840
        byte modifier = getModifierState();
        if (event.isShiftPressed()) {
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        if (event.isCtrlPressed()) {
            modifier |= KeyboardPacket.MODIFIER_CTRL;
        }
        if (event.isAltPressed()) {
            modifier |= KeyboardPacket.MODIFIER_ALT;
        }
        if (event.isMetaPressed()) {
            modifier |= KeyboardPacket.MODIFIER_META;
        }
        return applyKeySpecificModifiers(event.getKeyCode(), modifier);
    }

    private byte getModifierState(int keyCode) {
        return applyKeySpecificModifiers(keyCode, getModifierState());
    }

    private static byte applyKeySpecificModifiers(int keyCode, byte modifier) {
        if (keyCode == KeyEvent.KEYCODE_PLUS) {
            // The host protocol has a single US =/+ virtual key, so Android's plus key needs Shift.
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        return modifier;
    }

    private byte getModifierState() {
        return (byte) modifierFlags;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Covers keys handled locally (menu, back...) that never reach the host.
        markIdleActivity();
        return super.dispatchKeyEvent(event);
    }

    private void markIdleActivity() {
        com.limelight.heokami.IdleDisconnectMonitor monitor = idleDisconnectMonitor;
        if (monitor != null) {
            monitor.markActivity();
        }
    }

    private void startIdleDisconnectMonitor() {
        stopIdleDisconnectMonitor();
        if (touchTestMode || prefConfig == null || prefConfig.idleDisconnectMinutes <= 0) {
            return;
        }
        idleDisconnectMonitor = new com.limelight.heokami.IdleDisconnectMonitor(
                prefConfig.idleDisconnectMinutes * 60_000L,
                new com.limelight.heokami.IdleDisconnectMonitor.Callback() {
                    @Override
                    public long lastExternalInputUptimeMs() {
                        NvConnection c = conn;
                        return c != null ? c.getLastUserInputUptimeMs() : 0;
                    }

                    @Override
                    public boolean shouldCountIdle() {
                        return connected && !isBackgroundSuspended && !isFinishing();
                    }

                    @Override
                    public void onIdleWarning(int secondsLeft) {
                        showIdleWarning(secondsLeft);
                    }

                    @Override
                    public void onIdleWarningCancelled() {
                        dismissIdleWarning();
                    }

                    @Override
                    public void onIdleTimeout() {
                        disconnectForIdle();
                    }
                });
        idleDisconnectMonitor.start();
    }

    private void stopIdleDisconnectMonitor() {
        if (idleDisconnectMonitor != null) {
            idleDisconnectMonitor.stop();
            idleDisconnectMonitor = null;
        }
        dismissIdleWarning();
    }

    private void showIdleWarning(int secondsLeft) {
        String message = getString(R.string.idle_disconnect_warning_message, secondsLeft);
        if (idleWarningDialog != null && idleWarningDialog.isShowing()) {
            if (idleWarningText != null) {
                idleWarningText.setText(message);
            }
            return;
        }
        // A custom view so the countdown text can be updated every second.
        idleWarningText = new TextView(this);
        idleWarningText.setText(message);
        idleWarningText.setTextColor(0xFFAEAEB2);
        idleWarningText.setTextSize(15);
        idleWarningDialog = new com.limelight.utils.OverlayAlertDialog.Builder(this)
                .setTitle(R.string.idle_disconnect_warning_title)
                .setView(idleWarningText)
                .setNegativeButton(R.string.idle_disconnect_now, (dialog, which) -> disconnectForIdle())
                .setPositiveButton(R.string.idle_disconnect_keep_streaming, (dialog, which) -> markIdleActivity())
                .setOnCancelListener(dialog -> markIdleActivity())
                .create();
        idleWarningDialog.show();
    }

    private void dismissIdleWarning() {
        com.limelight.utils.OverlayAlertDialog dialog = idleWarningDialog;
        idleWarningDialog = null;
        idleWarningText = null;
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    private void disconnectForIdle() {
        if (isFinishing()) {
            return;
        }
        boolean quitApp = prefConfig != null && prefConfig.idleDisconnectQuitApp;
        LimeLog.info("Idle disconnect after " + (prefConfig != null ? prefConfig.idleDisconnectMinutes : 0)
                + " min without input (quitApp=" + quitApp + ")");
        stopIdleDisconnectMonitor();
        // Application toast: it must still be visible after this activity finishes.
        android.widget.Toast.makeText(getApplicationContext(), R.string.idle_disconnect_done,
                android.widget.Toast.LENGTH_LONG).show();
        if (quitApp) {
            quitAndDisconnect();
        } else {
            finish();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (touchTestMode) {
            logTouchTest(TouchTestLog.Category.KEY, null,
                    "android " + KeyEvent.keyCodeToString(keyCode) + " DOWN");
        }
        return handleKeyDown(event) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean handleKeyDown(KeyEvent event) {
        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click. This event WILL repeat if
        // the right mouse button is held down, so we ignore those.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons && conn != null) {
                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        // Handle the back button to show the menu
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (isConnectionInProgress()) {
                if (event.getRepeatCount() == 0) {
                    cancelConnectingFromUser();
                }
                return true;
            }

            // We'll let the system handle this if we're not grabbing input,
            // which will likely finish the activity or show the menu depending on state.
            // If we are grabbing input, we want to show the menu instead of sending
            // the back button to the host (unless the user has remapped it).
            if (grabbedInput) {
                // If we have a virtual controller/keyboard processing this, let it handle it
                if (controllerHandler != null && controllerHandler.handleButtonDown(event)) {
                    return true;
                }
                
                // Otherwise, invoke the menu
                onBackPressed();
                return true;
            }
        }

        boolean handled = false;

        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            handled = controllerHandler != null && controllerHandler.handleButtonDown(event);
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            // Let this method take duplicate key down events
            if (handleSpecialKeys(event.getKeyCode(), true)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            // We'll send it as a raw key event if we have a key mapping, otherwise we'll send it
            // as UTF-8 text (if it's a printable character).
            short translated = keyboardTranslator.translate(event.getKeyCode(), event.getDeviceId());
            if (translated == 0) {
                // Make sure it has a valid Unicode representation and it's not a dead character
                // (which we don't support). If those are true, we can send it as UTF-8 text.
                //
                // NB: We need to be sure this happens before the getRepeatCount() check because
                // UTF-8 events don't auto-repeat on the host side.
                int unicodeChar = event.getUnicodeChar();
                if ((unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT_MASK) != 0) {
                    conn.sendUtf8Text(""+(char)unicodeChar);
                    return true;
                }

                return false;
            }

            // Eat repeat down events
            if (event.getRepeatCount() > 0) {
                return true;
            }

            conn.sendKeyboardInput(translated, KeyboardPacket.KEY_DOWN, getModifierState(event),
                    keyboardTranslator.hasNormalizedMapping(event.getKeyCode(), event.getDeviceId()) ? 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }

        return true;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (touchTestMode) {
            logTouchTest(TouchTestLog.Category.KEY, null,
                    "android " + KeyEvent.keyCodeToString(keyCode) + " UP");
        }
        return handleKeyUp(event) || super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean handleKeyUp(KeyEvent event) {
        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons && conn != null) {
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;
        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            handled = controllerHandler != null && controllerHandler.handleButtonUp(event);
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            if (handleSpecialKeys(event.getKeyCode(), false)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            short translated = keyboardTranslator.translate(event.getKeyCode(), event.getDeviceId());
            if (translated == 0) {
                // If we sent this event as UTF-8 on key down, also report that it was handled
                // when we get the key up event for it.
                int unicodeChar = event.getUnicodeChar();
                return (unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT_MASK) != 0;
            }

            conn.sendKeyboardInput(translated, KeyboardPacket.KEY_UP, getModifierState(event),
                    keyboardTranslator.hasNormalizedMapping(event.getKeyCode(), event.getDeviceId()) ? 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }

        return true;
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
        return handleKeyMultiple(event) || super.onKeyMultiple(keyCode, repeatCount, event);
    }

    private boolean handleKeyMultiple(KeyEvent event) {
        // We can receive keys from a software keyboard that don't correspond to any existing
        // KEYCODE value. Android will give those to us as an ACTION_MULTIPLE KeyEvent.
        //
        // Despite the fact that the Android docs say this is unused since API level 29, these
        // events are still sent as of Android 13 for the above case.
        //
        // For other cases of ACTION_MULTIPLE, we will not report those as handled so hopefully
        // they will be passed to us again as regular singular key events.
        if (event.getKeyCode() != KeyEvent.KEYCODE_UNKNOWN || event.getCharacters() == null) {
            return false;
        }

        conn.sendUtf8Text(event.getCharacters());
        return true;
    }

    private TouchContext getTouchContext(int actionIndex)
    {
        if (actionIndex < touchContextMap.length) {
            return touchContextMap[actionIndex];
        }
        else {
            return null;
        }
    }

    @Override
    public void toggleKeyboard() {
        LimeLog.info("Toggling keyboard overlay");

        // This Code Author by https://github.com/moonlight-stream/moonlight-android/pull/1171/files
        // Hack: allows use keyboard by dpad or controller
        streamView.clearFocus();

        // The keyboard types into a text field of ours, which sends the host only final text.
        if (keyboardInputView != null) {
            keyboardInputView.toggle();
            return;
        }
        InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        inputManager.toggleSoftInput(0, 0);
    }

    /** Text from the phone's keyboard: "\n" is Enter. */
    private void typeTextOnHost(String text) {
        if (conn == null) {
            return;
        }
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                pressHostKey((short) 0x800D);
            }
            if (!lines[i].isEmpty()) {
                conn.sendUtf8Text(lines[i]);
            }
        }
    }

    private void pressHostKey(short keyCode) {
        if (conn == null) {
            return;
        }
        conn.sendKeyboardInput(keyCode, KeyboardPacket.KEY_DOWN, (byte) 0, (byte) 0);
        conn.sendKeyboardInput(keyCode, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
    }

    private byte getLiTouchTypeFromEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                return MoonBridge.LI_TOUCH_EVENT_DOWN;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    return MoonBridge.LI_TOUCH_EVENT_CANCEL;
                }
                else {
                    return MoonBridge.LI_TOUCH_EVENT_UP;
                }

            case MotionEvent.ACTION_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_MOVE;

            case MotionEvent.ACTION_CANCEL:
                // ACTION_CANCEL applies to *all* pointers in the gesture, so it maps to CANCEL_ALL
                // rather than CANCEL. For a single pointer cancellation, that's indicated via
                // FLAG_CANCELED on a ACTION_POINTER_UP.
                // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
                return MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL;

            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_HOVER;

            case MotionEvent.ACTION_HOVER_EXIT:
                return MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE;

            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE:
                return MoonBridge.LI_TOUCH_EVENT_BUTTON_ONLY;

            default:
               return -1;
        }
    }

    private float[] getStreamViewRelativeNormalizedXY(View view, MotionEvent event, int pointerIndex) {
        float normalizedX = event.getX(pointerIndex);
        float normalizedY = event.getY(pointerIndex);

        // For the containing background view, we must subtract the origin
        // of the StreamView to get video-relative coordinates.
        if (view != streamView) {
            normalizedX -= streamView.getX();
            normalizedY -= streamView.getY();
        }

        normalizedX = Math.max(normalizedX, 0.0f);
        normalizedY = Math.max(normalizedY, 0.0f);

        normalizedX = Math.min(normalizedX, streamView.getWidth());
        normalizedY = Math.min(normalizedY, streamView.getHeight());

        normalizedX /= streamView.getWidth();
        normalizedY /= streamView.getHeight();

        return new float[] { normalizedX, normalizedY };
    }

    private static float normalizeValueInRange(float value, InputDevice.MotionRange range) {
        return (value - range.getMin()) / range.getRange();
    }

    private static float getPressureOrDistance(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                // Hover events report distance
                if (dev != null) {
                    InputDevice.MotionRange distanceRange = dev.getMotionRange(MotionEvent.AXIS_DISTANCE, event.getSource());
                    if (distanceRange != null) {
                        return normalizeValueInRange(event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex), distanceRange);
                    }
                }
                return 0.0f;

            default:
                // Other events report pressure
                return event.getPressure(pointerIndex);
        }
    }

    private static short getRotationDegrees(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) != null) {
                short rotationDegrees = (short) Math.toDegrees(event.getOrientation(pointerIndex));
                if (rotationDegrees < 0) {
                    rotationDegrees += 360;
                }
                return rotationDegrees;
            }
        }
        return MoonBridge.LI_ROT_UNKNOWN;
    }

    private static float[] polarToCartesian(float r, float theta) {
        return new float[] { (float)(r * Math.cos(theta)), (float)(r * Math.sin(theta)) };
    }

    private static float cartesianToR(float[] point) {
        return (float)Math.sqrt(Math.pow(point[0], 2) + Math.pow(point[1], 2));
    }

    private float[] getStreamViewNormalizedContactArea(MotionEvent event, int pointerIndex) {
        float orientation;

        // If the orientation is unknown, we'll just assume it's at a 45 degree angle and scale it by
        // X and Y scaling factors evenly.
        if (event.getDevice() == null || event.getDevice().getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) == null) {
            orientation = (float)(Math.PI / 4);
        }
        else {
            orientation = event.getOrientation(pointerIndex);
        }

        float contactAreaMajor, contactAreaMinor;
        switch (event.getActionMasked()) {
            // Hover events report the tool size
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                contactAreaMajor = event.getToolMajor(pointerIndex);
                contactAreaMinor = event.getToolMinor(pointerIndex);
                break;

            // Other events report contact area
            default:
                contactAreaMajor = event.getTouchMajor(pointerIndex);
                contactAreaMinor = event.getTouchMinor(pointerIndex);
                break;
        }

        // The contact area major axis is parallel to the orientation, so we simply convert
        // polar to cartesian coordinates using the orientation as theta.
        float[] contactAreaMajorCartesian = polarToCartesian(contactAreaMajor, orientation);

        // The contact area minor axis is perpendicular to the contact area major axis (and thus
        // the orientation), so rotate the orientation angle by 90 degrees.
        float[] contactAreaMinorCartesian = polarToCartesian(contactAreaMinor, (float)(orientation + (Math.PI / 2)));

        // Normalize the contact area to the stream view size
        contactAreaMajorCartesian[0] = Math.min(Math.abs(contactAreaMajorCartesian[0]), streamView.getWidth()) / streamView.getWidth();
        contactAreaMinorCartesian[0] = Math.min(Math.abs(contactAreaMinorCartesian[0]), streamView.getWidth()) / streamView.getWidth();
        contactAreaMajorCartesian[1] = Math.min(Math.abs(contactAreaMajorCartesian[1]), streamView.getHeight()) / streamView.getHeight();
        contactAreaMinorCartesian[1] = Math.min(Math.abs(contactAreaMinorCartesian[1]), streamView.getHeight()) / streamView.getHeight();

        // Convert the normalized values back into polar coordinates
        return new float[] { cartesianToR(contactAreaMajorCartesian), cartesianToR(contactAreaMinorCartesian) };
    }

    private boolean sendPenEventForPointer(View view, MotionEvent event, byte eventType, byte toolType, int pointerIndex) {
        byte penButtons = 0;
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_PRIMARY;
        }
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_SECONDARY;
        }

        byte tiltDegrees = MoonBridge.LI_TILT_UNKNOWN;
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_TILT, event.getSource()) != null) {
                tiltDegrees = (byte)Math.toDegrees(event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex));
            }
        }

        float[] normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex);
        float[] normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex);
        return conn.sendPenEvent(eventType, toolType, penButtons,
                normalizedCoords[0], normalizedCoords[1],
                getPressureOrDistance(event, pointerIndex),
                normalizedContactArea[0], normalizedContactArea[1],
                getRotationDegrees(event, pointerIndex), tiltDegrees) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private static byte convertToolTypeToStylusToolType(MotionEvent event, int pointerIndex) {
        switch (event.getToolType(pointerIndex)) {
            case MotionEvent.TOOL_TYPE_ERASER:
                return MoonBridge.LI_TOOL_TYPE_ERASER;
            case MotionEvent.TOOL_TYPE_STYLUS:
                return MoonBridge.LI_TOOL_TYPE_PEN;
            default:
                return MoonBridge.LI_TOOL_TYPE_UNKNOWN;
        }
    }

    private boolean trySendPenEvent(View view, MotionEvent event) {
        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            boolean handledStylusEvent = false;
            for (int i = 0; i < event.getPointerCount(); i++) {
                byte toolType = convertToolTypeToStylusToolType(event, i);
                if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                    // Not a stylus pointer, so skip it
                    continue;
                }
                else {
                    // This pointer is a stylus, so we'll report that we handled this event
                    handledStylusEvent = true;
                }

                if (!sendPenEventForPointer(view, event, eventType, toolType, i)) {
                    // Pen events aren't supported by the host
                    return false;
                }
            }
            return handledStylusEvent;
        }
        else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendPenEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, MoonBridge.LI_TOOL_TYPE_UNKNOWN, (byte)0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN, MoonBridge.LI_TILT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        else {
            // Up, Down, and Hover events are specific to the action index
            byte toolType = convertToolTypeToStylusToolType(event, event.getActionIndex());
            if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                // Not a stylus event
                return false;
            }
            return sendPenEventForPointer(view, event, eventType, toolType, event.getActionIndex());
        }
    }

    private boolean sendTouchEventForPointer(View view, MotionEvent event, byte eventType, int pointerIndex) {
        float[] normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex);
        float[] normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex);
        return conn.sendTouchEvent(eventType, event.getPointerId(pointerIndex),
                normalizedCoords[0], normalizedCoords[1],
                getPressureOrDistance(event, pointerIndex),
                normalizedContactArea[0], normalizedContactArea[1],
                getRotationDegrees(event, pointerIndex)) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private boolean trySendTouchEvent(View view, MotionEvent event) {
        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            for (int i = 0; i < event.getPointerCount(); i++) {
                if (!sendTouchEventForPointer(view, event, eventType, i)) {
                    return false;
                }
            }
            return true;
        }
        else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        else {
            // Up, Down, and Hover events are specific to the action index
            return sendTouchEventForPointer(view, event, eventType, event.getActionIndex());
        }
    }

    // Returns true if the event was consumed
    // NB: View is only present if called from a view callback
    private boolean handleMotionEvent(View view, MotionEvent event) {
        // Pass through mouse/touch/joystick input if we're not grabbing
        if (!grabbedInput) {
            return false;
        }

        int eventSource = event.getSource();
        int deviceSources = event.getDevice() != null ? event.getDevice().getSources() : 0;
        if ((eventSource & InputDevice.SOURCE_CLASS_JOYSTICK) != 0) {
            if (controllerHandler.handleMotionEvent(event)) {
                return true;
            }
        }
        else if ((deviceSources & InputDevice.SOURCE_CLASS_JOYSTICK) != 0 && controllerHandler.tryHandleTouchpadEvent(event)) {
            return true;
        }
        else if ((eventSource & InputDevice.SOURCE_CLASS_POINTER) != 0 ||
                 (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 ||
                 eventSource == InputDevice.SOURCE_MOUSE_RELATIVE)
        {
            // This case is for mice and non-finger touch devices
            if (eventSource == InputDevice.SOURCE_MOUSE ||
                    (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 || // SOURCE_TOUCHPAD
                    eventSource == InputDevice.SOURCE_MOUSE_RELATIVE ||
                    (event.getPointerCount() >= 1 &&
                            (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER)) ||
                    eventSource == 12290) // 12290 = Samsung DeX mode desktop mouse
            {
                int buttonState = event.getButtonState();
                int changedButtons = buttonState ^ lastButtonState;

                // The DeX touchpad on the Fold 4 sends proper right click events using BUTTON_SECONDARY,
                // but doesn't send BUTTON_PRIMARY for a regular click. Instead it sends ACTION_DOWN/UP,
                // so we need to fix that up to look like a sane input event to process it correctly.
                if (eventSource == 12290) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        buttonState |= MotionEvent.BUTTON_PRIMARY;
                    }
                    else if (event.getAction() == MotionEvent.ACTION_UP) {
                        buttonState &= ~MotionEvent.BUTTON_PRIMARY;
                    }
                    else {
                        // We may be faking the primary button down from a previous event,
                        // so be sure to add that bit back into the button state.
                        buttonState |= (lastButtonState & MotionEvent.BUTTON_PRIMARY);
                    }

                    changedButtons = buttonState ^ lastButtonState;
                }

                // Ignore mouse input if we're not capturing from our input source
                if (!inputCaptureProvider.isCapturingActive()) {
                    // We return true here because otherwise the events may end up causing
                    // Android to synthesize d-pad events.
                    return true;
                }

                // Always update the position before sending any button events. If we're
                // dealing with a stylus without hover support, our position might be
                // significantly different than before.
                if (inputCaptureProvider.eventHasRelativeMouseAxes(event)) {
                    // Send the deltas straight from the motion event
                    short deltaX = (short)inputCaptureProvider.getRelativeAxisX(event);
                    short deltaY = (short)inputCaptureProvider.getRelativeAxisY(event);

                    if (deltaX != 0 || deltaY != 0) {
                        if (prefConfig.absoluteMouseMode) {
                            // NB: view may be null, but we can unconditionally use streamView because we don't need to adjust
                            // relative axis deltas for the position of the streamView within the parent's coordinate system.
                            conn.sendMouseMoveAsMousePosition(deltaX, deltaY, (short)streamView.getWidth(), (short)streamView.getHeight());
                        }
                        else {
                            conn.sendMouseMove(deltaX, deltaY);
                        }
                    }
                }
                else if ((eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0) {
                    // If this input device is not associated with the view itself (like a trackpad),
                    // we'll convert the device-specific coordinates to use to send the cursor position.
                    // This really isn't ideal but it's probably better than nothing.
                    //
                    // Trackpad on newer versions of Android (Oreo and later) should be caught by the
                    // relative axes case above. If we get here, we're on an older version that doesn't
                    // support pointer capture.
                    InputDevice device = event.getDevice();
                    if (device != null) {
                        InputDevice.MotionRange xRange = device.getMotionRange(MotionEvent.AXIS_X, eventSource);
                        InputDevice.MotionRange yRange = device.getMotionRange(MotionEvent.AXIS_Y, eventSource);

                        // All touchpads coordinate planes should start at (0, 0)
                        if (xRange != null && yRange != null && xRange.getMin() == 0 && yRange.getMin() == 0) {
                            int xMax = (int)xRange.getMax();
                            int yMax = (int)yRange.getMax();

                            // Touchpads must be smaller than (65535, 65535)
                            if (xMax <= Short.MAX_VALUE && yMax <= Short.MAX_VALUE) {
                                conn.sendMousePosition((short)event.getX(), (short)event.getY(),
                                                       (short)xMax, (short)yMax);
                            }
                        }
                    }
                }
                else if (view != null && trySendPenEvent(view, event)) {
                    // If our host supports pen events, send it directly
                    return true;
                }
                else if (view != null) {
                    // Otherwise send absolute position based on the view for SOURCE_CLASS_POINTER
                    updateMousePosition(view, event);
                }

                if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                    // Send the vertical scroll packet
                    conn.sendMouseHighResScroll((short)(event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120));
                    conn.sendMouseHighResHScroll((short)(event.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120));
                }

                if ((changedButtons & MotionEvent.BUTTON_PRIMARY) != 0) {
                    if ((buttonState & MotionEvent.BUTTON_PRIMARY) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                    }
                }

                // Mouse secondary or stylus primary is right click (stylus down is left click)
                if ((changedButtons & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                    }
                }

                // Mouse tertiary or stylus secondary is middle click
                if ((changedButtons & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_MIDDLE);
                    }
                    else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_MIDDLE);
                    }
                }

                if (prefConfig.mouseNavButtons) {
                    if ((changedButtons & MotionEvent.BUTTON_BACK) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_BACK) != 0) {
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_X1);
                        }
                        else {
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X1);
                        }
                    }

                    if ((changedButtons & MotionEvent.BUTTON_FORWARD) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_FORWARD) != 0) {
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_X2);
                        }
                        else {
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X2);
                        }
                    }
                }

                // Handle stylus presses
                if (event.getPointerCount() == 1 && event.getActionIndex() == 0) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = event.getX(0);
                            lastAbsTouchDownY = event.getY(0);

                            // Stylus is left click
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = event.getX(0);
                            lastAbsTouchDownY = event.getY(0);

                            // Eraser is right click
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                        }
                    }
                    else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = event.getX(0);
                            lastAbsTouchUpY = event.getY(0);

                            // Stylus is left click
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = event.getX(0);
                            lastAbsTouchUpY = event.getY(0);

                            // Eraser is right click
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                        }
                    }
                }

                lastButtonState = buttonState;
            }
            // This case is for fingers
            else
            {
                // 屏蔽非虚拟键盘的触摸输入
                if (disableNonKeyboardTouch) {
                    return true;
                }
                if (virtualController != null &&
                        (virtualController.getControllerMode() == VirtualController.ControllerMode.MoveButtons ||
                         virtualController.getControllerMode() == VirtualController.ControllerMode.ResizeButtons)) {
                    // Ignore presses when the virtual controller is being configured
                    return true;
                }
                if (virtualKeyboard != null &&
                        (virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.MoveButtons ||
                         virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.ResizeButtons ||
                        virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.SettingsButtons)) {
                    // Ignore presses when the virtual controller is being configured
                    return true;
                }

                // If this is the parent view, we'll offset our coordinates to appear as if they
                // are relative to the StreamView like our StreamView touch events are.
                float xOffset, yOffset;
                if (view != streamView && !prefConfig.touchscreenTrackpad) {
                    xOffset = -streamView.getX();
                    yOffset = -streamView.getY();
                }
                else {
                    xOffset = 0.f;
                    yOffset = 0.f;
                }

                int actionIndex = event.getActionIndex();

                int eventX = (int)(event.getX(actionIndex) + xOffset);
                int eventY = (int)(event.getY(actionIndex) + yOffset);

                // Mouse mode: a quick two-finger tap is a right click.
                if (!prefConfig.multiTouchScreen && touchContextMap[0] instanceof AbsoluteTouchContext) {
                    trackTwoFingerTap(event, xOffset, yOffset);
                }

                // Special handling for 3 finger gesture (a quick tap toggles the keyboard)
                if (prefConfig.threeFingerTapKeyboard &&
                        event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN &&
                        event.getPointerCount() == 3) {
                    // Three fingers down
                    threeFingerDownTime = event.getEventTime();

                    // Cancel the first and second touches to avoid
                    // erroneous events
                    for (TouchContext aTouchContext : touchContextMap) {
                        aTouchContext.cancelTouch();
                    }

                    return true;
                }

                // TODO: Re-enable native touch when have a better solution for handling
                // cancelled touches from Android gestures and 3 finger taps to activate
                // the software keyboard.
                if (prefConfig.multiTouchScreen){
                    if (!prefConfig.touchscreenTrackpad && trySendTouchEvent(view, event)) {
                        // If this host supports touch events and absolute touch is enabled,
                        // send it directly as a touch event.
                        return true;
                    }
                }

                TouchContext context = getTouchContext(actionIndex);
                if (context == null) {
                    return false;
                }

                switch (event.getActionMasked())
                {
                    case MotionEvent.ACTION_POINTER_DOWN:
                    case MotionEvent.ACTION_DOWN:
                        for (TouchContext touchContext : touchContextMap) {
                            touchContext.setPointerCount(event.getPointerCount());
                        }
                        context.touchDownEvent(eventX, eventY, event.getEventTime(), true);
                        break;
                    case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP:
                        if (event.getPointerCount() == 1 &&
                                (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || (event.getFlags() & MotionEvent.FLAG_CANCELED) == 0)) {
                            // All fingers up
                            if (prefConfig.threeFingerTapKeyboard &&
                                    event.getEventTime() - threeFingerDownTime < THREE_FINGER_TAP_THRESHOLD) {
                                // This is a 3 finger tap to bring up the keyboard
                                toggleKeyboard();
                                return true;
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                            context.cancelTouch();
                        }
                        else {
                            context.touchUpEvent(eventX, eventY, event.getEventTime());
                        }

                        for (TouchContext touchContext : touchContextMap) {
                            touchContext.setPointerCount(event.getPointerCount() - 1);
                        }
                        if (actionIndex == 0 && event.getPointerCount() > 1 && !context.isCancelled()) {
                            // The original secondary touch now becomes primary
                            context.touchDownEvent(
                                    (int)(event.getX(1) + xOffset),
                                    (int)(event.getY(1) + yOffset),
                                    event.getEventTime(), false);
                        }
                        break;
                    case MotionEvent.ACTION_MOVE:
                        // ACTION_MOVE is special because it always has actionIndex == 0
                        // We'll call the move handlers for all indexes manually

                        // First process the historical events
                        for (int i = 0; i < event.getHistorySize(); i++) {
                            for (TouchContext aTouchContextMap : touchContextMap) {
                                if (aTouchContextMap.getActionIndex() < event.getPointerCount())
                                {
                                    aTouchContextMap.touchMoveEvent(
                                            (int)(event.getHistoricalX(aTouchContextMap.getActionIndex(), i) + xOffset),
                                            (int)(event.getHistoricalY(aTouchContextMap.getActionIndex(), i) + yOffset),
                                            event.getHistoricalEventTime(i));
                                }
                            }
                        }

                        // Now process the current values
                        for (TouchContext aTouchContextMap : touchContextMap) {
                            if (aTouchContextMap.getActionIndex() < event.getPointerCount())
                            {
                                aTouchContextMap.touchMoveEvent(
                                        (int)(event.getX(aTouchContextMap.getActionIndex()) + xOffset),
                                        (int)(event.getY(aTouchContextMap.getActionIndex()) + yOffset),
                                        event.getEventTime());
                            }
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        for (TouchContext aTouchContext : touchContextMap) {
                            aTouchContext.cancelTouch();
                            aTouchContext.setPointerCount(0);
                        }
                        break;
                    default:
                        return false;
                }
            }

            // Handled a known source
            return true;
        }

        // Unknown class
        return false;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return handleMotionEvent(null, event) || super.onGenericMotionEvent(event);

    }

    private void updateMousePosition(View touchedView, MotionEvent event) {
        // X and Y are already relative to the provided view object
        float eventX, eventY;

        // For our StreamView itself, we can use the coordinates unmodified.
        if (touchedView == streamView) {
            eventX = event.getX(0);
            eventY = event.getY(0);
        }
        else {
            // For the containing background view, we must subtract the origin
            // of the StreamView to get video-relative coordinates.
            eventX = event.getX(0) - streamView.getX();
            eventY = event.getY(0) - streamView.getY();
        }

        if (event.getPointerCount() == 1 && event.getActionIndex() == 0 &&
                (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS))
        {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_HOVER_ENTER:
                case MotionEvent.ACTION_HOVER_EXIT:
                case MotionEvent.ACTION_HOVER_MOVE:
                    if (event.getEventTime() - lastAbsTouchUpTime <= STYLUS_UP_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchUpX, 2) + Math.pow(eventY - lastAbsTouchUpY, 2)) <= STYLUS_UP_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch up and hover or touch down to allow more precise double-clicking
                        return;
                    }
                    break;

                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (event.getEventTime() - lastAbsTouchDownTime <= STYLUS_DOWN_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchDownX, 2) + Math.pow(eventY - lastAbsTouchDownY, 2)) <= STYLUS_DOWN_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch down and move or touch up to allow more precise double-clicking
                        return;
                    }
                    break;
            }
        }

        // We may get values slightly outside our view region on ACTION_HOVER_ENTER and ACTION_HOVER_EXIT.
        // Normalize these to the view size. We can't just drop them because we won't always get an event
        // right at the boundary of the view, so dropping them would result in our cursor never really
        // reaching the sides of the screen.
        eventX = Math.min(Math.max(eventX, 0), streamView.getWidth());
        eventY = Math.min(Math.max(eventY, 0), streamView.getHeight());

        conn.sendMousePosition((short)eventX, (short)eventY, (short)streamView.getWidth(), (short)streamView.getHeight());
    }

    @Override
    public boolean onGenericMotion(View view, MotionEvent event) {
        return handleMotionEvent(view, event);
    }

    private final FloatingPanelTouchRouter floatingPanelTouchRouter = new FloatingPanelTouchRouter();
    private final FloatingPanelTouchRouter.Hit floatingPanelHit = new FloatingPanelTouchRouter.Hit() {
        @Override
        public boolean isPanelAt(float x, float y) {
            return OverlayManager.getInstance().isFloatingPanelAt(Game.this, x, y);
        }
    };
    private final FloatingPanelTouchRouter.Sink floatingPanelSink = new FloatingPanelTouchRouter.Sink() {
        @Override
        public void toPanel(MotionEvent event) {
            Game.super.dispatchTouchEvent(event);
        }

        @Override
        public void toStream(MotionEvent event) {
            int[] location = new int[2];
            backgroundTouchView.getLocationInWindow(location);
            event.offsetLocation(-location[0], -location[1]);
            onTouch(backgroundTouchView, event);
        }
    };

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        // While the idle countdown is up, let its buttons decide; otherwise the finger-down
        // would dismiss it before "Disconnect now" can be tapped.
        if (idleWarningDialog == null) {
            markIdleActivity();
        }
        if (touchTestMode) {
            logTouchEvent(event);
        }

        // A finger held on the floating keyboard must not swallow other fingers on the stream.
        if (floatingPanelTouchRouter.route(event, floatingPanelHit, floatingPanelSink)) {
            if (edgeSwipeDetector.isCandidate() || edgeSwipeDetector.isConsuming()) {
                edgeSwipeDetector.cancelForMultiTouch();
                resetEdgeMenuGesture();
                if (touchTestMode) {
                    logEdgeMiss(EdgeSwipeDetector.Miss.MULTI_TOUCH, 0);
                }
            }
            return true;
        }

        if (handleEdgeMenuGesture(event)) {
            return true;
        }

        return super.dispatchTouchEvent(event);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            // Tell the OS not to buffer input events for us
            //
            // NB: This is still needed even when we call the newer requestUnbufferedDispatch()!
            view.requestUnbufferedDispatch(event);
        }

        return handleMotionEvent(view, event);
    }

    private boolean handleEdgeMenuGesture(MotionEvent event) {
        View gestureView = getEdgeMenuGestureView();
        if (!isEdgeGameMenuGestureEnabled()) {
            if (edgeSwipeDetector.isCandidate() || edgeSwipeDetector.isConsuming()) {
                return resetEdgeMenuGesture();
            }
            return false;
        }
        if (gestureView == null || GameMenu.isMenuShowing() || com.limelight.heokami.EditMenu.isMenuShowing()) {
            if (edgeDebug) {
                setEdgeMenuDebugText("blocked view/menu action=" + event.getActionMasked());
            }
            return resetEdgeMenuGesture();
        }

        if ((edgeSwipeDetector.isCandidate() || edgeSwipeDetector.isConsuming()) && event.getPointerCount() != 1) {
            if (edgeDebug) {
                setEdgeMenuDebugText("blocked pointers=" + event.getPointerCount() + " action=" + event.getActionMasked());
            }
            boolean wasConsuming = edgeSwipeDetector.cancelForMultiTouch();
            resetEdgeMenuGesture();
            if (touchTestMode) {
                logEdgeMiss(EdgeSwipeDetector.Miss.MULTI_TOUCH, 0);
            }
            return wasConsuming;
        }

        if (event.getPointerCount() != 1) {
            if (edgeDebug) {
                setEdgeMenuDebugText("ignore pointers=" + event.getPointerCount() + " action=" + event.getActionMasked());
            }
            return false;
        }

        int action = event.getActionMasked();
        int width = gestureView.getWidth();
        if (width <= 0) {
            if (edgeDebug) {
                setEdgeMenuDebugText("invalid width=0 action=" + action);
            }
            resetEdgeMenuGesture();
            return false;
        }

        if (prefConfig == null) {
            prefConfig = PreferenceConfiguration.readPreferences(this);
        }
        int edgeZone = dp(prefConfig.edgeMenuHotZoneDp);
        int threshold = dp(prefConfig.edgeMenuSwipeThresholdDp);
        edgeSwipeDetector.configure(edgeZone, threshold,
                EdgeSwipeDetector.intentThresholdFor(threshold, dp(EDGE_MENU_INTENT_THRESHOLD_DP)));

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                boolean candidate = edgeSwipeDetector.down(event.getX(), event.getY(), width);
                if (edgeDebug) {
                    if (edgeMenuTrailOverlay != null) {
                        edgeMenuTrailOverlay.beginGesture(event.getX(), event.getY(), width, gestureView.getHeight(),
                                edgeZone, threshold, candidate);
                    }
                    setEdgeMenuDebugText(String.format(java.util.Locale.US,
                            "DOWN x=%.1f y=%.1f raw=%.1f,%.1f w=%d zone=%d thr=%d cand=%s",
                            event.getX(), event.getY(), event.getRawX(), event.getRawY(),
                            width, edgeZone, threshold, candidate));
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                boolean consumingBefore = edgeSwipeDetector.isConsuming();
                EdgeSwipeDetector.MoveResult result = edgeSwipeDetector.move(event.getX(), event.getY());
                if (edgeDebug) {
                    debugEdgeMenuMove(event, result);
                }

                switch (result) {
                    case NOT_TRACKING:
                    case PENDING:
                        return false;
                    case TAKEOVER:
                        cancelStreamTouchesForEdgeMenu();
                        return true;
                    case TRIGGERED_LEFT:
                    case TRIGGERED_RIGHT:
                        if (!consumingBefore) {
                            // One event went straight from "candidate" to "open"; the stream
                            // still has to be told to drop the touch that started at the edge.
                            cancelStreamTouchesForEdgeMenu();
                        }
                        if (touchTestMode) {
                            logTouchTest(TouchTestLog.Category.GESTURE, null, getString(
                                    result == EdgeSwipeDetector.MoveResult.TRIGGERED_LEFT
                                            ? R.string.edge_test_result_open_left
                                            : R.string.edge_test_result_open_right));
                        }
                        showMenu(result == EdgeSwipeDetector.MoveResult.TRIGGERED_LEFT
                                ? GameMenu.Side.LEFT : GameMenu.Side.RIGHT);
                        return true;
                    case CONSUMING:
                    default:
                        return true;
                }
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float remainingDpBeforeUp = edgeSwipeDetector.remainingPx()
                        / getResources().getDisplayMetrics().density;
                boolean wasConsuming = edgeSwipeDetector.up();
                if (edgeDebug) {
                    if (edgeMenuTrailOverlay != null) {
                        edgeMenuTrailOverlay.finishGesture(event.getX(), event.getY(), wasConsuming);
                    }
                    setEdgeMenuDebugText("END action=" + action + " consuming=" + wasConsuming
                            + " miss=" + edgeSwipeDetector.getLastMiss());
                }
                if (touchTestMode) {
                    logEdgeMiss(edgeSwipeDetector.getLastMiss(), remainingDpBeforeUp);
                }
                resetEdgeMenuGesture(true);
                return wasConsuming;
            }
            default:
                if (edgeDebug) {
                    setEdgeMenuDebugText("DEFAULT action=" + action + " consuming=" + edgeSwipeDetector.isConsuming());
                }
                return edgeSwipeDetector.isConsuming();
        }
    }

    /** Trail overlay and text for a MOVE: debug builds and the touch test only. */
    private void debugEdgeMenuMove(MotionEvent event, EdgeSwipeDetector.MoveResult result) {
        if (edgeMenuTrailOverlay != null) {
            edgeMenuTrailOverlay.addPoint(event.getX(), event.getY(),
                    edgeSwipeDetector.isCandidate(), edgeSwipeDetector.isConsuming());
            if (result != EdgeSwipeDetector.MoveResult.NOT_TRACKING) {
                edgeMenuTrailOverlay.setGestureState(edgeSwipeDetector.isCandidate(),
                        edgeSwipeDetector.isConsuming(), edgeSwipeDetector.startedInLeftZone(),
                        edgeSwipeDetector.getEdgeZonePx(), edgeSwipeDetector.getThresholdPx());
            }
        }
        setEdgeMenuDebugText(String.format(java.util.Locale.US,
                "MOVE %s dx=%.1f dy=%.1f raw=%.1f,%.1f cand=%s cons=%s horiz=%s remaining=%.0f",
                result, edgeSwipeDetector.getTravelX(), edgeSwipeDetector.getTravelY(),
                event.getRawX(), event.getRawY(), edgeSwipeDetector.isCandidate(),
                edgeSwipeDetector.isConsuming(), edgeSwipeDetector.isHorizontal(),
                edgeSwipeDetector.remainingPx()));
    }

    private boolean resetEdgeMenuGesture() {
        return resetEdgeMenuGesture(false);
    }

    private boolean resetEdgeMenuGesture(boolean preserveTrail) {
        boolean wasConsuming = edgeSwipeDetector.reset();
        if (!preserveTrail && edgeDebug && edgeMenuTrailOverlay != null) {
            edgeMenuTrailOverlay.hideSoon();
        }
        setEdgeMenuDebugText("reset");
        return wasConsuming;
    }

    private void setEdgeMenuDebugText(String text) {
        if (!edgeDebug) {
            return;
        }

        Log.d("EdgeMenuDebug", text);
        if (touchTestMode && !text.equals("reset")) {
            // Per-event lines (MOVE, blocked, ignore...) collapse into one counted line each.
            boolean perEvent = !text.startsWith("DOWN") && !text.startsWith("END");
            logTouchTest(TouchTestLog.Category.GESTURE,
                    perEvent ? "edge-" + text.split(" ", 2)[0] : null, text);
        }
        if (edgeMenuDebugOverlay != null) {
            edgeMenuDebugOverlay.setText(text);
            edgeMenuDebugOverlay.setVisibility(View.VISIBLE);
        }
    }

    private View getEdgeMenuGestureView() {
        View decorView = getWindow() != null ? getWindow().getDecorView() : null;
        return decorView != null ? decorView : backgroundTouchView;
    }

    private void cancelStreamTouchesForEdgeMenu() {
        for (TouchContext touchContext : touchContextMap) {
            if (touchContext != null) {
                touchContext.cancelTouch();
                touchContext.setPointerCount(0);
            }
        }

        if (prefConfig != null && prefConfig.multiTouchScreen && !prefConfig.touchscreenTrackpad && conn != null) {
            conn.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN);
        }
    }

    @Override
    public void stageStarting(final String stage) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!connected && !isAutomaticReconnectWaiting()) {
                    connectionOverlay.showStage(com.limelight.heokami.connection.ConnectionStage.of(stage));
                }
            }
        });
    }

    @Override
    public void stageComplete(String stage) {
    }

    private boolean isAutomaticReconnectEligibleTermination(int errorCode) {
        if (errorCode == MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
            // A user-initiated stop clears connected before stopping the native connection.
            // If we are still marked connected, this graceful termination came from the peer.
            return connected;
        }

        return errorCode != MoonBridge.ML_ERROR_PROTECTED_CONTENT &&
                errorCode != MoonBridge.ML_ERROR_FRAME_CONVERSION &&
                errorCode != MoonBridge.ML_ERROR_NO_VIDEO_FRAME;
    }

    private boolean requestAutomaticReconnect(String reason) {
        final int generation;
        final int attempt;
        final int maxAttempts;
        final long delayMs;

        synchronized (automaticReconnectLock) {
            if (automaticReconnectPending) {
                // Audio, video, and control threads can report the same outage independently.
                // The first callback owns the retry; later callbacks are already handled.
                return true;
            }
            if (!prefConfig.automaticReconnectEnabled || displayedFailureDialog ||
                    isSwitchingDisplay || isBackgroundSuspended ||
                    isFinishing() || lastHost == null) {
                return false;
            }

            // Through EasyTier a first connect can also fail for a while: right after this phone's
            // instance (re)started, the host answers to its old node for up to about a minute.
            maxAttempts = hasEstablishedStream ||
                    com.limelight.heokami.easytier.EasyTierHosts.isEasyTierAddress(lastHost) ?
                    RUNTIME_AUTOMATIC_RECONNECT_ATTEMPTS : INITIAL_AUTOMATIC_RECONNECT_ATTEMPTS;
            if (automaticReconnectAttempt >= maxAttempts) {
                return false;
            }

            attempt = ++automaticReconnectAttempt;
            delayMs = AUTOMATIC_RECONNECT_DELAYS_MS[Math.min(attempt - 1,
                    AUTOMATIC_RECONNECT_DELAYS_MS.length - 1)];
            automaticReconnectPending = true;
            generation = ++automaticReconnectGeneration;
            if (automaticReconnectResetRunnable != null) {
                disconnectHandler.removeCallbacks(automaticReconnectResetRunnable);
                automaticReconnectResetRunnable = null;
            }
        }

        LimeLog.info("Reconnect: " + reason + ", attempt " + attempt + "/" + maxAttempts + " in " + delayMs + "ms");
        Log.i("MoonReconnect", "[Game] scheduling same-address reconnect: reason=" + reason +
                ", host=" + lastHost + ", attempt=" + attempt + "/" + maxAttempts +
                ", delay=" + delayMs + "ms");

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                beginAutomaticReconnect(generation, attempt, maxAttempts, delayMs);
            }
        });
        return true;
    }

    private void beginAutomaticReconnect(final int generation, int attempt, int maxAttempts, long delayMs) {
        synchronized (automaticReconnectLock) {
            if (!automaticReconnectPending || generation != automaticReconnectGeneration) {
                return;
            }
        }

        openingStream = false;

        connectionOverlay.showRetry(attempt, maxAttempts, delayMs);
        connectionOverlay.show(false);
        networkWaitLeftMs = NETWORK_WAIT_MS;
        networkReturnWatcher.start();

        stopScreenshotPrecache();
        setInputGrabState(false);
        releaseControllerHandler();

        com.limelight.heokami.screen2.SecondScreenPanel.onMainStream(false);
        final NvConnection failedConnection = conn;
        conn = null;
        connecting = false;
        connected = false;
        updatePipAutoEnter();
        UiHelper.notifyStreamConnecting(Game.this);

        AppExecutors.execute(new Runnable() {
            @Override
            public void run() {
                if (failedConnection != null) {
                    failedConnection.stop();
                }

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        synchronized (automaticReconnectLock) {
                            if (!automaticReconnectPending || generation != automaticReconnectGeneration) {
                                return;
                            }

                            automaticReconnectRunnable = new Runnable() {
                                @Override
                                public void run() {
                                    startPendingAutomaticReconnect(generation);
                                }
                            };
                            disconnectHandler.postDelayed(automaticReconnectRunnable, delayMs);
                        }
                    }
                });
            }
        });
    }

    private void startPendingAutomaticReconnect(int generation) {
        synchronized (automaticReconnectLock) {
            if (!automaticReconnectPending || generation != automaticReconnectGeneration) {
                return;
            }
            if (connectedOverNetwork && networkWaitLeftMs > 0 && !networkReturnWatcher.hasNetwork()) {
                // Nothing can answer now: keep this attempt for when a network is back, which
                // reconnectNow() hears about at once.
                networkWaitLeftMs -= NETWORK_WAIT_STEP_MS;
                connectionOverlay.showMessage(getString(R.string.conn_waiting_network));
                disconnectHandler.postDelayed(automaticReconnectRunnable, NETWORK_WAIT_STEP_MS);
                return;
            }
            automaticReconnectPending = false;
            automaticReconnectRunnable = null;
        }
        networkReturnWatcher.stop();

        if (isFinishing() || isSwitchingDisplay) {
            Log.i("MoonReconnect", "[Game] same-address reconnect cancelled because activity is not ready");
            return;
        }
        if (isBackgroundSuspended || streamView == null || streamView.getHolder() == null ||
                streamView.getHolder().getSurface() == null ||
                !streamView.getHolder().getSurface().isValid()) {
            // No window to draw in (screen off, another app in front, background playback): the
            // connection died there. Dropping the reconnect left a dead stream when the user came
            // back; connect as soon as the window is back instead.
            reconnectWhenSurfaceReady = true;
            LimeLog.info("Reconnect: no surface now, connecting when the window is back");
            return;
        }

        displayedFailureDialog = false;
        startConnection(streamView.getHolder());
    }

    /** A network came back while a retry was waiting: retry now. */
    private void reconnectNow() {
        final Runnable waiting;
        synchronized (automaticReconnectLock) {
            waiting = automaticReconnectPending ? automaticReconnectRunnable : null;
        }
        if (waiting != null) {
            disconnectHandler.removeCallbacks(waiting);
            waiting.run();
        }
    }

    private boolean isAutomaticReconnectWaiting() {
        synchronized (automaticReconnectLock) {
            return automaticReconnectPending;
        }
    }

    /**
     * Runs a reconnect that was due while there was no window or the activity was paused
     * ({@link #reconnectWhenSurfaceReady}). True when it started one.
     */
    private boolean runDeferredReconnect(SurfaceHolder holder) {
        if (!reconnectWhenSurfaceReady) {
            return false;
        }
        if (lastHost == null || isFinishing() || isSwitchingDisplay || connecting || connected
                || (isBackgroundSuspended && shouldReconnectOnForeground)) {
            // Nothing to do, or the background-suspend reconnect takes care of it.
            reconnectWhenSurfaceReady = false;
            return false;
        }
        if (holder == null || holder.getSurface() == null || !holder.getSurface().isValid()) {
            return false;
        }
        reconnectWhenSurfaceReady = false;
        // A decoder parked offscreen belonged to the dead connection; startConnection makes a new one.
        decoderParkedOffscreen = false;
        isBackgroundSuspended = false;
        displayedFailureDialog = false;
        LimeLog.info("Reconnect: window is back, connecting");
        startConnection(holder);
        return true;
    }

    private void cancelAutomaticReconnect(boolean resetAttempts) {
        synchronized (automaticReconnectLock) {
            automaticReconnectPending = false;
            automaticReconnectGeneration++;
            if (automaticReconnectRunnable != null) {
                disconnectHandler.removeCallbacks(automaticReconnectRunnable);
                automaticReconnectRunnable = null;
            }
            if (automaticReconnectResetRunnable != null) {
                disconnectHandler.removeCallbacks(automaticReconnectResetRunnable);
                automaticReconnectResetRunnable = null;
            }
            if (resetAttempts) {
                automaticReconnectAttempt = 0;
            }
        }
        if (networkReturnWatcher != null) {
            networkReturnWatcher.stop();
        }
    }

    private boolean isAutomaticReconnectInProgress() {
        synchronized (automaticReconnectLock) {
            return automaticReconnectAttempt > 0 && (automaticReconnectPending || connecting);
        }
    }

    private void cancelAutomaticReconnectFromUser() {
        reconnectWhenSurfaceReady = false;
        if (!isAutomaticReconnectInProgress()) {
            return;
        }

        Log.i("MoonReconnect", "[Game] automatic reconnect cancelled by user");
        cancelAutomaticReconnect(true);
        shouldReconnectOnForeground = false;
        stopConnection();
        finish();
    }

    /**
     * A connection is being set up and nothing streams yet: the first connection, the reconnect after
     * the background, or an automatic reconnect. Back cancels it instead of opening the game menu.
     */
    private boolean isConnectionInProgress() {
        if (touchTestMode || connected || isFinishing()) {
            return false;
        }
        return isAutomaticReconnectInProgress() || connecting || openingStream;
    }

    /** Back or the cancel button while connecting: stop the attempt and leave the stream. */
    private void cancelConnectingFromUser() {
        reconnectWhenSurfaceReady = false;
        if (!isConnectionInProgress()) {
            return;
        }

        Log.i("MoonReconnect", "[Game] connection cancelled by user");
        boolean connectionStarted = attemptedConnection || connecting;
        cancelAutomaticReconnect(true);
        shouldReconnectOnForeground = false;
        isBackgroundSuspended = false;
        // No failure dialog and no automatic reconnect for a cancelled connection.
        displayedFailureDialog = true;
        // A surface that shows up after this must not start the connection.
        attemptedConnection = true;
        openingStream = false;
        if (conn != null && connectionStarted) {
            // The first connection never sets connecting; stopConnection() only interrupts an
            // attempt it knows about.
            connecting = true;
        }
        stopConnection();
        finish();
    }

    private void scheduleAutomaticReconnectAttemptReset() {
        synchronized (automaticReconnectLock) {
            if (automaticReconnectResetRunnable != null) {
                disconnectHandler.removeCallbacks(automaticReconnectResetRunnable);
            }
            automaticReconnectResetRunnable = new Runnable() {
                @Override
                public void run() {
                    synchronized (automaticReconnectLock) {
                        automaticReconnectAttempt = 0;
                        automaticReconnectResetRunnable = null;
                    }
                    Log.i("MoonReconnect", "[Game] automatic reconnect attempt count reset after stable stream");
                }
            };
            disconnectHandler.postDelayed(automaticReconnectResetRunnable,
                    AUTOMATIC_RECONNECT_STABLE_RESET_MS);
        }
    }

    private void trackTwoFingerTap(MotionEvent event, float xOffset, float yOffset) {
        if (twoFingerTapDetector == null) {
            twoFingerTapDetector = new TwoFingerTapDetector(
                    ViewConfiguration.get(this).getScaledTouchSlop() * 2f);
        }
        int index = event.getActionIndex();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                twoFingerTapDetector.onDown(event.getEventTime(), event.getPointerId(0),
                        event.getX(0) + xOffset, event.getY(0) + yOffset);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                twoFingerTapDetector.onPointerDown(event.getEventTime(), event.getPointerId(index),
                        event.getX(index) + xOffset, event.getY(index) + yOffset, event.getPointerCount());
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    twoFingerTapDetector.onMove(event.getPointerId(i),
                            event.getX(i) + xOffset, event.getY(i) + yOffset);
                }
                break;
            case MotionEvent.ACTION_UP:
                if (twoFingerTapDetector.onUp(event.getEventTime())) {
                    ((AbsoluteTouchContext) touchContextMap[0]).sendRightClickAt(
                            (int) twoFingerTapDetector.getPrimaryX(), (int) twoFingerTapDetector.getPrimaryY());
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                twoFingerTapDetector.cancel();
                break;
            default:
                break;
        }
    }

    private void logTouchTest(TouchTestLog.Category category, String key, String text) {
        TouchTestLog log = TouchTestLog.active();
        if (log != null) {
            log.upsert(category, key, text);
        }
    }

    private void logTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            StringBuilder sb = new StringBuilder("MOVE");
            for (int i = 0; i < event.getPointerCount(); i++) {
                sb.append(String.format(java.util.Locale.US, " #%d(%.0f,%.0f)",
                        event.getPointerId(i), event.getX(i), event.getY(i)));
            }
            logTouchTest(TouchTestLog.Category.TOUCH, "touch-move", sb.toString());
            return;
        }

        String name;
        switch (action) {
            case MotionEvent.ACTION_DOWN: name = "DOWN"; break;
            case MotionEvent.ACTION_POINTER_DOWN: name = "POINTER_DOWN"; break;
            case MotionEvent.ACTION_UP: name = "UP"; break;
            case MotionEvent.ACTION_POINTER_UP: name = "POINTER_UP"; break;
            case MotionEvent.ACTION_CANCEL: name = "CANCEL"; break;
            default: name = "action " + action; break;
        }
        int index = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL ? 0 : event.getActionIndex();
        float x = event.getX(index);
        float y = event.getY(index);
        boolean onPanel = OverlayManager.getInstance().isFloatingPanelAt(this, x, y);
        logTouchTest(TouchTestLog.Category.TOUCH, null, String.format(java.util.Locale.US,
                "%s #%d (%.0f,%.0f) fingers=%d%s%s", name, event.getPointerId(index), x, y,
                event.getPointerCount(), onPanel ? " on-panel" : "",
                (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0 ? " FLAG_CANCELED" : ""));
    }

    private void logEdgeMiss(EdgeSwipeDetector.Miss miss, float remainingDp) {
        int res;
        switch (miss) {
            case NOT_IN_EDGE_ZONE: return; // ordinary touches, not an edge swipe attempt
            case WRONG_DIRECTION: res = R.string.edge_test_miss_direction; break;
            case NOT_HORIZONTAL: res = R.string.edge_test_miss_vertical; break;
            case MULTI_TOUCH: res = R.string.edge_test_miss_multitouch; break;
            case TOO_SHORT:
                logTouchTest(TouchTestLog.Category.GESTURE, null, getString(
                        R.string.edge_test_miss_short, (int) Math.ceil(remainingDp)));
                return;
            default: return;
        }
        logTouchTest(TouchTestLog.Category.GESTURE, null, getString(res));
    }

    private void startTouchTestSession() {
        openingStream = false;
        connected = true;
        connecting = false;
        new Handler().postDelayed(() -> setInputGrabState(true), 500);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi(1000);

        TouchTestLog log = TouchTestLog.active();
        if (log == null) {
            return;
        }
        String[] modes = {"multi-touch", "trackpad", "mouse"};
        int mode = getCurrentTouchMode();
        log.log(TouchTestLog.Category.INFO, String.format(java.util.Locale.US,
                "touch test started: screen %dx%d, touch mode %s, edge menu %s (hot zone %d dp, distance %d dp)",
                streamView.getWidth(), streamView.getHeight(),
                mode >= 0 && mode < modes.length ? modes[mode] : String.valueOf(mode),
                isEdgeGameMenuGestureEnabled() ? "on" : "off",
                prefConfig.edgeMenuHotZoneDp, prefConfig.edgeMenuSwipeThresholdDp));
        touchTestPanel = new TouchTestPanel(this, log, this::finish);
        touchTestPanel.show();
        // No host: the microphone records and drives its indicator without sending anything.
        if (prefConfig.foundationMicrophone) {
            foundationMicrophone.prepare(true);
            foundationMicrophone.startPreview();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @androidx.annotation.NonNull String[] permissions, @androidx.annotation.NonNull int[] grantResults) {
        boolean granted = grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (foundationMicrophone.onPermissionResult(requestCode, granted)) {
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    /** The Foundation microphone for the stream menu. */
    public com.limelight.heokami.mic.FoundationMicrophone getFoundationMicrophone() {
        return foundationMicrophone;
    }

    private void stopConnection() {
        com.limelight.heokami.screen2.SecondScreenPanel.onMainStream(false);
        foundationMicrophone.stop();
        cancelReconnectRouteCheck();
        com.limelight.heokami.easytier.EasyTierHosts.onConnectionPaused();
        disconnectHandler.removeCallbacks(delayedSuspendRunnable);
        cancelBackgroundTimeout();
        stopKeepAliveService();
        stopIdleDisconnectMonitor();
        stopClipboardSync();
        if (connecting || connected) {
            captureLastFrameForComputer();
            stopScreenshotPrecache();
            connecting = connected = false;
            updatePipAutoEnter();

            releaseControllerHandler();

            // Update GameManager state to indicate we're no longer in game
            UiHelper.notifyStreamEnded(this);

            // Stop may take a few hundred ms to do some network I/O to tell
            // the server we're going away and clean up. Let it run in a separate
            // thread to keep things smooth for the UI. Inside moonlight-common,
            // we prevent another thread from starting a connection before and
            // during the process of stopping this one.
            // conn is null while a reconnect is still looking for the host (connecting, nothing to stop).
            final NvConnection stopping = conn;
            if (stopping != null) {
                AppExecutors.execute(stopping::stop);
            }
            restorePhysicalDisplayScale();
        }
    }

    /** Null in touch test mode or for GeForce Experience hosts. */
    public com.limelight.heokami.DisplayScaleSession getDisplayScaleSession() {
        if (touchTestMode || conn == null || conn.isNvidiaServerSoftware()) {
            return null;
        }
        if (displayScaleSession == null) {
            displayScaleSession = new com.limelight.heokami.DisplayScaleSession(this,
                    getIntent().getStringExtra(EXTRA_PC_UUID));
        }
        return displayScaleSession;
    }

    private void startDisplayScaleAutoApply() {
        final com.limelight.heokami.DisplayScaleSession session = getDisplayScaleSession();
        final NvConnection activeConn = conn;
        if (session == null || prefConfig == null) {
            return;
        }
        final boolean virtual = prefConfig.hostDisplay.getUseVdd();
        final String targetDisplay = prefConfig.hostDisplay.getDisplayId();
        AppExecutors.execute(() -> {
            try {
                // Give the host a moment to finish (re)creating / configuring the display.
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
            if (activeConn != conn || !connected) {
                return;
            }
            session.autoApply(activeConn, virtual, targetDisplay,
                    new com.limelight.heokami.DisplayScaleSession.Listener() {
                        @Override
                        public void onAutoApplied(int percent) {
                            runOnUiThread(() -> postNotification(
                                    getString(R.string.display_scale_auto_applied, percent), 2500));
                        }

                        @Override
                        public void onAutoApplyFailed(String reason) {
                            runOnUiThread(() -> postNotification(reason == null || reason.isEmpty()
                                    ? getString(R.string.display_scale_auto_failed)
                                    : getString(R.string.display_scale_auto_failed_reason, reason), 3000));
                        }
                    });
        });
    }

    private void restorePhysicalDisplayScale() {
        final com.limelight.heokami.DisplayScaleSession session = displayScaleSession;
        final NvConnection stoppingConn = conn;
        if (session == null || stoppingConn == null) {
            return;
        }
        // Separate task: this is plain HTTPS to the host and must not delay conn.stop().
        AppExecutors.execute(() -> session.restorePhysicalDisplays(stoppingConn));
    }

    private void startClipboardSyncIfEnabled() {
        if (clipboardSyncManager != null || prefConfig == null || conn == null) {
            return;
        }

        final boolean syncText = prefConfig.enableClipboardSyncText;
        final boolean syncImage = prefConfig.enableClipboardSyncImage;
        if (!syncText && !syncImage) {
            return;
        }

        ClipboardSyncManager manager = new ClipboardSyncManager(
                getApplicationContext(),
                syncText,
                syncImage,
                getPackageName() + ".clipboard_fileprovider",
                new ClipboardHttpProvider() {
                    @Override
                    public NvHTTP get() {
                        try {
                            return conn == null ? null : conn.createNvHttp();
                        } catch (Exception e) {
                            Log.w("ClipboardSync", "Unable to create host HTTP client", e);
                            return null;
                        }
                    }
                },
                clipboardFingerprint,
                clipboardStamp);
        // Files copied through clipboard sync (host -> save into a folder, device -> pasted on the host).
        final ClipboardSyncManager syncManager = manager;
        final com.limelight.nvstream.filetransfer.FileTransferManager files =
                new com.limelight.nvstream.filetransfer.FileTransferManager(getApplicationContext(),
                        () -> {
                            try {
                                return conn == null ? null : conn.createNvHttp();
                            } catch (Exception e) {
                                Log.w("FileTransfer", "Unable to create host HTTP client", e);
                                return null;
                            }
                        },
                        payload -> {
                            try {
                                syncManager.sendFileOffer(payload);
                            } catch (java.io.IOException e) {
                                throw new RuntimeException(e.getMessage(), e);
                            }
                            return kotlin.Unit.INSTANCE;
                        },
                        image -> {
                            try {
                                syncManager.sendImageToHost(image);
                            } catch (java.io.IOException e) {
                                throw new RuntimeException(e.getMessage(), e);
                            }
                            return kotlin.Unit.INSTANCE;
                        },
                        fileTransferUi);
        manager.setFileTransferHandler(new ClipboardSyncManager.FileTransferHandler() {
            @Override
            public void onHostFileOffer(byte[] payload) {
                files.onHostFileOffer(payload);
            }

            @Override
            public void onHostFilePull(byte[] payload) {
                files.onHostFilePull(payload);
            }
        });
        try {
            manager.start();
            clipboardSyncManager = manager;
            fileTransferManager = files;
            fileTransferUi.attach(files);
            Log.i("ClipboardSync", "Foundation Sunshine clipboard sync started");
        } catch (Throwable t) {
            Log.e("ClipboardSync", "Failed to start clipboard sync", t);
            manager.stop();
            files.stop();
        }
    }

    /**
     * The menu's "send clipboard": the phone's text goes into the host's clipboard and is pasted
     * there with Ctrl+V, which keeps long text (logs) whole and fast. Without clipboard sync it is
     * typed instead. Main thread.
     */
    /** A menu paste that waits this long or more says so, rather than seem to do nothing. */
    private static final long PASTE_NOTICE_AFTER_MS = 800;

    public void pastePhoneClipboardOnHost() {
        if (conn == null) {
            return;
        }
        if (clipboardSyncManager != null) {
            // Ctrl+V once the text should be in the host's clipboard (see pushTextNow).
            long waitMs = clipboardSyncManager.pushTextNow(this::sendCtrlV);
            if (waitMs >= 0) {
                if (waitMs >= PASTE_NOTICE_AFTER_MS) {
                    AppToast.makeText(this, getString(R.string.clipboard_paste_sending,
                            Math.max(1L, Math.round(waitMs / 1000.0))), AppToast.LENGTH_SHORT).show();
                }
                return;
            }
        }
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        android.content.ClipData clip = clipboard != null ? clipboard.getPrimaryClip() : null;
        CharSequence text = clip != null && clip.getItemCount() > 0 ? clip.getItemAt(0).coerceToText(this) : null;
        if (text == null || text.length() == 0) {
            AppToast.makeText(this, getString(R.string.clipboard_paste_empty), AppToast.LENGTH_SHORT).show();
            return;
        }
        conn.sendUtf8Text(text.toString());
    }

    private void sendCtrlV() {
        if (conn == null) {
            return;
        }
        final short ctrl = (short) 0x8011;
        final short v = (short) 0x8056;
        conn.sendKeyboardInput(ctrl, KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_CTRL, (byte) 0);
        conn.sendKeyboardInput(v, KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_CTRL, (byte) 0);
        conn.sendKeyboardInput(v, KeyboardPacket.KEY_UP, KeyboardPacket.MODIFIER_CTRL, (byte) 0);
        conn.sendKeyboardInput(ctrl, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
    }

    private void stopClipboardSync() {
        if (clipboardSyncManager != null) {
            // A reconnect in this stream doesn't send the host what it already has.
            clipboardFingerprint = clipboardSyncManager.getLastDispatchedFingerprint();
            clipboardStamp = clipboardSyncManager.getLastSeenClipStamp();
            clipboardSyncManager.stop();
            clipboardSyncManager = null;
        }
        if (fileTransferManager != null) {
            fileTransferManager.stop();
            fileTransferManager = null;
            fileTransferUi.attach(null);
        }
    }

    /** Background playback is on and possible here (setOutputSurface needs API 23). */
    private boolean canKeepAliveInBackground() {
        return prefConfig != null && prefConfig.backgroundKeepAlive && connected && !touchTestMode
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M;
    }

    private static final int REQUEST_NOTIFICATION_PERMISSION = 0x5702;

    private void startKeepAliveServiceIfEnabled() {
        if (keepAliveServiceStarted || prefConfig == null || !prefConfig.backgroundKeepAlive || touchTestMode
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            android.content.SharedPreferences prefs = android.preference.PreferenceManager.getDefaultSharedPreferences(this);
            if (!prefs.getBoolean("keep_alive_notification_asked", false)) {
                // Asked once; without it the stream still stays alive, only the notification is hidden.
                prefs.edit().putBoolean("keep_alive_notification_asked", true).apply();
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATION_PERMISSION);
            }
        }
        String title = pcName != null && appName != null ? pcName + " · " + appName : pcName;
        keepAliveServiceStarted = true;
        com.limelight.heokami.StreamKeepAliveService.start(this, title, () -> {
            // "Disconnect" in the notification (or the task swiped away): end the stream like leaving it.
            if (!isFinishing()) {
                stopConnection();
                finish();
            }
        });
    }

    /**
     * onStop hides the on-screen controller and keyboard. A reconnect after the background recreates
     * them, but background playback keeps the same stream, so show them again here as the settings say.
     */
    private void restoreOnscreenControlsAfterStop() {
        if (!onscreenControlsHiddenByStop || isBackgroundSuspended) {
            // Nothing hidden, or the reconnect will recreate them.
            return;
        }
        onscreenControlsHiddenByStop = false;
        if (isHidingOverlays) {
            // Picture in picture: leaving it restores them.
            return;
        }
        if (virtualController != null && prefConfig.onscreenController) {
            virtualController.show();
        }
        if (virtualKeyboard != null && prefConfig.onscreenKeyboard) {
            virtualKeyboard.show();
        }
    }

    private void stopKeepAliveService() {
        if (keepAliveServiceStarted) {
            keepAliveServiceStarted = false;
            com.limelight.heokami.StreamKeepAliveService.stop(this);
        }
    }

    /** The stream's file copy UI (game menu entries); its actions say so when clipboard sync is off. */
    public com.limelight.heokami.FileTransferUi getFileTransferUi() {
        return fileTransferUi;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (fileTransferUi.onActivityResult(requestCode, resultCode, data)) {
            return;
        }
        if (KeyboardLayoutOverlay.onActivityResult(this, requestCode, resultCode, data)) {
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void applyStreamEnhanceSuppressVideoMode() {
        if (prefConfig == null || !prefConfig.streamEnhanceSuppressVideo) {
            return;
        }

        prefConfig.width = 640;
        prefConfig.height = 360;
        prefConfig.fps = 1;
        prefConfig.bitrate = Math.min(prefConfig.bitrate, 500);
        LimeLog.info("Stream enhance suppress-video mode active: using 640x360 @ 1 FPS, 500 Kbps");
    }

    /** GameMenuHost: stream {@code displayId} (empty with {@code useVdd}: a new VDD) in the current screen mode. */
    @Override
    public void switchHostDisplay(String displayId, boolean useVdd, String label) {
        HostDisplaySelection saved = HostDisplayStore.load(this);
        applyHostDisplaySelection(saved.withTarget(displayId == null ? "" : displayId, useVdd,
                label == null ? "" : label));
    }

    /** How the second screen connects to the host this stream runs on now; null without one. */
    public com.limelight.heokami.screen2.SecondScreenConfig secondScreenConfig(String displayId) {
        if (touchTestMode || lastHost == null || app == null) {
            return null;
        }
        return new com.limelight.heokami.screen2.SecondScreenConfig(lastHost, lastPort, lastHttpsPort,
                lastUniqueId, lastServCert,
                com.limelight.heokami.easytier.EasyTierHosts.isEasyTierAddress(lastHost),
                app.getAppId(), app.getAppName(), displayId,
                com.limelight.heokami.screen2.SecondScreenConfig.Companion.fpsFor(prefConfig.fps),
                com.limelight.heokami.screen2.SecondScreenConfig.Companion.bitrateFor(prefConfig.bitrate),
                prefConfig.playHostAudio, prefConfig.enhancedLowLatencyDecoding,
                GlPreferences.readPreferences(this).glRenderer);
    }

    /** A virtual-keyboard "switch display" step; see {@link com.limelight.heokami.hostdisplay.DisplayAction}. */
    public void runDisplayAction(int action, String target, String label) {
        if (touchTestMode || conn == null) {
            postNotification(getString(R.string.touch_test_unavailable), 2000);
            return;
        }
        if (conn.isNvidiaServerSoftware()) {
            AppToast.makeText(this, R.string.game_menu_sunshine_required, AppToast.LENGTH_LONG).show();
            return;
        }
        new com.limelight.heokami.hostdisplay.HostDisplayMenu(this, conn, this).runAction(action, target, label);
    }

    /**
     * Saves {@code selection} and, when it changes what this stream asked the host for, reconnects
     * with a fresh /launch so the host applies it. Returns false when the stream keeps running.
     */
    public boolean applyHostDisplaySelection(HostDisplaySelection selection) {
        HostDisplayStore.save(this, selection);
        HostDisplaySelection active = prefConfig != null ? prefConfig.hostDisplay : null;
        if (active != null && !selection.needsRelaunchFrom(active)) {
            prefConfig.hostDisplay = selection;
            return false;
        }
        restartStreamForHostDisplay(selection);
        return true;
    }

    private void restartStreamForHostDisplay(final HostDisplaySelection selection) {
        if (touchTestMode) {
            postNotification(getString(R.string.touch_test_unavailable), 2000);
            return;
        }
        runOnUiThread(() -> {
            Log.i("MoonReconnect", "[Game] switching host display: " + selection);

            // The old connection's exit callbacks belong to the switch, not to a failure.
            isSwitchingDisplay = true;
            isSwitchingDisplayForcedRelaunch = true;

            String second = com.limelight.heokami.screen2.SecondScreenPanel.displayId();
            if (second != null && second.equalsIgnoreCase(selection.getDisplayId())) {
                // The main stream takes over that display.
                com.limelight.heokami.screen2.SecondScreenPanel.closeAny();
            }

            connectionOverlay.showMessage(getString(R.string.conn_switching_display));
            connectionOverlay.show(true);
            if (conn != null) {
                stopConnection();
            }
            if (decoderRenderer != null) {
                decoderRenderer.cleanup();
            }

            // Let the old sockets and decoder go first. Waiting for the host to drop the previous
            // display is NvConnection's job (it polls until the host app has exited).
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                isSwitchingDisplay = false;
                if (streamView != null && streamView.getHolder() != null) {
                    startConnection(streamView.getHolder());
                }
            }, 300);
        });
    }

    public void syncCurrentStreamRotation() {
        if (conn == null || prefConfig == null || !prefConfig.streamEnhanceRotationSync) {
            return;
        }
        scheduleCurrentDisplayRotationSync(0);
    }

    private void setupStreamRotationSync() {
        if (prefConfig == null || !prefConfig.streamEnhanceRotationSync) {
            if (streamRotationListener != null) {
                streamRotationListener.disable();
            }
            return;
        }

        if (streamRotationListener == null) {
            streamRotationListener = new OrientationEventListener(this) {
                @Override
                public void onOrientationChanged(int orientation) {
                    if (orientation == ORIENTATION_UNKNOWN) {
                        return;
                    }
                    // Treat raw sensor orientation as a signal only. Android may
                    // report transient sensor angles while the activity is still
                    // settling into its final display rotation, so sync using
                    // Display.getRotation() after the UI rotation has stabilized.
                    scheduleCurrentDisplayRotationSync(700);
                }
            };
        }

        if (streamRotationListener.canDetectOrientation()) {
            streamRotationListener.enable();
            scheduleCurrentDisplayRotationSync(0);
        }
    }

    private int getDisplayRotationAngle() {
        boolean isPortrait = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT;
        return isPortrait ? 90 : 0;
    }

    private void scheduleCurrentDisplayRotationSync(long delayMs) {
        if (conn == null) {
            return;
        }
        if (pendingRotationSyncRunnable != null) {
            streamRotationHandler.removeCallbacks(pendingRotationSyncRunnable);
        }
        pendingRotationSyncRunnable = new Runnable() {
            @Override
            public void run() {
                pendingRotationSyncRunnable = null;
                int angle = getDisplayRotationAngle();
                syncStreamRotation(angle);
            }
        };
        streamRotationHandler.postDelayed(pendingRotationSyncRunnable, delayMs);
    }

    private void updateStreamViewScale() {
        if (streamView == null) return;
        streamView.post(new Runnable() {
            @Override
            public void run() {
                if (streamView == null || prefConfig == null) return;
                
                View parent = (View) streamView.getParent();
                if (parent == null) return;
                
                int parentWidth = parent.getWidth();
                int parentHeight = parent.getHeight();
                
                if (parentWidth <= 0 || parentHeight <= 0) return;
                
                double desiredAspect = streamView.getDesiredAspectRatio();
                float viewWidth = parentWidth;
                float viewHeight = parentHeight;
                
                if (desiredAspect > 0 && !prefConfig.stretchVideo) {
                    if (parentWidth > parentHeight * desiredAspect) {
                        viewHeight = parentHeight;
                        viewWidth = (float) (parentHeight * desiredAspect);
                    } else {
                        viewWidth = parentWidth;
                        viewHeight = (float) (parentWidth / desiredAspect);
                    }
                }
                
                float scale = 1.0f;
                // Aspect Fit the active video area inside the stream
                if (prefConfig.streamEnhanceRotationSync && !prefConfig.stretchVideo) {
                    boolean isPhonePortrait = parentHeight > parentWidth;
                    
                    // Infer host monitor aspect ratio from prefConfig
                    float baseAspect = (float) Math.max(prefConfig.width, prefConfig.height) / Math.min(prefConfig.width, prefConfig.height);
                    float activeAspect = isPhonePortrait ? (1.0f / baseAspect) : baseAspect;
                    float streamAspect = viewWidth / viewHeight;
                    
                    float activeWidth = viewWidth;
                    float activeHeight = viewHeight;
                    
                    // Determine if Sunshine padded the active video
                    if (streamAspect > activeAspect) {
                        activeHeight = viewHeight;
                        activeWidth = viewHeight * activeAspect;
                    } else {
                        activeWidth = viewWidth;
                        activeHeight = viewWidth / activeAspect;
                    }
                    
                    float scaleX = parentWidth / activeWidth;
                    float scaleY = parentHeight / activeHeight;
                    scale = Math.min(scaleX, scaleY); // Fit narrowest side
                }
                
                streamView.setScaleX(scale);
                streamView.setScaleY(scale);
            }
        });
    }

    private void syncStreamRotation(final int angle) {
        updateStreamViewScale();
        if (conn == null || angle == lastSyncedStreamRotation) {
            return;
        }
        conn.rotateDisplay(angle, new NvConnection.DisplayRotationCallback() {
            @Override
            public void onComplete(boolean success, String error) {
                if (success) {
                    lastSyncedStreamRotation = angle;
                } else if (error != null) {
                    LimeLog.warning("Stream rotation sync failed: " + error);
                }
            }
        });
    }

    private void startScreenshotPrecache() {
        if (screenshotPrecacheRunnable == null) {
            return;
        }

        disconnectHandler.removeCallbacks(screenshotPrecacheRunnable);
        disconnectHandler.postDelayed(screenshotPrecacheRunnable, SCREENSHOT_PRECACHE_INITIAL_DELAY_MS);
    }

    private void stopScreenshotPrecache() {
        if (screenshotPrecacheRunnable != null) {
            disconnectHandler.removeCallbacks(screenshotPrecacheRunnable);
        }
    }

    private void cacheCurrentFrameForComputer() {
        String uuid = getIntent().getStringExtra(EXTRA_PC_UUID);
        if (uuid == null || uuid.isEmpty() || streamView == null) {
            return;
        }

        new ComputerScreenshotCache(this).captureFromSurface(uuid, streamView);
    }

    private void captureLastFrameForComputer() {
        if (screenshotCaptureRequested) {
            return;
        }

        String uuid = getIntent().getStringExtra(EXTRA_PC_UUID);
        if (uuid == null || uuid.isEmpty() || streamView == null) {
            LimeLog.warning("Skipping final computer screenshot capture: missing UUID or stream view");
            return;
        }

        if (new ComputerScreenshotCache(this).captureFromSurfaceBlocking(uuid, streamView, 500)) {
            screenshotCaptureRequested = true;
        }
    }

    @Override
    public void stageFailed(final String stage, final int portFlags, final int errorCode) {
        if (isSwitchingDisplay) {
            Log.i("MoonReconnect", "[Game] stageFailed ignored during display switching");
            return;
        }

        // Port flags identify transport stages. Retry the exact address selected for this
        // activity before running the generic Internet port test or showing an error.
        if (portFlags != 0 && errorCode != -1 &&
                requestAutomaticReconnect("stage " + stage + " failed (error " + errorCode + ")")) {
            String dropped = takePendingConnectionMessage();
            if (dropped != null) {
                LimeLog.info("Reconnect: retrying, so not showing: " + dropped);
            }
            return;
        }

        // No retry: the error message is shown now, ahead of the failure dialog.
        connectionMessageHandler.removeCallbacks(showPendingConnectionMessage);
        connectionMessageHandler.post(showPendingConnectionMessage);

        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portTestResult = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                openingStream = false;
                
                // Let the display go to sleep now
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Stop processing controller input
                releaseControllerHandler();

                // Ungrab input
                setInputGrabState(false);
                
                // Reset connecting flag
                connecting = false;
                
                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe("Stage failed: " + stage + " " + errorCode);
                    stopConnection();

                    // 连接失败，隐藏遮罩层以便显示错误对话框
                    connectionOverlay.hideNow();
                    
                    if (errorCode == -1 || (stage != null && stage.contains("video"))) {
                         // Decoder init failed
                         AppToast.makeText(Game.this, getResources().getText(R.string.video_decoder_init_failed), AppToast.LENGTH_LONG).show();
                    }

                    String dialogText = getResources().getString(R.string.conn_error_msg) + " " + stage +" (error "+errorCode+")";

                    if (portFlags != 0) {
                        dialogText += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                                MoonBridge.stringifyPortFlags(portFlags, "\n");
                    }

                    if (portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0)  {
                        dialogText += "\n\n" + getResources().getString(R.string.nettest_text_blocked);
                    }

                    Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_error_title), dialogText, true);
                }
            }
        });
    }

    @Override
    public void connectionTerminated(final int errorCode) {
        if (isSwitchingDisplay) {
            Log.i("MoonReconnect", "[Game] connectionTerminated ignored during display switching");
            return;
        }

        com.limelight.heokami.easytier.EasyTierHosts.logTermination(easyTierStreamAddress, errorCode);

        if (isAutomaticReconnectEligibleTermination(errorCode) &&
                requestAutomaticReconnect("connection terminated (error " + errorCode + ")")) {
            return;
        }

        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portFlags = MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode);
        final int portTestResult = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER,443, portFlags);

        LimeLog.info("Connection terminated " + errorCode + ", no automatic reconnect (background suspended="
                + isBackgroundSuspended + ")");
        Log.i("MoonReconnect", "[Game] connectionTerminated: errorCode=" + errorCode + ", isBackgroundSuspended=" + isBackgroundSuspended + ", backgroundReconnectEnabled=" + prefConfig.backgroundReconnectEnabled);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Let the display go to sleep now
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Stop processing controller input
                releaseControllerHandler();

                // Ungrab input
                setInputGrabState(false);

                // Reset connecting flag
                connecting = false;

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe("Connection terminated: " + errorCode);
                    stopConnection();

                    // Display the error dialog if it was an unexpected termination.
                    // Otherwise, just finish the activity immediately.
                    if (errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
                        // 连接非正常终止，隐藏遮罩层以便显示错误对话框
                        connectionOverlay.hideNow();

                        String message;

                        if (portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0) {
                            // If we got a blocked result, that supersedes any other error message
                            message = getResources().getString(R.string.nettest_text_blocked);
                        }
                        else {
                            switch (errorCode) {
                                case MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC:
                                    message = getResources().getString(R.string.no_video_received_error);
                                    break;

                                case MoonBridge.ML_ERROR_NO_VIDEO_FRAME:
                                    message = getResources().getString(R.string.no_frame_received_error);
                                    break;

                                case MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION:
                                case MoonBridge.ML_ERROR_PROTECTED_CONTENT:
                                    message = getResources().getString(R.string.early_termination_error);
                                    break;

                                case MoonBridge.ML_ERROR_FRAME_CONVERSION:
                                    message = getResources().getString(R.string.frame_conversion_error);
                                    break;

                                default:
                                    String errorCodeString;
                                    // We'll assume large errors are hex values
                                    if (Math.abs(errorCode) > 1000) {
                                        errorCodeString = Integer.toHexString(errorCode);
                                    }
                                    else {
                                        errorCodeString = Integer.toString(errorCode);
                                    }
                                    message = getResources().getString(R.string.conn_terminated_msg) + "\n\n" +
                                            getResources().getString(R.string.error_code_prefix) + " " + errorCodeString;
                                    break;
                            }
                        }

                        if (portFlags != 0) {
                            message += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                                    MoonBridge.stringifyPortFlags(portFlags, "\n");
                        }

                        Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_terminated_title),
                                message, true);
                    }
                    else {
                        // 如果是后台挂起且启用了后台重连，则不结束Activity，等待重连
                        if (isBackgroundSuspended && prefConfig.backgroundReconnectEnabled) {
                            Log.i("MoonReconnect", "[Game] connectionTerminated: graceful termination during background suspension, waiting for reconnect");
                            // 不调用finish()，保持Activity活动
                        } else {
                            finish();
                        }
                    }
                }
            }
        });
    }

    @Override
    public void connectionStatusUpdate(final int connectionStatus) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (prefConfig.disableWarnings) {
                    return;
                }

                if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
                    // With automatic bitrate there is nothing left for the user to reduce.
                    if (prefConfig.bitrate > 5000 && !com.limelight.heokami.bitrate.AutoBitrate.isActive()) {
                        notificationOverlayView.setText(getResources().getString(R.string.slow_connection_msg));
                    }
                    else {
                        notificationOverlayView.setText(getResources().getString(R.string.poor_connection_msg));
                    }

                    requestedNotificationOverlayVisibility = View.VISIBLE;
                }
                else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
                    requestedNotificationOverlayVisibility = View.GONE;
                }

                if (!isHidingOverlays) {
                    notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);
                }
            }
        });
    }

    /** Any thread. */
    public void showAutoBitrateUnsupported() {
        runOnUiThread(() -> {
            if (!isFinishing()) {
                AppToast.makeText(this, R.string.auto_bitrate_unsupported, AppToast.LENGTH_LONG).show();
            }
        });
    }

    /** Opens the cover with the first picture, or after a while when the host sends none. */
    private void revealStreamOnFirstFrame() {
        final MediaCodecDecoderRenderer renderer = decoderRenderer;
        final Runnable reveal = () -> {
            if (connected && renderer == decoderRenderer && !isBackgroundSuspended && !activityStopped) {
                connectionOverlay.reveal();
            }
        };
        renderer.runOnFirstFrame(() -> runOnUiThread(reveal));
        disconnectHandler.postDelayed(reveal, FIRST_FRAME_WAIT_MS);
    }

    @Override
    public void connectionStarted() {
        // streamResumeInProgress = false; // Removed: obsolete and undefined
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // The activity may have been closed before this ran. Leave the connection marked
                // as open so stopConnection() still ends it, and start nothing else.
                if (isFinishing() || isDestroyed()) {
                    connected = true;
                    connecting = false;
                    return;
                }

                synchronized (automaticReconnectLock) {
                    automaticReconnectPending = false;
                    automaticReconnectRunnable = null;
                    hasEstablishedStream = true;
                }
                displayedFailureDialog = false;
                scheduleAutomaticReconnectAttemptReset();
                startKeepAliveServiceIfEnabled();
                foundationMicrophone.onConnected();

                openingStream = false;

                // The cover opens on the first decoded frame, not before: no flash of black.
                connectionOverlay.showStage(com.limelight.heokami.connection.ConnectionStage.PICTURE);
                revealStreamOnFirstFrame();

                connected = true;
                connecting = false;
                com.limelight.heokami.screen2.SecondScreenPanel.onMainStream(true);
                updatePipAutoEnter();
                startScreenshotPrecache();
                if (activityStopped) {
                    enterBackgroundPlayback();
                }
                setupStreamRotationSync();
                startIdleDisconnectMonitor();
                if (conn != null && !touchTestMode) {
                    com.limelight.heokami.bitrate.AutoBitrate.onConnected(conn, prefConfig.autoBitrate,
                            Game.this::showAutoBitrateUnsupported);
                }

                // Hide the mouse cursor now after a short delay.
                // Doing it before dismissing the spinner seems to be undone
                // when the spinner gets displayed. On Android Q, even now
                // is too early to capture. We will delay a second to allow
                // the spinner to dismiss before capturing.
                Handler h = new Handler();
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        setInputGrabState(true);
                    }
                }, 500);

                // Keep the display on
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Update GameManager state to indicate we're in game
                UiHelper.notifyStreamConnected(Game.this);

                hideSystemUi(1000);
            }
        });

        // Report this shortcut being used (off the main thread to prevent ANRs)
        startClipboardSyncIfEnabled();
        startDisplayScaleAutoApply();

        ComputerDetails computer = new ComputerDetails();
        computer.name = pcName;
        computer.uuid = Game.this.getIntent().getStringExtra(EXTRA_PC_UUID);
        ShortcutHelper shortcutHelper = new ShortcutHelper(this);
        shortcutHelper.reportComputerShortcutUsed(computer);
        if (appName != null) {
            // This may be null if launched from the "Resume Session" PC context menu item
            shortcutHelper.reportGameLaunched(computer, app);
        }
    }

    // A connection error message waits here briefly: when stageFailed() follows and an automatic
    // reconnect takes over, it is dropped instead of reporting a failure the retry may fix.
    private final Object pendingConnectionMessageLock = new Object();
    private String pendingConnectionMessage;
    private final Handler connectionMessageHandler = new Handler(Looper.getMainLooper());
    private final Runnable showPendingConnectionMessage = new Runnable() {
        @Override
        public void run() {
            String message = takePendingConnectionMessage();
            if (message != null) {
                AppToast.makeText(Game.this, message, AppToast.LENGTH_LONG).show();
            }
        }
    };

    private String takePendingConnectionMessage() {
        synchronized (pendingConnectionMessageLock) {
            String message = pendingConnectionMessage;
            pendingConnectionMessage = null;
            return message;
        }
    }

    @Override
    public void displayMessage(final String message) {
        synchronized (pendingConnectionMessageLock) {
            if (pendingConnectionMessage != null) {
                // An earlier message is still waiting: show it now, keep the new one waiting.
                final String earlier = pendingConnectionMessage;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        AppToast.makeText(Game.this, earlier, AppToast.LENGTH_LONG).show();
                    }
                });
            }
            pendingConnectionMessage = message;
        }
        connectionMessageHandler.removeCallbacks(showPendingConnectionMessage);
        connectionMessageHandler.postDelayed(showPendingConnectionMessage, PENDING_CONNECTION_MESSAGE_DELAY_MS);
    }

    @Override
    public void displayTransientMessage(final String message) {
        if (!prefConfig.disableWarnings) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    AppToast.makeText(Game.this, message, AppToast.LENGTH_LONG).show();
                }
            });
        }
    }

    @Override
    public void rumble(short controllerNumber, short lowFreqMotor, short highFreqMotor) {
        LimeLog.info(String.format((Locale)null, "Rumble on gamepad %d: %04x %04x", controllerNumber, lowFreqMotor, highFreqMotor));

        controllerHandler.handleRumble(controllerNumber, lowFreqMotor, highFreqMotor);
    }

    @Override
    public void rumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger) {
        LimeLog.info(String.format((Locale)null, "Rumble on gamepad triggers %d: %04x %04x", controllerNumber, leftTrigger, rightTrigger));

        controllerHandler.handleRumbleTriggers(controllerNumber, leftTrigger, rightTrigger);
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        LimeLog.info("Display HDR mode: " + (enabled ? "enabled" : "disabled"));
        decoderRenderer.setHdrMode(enabled, hdrMetadata);
    }

    @Override
    public void setMotionEventState(short controllerNumber, byte motionType, short reportRateHz) {
        controllerHandler.handleSetMotionEventState(controllerNumber, motionType, reportRateHz);
    }

    @Override
    public void setControllerLED(short controllerNumber, byte r, byte g, byte b) {
        controllerHandler.handleSetControllerLED(controllerNumber, r, g, b);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        Log.i("MoonReconnect", "[Game] surfaceChanged: holder=" + holder + ", format=" + format + ", width=" + width + ", height=" + height + ", surface valid=" + (holder != null && holder.getSurface() != null && holder.getSurface().isValid()));
        Log.i("MoonReconnect", "[Game] surfaceChanged: isBackgroundSuspended=" + isBackgroundSuspended + ", shouldReconnectOnForeground=" + shouldReconnectOnForeground + ", lastHost=" + lastHost);
        if (!surfaceCreated) {
            Log.w("MoonReconnect", "[Game] surfaceChanged called before surfaceCreated, ignoring safely.");
            return;
        }
        
        // 如果我们需要重新连接，在这里开始（防止某些设备只触发surfaceChanged）
        if (isBackgroundSuspended && shouldReconnectOnForeground && lastHost != null) {
            Log.i("MoonReconnect", "[Game] surfaceChanged: starting connection after background");
            startConnection(holder);
            isBackgroundSuspended = false;
            shouldReconnectOnForeground = false;
            backgroundStartTime = 0;
            return;
        }
        
        if (touchTestMode) {
            if (!attemptedConnection) {
                attemptedConnection = true;
                startTouchTestSession();
            }
            return;
        }

        if (!attemptedConnection && !isBackgroundSuspended) {
            attemptedConnection = true;

            // Update GameManager state to indicate we're "loading" while connecting
            UiHelper.notifyStreamConnecting(Game.this);

            decoderRenderer.setRenderTarget(holder);
            audioRenderer = new AndroidAudioRenderer(Game.this, prefConfig.enableAudioFx, prefConfig.audioBufferMode);
            audioRenderer.setVolumeGainPercent(getStreamAudioGainPercent());
            foundationMicrophone.prepare(prefConfig.foundationMicrophone);
        com.limelight.nvstream.jni.MoonBridge.setDs5OutputOffered(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S);
            conn.start(audioRenderer, decoderRenderer, Game.this);
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        Log.i("MoonReconnect", "[Game] surfaceCreated: holder=" + holder + ", surface valid=" + (holder != null && holder.getSurface() != null && holder.getSurface().isValid()));
        Log.i("MoonReconnect", "[Game] surfaceCreated: isBackgroundSuspended=" + isBackgroundSuspended + ", shouldReconnectOnForeground=" + shouldReconnectOnForeground + ", lastHost=" + lastHost);
        float desiredFrameRate;
        surfaceCreated = true;

        // Android will pick the lowest matching refresh rate for a given frame rate value, so we want
        // to report the true FPS value if refresh rate reduction is enabled. We also report the true
        // FPS value if there's no suitable matching refresh rate. In that case, Android could try to
        // select a lower refresh rate that avoids uneven pull-down (ex: 30 Hz for a 60 FPS stream on
        // a display that maxes out at 50 Hz).
        if (mayReduceRefreshRate() || desiredRefreshRate < prefConfig.fps) {
            desiredFrameRate = prefConfig.fps;
        }
        else {
            // Otherwise, we will pretend that our frame rate matches the refresh rate we picked in
            // prepareDisplayForRendering(). This will usually be the highest refresh rate that our
            // frame rate evenly divides into, which ensures the lowest possible display latency.
            desiredFrameRate = desiredRefreshRate;
        }

        // Tell the OS about our frame rate to allow it to adapt the display refresh rate appropriately
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // We want to change frame rate even if it's not seamless, since prepareDisplayForRendering()
            // will not set the display mode on S+ if it only differs by the refresh rate. It depends
            // on us to trigger the frame rate switch here.
            holder.getSurface().setFrameRate(desiredFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ALWAYS);
        }
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            holder.getSurface().setFrameRate(desiredFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
        }

        // Disable producer throttling on the underlying surface for reduced latency (upstream 6d4c64a5).
        // Called via reflection because Surface.setProducerThrottlingEnabled() needs a newer compileSdk.
        if (Build.VERSION.SDK_INT >= 37) {
            try {
                Surface.class.getMethod("setProducerThrottlingEnabled", boolean.class)
                        .invoke(holder.getSurface(), false);
            } catch (Exception e) {
                LimeLog.warning("Unable to disable producer throttling: " + e);
            }
        }

        if (decoderParkedOffscreen) {
            // Back from background playback: the decoder kept running offscreen, render to the window again.
            Log.i("MoonReconnect", "[Game] surfaceCreated: decoder back from offscreen");
            decoderParkedOffscreen = false;
            decoderRenderer.setRenderTarget(holder);
            com.limelight.heokami.easytier.EasyTierHosts.onConnectionResumed();
        }

        if (runDeferredReconnect(holder)) {
            return;
        }

        // 如果我们需要重新连接，在这里开始
        if (isBackgroundSuspended && shouldReconnectOnForeground && lastHost != null) {
            Log.i("MoonReconnect", "[Game] surfaceCreated: starting connection after background");
            startConnection(holder);
            isBackgroundSuspended = false;
            shouldReconnectOnForeground = false;
            backgroundStartTime = 0;
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        Log.i("MoonReconnect", "[Game] surfaceDestroyed");
        if (!surfaceCreated) {
            Log.w("MoonReconnect", "[Game] surfaceDestroyed called before surfaceCreated, ignoring safely.");
            return;
        }

        if (attemptedConnection && connected && !isFinishing() && !isBackgroundSuspended
                && canKeepAliveInBackground() && decoderRenderer.detachToOffscreen()) {
            // Background playback: the stream keeps running without a window.
            Log.i("MoonReconnect", "[Game] surfaceDestroyed: decoder parked offscreen, stream stays connected");
            disconnectHandler.removeCallbacks(delayedSuspendRunnable);
            decoderParkedOffscreen = true;
            // No picture is shown while parked: a gap in frames is not a freeze.
            com.limelight.heokami.easytier.EasyTierHosts.onConnectionPaused();
            return;
        }

        if (attemptedConnection) {
            // Let the decoder know immediately that the surface is gone
            decoderRenderer.prepareForStop();

            // 如果 Activity 正在关闭，或者我们没有处于后台挂起状态（且没有计划挂起），则停止连接
            // 但是，如果 surface 销毁是因为切换到后台（非 finish），我们需要确保连接进入挂起状态而不是直接终止
            // 这样 onResume 才能通过重连机制恢复画面
            if (isFinishing()) {
                if (connected) {
                    stopConnection();
                }
            } else if (connected && !isBackgroundSuspended && !touchTestMode) {
                // (Touch test: no host to suspend or reconnect to; it would come back to a
                // "Starting connection" that never ends.)
                // Surface 被销毁但 Activity 仍在运行（例如快速切换后台），这通常意味着我们必须重建解码器
                // 此时应该强制进入挂起状态，以便 onResume 触发完整的重连流程
                Log.i("MoonReconnect", "[Game] surfaceDestroyed: forcing suspendConnection");
                
                // 如果有 pending 的延迟任务，取消它，直接执行
                disconnectHandler.removeCallbacks(delayedSuspendRunnable);
                suspendConnection();
            }
        }
    }

    @Override
    public void mouseMove(int deltaX, int deltaY) {
        conn.sendMouseMove((short) deltaX, (short) deltaY);
    }

    @Override
    public void mouseButtonEvent(int buttonId, boolean down) {
        byte buttonIndex;

        switch (buttonId)
        {
        case EvdevListener.BUTTON_LEFT:
            buttonIndex = MouseButtonPacket.BUTTON_LEFT;
            break;
        case EvdevListener.BUTTON_MIDDLE:
            buttonIndex = MouseButtonPacket.BUTTON_MIDDLE;
            break;
        case EvdevListener.BUTTON_RIGHT:
            buttonIndex = MouseButtonPacket.BUTTON_RIGHT;
            break;
        case EvdevListener.BUTTON_X1:
            buttonIndex = MouseButtonPacket.BUTTON_X1;
            break;
        case EvdevListener.BUTTON_X2:
            buttonIndex = MouseButtonPacket.BUTTON_X2;
            break;
        default:
            LimeLog.warning("Unhandled button: "+buttonId);
            return;
        }

        if (down) {
            conn.sendMouseButtonDown(buttonIndex);
        }
        else {
            conn.sendMouseButtonUp(buttonIndex);
        }
    }

    @Override
    public void mouseVScroll(byte amount) {
        conn.sendMouseScroll(amount);
    }

    @Override
    public void mouseHScroll(byte amount) {
        conn.sendMouseHScroll(amount);
    }

    @Override
    public void keyboardEvent(boolean buttonDown, short keyCode) {
        short keyMap = keyboardTranslator.translate(keyCode, -1);
        if (keyMap != 0) {
            // handleSpecialKeys() takes the Android keycode
            if (handleSpecialKeys(keyCode, buttonDown)) {
                return;
            }

            if (buttonDown) {
                conn.sendKeyboardInput(keyMap, KeyboardPacket.KEY_DOWN, getModifierState(keyCode), (byte)0);
            }
            else {
                conn.sendKeyboardInput(keyMap, KeyboardPacket.KEY_UP, getModifierState(keyCode), (byte)0);
            }
        }
    }

    @Override
    public void onSystemUiVisibilityChange(int visibility) {
        // Don't do anything if we're not connected
        if (!connected) {
            return;
        }

        // This flag is set for all devices
        if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
            hideSystemUi(2000);
        }
        else if ((visibility & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
            hideSystemUi(2000);
        }
    }

    @Override
    public void onPerfUpdate(final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                lastPerfText = text;
                showPerfText();
            }
        });
    }

    // The overlay text as rendered (once a second); "@mic" in it is filled in live.
    private String lastPerfText = null;
    private final Runnable perfMicUpdate = this::showPerfText;

    private void showPerfText() {
        if (performanceOverlayView == null || lastPerfText == null) {
            return;
        }
        CharSequence text = com.limelight.heokami.mic.MicLevelText.fill(this, lastPerfText, foundationMicrophone);
        text = com.limelight.heokami.perf.PerfIcons.apply(this, text, performanceOverlayView.getTextSize(),
                performanceOverlayView.getCurrentTextColor(), foundationMicrophone);
        performanceOverlayView.setText(text);
    }

    @Override
    public void onVideoSizeChanged(final int width, final int height) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (streamView == null || width <= 0 || height <= 0) {
                    return;
                }

                if (prefConfig != null && prefConfig.stretchVideo) {
                    streamView.getHolder().setFixedSize(width, height);
                }
                else {
                    streamView.setDesiredAspectRatio((double) width / (double) height);
                }
                streamView.requestLayout();
                updateStreamViewScale();

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode()) {
                    setPictureInPictureParams(new PictureInPictureParams.Builder()
                            .setAspectRatio(new Rational(width, height))
                            .build());
                }
            }
        });
    }

    @Override
    public void onUsbPermissionPromptStarting() {
        // Disable PiP auto-enter while the USB permission prompt is on-screen. This prevents
        // us from entering PiP while the user is interacting with the OS permission dialog.
        suppressPipRefCount++;
        updatePipAutoEnter();
    }

    @Override
    public void onUsbPermissionPromptCompleted() {
        suppressPipRefCount--;
        updatePipAutoEnter();
    }

    @Override
    public boolean onKey(View view, int keyCode, KeyEvent keyEvent) {
        switch (keyEvent.getAction()) {
            case KeyEvent.ACTION_DOWN:
                return handleKeyDown(keyEvent);
            case KeyEvent.ACTION_UP:
                return handleKeyUp(keyEvent);
            case KeyEvent.ACTION_MULTIPLE:
                return handleKeyMultiple(keyEvent);
            default:
                return false;
        }
    }

    public GameGridLines getGameGridLines(){
        return gameGridLines;
    }

    public PreferenceConfiguration getPrefConfig(){
        return prefConfig;
    }

    private String getStreamAudioGainPrefKey() {
        String uuid = getIntent() != null ? getIntent().getStringExtra(EXTRA_PC_UUID) : null;
        if (uuid == null || uuid.trim().isEmpty()) {
            return PREF_STREAM_AUDIO_GAIN_GLOBAL;
        }
        return PREF_STREAM_AUDIO_GAIN_PREFIX + uuid;
    }

    public int getStreamAudioGainPercent() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        int gain = prefs.getInt(getStreamAudioGainPrefKey(), STREAM_AUDIO_GAIN_DEFAULT_PERCENT);
        return Math.max(STREAM_AUDIO_GAIN_MIN_PERCENT, Math.min(STREAM_AUDIO_GAIN_MAX_PERCENT, gain));
    }

    public void setStreamAudioGainPercent(int gainPercent) {
        int clampedGain = Math.max(STREAM_AUDIO_GAIN_MIN_PERCENT, Math.min(STREAM_AUDIO_GAIN_MAX_PERCENT, gainPercent));
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putInt(getStreamAudioGainPrefKey(), clampedGain)
                .apply();
        if (audioRenderer != null) {
            audioRenderer.setVolumeGainPercent(clampedGain);
        }
    }

    public String getStreamAudioGainLabel() {
        return getStreamAudioGainPercent() + "%";
    }

    public int getTouchpadSensitivityPercent() {
        if (prefConfig == null) {
            prefConfig = PreferenceConfiguration.readPreferences(this);
        }
        return Math.max(10, Math.min(300, prefConfig.defaultTouchpadSensitivity));
    }

    public void setTouchpadSensitivityPercent(int sensitivityPercent) {
        int clampedSensitivity = Math.max(10, Math.min(300, sensitivityPercent));
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putInt(PreferenceConfiguration.DEFAULT_TOUCHPAD_SENSITIVITY_PREF_STRING, clampedSensitivity)
                .apply();
        if (prefConfig != null) {
            prefConfig.defaultTouchpadSensitivity = clampedSensitivity;
        }
        for (TouchContext touchContext : touchContextMap) {
            if (touchContext instanceof RelativeTouchContext) {
                ((RelativeTouchContext) touchContext).setSensitivityPercent(clampedSensitivity);
            }
        }
    }

    public String getTouchpadSensitivityLabel() {
        return getTouchpadSensitivityPercent() + "%";
    }

    // ---- GameMenuHost: the real stream is the menu's host

    @Override
    public Activity menuActivity() {
        return this;
    }

    @Override
    public Game getStreamGame() {
        return this;
    }

    @Override
    public boolean isMenuDemo() {
        return false;
    }

    @Override
    public NvConnection getMenuConnection() {
        return conn;
    }

    /** Rebuilds the on-screen keyboard from the (just switched) active layout, if it is in use. */
    public void reloadVirtualKeyboardLayout() {
        if (virtualKeyboard != null && prefConfig != null && prefConfig.onscreenKeyboard) {
            virtualKeyboard.refreshLayout();
        }
    }

    /** Which computer/app this stream is for, so layouts can be bound to them from the menu. */
    public KeyboardLayoutContext createKeyboardLayoutContext() {
        return new KeyboardLayoutContext(
                getIntent().getStringExtra(EXTRA_PC_UUID),
                pcName,
                app != null && !touchTestMode ? app.getAppId() : StreamConfiguration.INVALID_APP_ID,
                appName,
                this::reloadVirtualKeyboardLayout);
    }

    public VirtualKeyboard getVirtualKeyboard(){
        // 懒加载：确保悬浮键盘/全屏键盘在未开启“虚拟键盘”开关时也能使用
        if (virtualKeyboard == null) {
            streamView = this.findViewById(R.id.surfaceView);
            if (streamView != null) {
                virtualKeyboard = new VirtualKeyboard(
                        controllerHandler,
                        conn,
                        (FrameLayout) streamView.getParent(),
                        this
                );
                // 保证未开启“虚拟键盘”时不显示覆盖层控件
                virtualKeyboard.hide();
            }
        }
        return virtualKeyboard;
    }

    public boolean handleVirtualKeyboardPassthroughTouch(int action, int eventX, int eventY, long eventTime) {
        if (streamView == null || touchContextMap[0] == null) {
            return false;
        }

        eventX = (int)(eventX - streamView.getX());
        eventY = (int)(eventY - streamView.getY());
        eventX = Math.min(Math.max(eventX, 0), streamView.getWidth());
        eventY = Math.min(Math.max(eventY, 0), streamView.getHeight());

        TouchContext touchContext = touchContextMap[0];
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                touchContext.setPointerCount(1);
                return touchContext.touchDownEvent(eventX, eventY, eventTime, true);
            case MotionEvent.ACTION_MOVE:
                return touchContext.touchMoveEvent(eventX, eventY, eventTime);
            case MotionEvent.ACTION_UP:
                touchContext.touchUpEvent(eventX, eventY, eventTime);
                touchContext.setPointerCount(0);
                return true;
            case MotionEvent.ACTION_CANCEL:
                touchContext.cancelTouch();
                touchContext.setPointerCount(0);
                return true;
            default:
                return false;
        }
    }

    private void destroyVirtualKeyboardInstance() {
        if (virtualKeyboard != null) {
            virtualKeyboard.destroy();
            virtualKeyboard = null;
        }
    }

    /** What this device can do in HDR, once decoderRenderer has chosen its decoders. */
    private HdrFormat.Device getHdrDevice() {
        return new HdrFormat.Device(
                HdrSupport.displayTypes(getWindowManager().getDefaultDisplay()),
                decoderRenderer.isHevcMain10Hdr10Supported(),
                decoderRenderer.isAv1Main10Supported(),
                decoderRenderer.isHdr10PlusSupported(),
                HdrSupport.findDolbyVisionDecoder(prefConfig.width, prefConfig.height, prefConfig.fps, false) != null,
                HdrSupport.findDolbyVisionDecoder(prefConfig.width, prefConfig.height, prefConfig.fps, true) != null);
    }

    /**
     * Picks the HDR format from the setting and what the device can do, and tells the decoder. Null when
     * no format works, so the stream has to be SDR.
     */
    private HdrFormat prepareHdr(HdrFormat.Device device, boolean showWarnings) {
        HdrFormat chosen = HdrFormat.fromId(prefConfig.hdrFormat);
        HdrFormat format = HdrFormat.resolve(chosen, device);
        LimeLog.info("HDR format: setting=" + prefConfig.hdrFormat + " used=" + format + " " + device);
        if (format != null) {
            boolean hdr10Plus = (HdrFormat.capsFor(format, device) & HdrFormat.HDR10_PLUS.getCaps()) != 0;
            decoderRenderer.setHdrFormat(format, hdr10Plus);
            if (showWarnings && chosen != null && chosen != format) {
                AppToast.makeText(this, getString(R.string.hdr_format_replaced, chosen.getFullName(),
                        format.getFullName()), AppToast.LENGTH_LONG).show();
            }
        }
        return format;
    }

    private void addHdrSettings(StreamConfiguration.Builder builder, HdrFormat format, HdrFormat.Device device) {
        builder.setDynamicHdr(HdrFormat.capsFor(format, device), format.getPreference(), format.isHlg() ? 1 : 0);
        builder.setHdrBrightnessQuery(HdrSupport.brightnessQuery(getWindowManager().getDefaultDisplay()));
    }

    private boolean shouldStreamHdr(boolean appSupportsHdr, boolean showWarnings) {
        if (!prefConfig.enableHdr || !appSupportsHdr) {
            return false;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            if (showWarnings) {
                AppToast.makeText(this, R.string.hdr_needs_android_7, AppToast.LENGTH_LONG).show();
            }
            return false;
        }

        Display display = getWindowManager().getDefaultDisplay();
        for (HdrFormat format : HdrFormat.values()) {
            if (format.shownBy(HdrSupport.displayTypes(display))) {
                return true;
            }
        }

        if (showWarnings) {
            AppToast.makeText(this, R.string.hdr_no_display, AppToast.LENGTH_LONG).show();
        }
        return false;
    }

    public void toggleVirtualController() {
        if (virtualController == null) {
            streamView = this.findViewById(R.id.surfaceView);
            virtualController = new VirtualController(controllerHandler,
                    controlsOverlayContainer,
                    this);
            virtualController.refreshLayout();
        }
//        AppToast.makeText(this, String.valueOf(virtualControllerShow), AppToast.LENGTH_SHORT).show();
        if (!prefConfig.onscreenController) {
            virtualController.show();
            prefConfig.onscreenController = true;
        }else{
            virtualController.hide();
            prefConfig.onscreenController = false;
        }

        // Save the preference
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.edit().putBoolean("checkbox_show_onscreen_controls", prefConfig.onscreenController).apply();
    }

    public void toggleVirtualKeyboard() {
        if (virtualKeyboard == null) {
            streamView = this.findViewById(R.id.surfaceView);
            virtualKeyboard = new VirtualKeyboard(
                    controllerHandler,
                    conn,
                    controlsOverlayContainer,
                    this
            );
            virtualKeyboard.refreshLayout();
            // 保存一次最初的记录
            virtualKeyboard.addHistory();
        }

        if (!prefConfig.onscreenKeyboard) {
            virtualKeyboard.show();
            prefConfig.onscreenKeyboard = true;
        }else{
            closeEditMenuIfShowing();
            virtualKeyboard.hide();
            virtualKeyboard.clearHistory();
            prefConfig.onscreenKeyboard = false;
        }

        // Save the preference
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.edit().putBoolean("checkbox_show_onscreen_keyboard", prefConfig.onscreenKeyboard).apply();
    }

    /**
     * 切换悬浮键盘显示/隐藏
     */
    public void toggleFloatingKeyboard() {
        if (FloatingVirtualKeyboardFragment.isShowing(this)) {
            FloatingVirtualKeyboardFragment.dismiss(this);
            postNotification(getResources().getString(R.string.floating_keyboard_hidden), 2000);
        } else {
            FloatingVirtualKeyboardFragment.show(this);
            postNotification(getResources().getString(R.string.floating_keyboard_shown), 2000);
        }
    }

    /**
     * 切换触摸板开关（屏蔽非虚拟键盘的触摸输入）
     */
    public void toggleTouchpad() {
        disableNonKeyboardTouch = !disableNonKeyboardTouch;
        if (disableNonKeyboardTouch) {
            postNotification(getResources().getString(R.string.touchpad_disabled), 2000);
        } else {
            postNotification(getResources().getString(R.string.touchpad_enabled), 2000);
        }
    }

    /**
     * 根据data值设置触摸板开关
     * @param mode 1=开启屏蔽,2=关闭屏蔽,其他值=切换
     */
    public void setTouchpadBlock(int mode) {
        if (mode == 1) {
            disableNonKeyboardTouch = true;
            postNotification(getResources().getString(R.string.touchpad_disabled), 2000);
        } else if (mode == 2) {
            disableNonKeyboardTouch = false;
            postNotification(getResources().getString(R.string.touchpad_enabled), 2000);
        } else {
            toggleTouchpad(); // 默认切换
        }
    }

    // 通知显示
    public void postNotification(String text, int duration){
        if (notificationOverlayView == null) {
            return;
        }
        notificationOverlayView.setText(text);
        notificationOverlayView.setVisibility(View.VISIBLE);

        new Handler().postDelayed(() -> {
            if (notificationOverlayView.getText().toString().equals(text)){
                notificationOverlayView.setVisibility(View.GONE);
            }
        },duration);
    }

    /**
     * 切换性能叠加层显示/隐藏
     * 优先使用精简版；两者都关闭时隐藏
     */
    public void togglePerfOverlay() {
        // 切换精简版与关闭状态：如果都关闭 → 开启精简版；若任一开启 → 全部关闭
        boolean anyEnabled = prefConfig.enablePerfOverlay || prefConfig.enableSimplifyPerfOverlay;
        if (anyEnabled) {
            prefConfig.enablePerfOverlay = false;
            prefConfig.enableSimplifyPerfOverlay = false;
            if (performanceOverlayView != null) {
                performanceOverlayView.setVisibility(View.GONE);
            }
            if (decoderRenderer != null) {
                decoderRenderer.setPerfOverlayFlags(false, false);
            }
        } else {
            prefConfig.enablePerfOverlay = false;
            prefConfig.enableSimplifyPerfOverlay = true;
            if (performanceOverlayView != null) {
                performanceOverlayView.setVisibility(View.VISIBLE);
                if (prefConfig.enableSimplifyPerfOverlay) {
                    FrameLayout.LayoutParams performanceOverlayViewParams = (FrameLayout.LayoutParams) performanceOverlayView.getLayoutParams();
                    useSimplifyPerfOverlay(performanceOverlayViewParams);
                }
            }
            if (decoderRenderer != null) {
                decoderRenderer.setPerfOverlayFlags(false, true);
            }
        }

        // 持久化首选项
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.edit()
                .putBoolean("checkbox_enable_perf_overlay", prefConfig.enablePerfOverlay)
                .putBoolean("checkbox_enable_simplify_perf_overlay", prefConfig.enableSimplifyPerfOverlay)
                .apply();
    }

    // 2024-11-27 23:48:26 添加触摸模式切换
    private int temporaryTouchMode = -1; // -1: no temp setting, 0: multi-touch, 1: trackpad, 2: mouse

    public void toggleTouchscreenMode() {
        int currentMode = 2; // Default to mouse mode (multiTouchScreen=false, touchscreenTrackpad=false)
        if (!prefConfig.touchscreenTrackpad && prefConfig.multiTouchScreen) {
            currentMode = 0; // multi-touch
        } else if (!prefConfig.multiTouchScreen && prefConfig.touchscreenTrackpad) {
            currentMode = 1; // trackpad
        }

        int nextMode = (currentMode + 1) % 3;
        changeTouchMode(nextMode);
    }

    public int getCurrentTouchMode() {
        if (temporaryTouchMode != -1) {
            return temporaryTouchMode;
        }
        if (!prefConfig.touchscreenTrackpad && prefConfig.multiTouchScreen) {
            return 0;
        }
        if (!prefConfig.multiTouchScreen && prefConfig.touchscreenTrackpad) {
            return 1;
        }
        return 2;
    }

    public void changeTouchMode(int mode){
        this.temporaryTouchMode = mode; // Store the temporary choice

        switch (mode){
            case 0: // multi-touch
                prefConfig.multiTouchScreen = true;
                prefConfig.touchscreenTrackpad = false;
                postNotification(this.getResources().getString(R.string.game_switch_to_multi_touch_mode), 2000);
                break;
            case 1: // trackpad
                prefConfig.multiTouchScreen = false;
                prefConfig.touchscreenTrackpad = true;
                postNotification(this.getResources().getString(R.string.game_switch_to_touch_pad_mode), 2000);
                break;
            default: // case 2, mouse mode
                prefConfig.multiTouchScreen = false;
                prefConfig.touchscreenTrackpad = false;
                postNotification(this.getResources().getString(R.string.game_switch_to_mouse_mode), 2000);
                break;
        }

        for (int i = 0; i < touchContextMap.length; i++) {
            if (!prefConfig.touchscreenTrackpad) {
                touchContextMap[i] = new AbsoluteTouchContext(conn, i, streamView, prefConfig.absoluteLongPressRightClick);
            }
            else {
                touchContextMap[i] = new RelativeTouchContext(conn, i,
                        REFERENCE_HORIZ_RES, REFERENCE_VERT_RES,
                        streamView, prefConfig);
            }
        }

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.edit()
                .putBoolean("checkbox_multitouch_screen", prefConfig.multiTouchScreen)
                .putBoolean("checkbox_touchscreen_trackpad", prefConfig.touchscreenTrackpad)
                .apply();
    }

    public void showMenu() {
        showMenu(com.limelight.heokami.GameMenu.Side.RIGHT);
    }

    public void showMenu(com.limelight.heokami.GameMenu.Side side) {
        // The keyboard layout page is open over the stream: the menu would cover it.
        if (KeyboardLayoutOverlay.isShowing(this)) {
            return;
        }
        // A page or dialog over the stream (button settings, colour picker…) takes Back first.
        if (com.limelight.utils.OverlayManager.getInstance().handleBack(this)) {
            return;
        }

        // 修复：每次显示菜单时刷新prefConfig，确保设置项立即生效
        this.prefConfig = com.limelight.preferences.PreferenceConfiguration.readPreferences(this);

        // 如果存在临时触摸模式设置，则重新应用它
        if (temporaryTouchMode != -1 && conn != null && streamView != null) {
            changeTouchMode(temporaryTouchMode);
        }

        if (virtualKeyboard != null && virtualKeyboard.getControllerMode() == VirtualKeyboard.ControllerMode.NewSettingButtons) {
            // The edit toolbar holds the editor's actions; Back drops the selection, then leaves editing.
            virtualKeyboard.onEditBack();
        } else if (virtualKeyboard != null && virtualKeyboard.getControllerMode() != VirtualKeyboard.ControllerMode.Active){
            new com.limelight.heokami.EditMenu(this, virtualKeyboard);
        }else {
            new GameMenu(this, conn, side);
        }
    }

    public void onGameMenuShown() {
        updateSystemGestureExclusion(false);
    }

    public void onGameMenuHidden() {
        updateSystemGestureExclusion(true);
    }

    public void updateSystemGestureExclusion(boolean excludeEdges) {
        View exclusionView = getEdgeMenuGestureView();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || exclusionView == null) {
            return;
        }

        final int requestGeneration = ++systemGestureExclusionGeneration;
        if (!excludeEdges || !isEdgeGameMenuGestureEnabled()) {
            setEdgeMenuDebugText("gesture exclusion OFF");
            clearSystemGestureExclusionRects();
            return;
        }

        exclusionView.post(() -> {
            if (requestGeneration != systemGestureExclusionGeneration) {
                return;
            }

            int width = exclusionView.getWidth();
            int height = exclusionView.getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }

            int edgeWidth = EdgeSwipeDetector.systemGestureExclusionWidthPx(
                    dp(prefConfig != null ? prefConfig.edgeMenuHotZoneDp : EDGE_MENU_SYSTEM_GESTURE_EXCLUSION_WIDTH_DP),
                    dp(EDGE_MENU_SYSTEM_GESTURE_EXCLUSION_WIDTH_DP), width);
            java.util.ArrayList<Rect> exclusionRects = new java.util.ArrayList<>(2);
            exclusionRects.add(new Rect(0, 0, Math.min(edgeWidth, width), height));
            exclusionRects.add(new Rect(Math.max(0, width - edgeWidth), 0, width, height));
            exclusionView.setSystemGestureExclusionRects(exclusionRects);
            setEdgeMenuDebugText("gesture exclusion ON w=" + edgeWidth + " h=" + height);
        });
    }

    private void clearSystemGestureExclusionRects() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return;
        }

        systemGestureExclusionGeneration++;
        java.util.List<Rect> emptyRects = java.util.Collections.emptyList();
        View decorView = getWindow() != null ? getWindow().getDecorView() : null;
        if (decorView != null) {
            decorView.setSystemGestureExclusionRects(emptyRects);
        }
        if (backgroundTouchView != null && backgroundTouchView != decorView) {
            backgroundTouchView.setSystemGestureExclusionRects(emptyRects);
        }
    }

    @Override
    public void onBackPressed(){
        android.util.Log.d("GameMenu", "onBackPressed called, isMenuShowing: " + com.limelight.heokami.GameMenu.isMenuShowing());
        if (isConnectionInProgress()) {
            cancelConnectingFromUser();
            return;
        }

        // The keyboard layout page sits above every menu.
        if (KeyboardLayoutOverlay.onBackPressed(this)) {
            return;
        }
        if (com.limelight.utils.OverlayManager.getInstance().handleBack(this)) {
            return;
        }

        // 优先关闭编辑菜单
        if (com.limelight.heokami.EditMenu.isMenuShowing()) {
            android.app.Fragment menuFragment = getFragmentManager().findFragmentByTag("EditMenu");
            if (menuFragment != null && menuFragment instanceof com.limelight.heokami.EditMenuFragment) {
                ((com.limelight.heokami.EditMenuFragment) menuFragment).hideMenuWithAnimation();
                return;
            }
            com.limelight.heokami.EditMenu.setMenuShowing(false);
        }
        // 检查游戏菜单是否已经显示
        if (com.limelight.heokami.GameMenu.isMenuShowing()) {
            // 如果菜单已经显示，则关闭菜单
            // 查找并移除菜单Fragment
            android.app.Fragment menuFragment = getFragmentManager().findFragmentByTag("GameMenu");
            android.util.Log.d("GameMenu", "Menu fragment found: " + (menuFragment != null));
            if (menuFragment != null && menuFragment instanceof com.limelight.heokami.GameMenuFragment) {
                ((com.limelight.heokami.GameMenuFragment) menuFragment).hideMenuWithAnimation();
                return;
            }
            com.limelight.heokami.GameMenu.setMenuShowing(false);
            updateSystemGestureExclusion(true);
            return;
        }

        if (isEdgeGameMenuGestureEnabled()) {
            android.util.Log.d("GameMenu", "Back pressed with edge gesture menu enabled; ignoring");
            return;
        }

        // 未启用滑动菜单时，返回键/全屏导航返回继续作为菜单唤起入口。
        showMenu(com.limelight.heokami.GameMenu.Side.RIGHT);
    }

    private void destroyVirtualControllerInstance() {
        if (virtualController != null) {
            virtualController.removeElements();
            virtualController = null;
        }
    }

    /** Stops a search for where the host answers; true when one was running. */
    private boolean cancelReconnectRouteCheck() {
        if (reconnectRouteCheck == null) {
            return false;
        }
        reconnectRouteCheck.cancel();
        reconnectRouteCheck = null;
        return true;
    }

    /** Connects to [target] from now on: another address of the same host when the old one is dead. */
    private void useReconnectTarget(com.limelight.heokami.reconnect.ReconnectRoute.Target target) {
        if (target.address.equals(lastHost) && target.port == lastPort) {
            return;
        }
        LimeLog.info("Reconnect: now through " + target.address + ":" + target.port + " instead of " + lastHost + ":" + lastPort);
        lastHost = target.address;
        lastPort = target.port;
        lastHttpsPort = target.httpsPort;
        // saveConnectionParams() reads these back.
        getIntent().putExtra(EXTRA_HOST, lastHost)
                .putExtra(EXTRA_PORT, lastPort)
                .putExtra(EXTRA_HTTPS_PORT, lastHttpsPort);
        if (easyTierStreamAddress != null && !easyTierStreamAddress.equals(lastHost)) {
            com.limelight.heokami.easytier.EasyTierHosts.onStreamEnded(easyTierStreamAddress);
            easyTierStreamAddress = null;
        }
        String label = null;
        if (com.limelight.heokami.easytier.EasyTierHosts.isEasyTierAddress(lastHost)) {
            if (easyTierStreamAddress == null) {
                easyTierStreamAddress = lastHost;
                com.limelight.heokami.easytier.EasyTierHosts.onStreamStarted(this, lastHost);
            }
            label = com.limelight.heokami.easytier.EasyTierHosts.cardLabel(this,
                    new ComputerDetails.AddressTuple(lastHost, lastPort));
        }
        AppToast.makeText(this, getString(R.string.reconnect_switched_address, label != null ? label : lastHost),
                AppToast.LENGTH_SHORT).show();
    }

    // 新方法：启动连接
    private void startConnection(SurfaceHolder holder) {
        if (touchTestMode) {
            return;
        }
        // Find where the host answers now before connecting again: the address in use, another of
        // the host's addresses (Wi-Fi to mobile data kills a LAN address), or its EasyTier network
        // (waiting for it there). Comes back here once that is known.
        if (!reconnectRouteChecked && lastHost != null) {
            cancelReconnectRouteCheck();
            connecting = true;
            reconnectRouteCheck = com.limelight.heokami.reconnect.ReconnectRoute.find(this,
                    getIntent().getStringExtra(EXTRA_PC_UUID),
                    new com.limelight.heokami.reconnect.ReconnectRoute.Target(lastHost, lastPort, lastHttpsPort),
                    // Only when there is a wait: a host that answers at once shows nothing.
                    text -> runOnUiThread(() -> {
                        if (reconnectRouteCheck == null) {
                            return;
                        }
                        connectionOverlay.showMessage(text);
                        connectionOverlay.show(false);
                    }),
                    target -> {
                        reconnectRouteCheck = null;
                        useReconnectTarget(target);
                        SurfaceHolder now = streamView != null ? streamView.getHolder() : null;
                        if (now == null || now.getSurface() == null || !now.getSurface().isValid()) {
                            // The window went away meanwhile: connect when it is back.
                            connecting = false;
                            reconnectWhenSurfaceReady = true;
                            return;
                        }
                        reconnectRouteChecked = true;
                        startConnection(now);
                    });
            return;
        }
        reconnectRouteChecked = false;
        com.limelight.heokami.easytier.EasyTierHosts.onConnectionResumed();
        Log.i("MoonReconnect", "[Game] startConnection: holder=" + holder + ", surface valid=" + (holder != null && holder.getSurface() != null && holder.getSurface().isValid()));
        Log.i("MoonReconnect", "[Game] startConnection: Host=" + getIntent().getStringExtra(EXTRA_HOST) + ", AppId=" + getIntent().getIntExtra(EXTRA_APP_ID, 0));
        
        
        connecting = true;
        
        // 确保遮罩层可见且不透明，防止重连过程中出现黑屏或闪烁
        connectionOverlay.showStage(com.limelight.heokami.connection.ConnectionStage.LAUNCH);
        connectionOverlay.show(false);
        if (networkReturnWatcher.hasNetwork()) {
            connectedOverNetwork = true;
        }

        // 彻底释放旧的连接和解码器
        if (conn != null) {
            Log.i("MoonReconnect", "[Game] startConnection: conn already exists, stopping old connection");
            stopConnection();
        }
        closeEditMenuIfShowing();
        if (decoderRenderer != null) {
            Log.i("MoonReconnect", "[Game] startConnection: cleaning up decoderRenderer");
            decoderRenderer.cleanup();
        }

        // new NvApp
        NvApp app = new NvApp(lastAppName != null ? lastAppName : "app", lastAppId, lastAppWasHdr);

        // 重新读取 prefConfig，防止配置变动
        // Re-read: this also picks up a host display selection saved by a display switch.
        prefConfig = PreferenceConfiguration.readPreferences(this);

        // [新增] 检查设备特定的码率覆盖（修复后台恢复问题）
        String uuid = getIntent().getStringExtra(EXTRA_PC_UUID);
        String address = getIntent().getStringExtra(EXTRA_HOST);
        int deviceBitrate = PreferenceConfiguration.getDeviceBitrate(this, uuid, address);
        if (deviceBitrate > 0) {
            prefConfig.bitrate = deviceBitrate;
            Log.i("MoonReconnect", "Using device-specific bitrate for reconnection: " + deviceBitrate);
        }
        applyStreamEnhanceSuppressVideoMode();

        boolean willStreamHdr = shouldStreamHdr(lastAppWasHdr, false);

        // 重新初始化 decoderRenderer
        decoderRenderer = new MediaCodecDecoderRenderer(
            this,
            prefConfig,
            new CrashListener() {
                @Override
                public void notifyCrash(Exception e) {
                    tombstonePrefs.edit().putInt("CrashCount", tombstonePrefs.getInt("CrashCount", 0) + 1).apply();
                    reportedCrash = true;
                }
            },
            tombstonePrefs.getInt("CrashCount", 0),
            false, // meteredData，重连时一般为 false
            willStreamHdr,
            GlPreferences.readPreferences(this).glRenderer,
            this
        );

        HdrFormat.Device hdrDevice = willStreamHdr ? getHdrDevice() : null;
        HdrFormat hdrFormat = willStreamHdr ? prepareHdr(hdrDevice, false) : null;
        willStreamHdr = hdrFormat != null;

        // 重新计算 supportedVideoFormats
        int supportedVideoFormats = MoonBridge.VIDEO_FORMAT_H264;
        if (decoderRenderer.isHevcSupported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265;
            if (willStreamHdr && decoderRenderer.isHevcMain10Hdr10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265_MAIN10;
            }
        }
        // The host sends HDR Vivid and Dolby Vision with HEVC only
        if (decoderRenderer.isAv1Supported() && !(willStreamHdr && hdrFormat.getNeedsHevc())) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN8;
            if (willStreamHdr && decoderRenderer.isAv1Main10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN10;
            }
        }

        // 重新计算 gamepadMask
        int gamepadMask = ControllerHandler.getAttachedControllerMask(this);
        if (!prefConfig.multiController) {
            gamepadMask = 1;
        }
        if (prefConfig.onscreenController || prefConfig.onscreenKeyboard) {
            gamepadMask |= 1;
        }

        // 重新计算 desiredRefreshRate
        float displayRefreshRate = prepareDisplayForRendering();
        int roundedRefreshRate = Math.round(displayRefreshRate);
        int chosenFrameRate = prefConfig.fps;
        if (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            if (prefConfig.fps >= roundedRefreshRate) {
                if (prefConfig.fps > roundedRefreshRate + 3) {
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                } else if (roundedRefreshRate <= 49) {
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                } else {
                    chosenFrameRate = roundedRefreshRate - 1;
                }
            }
        }

        // new StreamConfiguration
        LimeLog.info("Starting connection with bitrate: " + prefConfig.bitrate + " Kbps (" + (prefConfig.bitrate/1000) + " Mbps)");

        StreamConfiguration.Builder configBuilder = new StreamConfiguration.Builder()
            .setResolution(prefConfig.width, prefConfig.height)
            .setLaunchRefreshRate(prefConfig.fps)
            .setRefreshRate(chosenFrameRate)
            .setApp(app)
            .setBitrate(prefConfig.bitrate)
            .setEnableSops(prefConfig.enableSops)
            .setUseVdd(prefConfig.hostDisplay.getUseVdd())
            .setCustomScreenMode(prefConfig.hostDisplay.getScreenMode())
            .setPhysicalScreenMode(prefConfig.hostPhysicalScreen)
            .enableLocalAudioPlayback(prefConfig.playHostAudio)
            .setMaxPacketSize(1392)
            .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO)
            .setSupportedVideoFormats(supportedVideoFormats)
            .setAttachedGamepadMask(gamepadMask)
            .setClientRefreshRateX100((int)(displayRefreshRate * 100))
            .setAudioConfiguration(prefConfig.audioConfiguration)
            .setColorSpace(decoderRenderer.getPreferredColorSpace())
            .setColorRange(decoderRenderer.getPreferredColorRange())
            .setPersistGamepadsAfterDisconnect(!prefConfig.multiController);
        if (willStreamHdr) {
            addHdrSettings(configBuilder, hdrFormat, hdrDevice);
        }
        StreamConfiguration config = configBuilder.build();

        Log.i("MoonReconnect", "[Game] startConnection hostDisplay=" + prefConfig.hostDisplay
                + ", forceResume=" + prefConfig.forceResumeCurrentSession
                + ", forceRelaunch=" + isSwitchingDisplayForcedRelaunch);

        // new NvConnection
        X509Certificate serverCert = null;
        try {
            if (lastServCert != null) {
                serverCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(lastServCert));
            }
        } catch (CertificateException e) {
            LimeLog.warning(e);
        }

        conn = new NvConnection(getApplicationContext(),
            new ComputerDetails.AddressTuple(lastHost, lastPort),
            lastHttpsPort, lastUniqueId, config,
            PlatformBinding.getCryptoProvider(this), serverCert,
            prefConfig.hostDisplay.getDisplayId(), prefConfig.forceResumeCurrentSession,
            isSwitchingDisplayForcedRelaunch);
        isSwitchingDisplayForcedRelaunch = false; // one connection only
        screenshotCaptureRequested = false;

        // 重新初始化 controllerHandler
        releaseControllerHandler();
        controllerHandler = new ControllerHandler(this, conn, this, prefConfig);
        if (usbDriverBinder != null) {
            // Reports the USB gamepads that are already there to the new handler.
            usbDriverBinder.setListener(controllerHandler);
        }
        // The keyboard layouts do not depend on the connection, and follow device changes by themselves.
        if (keyboardTranslator == null) {
            keyboardTranslator = new KeyboardTranslator();
            ((InputManager) getSystemService(Context.INPUT_SERVICE)).registerInputDeviceListener(keyboardTranslator, null);
        }

        // 重新初始化 touchContextMap
        for (int i = 0; i < touchContextMap.length; i++) {
            if (!prefConfig.touchscreenTrackpad) {
                touchContextMap[i] = new AbsoluteTouchContext(conn, i, streamView, prefConfig.absoluteLongPressRightClick);
            } else {
                touchContextMap[i] = new RelativeTouchContext(conn, i,
                        REFERENCE_HORIZ_RES, REFERENCE_VERT_RES,
                        streamView, prefConfig);
            }
        }

        // 重新初始化虚拟手柄/键盘
        destroyVirtualKeyboardInstance();
        destroyVirtualControllerInstance();
        if (prefConfig.onscreenController) {
            virtualController = new VirtualController(controllerHandler,
                    controlsOverlayContainer,
                    this);
            virtualController.refreshLayout();
            virtualController.show();
        }
        if (prefConfig.onscreenKeyboard) {
            virtualKeyboard = new VirtualKeyboard(
                    controllerHandler,
                    conn,
                    controlsOverlayContainer,
                    this);
            virtualKeyboard.refreshLayout();
            virtualKeyboard.show();
        }

        // 设置 surface
        Log.i("MoonReconnect", "[Game] startConnection: setRenderTarget(holder)");
        decoderRenderer.setRenderTarget(holder);

        // 启动连接
        Log.i("MoonReconnect", "[Game] startConnection: conn.start");
        audioRenderer = new AndroidAudioRenderer(Game.this, prefConfig.enableAudioFx, prefConfig.audioBufferMode);
        audioRenderer.setVolumeGainPercent(getStreamAudioGainPercent());
        foundationMicrophone.prepare(prefConfig.foundationMicrophone);
        com.limelight.nvstream.jni.MoonBridge.setDs5OutputOffered(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S);
        conn.start(audioRenderer, decoderRenderer, Game.this);
    }

    // 静态变量和方法，供VirtualKeyboardActivity获取当前连接
    private static Game currentGameInstance = null;

    // 获取当前Game实例的NvConnection
    public static NvConnection getCurrentConnection() {
        return currentGameInstance != null ? currentGameInstance.conn : null;
    }

    // 获取当前Game实例的VirtualKeyboard
    public static VirtualKeyboard getCurrentVirtualKeyboard() {
        return currentGameInstance != null ? currentGameInstance.virtualKeyboard : null;
    }

    // 获取当前Game实例的PortalManagerView
    public PortalManagerView getPortalManagerView() {
        return portalManagerView;
    }
    public boolean arePortalsEnabled() {
        return portalManagerView != null && portalManagerView.arePortalsEnabled();
    }
    public void setPortalsEnabled(boolean enabled) {
        if (portalManagerView != null) {
            portalManagerView.setPortalsEnabled(enabled);
        }
    }

    public void togglePortalsEnabled() {
        if (portalManagerView != null) {
            portalManagerView.togglePortalsEnabled();
        }
    }



    private void closeEditMenuIfShowing() {
        if (!EditMenu.isMenuShowing()) {
            return;
        }
        Fragment fragment = getFragmentManager().findFragmentByTag("EditMenu");
        if (fragment != null) {
            getFragmentManager().beginTransaction().remove(fragment).commitAllowingStateLoss();
        }
        EditMenu.setMenuShowing(false);
    }
    // 获取当前Game实例的NvConnection（非静态）
    public NvConnection getConnection() {
        return conn;
    }

    // 获取StreamView
    public StreamView getStreamView() {
        return streamView;
    }

    // 将屏幕坐标（相对于StreamView）转换为归一化坐标
    public float[] getStreamViewRelativeNormalizedXY(float screenX, float screenY) {
        float normalizedX = screenX;
        float normalizedY = screenY;

        // 确保坐标在StreamView边界内
        normalizedX = Math.max(normalizedX, 0.0f);
        normalizedY = Math.max(normalizedY, 0.0f);
        normalizedX = Math.min(normalizedX, streamView.getWidth());
        normalizedY = Math.min(normalizedY, streamView.getHeight());

        normalizedX /= streamView.getWidth();
        normalizedY /= streamView.getHeight();

        return new float[] { normalizedX, normalizedY };
    }

    /**
     * 强力强杀 PC 端当前会话并退出串流
     */
    public void quitAndDisconnect() {
        if (touchTestMode) {
            finish();
            return;
        }
        AppExecutors.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String host = getIntent().getStringExtra(EXTRA_HOST);
                    int httpsPort = getIntent().getIntExtra(EXTRA_HTTPS_PORT, 47984);
                    String uniqueId = getIntent().getStringExtra(EXTRA_UNIQUEID);
                    byte[] certBytes = getIntent().getByteArrayExtra(EXTRA_SERVER_CERT);
                    
                    java.security.cert.X509Certificate serverCert = null;
                    if (certBytes != null) {
                        try {
                            java.security.cert.CertificateFactory cf = java.security.cert.CertificateFactory.getInstance("X.509");
                            serverCert = (java.security.cert.X509Certificate) cf.generateCertificate(new java.io.ByteArrayInputStream(certBytes));
                        } catch (Exception e) {
                            LimeLog.warning(e);
                        }
                    }
                    
                    if (host != null && uniqueId != null) {
                        NvHTTP httpConn = new NvHTTP(
                            new com.limelight.nvstream.http.ComputerDetails.AddressTuple(host, NvHTTP.DEFAULT_HTTP_PORT),
                            httpsPort,
                            uniqueId,
                            serverCert,
                            com.limelight.binding.PlatformBinding.getCryptoProvider(Game.this)
                        );
                        
                        LimeLog.info("Sending quitApp request from Game.java...");
                        boolean success = httpConn.quitApp();
                        LimeLog.info("quitApp result: " + success);
                    }
                } catch (Exception e) {
                    LimeLog.severe("Failed to send quitApp request: " + e.getMessage());
                    LimeLog.warning(e);
                }
            }
        });

        // 强退时执行 Activity 销毁
        finish();
    }
}
