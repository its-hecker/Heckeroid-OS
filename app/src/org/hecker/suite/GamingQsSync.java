// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.app.UiModeManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Synced Quick Settings & customizable GameSpace tile catalog. */
final class GamingQsSync {
    static final String PREF_TILES = "qs_tiles";
    static final List<String> ALL_TILES = Arrays.asList(
            "focus", "screenshot", "record",
            "wifi", "data", "bluetooth",
            "rotate", "torch", "auto_brightness",
            "dark_theme", "block_navigation", "block_edge",
            "block_brightness", "block_assistant", "fps",
            "danmaku", "autohide_handle", "touch_lock"
    );
    static final List<String> DEFAULT_TILES = Arrays.asList(
            "focus", "screenshot", "record",
            "wifi", "rotate", "torch",
            "bluetooth", "auto_brightness", "danmaku",
            "block_navigation", "block_edge", "fps"
    );

    interface Callback {
        void onStateChanged();
    }

    private final Context context;
    private final Callback callback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean started;
    private boolean torchOn;
    private String torchCameraId;
    private CameraManager cameraManager;

    private final ContentObserver observer = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) {
            if (callback != null) callback.onStateChanged();
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (callback != null) callback.onStateChanged();
        }
    };

    private final CameraManager.TorchCallback torchCallback = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String cameraId, boolean enabled) {
            if (cameraId.equals(torchCameraId)) {
                torchOn = enabled;
                if (callback != null) callback.onStateChanged();
            }
        }
    };

    GamingQsSync(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
    }

    void start() {
        if (started) return;
        started = true;
        try {
            cameraManager = context.getSystemService(CameraManager.class);
            if (cameraManager != null) {
                for (String id : cameraManager.getCameraIdList()) {
                    CameraCharacteristics chars = cameraManager.getCameraCharacteristics(id);
                    Boolean flash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                    if (Boolean.TRUE.equals(flash)
                            && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                        torchCameraId = id;
                        break;
                    }
                }
                if (torchCameraId != null) {
                    cameraManager.registerTorchCallback(torchCallback, handler);
                }
            }
        } catch (CameraAccessException | RuntimeException ignored) { }

        context.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, observer);
        context.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), false, observer);
        context.getContentResolver().registerContentObserver(
                Settings.Global.getUriFor("mobile_data"), false, observer);

        IntentFilter filter = new IntentFilter();
        filter.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
    }

    void stop() {
        if (!started) return;
        started = false;
        try { context.getContentResolver().unregisterContentObserver(observer); }
        catch (RuntimeException ignored) { }
        try { context.unregisterReceiver(receiver); }
        catch (RuntimeException ignored) { }
        if (cameraManager != null) {
            try { cameraManager.unregisterTorchCallback(torchCallback); }
            catch (RuntimeException ignored) { }
        }
    }

    static List<String> selectedTiles(Context c) {
        String raw = GamingPrefs.get(c).getString(PREF_TILES, null);
        if (raw == null || raw.trim().isEmpty()) return new ArrayList<>(DEFAULT_TILES);
        List<String> out = new ArrayList<>();
        for (String id : raw.split(",")) {
            String key = id.trim();
            if (ALL_TILES.contains(key) && !out.contains(key)) out.add(key);
        }
        return out.isEmpty() ? new ArrayList<>(DEFAULT_TILES) : out;
    }

    static void toggleTileSelection(Context c, String id) {
        if (!ALL_TILES.contains(id)) return;
        List<String> current = selectedTiles(c);
        if (!current.remove(id)) current.add(id);
        if (current.isEmpty()) current.add("focus");
        GamingPrefs.get(c).edit().putString(PREF_TILES, String.join(",", current)).apply();
    }

    static int labelFor(String id) {
        switch (id) {
            case "focus": return R.string.gaming_qs_focus;
            case "screenshot": return R.string.gaming_qs_screenshot;
            case "record": return GamingRecordingService.recording
                    ? R.string.gaming_stop_record : R.string.gaming_qs_record;
            case "wifi": return R.string.gaming_qs_wifi;
            case "data": return R.string.gaming_qs_data;
            case "bluetooth": return R.string.gaming_qs_bluetooth;
            case "rotate": return R.string.gaming_qs_rotate;
            case "torch": return R.string.gaming_qs_torch;
            case "auto_brightness": return R.string.gaming_qs_auto_brightness;
            case "dark_theme": return R.string.gaming_qs_dark_theme;
            case "block_navigation": return R.string.gaming_qs_block_nav;
            case "block_edge": return R.string.gaming_qs_block_edge;
            case "block_brightness": return R.string.gaming_qs_block_bright;
            case "block_assistant": return R.string.gaming_qs_block_assist;
            case "fps": return R.string.gaming_qs_fps_pill;
            case "danmaku": return R.string.gaming_qs_danmaku;
            case "autohide_handle": return R.string.gaming_qs_autohide;
            case "touch_lock": return R.string.gaming_qs_touch_lock;
            default: return R.string.gaming_title;
        }
    }

    boolean isActive(String id) {
        switch (id) {
            case "wifi": {
                WifiManager wm = context.getSystemService(WifiManager.class);
                return wm != null && wm.isWifiEnabled();
            }
            case "data": {
                return Settings.Global.getInt(context.getContentResolver(), "mobile_data", 0) != 0;
            }
            case "bluetooth": {
                BluetoothManager bm = context.getSystemService(BluetoothManager.class);
                BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
                return adapter != null && adapter.isEnabled();
            }
            case "rotate":
                return Settings.System.getInt(context.getContentResolver(),
                        Settings.System.ACCELEROMETER_ROTATION, 0) != 0;
            case "torch":
                return torchOn;
            case "auto_brightness":
                return Settings.System.getInt(context.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
            case "dark_theme": {
                int mode = context.getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK;
                return mode == Configuration.UI_MODE_NIGHT_YES;
            }
            case "record":
                return GamingRecordingService.recording;
            case "fps":
                return GamingPrefs.get(context).getBoolean("fps", true);
            case "autohide_handle":
                return GamingPrefs.get(context).getBoolean("autohide_handle", true);
            default:
                return GamingPrefs.get(context).getBoolean(id, false);
        }
    }

    boolean toggleSystemTile(String id) {
        try {
            switch (id) {
                case "wifi": {
                    WifiManager wm = context.getSystemService(WifiManager.class);
                    if (wm != null) {
                        wm.setWifiEnabled(!wm.isWifiEnabled());
                        return true;
                    }
                    return false;
                }
                case "data": {
                    TelephonyManager tm = context.getSystemService(TelephonyManager.class);
                    boolean next = !isActive("data");
                    if (tm != null) {
                        tm.setDataEnabled(next);
                        return true;
                    }
                    return false;
                }
                case "bluetooth": {
                    BluetoothManager bm = context.getSystemService(BluetoothManager.class);
                    BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
                    if (adapter != null) {
                        if (adapter.isEnabled()) adapter.disable();
                        else adapter.enable();
                        return true;
                    }
                    return false;
                }
                case "rotate": {
                    boolean next = !isActive("rotate");
                    Settings.System.putInt(context.getContentResolver(),
                            Settings.System.ACCELEROMETER_ROTATION, next ? 1 : 0);
                    return true;
                }
                case "torch": {
                    if (cameraManager != null && torchCameraId != null) {
                        cameraManager.setTorchMode(torchCameraId, !torchOn);
                        return true;
                    }
                    return false;
                }
                case "auto_brightness": {
                    boolean next = !isActive("auto_brightness");
                    Settings.System.putInt(context.getContentResolver(),
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            next ? Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                                    : Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                    return true;
                }
                case "dark_theme": {
                    UiModeManager um = context.getSystemService(UiModeManager.class);
                    if (um != null) {
                        boolean next = !isActive("dark_theme");
                        um.setNightMode(next ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_NO);
                        return true;
                    }
                    return false;
                }
                default:
                    return false;
            }
        } catch (CameraAccessException | SecurityException | RuntimeException e) {
            return false;
        }
    }
}
