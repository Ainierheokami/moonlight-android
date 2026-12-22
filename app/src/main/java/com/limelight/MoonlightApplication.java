package com.limelight;

import android.app.Application;
import android.os.Build;

import com.limelight.heokami.screen2.SecondScreenService;
import com.limelight.utils.OverlayManager;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

/** Application entry point used to install the shared overlay lifecycle early. */
public class MoonlightApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        if (isSecondScreenProcess()) {
            // Only a connection and a decoder live there; the rest belongs to the main process.
            return;
        }
        OverlayManager.getInstance().initialize(this);
        // Before host polling starts: it asks EasyTier for bound hosts' addresses.
        com.limelight.heokami.easytier.EasyTierHosts.init(this);
    }

    private static boolean isSecondScreenProcess() {
        String name;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            name = getProcessName();
        } else {
            try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/cmdline"))) {
                name = reader.readLine();
            } catch (IOException e) {
                name = null;
            }
        }
        // cmdline ends in zero bytes, which trim() removes.
        return name != null && name.trim().endsWith(SecondScreenService.PROCESS_SUFFIX);
    }
}
