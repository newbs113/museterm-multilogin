package com.museterm.multilogin;

import android.app.Application;
import android.webkit.WebView;

/**
 * Configures WebView process data-directory isolation BEFORE any WebView
 * instance is created. Each :slot_N process gets its own Chromium profile
 * (cookies, localStorage, IndexedDB, service workers), giving true multi-login
 * isolation inside a single APK (Android 9+ / API 28+).
 */
public class MuseTermApp extends Application {

    private static volatile long lastBackgroundAt = 0L;
    private static volatile boolean sessionUnlocked = false;

    @Override
    public void onCreate() {
        super.onCreate();
        String proc = getProcessName();
        int slot = parseSlotFromProcess(proc);
        if (slot >= 1 && slot <= Models.MAX_SLOTS) {
            try {
                WebView.setDataDirectorySuffix("slot_" + slot);
            } catch (IllegalStateException ignored) {
                // Already initialized in this process.
            }
        }
    }

    public static int parseSlotFromProcess(String processName) {
        if (processName == null) {
            return 0;
        }
        int idx = processName.lastIndexOf(":slot_");
        if (idx < 0) {
            return 0;
        }
        try {
            return Integer.parseInt(processName.substring(idx + 6));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static boolean needsUnlock(Models.Settings settings) {
        if (!settings.isPinEnabled()) {
            return false;
        }
        if (!sessionUnlocked) {
            return true;
        }
        if (lastBackgroundAt <= 0L) {
            return false;
        }
        long elapsedSec = (System.currentTimeMillis() - lastBackgroundAt) / 1000L;
        return elapsedSec >= settings.lockTimeoutSec;
    }

    public static void markUnlocked() {
        sessionUnlocked = true;
        lastBackgroundAt = 0L;
    }

    public static void markLocked() {
        sessionUnlocked = false;
        lastBackgroundAt = System.currentTimeMillis();
    }

    public static void markBackgrounded() {
        lastBackgroundAt = System.currentTimeMillis();
    }
}
