package com.limelight.nvstream;

import com.limelight.R;
import com.limelight.utils.AppExecutors;
import android.app.ActivityManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import android.os.Build;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Timer;
import java.util.TimerTask;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import org.xmlpull.v1.XmlPullParserException;

import com.limelight.LimeLog;
import com.limelight.heokami.BackgroundStreamMode;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.heokami.hostdisplay.HostDisplayStore;
import com.limelight.heokami.hostdisplay.HostDisplays;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;

public class NvConnection {
    // Context parameters
    /** How long a relaunch waits for the host to finish quitting the previous app. */
    private static final long HOST_QUIT_TIMEOUT_MS = 10_000;
    private LimelightCryptoProvider cryptoProvider;
    private String uniqueId;
    private ConnectionContext context;
    private static Semaphore connectionAllowed = new Semaphore(1);
    private final AtomicBoolean connectionPermitHeld = new AtomicBoolean(false);
    private final AtomicBoolean stopping = new AtomicBoolean(false);
    private volatile BackgroundStreamMode backgroundMode = BackgroundStreamMode.OFF;
    // Guarded by MoonBridge.class, shared with connection teardown and manual bitrate changes.
    private boolean bitrateCapped;
    /** What the automatic bitrate uses instead of the user's own bitrate, 0 for none. */
    private volatile int autoBitrateKbps;
    private final boolean isMonkey;
    /** Joins the app this client already streams, as a second session with another display. */
    private boolean additionalSession;
    private final Context appContext;

    public NvConnection(Context appContext, ComputerDetails.AddressTuple host, int httpsPort, String uniqueId, StreamConfiguration config, LimelightCryptoProvider cryptoProvider, X509Certificate serverCert)
    {
        this(appContext, host, httpsPort, uniqueId, config, cryptoProvider, serverCert, null, false);
    }

    public NvConnection(Context appContext, ComputerDetails.AddressTuple host, int httpsPort, String uniqueId, StreamConfiguration config, LimelightCryptoProvider cryptoProvider, X509Certificate serverCert, String displayName, boolean forceResumeCurrentSession)
    {
        this(appContext, host, httpsPort, uniqueId, config, cryptoProvider, serverCert, displayName, forceResumeCurrentSession, false);
    }

    public NvConnection(Context appContext, ComputerDetails.AddressTuple host, int httpsPort, String uniqueId, StreamConfiguration config, LimelightCryptoProvider cryptoProvider, X509Certificate serverCert, String displayName, boolean forceResumeCurrentSession, boolean forceRelaunch)
    {
        this.appContext = appContext;
        this.cryptoProvider = cryptoProvider;
        this.uniqueId = uniqueId;

        this.context = new ConnectionContext();
        this.context.serverAddress = host;
        this.context.httpsPort = httpsPort;
        this.context.streamConfig = config;
        this.context.serverCert = serverCert;
        this.context.displayName = displayName;
        this.context.forceResumeCurrentSession = forceResumeCurrentSession;
        this.context.forceRelaunch = forceRelaunch;

        // This is unique per connection
        this.context.riKey = generateRiAesKey();
        this.context.riKeyId = generateRiKeyId();

        this.isMonkey = ActivityManager.isUserAMonkey();
    }

    private static SecretKey generateRiAesKey() {
        try {
            KeyGenerator keyGen = KeyGenerator.getInstance("AES");

            // RI keys are 128 bits
            keyGen.init(128);

            return keyGen.generateKey();
        } catch (NoSuchAlgorithmException e) {
            LimeLog.warning(e);
            throw new RuntimeException(e);
        }
    }
    
    private static int generateRiKeyId() {
        return new SecureRandom().nextInt();
    }

    /**
     * Create an authenticated HTTP client for auxiliary Foundation Sunshine
     * APIs used while this stream is active.
     */
    public NvHTTP createNvHttp() throws IOException {
        return new NvHTTP(context.serverAddress, context.httpsPort, uniqueId,
                context.serverCert, cryptoProvider);
    }

    /**
     * Makes this one more session next to a running one: it only ever resumes what runs, and leaves
     * the saved display choice, which belongs to the main stream, alone. Call before start().
     */
    public void setAdditionalSession() {
        additionalSession = true;
    }

