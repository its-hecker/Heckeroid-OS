// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

/** Foreground service hosting Heckeroid's Axion-style Freeform & Sidebar edge overlay. */
public final class SidebarService extends Service {
    private static final String CHANNEL = "sidebar";
    private static final int NOTIFICATION_ID = 42;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SidebarOverlay overlay;
    private ContentObserver observer;
    private boolean screenRegistered;

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (overlay == null) return;
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                overlay.hide();
            } else if (SidebarPrefs.isSidebarEnabled(SidebarService.this)
                    && Settings.canDrawOverlays(SidebarService.this)) {
                overlay.show();
            }
        }
    };

    static void start(Context c) {
        if (!SidebarPrefs.isSidebarEnabled(c)) return;
        try {
            c.startForegroundService(new Intent(c, SidebarService.class));
        } catch (RuntimeException e) {
            Log.w("HeckerSidebar", "Could not start sidebar service", e);
        }
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, SidebarService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, getString(R.string.sidebar_notification_channel),
                NotificationManager.IMPORTANCE_MIN));
        PendingIntent openSettings = PendingIntent.getActivity(
                this, 0, new Intent(this, SidebarSettingsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_sidebar)
                .setContentTitle(getString(R.string.sidebar_title))
                .setContentText(getString(R.string.sidebar_notification_active))
                .setContentIntent(openSettings)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);

        overlay = new SidebarOverlay(this);
        observer = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
                if (!SidebarPrefs.isSidebarEnabled(SidebarService.this)) {
                    stopSelf();
                    return;
                }
                if (overlay != null) overlay.refresh();
            }
        };
        String[] keys = {
                SidebarPrefs.KEY_SIDEBAR_ENABLED,
                SidebarPrefs.KEY_FREEFORM_ENABLED,
                SidebarPrefs.KEY_SIDE,
                SidebarPrefs.KEY_PINNED,
                SidebarPrefs.KEY_SHOW_RECENT,
                SidebarPrefs.KEY_HAPTIC,
                SidebarPrefs.KEY_LAUNCH_MODE
        };
        for (String key : keys) {
            getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(key), false, observer);
        }

        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        screenRegistered = true;

        if (Settings.canDrawOverlays(this)) overlay.show();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!SidebarPrefs.isSidebarEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (overlay != null && Settings.canDrawOverlays(this)) overlay.show();
        return START_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (overlay != null && SidebarPrefs.isSidebarEnabled(this)) overlay.refresh();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (observer != null) {
            getContentResolver().unregisterContentObserver(observer);
            observer = null;
        }
        if (screenRegistered) {
            unregisterReceiver(screenReceiver);
            screenRegistered = false;
        }
        if (overlay != null) {
            overlay.hide();
            overlay = null;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
