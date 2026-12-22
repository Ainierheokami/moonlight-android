package com.limelight;

import com.limelight.utils.AppExecutors;
import java.io.IOException;
import java.io.FileOutputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.grid.AppGridAdapter;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.AdapterFragment;
import com.limelight.ui.AdapterFragmentCallbacks;
import com.limelight.utils.CacheHelper;
import com.limelight.utils.Dialog;
import com.limelight.utils.OverlayDialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.SpinnerDialog;
import com.limelight.utils.UiHelper;

import android.app.Activity;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.view.View;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.AdapterView.OnItemClickListener;
import android.widget.ImageView;
import android.widget.TextView;
import com.limelight.utils.AppToast;

import org.xmlpull.v1.XmlPullParserException;

public class AppView extends Activity implements AdapterFragmentCallbacks {
    private AppGridAdapter appGridAdapter;
    private String uuidString;
    private ShortcutHelper shortcutHelper;

    private ComputerDetails computer;
    private ComputerManagerService.ApplistPoller poller;
    private SpinnerDialog blockingLoadSpinner;
    private String lastRawApplist;
    private int lastRunningAppId;
    private boolean suspendGridUpdates;
    private boolean inForeground;
    private boolean showHiddenApps;
    private boolean debugSampleMode;
    private HashSet<Integer> hiddenAppIds = new HashSet<>();
    private ComputerDetails.AddressTuple selectedAddress;

    private final static int START_OR_RESUME_ID = 1;
    private final static int QUIT_ID = 2;
    private final static int START_WITH_QUIT = 4;
    private final static int VIEW_DETAILS_ID = 5;
    private final static int CREATE_SHORTCUT_ID = 6;
    private final static int HIDE_APP_ID = 7;
    private final static int KEYBOARD_LAYOUT_ID = 8;

    public final static String HIDDEN_APPS_PREF_FILENAME = "HiddenApps";

    public final static String NAME_EXTRA = "Name";
    public final static String UUID_EXTRA = "UUID";
    public final static String NEW_PAIR_EXTRA = "NewPair";
    public final static String SHOW_HIDDEN_APPS_EXTRA = "ShowHiddenApps";