    public void stop() {
        LimeLog.info("NvConnection.stop() called");
        stopping.set(true);
        
        try {
            // Interrupt any pending connection. This is thread-safe.
            LimeLog.info("Interrupting connection...");
            MoonBridge.interruptConnection();
            LimeLog.info("Connection interrupted");

            // Moonlight-core is not thread-safe with respect to connection start and stop, so
            // we must not invoke that functionality in parallel.
            synchronized (MoonBridge.class) {
                try {
                    LimeLog.info("Stopping connection...");
                    MoonBridge.stopConnection();
                    LimeLog.info("Connection stopped");
                    
                    LimeLog.info("Cleaning up bridge...");
                    MoonBridge.cleanupBridge();
                    LimeLog.info("Bridge cleaned up");
                } catch (Exception e) {
                    LimeLog.severe("Exception during connection stop: " + e.getMessage());
                    LimeLog.warning(e);
                }
            }

            releaseConnectionPermit();
        } catch (Exception e) {
            LimeLog.severe("Exception in stop method: " + e.getMessage());
            LimeLog.warning(e);

            releaseConnectionPermit();
        }
    }

    private void releaseConnectionPermit() {
        if (connectionPermitHeld.compareAndSet(true, false)) {
            LimeLog.info("Releasing connection semaphore");
            connectionAllowed.release();
            LimeLog.info("Connection semaphore released");
        }
    }

    private InetAddress resolveServerAddress() throws IOException {
        // Try to find an address that works for this host
        InetAddress[] addrs = InetAddress.getAllByName(context.serverAddress.address);
        for (InetAddress addr : addrs) {
            try (Socket s = new Socket()) {
                s.setSoLinger(true, 0);
                s.connect(new InetSocketAddress(addr, context.serverAddress.port), 1000);
                return addr;
            } catch (IOException e) {
                LimeLog.warning(e);
            }
        }

        // If we made it here, we didn't manage to find a working address. If DNS returned any
        // address, we'll use the first available address and hope for the best.
        if (addrs.length > 0) {
            return addrs[0];
        }
        else {
            throw new IOException("No addresses found for "+context.serverAddress);
        }
    }

