// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;

/** Shared Secure-setting state for Heckeroid's Axion-style Freeform & Sidebar experience. */
final class SidebarPrefs {
    static final String KEY_SIDEBAR_ENABLED = "hecker_sidebar_enabled";
    static final String KEY_FREEFORM_ENABLED = "hecker_freeform_enabled";
    static final String KEY_SIDE = "hecker_sidebar_side"; // 0 = right, 1 = left
    static final String KEY_Y_FRACTION = "hecker_sidebar_y";
    static final String KEY_PINNED = "hecker_sidebar_pinned";
    static final String KEY_SHOW_RECENT = "hecker_sidebar_recent";
    static final String KEY_HAPTIC = "hecker_sidebar_haptic";
    static final String KEY_LAUNCH_MODE = "hecker_sidebar_launch_mode"; // 0 = freeform, 1 = fullscreen
    static final int MAX_PINNED = 8;

    private SidebarPrefs() {}

    static boolean isSidebarEnabled(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), KEY_SIDEBAR_ENABLED, 0) != 0;
    }

    static void setSidebarEnabled(Context c, boolean enabled) {
        Settings.Secure.putInt(c.getContentResolver(), KEY_SIDEBAR_ENABLED, enabled ? 1 : 0);
        if (enabled) SidebarService.start(c);
        else SidebarService.stop(c);
    }

    static boolean isFreeformEnabled(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), KEY_FREEFORM_ENABLED, 1) != 0;
    }

    static void setFreeformEnabled(Context c, boolean enabled) {
        ContentResolver cr = c.getContentResolver();
        Settings.Secure.putInt(cr, KEY_FREEFORM_ENABLED, enabled ? 1 : 0);
        try {
            Settings.Global.putInt(cr, "enable_freeform_support", enabled ? 1 : 0);
        } catch (SecurityException e) {
            Log.w("HeckerSidebar", "Cannot write enable_freeform_support", e);
        }
    }

    static boolean isLeft(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), KEY_SIDE, 0) == 1;
    }

    static void setLeft(Context c, boolean left) {
        Settings.Secure.putInt(c.getContentResolver(), KEY_SIDE, left ? 1 : 0);
    }

    static float getYFraction(Context c) {
        return Math.max(0.08f, Math.min(0.88f,
                Settings.Secure.getFloat(c.getContentResolver(), KEY_Y_FRACTION, 0.38f)));
    }

    static void setYFraction(Context c, float fraction) {
        Settings.Secure.putFloat(c.getContentResolver(), KEY_Y_FRACTION,
                Math.max(0.08f, Math.min(0.88f, fraction)));
    }

    static boolean showRecent(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), KEY_SHOW_RECENT, 1) != 0;
    }

    static void setShowRecent(Context c, boolean show) {
        Settings.Secure.putInt(c.getContentResolver(), KEY_SHOW_RECENT, show ? 1 : 0);
    }

    static boolean isHapticEnabled(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), KEY_HAPTIC, 1) != 0;
    }

    static void setHapticEnabled(Context c, boolean enabled) {
        Settings.Secure.putInt(c.getContentResolver(), KEY_HAPTIC, enabled ? 1 : 0);
    }

    static int getLaunchMode(Context c) {
        return Settings.Secure.getInt(c.getContentResolver(), KEY_LAUNCH_MODE, 0) == 1 ? 1 : 0;
    }

    static void setLaunchMode(Context c, int mode) {
        Settings.Secure.putInt(c.getContentResolver(), KEY_LAUNCH_MODE, mode == 1 ? 1 : 0);
    }

    static List<String> getPinned(Context c) {
        String raw = Settings.Secure.getString(c.getContentResolver(), KEY_PINNED);
        List<String> result = new ArrayList<>();
        if (raw == null) {
            seedDefaults(c, result);
            return result;
        }
        for (String item : raw.split(",")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty() && !result.contains(trimmed)) result.add(trimmed);
        }
        return result;
    }

    private static void seedDefaults(Context c, List<String> out) {
        String[][] groups = {
                {"com.android.chrome", "org.lineageos.jelly"},
                {"com.google.android.apps.messaging", "com.android.messaging"},
                {"com.android.dialer", "com.google.android.dialer"},
                {"com.google.android.calculator", "com.android.calculator2"},
                {"com.android.settings"},
                {"com.whatsapp"},
        };
        PackageManager pm = c.getPackageManager();
        for (String[] group : groups) {
            for (String pkg : group) {
                Intent launch = pm.getLaunchIntentForPackage(pkg);
                if (launch != null && !out.contains(pkg)) {
                    out.add(pkg);
                    break;
                }
            }
            if (out.size() >= MAX_PINNED) break;
        }
        if (!out.isEmpty()) setPinned(c, out);
    }

    static void setPinned(Context c, List<String> apps) {
        List<String> clean = new ArrayList<>();
        for (String pkg : apps) {
            if (pkg != null && !pkg.isEmpty() && !clean.contains(pkg) && clean.size() < MAX_PINNED) {
                clean.add(pkg);
            }
        }
        Settings.Secure.putString(c.getContentResolver(), KEY_PINNED, String.join(",", clean));
    }

    static boolean togglePinned(Context c, String pkg) {
        List<String> current = getPinned(c);
        if (current.remove(pkg)) {
            setPinned(c, current);
            return false;
        }
        if (current.size() >= MAX_PINNED) return false;
        current.add(pkg);
        setPinned(c, current);
        return true;
    }
}