    private ComputerManagerService.ComputerManagerBinder managerBinder;
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        public void onServiceConnected(ComponentName className, IBinder binder) {
            final ComputerManagerService.ComputerManagerBinder localBinder =
                    ((ComputerManagerService.ComputerManagerBinder)binder);

            // Wait in a separate thread to avoid stalling the UI
            AppExecutors.execute(new Runnable() {
                @Override
                public void run() {
                    // Wait for the binder to be ready
                    localBinder.waitForReady();

                    // Get the computer object
                    computer = localBinder.getComputer(uuidString);
                    if (computer == null) {
                        if (BuildConfig.DEBUG && uuidString != null && uuidString.startsWith("demo-")) {
                            computer = createDebugComputer();
                            debugSampleMode = true;
                        }
                        else {
                            finish();
                            return;
                        }
                    }

                    // Add a launcher shortcut for this PC (forced, since this is user interaction)
                    if (!debugSampleMode) {
                        shortcutHelper.createAppViewShortcut(computer, true, getIntent().getBooleanExtra(NEW_PAIR_EXTRA, false));
                        shortcutHelper.reportComputerShortcutUsed(computer);
                    }

                    // Seed the running app state immediately so the first context menu
                    // reflects an already-running session before the first poll arrives.
                    lastRunningAppId = computer.runningGameId;

                    try {
                        appGridAdapter = new AppGridAdapter(AppView.this,
                                PreferenceConfiguration.readPreferences(AppView.this),
                                computer, localBinder.getUniqueId(),
                                showHiddenApps);
                    } catch (Exception e) {
                        LimeLog.warning(e);
                        finish();
                        return;
                    }

                    appGridAdapter.updateHiddenApps(hiddenAppIds, true);

                    // Now make the binder visible. We must do this after appGridAdapter
                    // is set to prevent us from reaching updateUiWithServerinfo() and
                    // touching the appGridAdapter prior to initialization.
                    managerBinder = localBinder;

                    if (debugSampleMode) {
                        populateDebugAppGrid();
                    }
                    else {
                        // Load the app grid with cached data (if possible).
                        // This must be done _before_ startComputerUpdates()
                        // so the initial serverinfo response can update the running
                        // icon.
                        populateAppGridWithCache();

                        // Start updates
                        startComputerUpdates();
                    }

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isChangingConfigurations()) {
                                return;
                            }

                            // Despite my best efforts to catch all conditions that could
                            // cause the activity to be destroyed when we try to commit
                            // I haven't been able to, so we have this try-catch block.
                            try {
                                getFragmentManager().beginTransaction()
                                        .replace(R.id.appFragmentContainer, new AdapterFragment())
                                        .commitAllowingStateLoss();
                            } catch (IllegalStateException e) {
                                LimeLog.warning(e);
                            }
                        }
                    });
                }
            });
        }

        public void onServiceDisconnected(ComponentName className) {
            managerBinder = null;
        }
    };

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // If appGridAdapter is initialized, let it know about the configuration change.
        // If not, it will pick it up when it initializes.
        if (appGridAdapter != null) {
            // Update the app grid adapter to create grid items with the correct layout
            appGridAdapter.updateLayoutWithPreferences(this, PreferenceConfiguration.readPreferences(this));

            try {
                // Reinflate the app grid itself to pick up the layout change
                getFragmentManager().beginTransaction()
                        .replace(R.id.appFragmentContainer, new AdapterFragment())
                        .commitAllowingStateLoss();
            } catch (IllegalStateException e) {
                LimeLog.warning(e);
            }
        }
    }

    private void startComputerUpdates() {
        // Don't start polling if we're not bound or in the foreground
        if (managerBinder == null || !inForeground) {
            return;
        }

        managerBinder.startPolling(new ComputerManagerListener() {
            @Override
            public void notifyComputerUpdated(final ComputerDetails details) {
                // Do nothing if updates are suspended
                if (suspendGridUpdates) {
                    return;
                }

                // Don't care about other computers
                if (!details.uuid.equalsIgnoreCase(uuidString)) {
                    return;
                }

                if (details.state == ComputerDetails.State.OFFLINE) {
                    // The PC is unreachable now
                    AppView.this.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            // Display a toast to the user and quit the activity
                            AppToast.makeText(AppView.this, getResources().getText(R.string.lost_connection), AppToast.LENGTH_SHORT).show();
                            new Handler(Looper.getMainLooper()).postDelayed(AppView.this::finish, 3000);
                        }
                    });

                    return;
                }

                // Close immediately if the PC is no longer paired
                if (details.state == ComputerDetails.State.ONLINE && details.pairState != PairingManager.PairState.PAIRED) {
                    AppView.this.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            // Disable shortcuts referencing this PC for now
                            shortcutHelper.disableComputerShortcut(details,
                                    getResources().getString(R.string.scut_not_paired));

                            // Display a toast to the user and quit the activity
                            AppToast.makeText(AppView.this, getResources().getText(R.string.scut_not_paired), AppToast.LENGTH_SHORT).show();
                            new Handler(Looper.getMainLooper()).postDelayed(AppView.this::finish, 3000);
                        }
                    });

                    return;
                }

                // App list is the same or empty
                if (details.rawAppList == null || details.rawAppList.equals(lastRawApplist)) {

                    // Let's check if the running app ID changed
                    if (details.runningGameId != lastRunningAppId) {
                        // Update the currently running game using the app ID
                        lastRunningAppId = details.runningGameId;
                        updateUiWithServerinfo(details);
                    }

                    return;
                }

                lastRunningAppId = details.runningGameId;
                lastRawApplist = details.rawAppList;

                try {
                    updateUiWithAppList(NvHTTP.getAppListByReader(new StringReader(details.rawAppList)));
                    updateUiWithServerinfo(details);

                    if (blockingLoadSpinner != null) {
                        blockingLoadSpinner.dismiss();
                        blockingLoadSpinner = null;
                    }
                } catch (XmlPullParserException | IOException e) {
                    LimeLog.warning(e);
                }
            }
        });

        if (poller == null) {
            poller = managerBinder.createAppListPoller(computer);
        }
        poller.start();
    }

    private void stopComputerUpdates() {
        if (poller != null) {
            poller.stop();
        }

        if (managerBinder != null) {
            managerBinder.stopPolling();
        }

        if (appGridAdapter != null) {
            appGridAdapter.cancelQueuedOperations();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Assume we're in the foreground when created to avoid a race
        // between binding to CMS and onResume()
        inForeground = true;

        shortcutHelper = new ShortcutHelper(this);

        UiHelper.setLocale(this);

        setContentView(R.layout.activity_app_view);

        // Allow floating expanded PiP overlays while browsing apps
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setShouldDockBigOverlays(false);
        }

        UiHelper.notifyNewRootView(this);

        showHiddenApps = getIntent().getBooleanExtra(SHOW_HIDDEN_APPS_EXTRA, false);
        uuidString = getIntent().getStringExtra(UUID_EXTRA);

        String selectedIp = getIntent().getStringExtra("SELECTED_IP");
        int selectedPort = getIntent().getIntExtra("SELECTED_PORT", 0);
        if (selectedIp != null && selectedPort != 0) {
            selectedAddress = new ComputerDetails.AddressTuple(selectedIp, selectedPort);
        }

        SharedPreferences hiddenAppsPrefs = getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE);
        for (String hiddenAppIdStr : hiddenAppsPrefs.getStringSet(uuidString, new HashSet<String>())) {
            hiddenAppIds.add(Integer.parseInt(hiddenAppIdStr));
        }

        String computerName = getIntent().getStringExtra(NAME_EXTRA);

        TextView label = findViewById(R.id.appListText);
        setTitle(computerName);
        label.setText(computerName);

        // Bind to the computer manager service
        bindService(new Intent(this, ComputerManagerService.class), serviceConnection,
                Service.BIND_AUTO_CREATE);
    }

    private ComputerDetails createDebugComputer() {
        ComputerDetails details = new ComputerDetails();
        details.uuid = uuidString;
        details.name = getIntent().getStringExtra(NAME_EXTRA);
        if (details.name == null) {
            details.name = "Demo PC";
        }
        details.state = ComputerDetails.State.ONLINE;
        details.pairState = PairingManager.PairState.PAIRED;
        details.localAddress = selectedAddress != null ? selectedAddress : new ComputerDetails.AddressTuple("192.168.31.28", NvHTTP.DEFAULT_HTTP_PORT);
        details.activeAddress = details.localAddress;
        details.reachableAddresses.add(details.localAddress);
        details.runningGameId = uuidString.equals("demo-running") ? 1002 : 0;
        return details;
    }

    private void populateDebugAppGrid() {
        List<NvApp> apps = new ArrayList<>();
        apps.add(new NvApp("Cyberpunk 2077", 1001, true));
        apps.add(new NvApp("Steam Big Picture", 1002, false));
        apps.add(new NvApp("Baldur's Gate 3", 1003, true));
        apps.add(new NvApp("Forza Horizon 5", 1004, true));
        apps.add(new NvApp("Desktop", 1005, false));
        apps.add(new NvApp("Hades II", 1006, false));
        populateDebugAppCovers(apps);
        updateUiWithAppList(apps);
        updateUiWithServerinfo(computer);
    }

    private void populateDebugAppCovers(List<NvApp> apps) {
        String[] colors = {
                "#FFFFFF", "#36D399", "#A78BFA", "#FBBF24", "#F87171", "#60A5FA"
        };
        DiskAssetLoader diskAssetLoader = new DiskAssetLoader(this);
        for (int i = 0; i < apps.size(); i++) {
            Bitmap cover = createDebugAppCover(apps.get(i).getAppName(), colors[i % colors.length]);
            java.io.File file = diskAssetLoader.getFile(computer.uuid, apps.get(i).getAppId());
            java.io.File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            try (FileOutputStream out = new FileOutputStream(file)) {
                cover.compress(Bitmap.CompressFormat.PNG, 90, out);
            } catch (IOException ignored) {
            } finally {
                cover.recycle();
            }
        }
    }

    private Bitmap createDebugAppCover(String name, String accentColor) {
        int width = 300;
        int height = 400;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        canvas.drawColor(Color.parseColor("#151C24"));

        paint.setColor(Color.parseColor(accentColor));
        paint.setAlpha(220);
        canvas.drawRoundRect(new RectF(28, 34, 272, 286), 24, 24, paint);

        paint.setColor(Color.WHITE);
        paint.setAlpha(44);
        canvas.drawCircle(235, 70, 88, paint);
        canvas.drawCircle(60, 260, 76, paint);

        paint.setAlpha(255);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
        paint.setTextSize(32);
        String[] words = name.split(" ");
        String firstLine = words.length > 0 ? words[0] : name;
        String secondLine = words.length > 1 ? words[1] : "";
        canvas.drawText(firstLine, width / 2f, 170, paint);
        if (!secondLine.isEmpty()) {
            canvas.drawText(secondLine, width / 2f, 212, paint);
        }

        return bitmap;
    }

    private void updateHiddenApps(boolean hideImmediately) {
        HashSet<String> hiddenAppIdStringSet = new HashSet<>();

        for (Integer hiddenAppId : hiddenAppIds) {
            hiddenAppIdStringSet.add(hiddenAppId.toString());
        }

        getSharedPreferences(HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE)
                .edit()
                .putStringSet(uuidString, hiddenAppIdStringSet)
                .apply();

        appGridAdapter.updateHiddenApps(hiddenAppIds, hideImmediately);
    }

    private void populateAppGridWithCache() {
        try {
            // Try to load from cache
            lastRawApplist = CacheHelper.readInputStreamToString(CacheHelper.openCacheFileForInput(getCacheDir(), "applist", uuidString));
            List<NvApp> applist = NvHTTP.getAppListByReader(new StringReader(lastRawApplist));
            updateUiWithAppList(applist);
            LimeLog.info("Loaded applist from cache");
        } catch (IOException | XmlPullParserException e) {
            if (lastRawApplist != null) {
                LimeLog.warning("Saved applist corrupted: "+lastRawApplist);
                LimeLog.warning(e);
            }
            LimeLog.info("Loading applist from the network");
            // We'll need to load from the network
            loadAppsBlocking();
        }
    }

    private void loadAppsBlocking() {
        blockingLoadSpinner = SpinnerDialog.displayDialog(this, getResources().getString(R.string.applist_refresh_title),
                getResources().getString(R.string.applist_refresh_msg), true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        SpinnerDialog.closeDialogs(this);
        Dialog.closeDialogs();

        if (managerBinder != null) {
            unbindService(serviceConnection);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Display a decoder crash notification if we've returned after a crash
        UiHelper.showDecoderCrashDialog(this);

        inForeground = true;
        startComputerUpdates();
    }

    @Override
    protected void onPause() {
        super.onPause();

        inForeground = false;
        stopComputerUpdates();
    }

    private void showAppActionDialog(final AppObject selectedApp, final View targetView) {
        int effectiveRunningAppId = lastRunningAppId != 0 ? lastRunningAppId : computer.runningGameId;
        final ArrayList<Integer> actionIds = new ArrayList<>();
        final ArrayList<CharSequence> actionLabels = new ArrayList<>();

        if (effectiveRunningAppId != 0) {
            if (effectiveRunningAppId == selectedApp.app.getAppId()) {
                addAppActionOption(actionIds, actionLabels, START_OR_RESUME_ID, R.string.applist_menu_resume);
                addAppActionOption(actionIds, actionLabels, QUIT_ID, R.string.applist_menu_quit);
            }
            else {
                addAppActionOption(actionIds, actionLabels, START_WITH_QUIT,
                        R.string.applist_menu_quit_and_start);
            }
        }

        // Only offer hide/show when this is not the currently running app or it's already hidden.
        if (effectiveRunningAppId != selectedApp.app.getAppId() || selectedApp.isHidden) {
            actionIds.add(HIDE_APP_ID);
            actionLabels.add((selectedApp.isHidden ? "\u2713 " : "") + getString(R.string.applist_menu_hide_app));
        }

        addAppActionOption(actionIds, actionLabels, KEYBOARD_LAYOUT_ID, R.string.layout_menu);

        addAppActionOption(actionIds, actionLabels, VIEW_DETAILS_ID, R.string.applist_menu_details);

        // Only offer shortcuts on Android O+ when box art is loaded in grid mode.
        final Bitmap shortcutBitmap = getShortcutBitmap(targetView);
        if (shortcutBitmap != null) {
            addAppActionOption(actionIds, actionLabels, CREATE_SHORTCUT_ID, R.string.applist_menu_scut);
        }

        OverlayDialog.showList(this, selectedApp.app.getAppName(),
                actionLabels.toArray(new CharSequence[0]), which ->
                        handleAppAction(actionIds.get(which), selectedApp, shortcutBitmap));
    }

    private void addAppActionOption(ArrayList<Integer> actionIds, ArrayList<CharSequence> actionLabels,
                                    int actionId, int labelResId) {
        actionIds.add(actionId);
        actionLabels.add(getString(labelResId));
    }

    private Bitmap getShortcutBitmap(View targetView) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || targetView == null) {
            return null;
        }

        ImageView appImageView = targetView.findViewById(R.id.grid_image);
        if (appImageView != null && appImageView.getDrawable() instanceof BitmapDrawable) {
            Bitmap bitmap = ((BitmapDrawable) appImageView.getDrawable()).getBitmap();
            if (bitmap != null) {
                return bitmap;
            }
        }
        return null;
    }

    private void handleAppAction(int actionId, final AppObject app, Bitmap shortcutBitmap) {
        switch (actionId) {
            case START_WITH_QUIT:
                // Display a confirmation dialog first
                UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
                    @Override
                    public void run() {
                        ServerHelper.doStart(AppView.this, app.app, computer, managerBinder, selectedAddress);
                    }
                }, null);
                return;

            case START_OR_RESUME_ID:
                // Resume is the same as start for us
                ServerHelper.doStart(AppView.this, app.app, computer, managerBinder, selectedAddress);
                return;

            case QUIT_ID:
                // Display a confirmation dialog first
                UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
                    @Override
                    public void run() {
                        suspendGridUpdates = true;
                        ServerHelper.doQuit(AppView.this, computer,
                                app.app, managerBinder, new Runnable() {
                            @Override
                            public void run() {
                                // Trigger a poll immediately
                                suspendGridUpdates = false;
                                if (poller != null) {
                                    poller.pollNow();
                                }
                            }
                        });
                    }
                }, null);
                return;

            case VIEW_DETAILS_ID:
                Dialog.displayDialog(AppView.this, getResources().getString(R.string.title_details), app.app.toString(), false);
                return;

            case KEYBOARD_LAYOUT_ID:
                com.limelight.heokami.layout.LayoutBindingDialog.showForApp(this, computer.uuid, computer.name,
                        app.app.getAppId(), app.app.getAppName());
                return;

            case HIDE_APP_ID:
                if (app.isHidden) {
                    // Transitioning hidden to shown
                    hiddenAppIds.remove(app.app.getAppId());
                }
                else {
                    // Transitioning shown to hidden
                    hiddenAppIds.add(app.app.getAppId());
                }
                updateHiddenApps(false);
                return;

            case CREATE_SHORTCUT_ID:
                if (shortcutBitmap != null && !shortcutHelper.createPinnedGameShortcut(computer, app.app, shortcutBitmap)) {
                    AppToast.makeText(AppView.this, getResources().getString(R.string.unable_to_pin_shortcut), AppToast.LENGTH_LONG).show();
                }
                return;

            default:
                return;
        }
    }

    private void updateUiWithServerinfo(final ComputerDetails details) {
        AppView.this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                boolean updated = false;

                    // Look through our current app list to tag the running app
                for (int i = 0; i < appGridAdapter.getCount(); i++) {
                    AppObject existingApp = (AppObject) appGridAdapter.getItem(i);

                    // There can only be one or zero apps running.
                    if (existingApp.isRunning &&
                            existingApp.app.getAppId() == details.runningGameId) {
                        // This app was running and still is, so we're done now
                        return;
                    }
                    else if (existingApp.app.getAppId() == details.runningGameId) {
                        // This app wasn't running but now is
                        existingApp.isRunning = true;
                        updated = true;
                    }
                    else if (existingApp.isRunning) {
                        // This app was running but now isn't
                        existingApp.isRunning = false;
                        updated = true;
                    }
                    else {
                        // This app wasn't running and still isn't
                    }
                }

                if (updated) {
                    appGridAdapter.notifyDataSetChanged();
                }
            }
        });
    }

    private void updateUiWithAppList(final List<NvApp> appList) {
        AppView.this.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                boolean updated = false;

                // First handle app updates and additions
                for (NvApp app : appList) {
                    boolean foundExistingApp = false;

                    // Try to update an existing app in the list first
                    for (int i = 0; i < appGridAdapter.getCount(); i++) {
                        AppObject existingApp = (AppObject) appGridAdapter.getItem(i);
                        if (existingApp.app.getAppId() == app.getAppId()) {
                            // Found the app; update its properties
                            if (!existingApp.app.getAppName().equals(app.getAppName())) {
                                existingApp.app.setAppName(app.getAppName());
                                updated = true;
                            }

                            foundExistingApp = true;
                            break;
                        }
                    }

                    if (!foundExistingApp) {
                        // This app must be new
                        appGridAdapter.addApp(new AppObject(app));

                        // We could have a leftover shortcut from last time this PC was paired
                        // or if this app was removed then added again. Enable those shortcuts
                        // again if present.
                        shortcutHelper.enableAppShortcut(computer, app);

                        updated = true;
                    }
                }

                // Next handle app removals
                int i = 0;
                while (i < appGridAdapter.getCount()) {
                    boolean foundExistingApp = false;
                    AppObject existingApp = (AppObject) appGridAdapter.getItem(i);

                    // Check if this app is in the latest list
                    for (NvApp app : appList) {
                        if (existingApp.app.getAppId() == app.getAppId()) {
                            foundExistingApp = true;
                            break;
                        }
                    }

                    // This app was removed in the latest app list
                    if (!foundExistingApp) {
                        shortcutHelper.disableAppShortcut(computer, existingApp.app, "App removed from PC");
                        appGridAdapter.removeApp(existingApp);
                        updated = true;

                        // Check this same index again because the item at i+1 is now at i after
                        // the removal
                        continue;
                    }

                    // Move on to the next item
                    i++;
                }

                if (updated) {
                    appGridAdapter.notifyDataSetChanged();
                }
            }
        });
    }

    @Override
    public int getAdapterFragmentLayoutId() {
        return PreferenceConfiguration.readPreferences(AppView.this).smallIconMode ?
                    R.layout.app_grid_view_small : R.layout.app_grid_view;
    }

    @Override
    public void receiveAbsListView(AbsListView listView) {
        listView.setAdapter(appGridAdapter);
        listView.setOnItemClickListener(new OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> arg0, View arg1, int pos,
                                    long id) {
                AppObject app = (AppObject) appGridAdapter.getItem(pos);
                int effectiveRunningAppId = lastRunningAppId != 0 ? lastRunningAppId : computer.runningGameId;

                // Only open the context menu if something is running, otherwise start it
                if (effectiveRunningAppId != 0) {
                    showAppActionDialog(app, arg1);
                } else {
                    ServerHelper.doStart(AppView.this, app.app, computer, managerBinder, selectedAddress);
                }
            }
        });
        UiHelper.applyStatusBarPadding(listView);
        listView.requestFocus();
    }

    @Override
    public void receiveRecyclerView(androidx.recyclerview.widget.RecyclerView recyclerView) {
        // AppView使用GridView，不需要RecyclerView实现
        // 可以留空或抛出异常，取决于具体需求
    }

    public static class AppObject {
        public final NvApp app;
        public boolean isRunning;
        public boolean isHidden;

        public AppObject(NvApp app) {
            if (app == null) {
                throw new IllegalArgumentException("app must not be null");
            }
            this.app = app;
        }

        @Override
        public String toString() {
            return app.getAppName();
        }
    }
}