    private int detectServerConnectionType() {
        if (com.limelight.heokami.easytier.EasyTierHosts.isEasyTierAddress(context.serverAddress.address)) {
            // A loopback forward into an EasyTier network: remote, so packets fit the tunnel's MTU.
            return StreamConfiguration.STREAM_CFG_REMOTE;
        }
        ConnectivityManager connMgr = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network activeNetwork = connMgr.getActiveNetwork();
            if (activeNetwork != null) {
                NetworkCapabilities netCaps = connMgr.getNetworkCapabilities(activeNetwork);
                if (netCaps != null) {
                    if (netCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                            !netCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                        // VPNs are treated as remote connections
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                    }
                    else if (netCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        // Cellular is always treated as remote to avoid any possible
                        // issues with 464XLAT or similar technologies.
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                    }
                }

                // Check if the server address is on-link
                LinkProperties linkProperties = connMgr.getLinkProperties(activeNetwork);
                if (linkProperties != null) {
                    InetAddress serverAddress;
                    try {
                        serverAddress = resolveServerAddress();
                    } catch (IOException e) {
                        LimeLog.warning(e);

                        // We can't decide without being able to resolve the server address
                        return StreamConfiguration.STREAM_CFG_AUTO;
                    }

                    // If the address is in the NAT64 prefix, always treat it as remote
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        IpPrefix nat64Prefix = linkProperties.getNat64Prefix();
                        if (nat64Prefix != null && nat64Prefix.contains(serverAddress)) {
                            return StreamConfiguration.STREAM_CFG_REMOTE;
                        }
                    }

                    for (RouteInfo route : linkProperties.getRoutes()) {
                        // Skip non-unicast routes (which are all we get prior to Android 13)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && route.getType() != RouteInfo.RTN_UNICAST) {
                            continue;
                        }

                        // Find the first route that matches this address
                        if (route.matches(serverAddress)) {
                            // If there's no gateway, this is an on-link destination
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                // We want to use hasGateway() because getGateway() doesn't adhere
                                // to documented behavior of returning null for on-link addresses.
                                if (!route.hasGateway()) {
                                    return StreamConfiguration.STREAM_CFG_LOCAL;
                                }
                            }
                            else {
                                // getGateway() is documented to return null for on-link destinations,
                                // but it actually returns the unspecified address (0.0.0.0 or ::).
                                InetAddress gateway = route.getGateway();
                                if (gateway == null || gateway.isAnyLocalAddress()) {
                                    return StreamConfiguration.STREAM_CFG_LOCAL;
                                }
                            }

                            // We _should_ stop after the first matching route, but for some reason
                            // Android doesn't always report IPv6 routes in descending order of
                            // specificity and metric. To handle that case, we enumerate all matching
                            // routes, assuming that an on-link route will always be preferred.
                        }
                    }
                }
            }
        }
        else {
            NetworkInfo activeNetworkInfo = connMgr.getActiveNetworkInfo();
            if (activeNetworkInfo != null) {
                switch (activeNetworkInfo.getType()) {
                    case ConnectivityManager.TYPE_VPN:
                    case ConnectivityManager.TYPE_MOBILE:
                    case ConnectivityManager.TYPE_MOBILE_DUN:
                    case ConnectivityManager.TYPE_MOBILE_HIPRI:
                    case ConnectivityManager.TYPE_MOBILE_MMS:
                    case ConnectivityManager.TYPE_MOBILE_SUPL:
                    case ConnectivityManager.TYPE_WIMAX:
                        // VPNs and cellular connections are always remote connections
                        return StreamConfiguration.STREAM_CFG_REMOTE;
                }
            }
        }

        // If we can't determine the connection type, let moonlight-common-c decide.
        return StreamConfiguration.STREAM_CFG_AUTO;
    }
    
    private boolean startApp() throws XmlPullParserException, IOException
    {
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);

        // The display list is asked for on the side, on a connection of its own: one round of
        // handshake and requests less to wait for before the launch.
        FutureTask<List<NvHTTP.DisplayInfo>> displays = null;
        if (!context.isNvidiaServerSoftware && !additionalSession) {
            displays = new FutureTask<>(() -> new NvHTTP(context.serverAddress, context.httpsPort,
                    uniqueId, context.serverCert, cryptoProvider).getDisplays(false));
            AppExecutors.execute(displays);
        }

        String serverInfo = h.getServerInfo(true);

        if (displays != null) {
            // Before anything reads context.displayName
            checkDisplays(displays);
        }

        context.serverAppVersion = h.getServerVersion(serverInfo);
        if (context.serverAppVersion == null) {
            context.connListener.displayMessage("Server version malformed");
            return false;
        }

        ComputerDetails details = h.getComputerDetails(serverInfo);
        context.isNvidiaServerSoftware = details.nvidiaServer;

        // May be missing for older servers
        context.serverGfeVersion = h.getGfeVersion(serverInfo);
                
        if (h.getPairState(serverInfo) != PairingManager.PairState.PAIRED) {
            context.connListener.displayMessage("Device not paired with computer");
            return false;
        }

        context.serverCodecModeSupport = (int)h.getServerCodecModeSupport(serverInfo);
        context.serverPhysicalScreenModes = h.supportsPhysicalScreenModes(serverInfo);
        if (!context.serverPhysicalScreenModes && !context.streamConfig.getPhysicalScreenMode().isEmpty()) {
            // A privacy setting that has no effect must not go unnoticed.
            context.connListener.displayTransientMessage(appContext.getString(R.string.physical_screen_unsupported));
        }

        context.negotiatedHdr = (context.streamConfig.getSupportedVideoFormats() & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0;
        if ((context.serverCodecModeSupport & 0x20200) == 0 && context.negotiatedHdr) {
            context.connListener.displayTransientMessage("Your PC GPU does not support streaming HDR. The stream will be SDR.");
            context.negotiatedHdr = false;
        }
        
        //
        // Decide on negotiated stream parameters now
        //
        
        // Check for a supported stream resolution
        if ((context.streamConfig.getWidth() > 4096 || context.streamConfig.getHeight() > 4096) &&
                (h.getServerCodecModeSupport(serverInfo) & 0x200) == 0 && context.isNvidiaServerSoftware) {
            context.connListener.displayMessage("Your host PC does not support streaming at resolutions above 4K.");
            return false;
        }
        else if ((context.streamConfig.getWidth() > 4096 || context.streamConfig.getHeight() > 4096) &&
                (context.streamConfig.getSupportedVideoFormats() & ~MoonBridge.VIDEO_FORMAT_MASK_H264) == 0) {
            context.connListener.displayMessage("Your streaming device must support HEVC or AV1 to stream at resolutions above 4K.");
            return false;
        }
        else if (context.streamConfig.getHeight() >= 2160 && !h.supports4K(serverInfo)) {
            // Client wants 4K but the server can't do it
            context.connListener.displayTransientMessage("You must update GeForce Experience to stream in 4K. The stream will be 1080p.");
            
            // Lower resolution to 1080p
            context.negotiatedWidth = 1920;
            context.negotiatedHeight = 1080;
        }
        else {
            // Take what the client wanted
            context.negotiatedWidth = context.streamConfig.getWidth();
            context.negotiatedHeight = context.streamConfig.getHeight();
        }

        // We will perform some connection type detection if the caller asked for it
        if (context.streamConfig.getRemote() == StreamConfiguration.STREAM_CFG_AUTO) {
            context.negotiatedRemoteStreaming = detectServerConnectionType();
            context.negotiatedPacketSize =
                    context.negotiatedRemoteStreaming == StreamConfiguration.STREAM_CFG_REMOTE ?
                            1024 : context.streamConfig.getMaxPacketSize();
        }
        else {
            context.negotiatedRemoteStreaming = context.streamConfig.getRemote();
            context.negotiatedPacketSize = context.streamConfig.getMaxPacketSize();
        }
        
        //
        // Video stream format will be decided during the RTSP handshake
        //
        
        NvApp app = context.streamConfig.getApp();
        
        // If the client did not provide an exact app ID, do a lookup with the applist
        if (!context.streamConfig.getApp().isInitialized()) {
            LimeLog.info("Using deprecated app lookup method - Please specify an app ID in your StreamConfiguration instead");
            app = h.getAppByName(context.streamConfig.getApp().getAppName());
            if (app == null) {
                context.connListener.displayMessage("The app " + context.streamConfig.getApp().getAppName() + " is not in GFE app list");
                return false;
            }
        }
        
        int currentGame = h.getCurrentGame(serverInfo);
        if (additionalSession && (currentGame == 0 || context.isNvidiaServerSoftware)) {
            context.connListener.displayMessage("No running session to join");
            return false;
        }
        // A display switch must /launch: /resume keeps the host's current display layout.
        if (context.forceResumeCurrentSession && !context.forceRelaunch && currentGame != 0) {
            if (!h.launchApp(context, "resume", currentGame, context.negotiatedHdr)) {
                context.connListener.displayMessage("Failed to resume existing session");
                return false;
            }
            LimeLog.info("Resumed current host session without relaunch");
            return true;
        }

        // If there's a game running, resume it
        if (currentGame != 0) {
            try {
                if (currentGame == app.getAppId() && !context.forceRelaunch) {
                    if (!h.launchApp(context, "resume", app.getAppId(), context.negotiatedHdr)) {
                        context.connListener.displayMessage("Failed to resume existing session");
                        return false;
                    }
                } else {
                    return quitAndLaunch(h, context);
                }
            } catch (HostHttpResponseException e) {
                if (e.getErrorCode() == 470) {
                    // This is the error you get when you try to resume a session that's not yours.
                    // Because this is fairly common, we'll display a more detailed message.
                    context.connListener.displayMessage("This session wasn't started by this device," +
                            " so it cannot be resumed. End streaming on the original " +
                            "device or the PC itself and try again. (Error code: "+e.getErrorCode()+")");
                    return false;
                }
                else if (e.getErrorCode() == 525) {
                    context.connListener.displayMessage("The application is minimized. Resume it on the PC manually or " +
                            "quit the session and start streaming again.");
                    return false;
                }
                else if (e.getErrorCode() == 409 && !context.streamConfig.getPhysicalScreenMode().isEmpty()
                        && String.valueOf(e.getErrorMessage()).contains("physical screen mode")) {
                    context.connListener.displayMessage(appContext.getString(R.string.physical_screen_conflict));
                    return false;
                } else {
                    throw e;
                }
            }
            
            LimeLog.info("Resumed existing game session");
            return true;
        }
        else {
            return launchNotRunningApp(h, context);
        }
    }

    protected boolean quitAndLaunch(NvHTTP h, ConnectionContext context) throws IOException,
            XmlPullParserException {
        boolean stillRunning = false;
        try {
            if (!h.quitApp()) {
                context.connListener.displayMessage("Failed to quit previous session! You must quit it manually");
                return false;
            } 
        } catch (HostHttpResponseException e) {
            if (e.getErrorCode() != 599) {
                throw e;
            }
            // quitApp reports 599 when the app is still running right after /cancel. Foundation
            // Sunshine tears down a VDD and restores the display layout asynchronously, so give it
            // time before deciding the session belongs to another device.
            stillRunning = true;
        }

        if (stillRunning && !waitForHostIdle(h, HOST_QUIT_TIMEOUT_MS)) {
            context.connListener.displayMessage("This session wasn't started by this device," +
                    " so it cannot be quit. End streaming on the original " +
                    "device or the PC itself. (Error code: 599)");
            return false;
        }

        return launchNotRunningApp(h, context);
    }

    /** Polls serverinfo until the host reports no running app, for at most {@code timeoutMs}. */
    private boolean waitForHostIdle(NvHTTP h, long timeoutMs) throws XmlPullParserException {
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (System.nanoTime() < deadline) {
            try {
                if (h.getCurrentGame(h.getServerInfo(true)) == 0) {
                    return true;
                }
            } catch (IOException e) {
                LimeLog.warning("Waiting for host app to exit: " + e.getMessage());
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        LimeLog.warning("Host app did not exit within " + timeoutMs + " ms");
        return false;
    }
    
    private boolean launchNotRunningApp(NvHTTP h, ConnectionContext context)
            throws IOException, XmlPullParserException {
        // Launch the app since it's not running
        if (!h.launchApp(context, "launch", context.streamConfig.getApp().getAppId(), context.negotiatedHdr)) {
            context.connListener.displayMessage("Failed to launch application");
            return false;
        }
        
        LimeLog.info("Launched new game session");
        
        return true;
    }

    /** Drops a saved display the host no longer has, and remembers its physical one. */
    private void checkDisplays(FutureTask<List<NvHTTP.DisplayInfo>> displays) {
        try {
            List<NvHTTP.DisplayInfo> list = displays.get();
            if (list != null) {
                validateDisplaySelection(list);
                NvHTTP.DisplayInfo physical = HostDisplays.firstPhysical(list);
                if (physical != null) {
                    HostDisplayStore.cachePhysicalId(appContext, physical.deviceId);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            LimeLog.warning("Failed to check the host display list: " + e.getCause());
        }
    }

    private void validateDisplaySelection(List<NvHTTP.DisplayInfo> displays) {
        String selectedDisplay = context.displayName;
        if (selectedDisplay == null || selectedDisplay.trim().isEmpty()
                || displays == null) {
            return;
        }

        if (isDisplaySelectionAvailable(displays, selectedDisplay)) {
            return;
        }

        LimeLog.warning("Saved display selection is no longer available on the host: "
                + selectedDisplay + ". Falling back to the host default display.");
        context.displayName = "";
        HostDisplayStore.forgetDisplay(appContext);
    }

    static boolean isDisplaySelectionAvailable(List<NvHTTP.DisplayInfo> displays, String selection) {
        return HostDisplays.isAvailable(displays, selection);
    }

    public void start(final AudioRenderer audioRenderer, final VideoDecoderRenderer videoDecoderRenderer, final NvConnectionListener connectionListener)
    {
        AppExecutors.execute(new Runnable() {
            public void run() {
                context.connListener = connectionListener;
                context.videoCapabilities = videoDecoderRenderer.getCapabilities();

                String appName = context.streamConfig.getApp().getAppName();

                context.connListener.stageStarting(appName);

                try {
                    if (!startApp()) {
                        LimeLog.severe("Failed to start app");
                        context.connListener.stageFailed(appName, 0, 0);
                        return;
                    }
                    context.connListener.stageComplete(appName);
                } catch (HostHttpResponseException e) {
                    LimeLog.warning(e);
                    LimeLog.severe("HostHttpResponseException: " + e.getMessage() + " (Error code: " + e.getErrorCode() + ")");
                    context.connListener.displayMessage(e.getMessage());
                    context.connListener.stageFailed(appName, 0, e.getErrorCode());
                    return;
                } catch (XmlPullParserException | IOException e) {
                    LimeLog.warning(e);
                    LimeLog.severe("XmlPullParserException or IOException: " + e.getMessage());
                    context.connListener.displayMessage(e.getMessage());
                    context.connListener.stageFailed(appName, MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989, 0);
                    return;
                }

                ByteBuffer ib = ByteBuffer.allocate(16);
                ib.putInt(context.riKeyId);

                // Acquire the connection semaphore to ensure we only have one
                // connection going at once.
                try {
                    LimeLog.info("Acquiring connection semaphore...");
                    connectionAllowed.acquire();
                    connectionPermitHeld.set(true);
                    LimeLog.info("Connection semaphore acquired");

                    // stop() may have interrupted this connection while it was waiting for the
                    // global Moonlight-core permit. Do not start a stale connection afterwards.
                    if (stopping.get()) {
                        LimeLog.info("Connection was stopped while waiting for semaphore");
                        releaseConnectionPermit();
                        return;
                    }
                } catch (InterruptedException e) {
                    LimeLog.warning(e);
                    LimeLog.severe("InterruptedException while acquiring connection semaphore: " + e.getMessage());
                    context.connListener.displayMessage(e.getMessage());
                    context.connListener.stageFailed(appName, 0, 0);
                    return;
                }

                // Moonlight-core is not thread-safe with respect to connection start and stop, so
                // we must not invoke that functionality in parallel.
                synchronized (MoonBridge.class) {
                    try {
                        LimeLog.info("Setting up bridge...");
                        MoonBridge.setupBridge(videoDecoderRenderer, audioRenderer, connectionListener);
                        
                        LimeLog.info("Starting connection to " + context.serverAddress.address);
                        int ret = MoonBridge.startConnection(context.serverAddress.address,
                                context.serverAppVersion, context.serverGfeVersion, context.rtspSessionUrl,
                                context.serverCodecModeSupport,
                                context.negotiatedWidth, context.negotiatedHeight,
                                context.streamConfig.getRefreshRate(), context.streamConfig.getBitrate(),
                                context.negotiatedPacketSize, context.negotiatedRemoteStreaming,
                                context.streamConfig.getAudioConfiguration().toInt(),
                                context.streamConfig.getSupportedVideoFormats(),
                                context.streamConfig.getClientRefreshRateX100(),
                                context.riKey.getEncoded(), ib.array(),
                                context.videoCapabilities,
                                context.streamConfig.getColorSpace(),
                                context.streamConfig.getColorRange(),
                                context.streamConfig.getDynamicHdrCaps(),
                                context.streamConfig.getDynamicHdrPreference(),
                                context.streamConfig.getHdrTransfer());
                        
                        if (ret != 0) {
                            LimeLog.severe("MoonBridge.startConnection failed with error: " + ret);
                            // LiStartConnection() failed, so the caller is not expected
                            // to stop the connection themselves. We need to release their
                            // semaphore count for them.
                            releaseConnectionPermit();
                            return;
                        }
                        LimeLog.info("Connection started successfully");
                    } catch (Exception e) {
                        LimeLog.severe("Exception during connection start: " + e.getMessage());
                        LimeLog.warning(e);
                        releaseConnectionPermit();
                        context.connListener.displayMessage("Connection error: " + e.getMessage());
                        context.connListener.stageFailed(appName, 0, -1);
                        return;
                    }
                }
            }
        });
    }

    public interface BitrateAdjustmentCallback {
        void onComplete(boolean success, String error);
    }

    public interface DisplayRotationCallback {
        void onComplete(boolean success, String error);
    }

    public interface DisplayScaleCallback {
        void onComplete(boolean success, NvHTTP.DisplayScaleResult result, String error);
    }

    public int getCurrentBitrate() {
        return context.streamConfig.getBitrate();
    }

    public int getAutoBitrate() {
        return autoBitrateKbps;
    }

    /** The bitrate of the visible stream; {@link #getCurrentBitrate} stays the user's own choice. */
    private int foregroundBitrate() {
        int auto = autoBitrateKbps;
        return auto > 0 ? auto : getCurrentBitrate();
    }

    /** Uses this bitrate from now on without touching the user's own; 0 goes back to that one. */
    public void setAutoBitrate(int bitrateKbps) {
        autoBitrateKbps = bitrateKbps;
        AppExecutors.execute(() -> {
            synchronized (MoonBridge.class) {
                if (stopping.get() || !connectionPermitHeld.get()) {
                    return;
                }
                // Read here: of two quick changes the last one has to win.
                int normal = foregroundBitrate();
                int target = backgroundMode.bitrateKbps(normal);
                int result = MoonBridge.sendDynamicBitrate(target);
                if (result == 0) {
                    bitrateCapped = target < normal;
                } else {
                    LimeLog.warning("Automatic bitrate request failed: " + result);
                }
            }
        });
    }

    /**
     * Blocking: whether the bitrate of a running stream can follow the network on this host.
     * @return the host's own bitrate limit (0 for none), or -1 when the host cannot do it
     */
    public int queryAutoBitrateLimit() throws IOException {
        if (context.isNvidiaServerSoftware) {
            return -1;
        }
        return new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider)
                .getRuntimeBitrateLimit();
    }

    public boolean isNvidiaServerSoftware() {
        return context.isNvidiaServerSoftware;
    }

    public List<NvHTTP.DisplayInfo> getDisplays() throws IOException, XmlPullParserException {
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);
        return h.getDisplays();
    }

    /**
     * Blocking: re-queries DPI options for one display, retrying transient host failures.
     * Must be called off the main thread.
     */
    public NvHTTP.DisplayInfo refreshDisplayScaleOptions(NvHTTP.DisplayInfo display, int attempts) throws IOException {
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);
        return h.refreshDisplayScaleOptions(display, attempts);
    }

    /**
     * Blocking: DPI options of the display this stream captures, or null on hosts without
     * {@code target=current}. Throws {@link com.limelight.nvstream.http.HostHttpResponseException} 409 while
     * the capture isn't up yet. Must be called off the main thread.
     */
    public NvHTTP.DisplayInfo queryCurrentCaptureScaleOptions() throws Exception {
        if (context.isNvidiaServerSoftware) {
            return null;
        }
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);
        return h.queryCurrentCaptureScaleOptions();
    }

    /** Blocking variant of {@link #setDisplayScale}; must be called off the main thread. */
    public NvHTTP.DisplayScaleResult setDisplayScaleBlocking(NvHTTP.DisplayInfo display, int scalePercent)
            throws IOException {
        if (context.isNvidiaServerSoftware) {
            throw new IOException("Display DPI configuration requires Sunshine");
        }
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);
        return h.setDisplayScale(display, scalePercent);
    }

    public void setDisplayScale(final NvHTTP.DisplayInfo display, final int scalePercent,
                                final DisplayScaleCallback callback) {
        AppExecutors.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (context.isNvidiaServerSoftware) {
                        callback.onComplete(false, null, "Display DPI configuration requires Sunshine");
                        return;
                    }
                    NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId,
                            context.serverCert, cryptoProvider);
                    NvHTTP.DisplayScaleResult result = h.setDisplayScale(display, scalePercent);
                    callback.onComplete(result.success, result, result.message);
                } catch (Exception e) {
                    LimeLog.warning("Display DPI adjustment failed: " + e.getMessage());
                    callback.onComplete(false, null, e.getMessage());
                }
            }
        });
    }

    public List<String> getDisplayNames() throws IOException, XmlPullParserException {
        NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);
        return h.getDisplayNames();
    }

    public boolean isBackgroundPowerSaving() {
        return backgroundMode != BackgroundStreamMode.OFF;
    }

    public void setBackgroundStreamMode(BackgroundStreamMode mode) {
        backgroundMode = mode;
        AppExecutors.execute(() -> {
            synchronized (MoonBridge.class) {
                // The executor can run a quick home/return pair in either order.
                if (stopping.get() || !connectionPermitHeld.get() || backgroundMode != mode) {
                    return;
                }
                int normal = foregroundBitrate();
                int target = mode.bitrateKbps(normal);
                if (mode != BackgroundStreamMode.OFF) {
                    MoonBridge.setDecodePaused(true, mode == BackgroundStreamMode.SILENT);
                }
                // A temporary cap must never overwrite the user's current bitrate or device preset.
                if (!context.isNvidiaServerSoftware && (target < normal || bitrateCapped)) {
                    int result = MoonBridge.sendDynamicBitrate(target);
                    if (result == 0) {
                        bitrateCapped = target < normal;
                    } else {
                        LimeLog.warning("Background stream bitrate request failed: " + result);
                    }
                }
                if (mode == BackgroundStreamMode.OFF) {
                    MoonBridge.setDecodePaused(false, false);
                }
            }
        });
    }

    public void setBitrate(final int bitrateKbps, final BitrateAdjustmentCallback callback) {
        AppExecutors.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (context.isNvidiaServerSoftware) {
                        callback.onComplete(false, "Runtime bitrate adjustment requires Sunshine");
                        return;
                    }
                    LimeLog.info("Requesting runtime bitrate adjustment to " + bitrateKbps + " Kbps");
                    int result;
                    synchronized (MoonBridge.class) {
                        int target = backgroundMode.bitrateKbps(bitrateKbps);
                        result = stopping.get() || !connectionPermitHeld.get() ? -1
                                : MoonBridge.sendDynamicBitrate(target);
                        if (result == 0) {
                            bitrateCapped = target < bitrateKbps;
                            context.streamConfig.setBitrate(bitrateKbps);
                            autoBitrateKbps = 0;
                        }
                    }
                    if (result == 0) {
                        LimeLog.info("Runtime bitrate adjusted to " + bitrateKbps + " Kbps");
                        callback.onComplete(true, null);
                    }
                    else if (result == MoonBridge.LI_ERR_UNSUPPORTED) {
                        callback.onComplete(false, "Host does not support runtime bitrate adjustment");
                    }
                    else {
                        callback.onComplete(false, "Failed to send bitrate adjustment: " + result);
                    }
                } catch (Exception e) {
                    LimeLog.warning("Runtime bitrate adjustment failed: " + e.getMessage());
                    callback.onComplete(false, e.getMessage());
                }
            }
        });
    }

    public void rotateDisplay(final int angle, final DisplayRotationCallback callback) {
        AppExecutors.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (context.isNvidiaServerSoftware) {
                        callback.onComplete(false, "Display rotation requires Sunshine");
                        return;
                    }
                    NvHTTP h = new NvHTTP(context.serverAddress, context.httpsPort, uniqueId, context.serverCert, cryptoProvider);
                    boolean success = h.rotateDisplay(angle, context.displayName);
                    callback.onComplete(success, success ? null : "Host rejected display rotation");
                } catch (Exception e) {
                    LimeLog.warning("Display rotation failed: " + e.getMessage());
                    callback.onComplete(false, e.getMessage());
                }
            }
        });
    }
    
    /** Uptime of the last user input forwarded to the host (for idle disconnect). */
    private volatile long lastUserInputUptimeMs = android.os.SystemClock.uptimeMillis();

    private void markUserInput() {
        lastUserInputUptimeMs = android.os.SystemClock.uptimeMillis();
    }

    public long getLastUserInputUptimeMs() {
        return lastUserInputUptimeMs;
    }

    public void sendMouseMove(final short deltaX, final short deltaY)
    {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMouseMove(deltaX, deltaY);
        }
    }

    public void sendMousePosition(short x, short y, short referenceWidth, short referenceHeight)
    {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMousePosition(x, y, referenceWidth, referenceHeight);
        }
    }

    public void sendMouseMoveAsMousePosition(short deltaX, short deltaY, short referenceWidth, short referenceHeight)
    {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMouseMoveAsMousePosition(deltaX, deltaY, referenceWidth, referenceHeight);
        }
    }

    public void sendMouseButtonDown(final byte mouseButton)
    {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.PRESS_EVENT, mouseButton);
        }
    }
    
    public void sendMouseButtonUp(final byte mouseButton)
    {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.RELEASE_EVENT, mouseButton);
        }
    }
    
    public void sendControllerInput(final short controllerNumber,
            final short activeGamepadMask, final int buttonFlags,
            final byte leftTrigger, final byte rightTrigger,
            final short leftStickX, final short leftStickY,
            final short rightStickX, final short rightStickY)
    {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMultiControllerInput(controllerNumber, activeGamepadMask, buttonFlags,
                    leftTrigger, rightTrigger, leftStickX, leftStickY, rightStickX, rightStickY);
        }
    }

    public void sendKeyboardInput(final short keyMap, final byte keyDirection, final byte modifier, final byte flags) {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendKeyboardInput(keyMap, keyDirection, modifier, flags);
        }
    }
    
    public void sendMouseScroll(final byte scrollClicks) {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMouseHighResScroll((short)(scrollClicks * 120)); // WHEEL_DELTA
        }
    }

    public void sendMouseHScroll(final byte scrollClicks) {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMouseHighResHScroll((short)(scrollClicks * 120)); // WHEEL_DELTA
        }
    }

    public void sendMouseHighResScroll(final short scrollAmount) {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMouseHighResScroll(scrollAmount);
        }
    }

    public void sendMouseHighResHScroll(final short scrollAmount) {
        markUserInput();
        if (!isMonkey) {
            MoonBridge.sendMouseHighResHScroll(scrollAmount);
        }
    }

    public int sendTouchEvent(byte eventType, int pointerId, float x, float y, float pressureOrDistance,
                              float contactAreaMajor, float contactAreaMinor, short rotation) {
        markUserInput();
        if (!isMonkey) {
            return MoonBridge.sendTouchEvent(eventType, pointerId, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendPenEvent(byte eventType, byte toolType, byte penButtons, float x, float y,
                            float pressureOrDistance, float contactAreaMajor, float contactAreaMinor,
                            short rotation, byte tilt) {
        markUserInput();
        if (!isMonkey) {
            return MoonBridge.sendPenEvent(eventType, toolType, penButtons, x, y, pressureOrDistance,
                    contactAreaMajor, contactAreaMinor, rotation, tilt);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendControllerArrivalEvent(byte controllerNumber, short activeGamepadMask, byte type,
                                          int supportedButtonFlags, short capabilities) {
        return MoonBridge.sendControllerArrivalEvent(controllerNumber, activeGamepadMask, type, supportedButtonFlags, capabilities);
    }

    public int sendControllerTouchEvent(byte controllerNumber, byte eventType, int pointerId,
                                        float x, float y, float pressure) {
        markUserInput();
        if (!isMonkey) {
            return MoonBridge.sendControllerTouchEvent(controllerNumber, eventType, pointerId, x, y, pressure);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public int sendControllerMotionEvent(byte controllerNumber, byte motionType,
                                         float x, float y, float z) {
        if (!isMonkey) {
            return MoonBridge.sendControllerMotionEvent(controllerNumber, motionType, x, y, z);
        }
        else {
            return MoonBridge.LI_ERR_UNSUPPORTED;
        }
    }

    public void sendControllerBatteryEvent(byte controllerNumber, byte batteryState, byte batteryPercentage) {
        MoonBridge.sendControllerBatteryEvent(controllerNumber, batteryState, batteryPercentage);
    }

    public void sendUtf8Text(final String text) {
        if (!isMonkey) {
            MoonBridge.sendUtf8Text(text);
        }
    }

    public static String findExternalAddressForMdns(String stunHostname, int stunPort) {
        return MoonBridge.findExternalAddressIP4(stunHostname, stunPort);
    }
}
