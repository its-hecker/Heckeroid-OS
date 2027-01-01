// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.hecker;

import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.graphics.PixelFormat;
import android.media.session.MediaSession;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import com.android.systemui.res.R;

/** Coral music capsule and finite gesture companion, owned by the native Oslo plugin host. */
public final class HeckerMotionIsland implements AutoCloseable {
    private static final String TAG = "HeckerMotionIsland";
    private static final String ACTION = "com.google.oslo.HECKER_MOTION_FEEDBACK";
    static final String ACTION_EVENT = "com.android.systemui.HECKER_ISLAND_EVENT";
    private static final String ISLAND = "hecker_motion_island", CREATURE = "hecker_motion_creature";
    private final Context context;
    private final WindowManager windows;
    private final PowerManager power;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MotionIslandState state = new MotionIslandState();
    private final MotionIslandEvents events = new MotionIslandEvents();
    private final java.util.Map<String, HeckerMotionIslandDialog.CallActions> callActionsMap = new java.util.HashMap<>();
    private final java.util.Map<String, HeckerMotionIslandDialog.ReplyAction> replyActionsMap = new java.util.HashMap<>();
    private final java.util.Map<String, android.app.PendingIntent> contentIntentsMap = new java.util.HashMap<>();
    private final HeckerQsMedia music;
    private HeckerQsMedia.Snapshot media = new HeckerQsMedia.Snapshot(null);
    private MediaSession.Token lastPlaying, feedbackToken, dialogToken;
    private long lastPlayingAt;
    private long transientUntil,skipUntil;
    private int renderedHeight=32, renderedWidth=124, renderedX, renderedY;
    private boolean mediaObserved;
    private String beforeIdentity, eventDialogKey;
    private MotionIslandView capsule;
    private MotionAstronautView astronaut;
    private Dialog dialog, eventDialog;
    private boolean ambient = true, screenOff, closed, refreshing, actionRegistered, eventRegistered, environmentRegistered;
    private final ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) { refresh(); }
    };

    public static HeckerMotionIsland create(Context context) {
        if (!"coral".equals(Build.DEVICE)) return null;
        try { return new HeckerMotionIsland(context); }
        catch (RuntimeException unavailable) {
            Log.w(TAG, "Motion Island unavailable; retaining native glow", unavailable);
            return null;
        }
    }
    private HeckerMotionIsland(Context context) {
        this.context = context;
        windows = context.getSystemService(WindowManager.class);
        power = context.getSystemService(PowerManager.class);
        if (windows == null || power == null) throw new IllegalStateException("No window/power service");
        music = new HeckerQsMedia(context, snapshot -> {
            HeckerQsMedia.Snapshot previous = media;
            boolean same = previous.token != null && previous.token.equals(snapshot.token);
            int mediaAction = mediaObserved ? MotionIslandState.mediaAction(same,
                    previous.playing, snapshot.playing, snapshot.paused, previous.identity != null
                        && snapshot.identity != null && !previous.identity.equals(snapshot.identity)) : MotionIslandState.NONE;
            mediaObserved = true;
            if (media.playing) { lastPlaying = media.token; lastPlayingAt = now(); }
            media = snapshot;
            if (snapshot.playing) { lastPlaying = snapshot.token; lastPlayingAt = now(); }
            refresh();
            int currentAction = state.current(now());
            boolean gestureInFlight = currentAction != MotionIslandState.NONE && currentAction != MotionIslandState.PLAY && currentAction != MotionIslandState.PAUSE;
            if (mediaAction != MotionIslandState.NONE && (mediaAction == MotionIslandState.PAUSE || !gestureInFlight) && setting("hecker_motion_media_events", 1, ActivityManager.getCurrentUser())
                    && !(state.current(now()) == mediaAction && now() - state.when < 700)
                    && state.acceptMedia(mediaAction, ActivityManager.getCurrentUser(), now())) {
                feedbackToken = snapshot.token; state.update(state.sequence, true, snapshot.volume);
                if (mediaAction == MotionIslandState.PAUSE) skipUntil = 0;
                state.direction = mediaAction == MotionIslandState.NEXT ? 1 : 0;
                main.removeCallbacks(expire); main.postDelayed(expire, MotionIslandState.ACTION_DURATION); refresh();
            }
        }, true, null);
        try {
            context.registerReceiver(actions, new IntentFilter(ACTION),
                    "android.permission.STATUS_BAR_SERVICE", main, Context.RECEIVER_EXPORTED);
            actionRegistered = true;
            context.registerReceiver(eventReceiver, new IntentFilter(ACTION_EVENT),
                    "android.permission.STATUS_BAR_SERVICE", main, Context.RECEIVER_EXPORTED);
            eventRegistered = true;
            IntentFilter filter = new IntentFilter(Intent.ACTION_USER_SWITCHED);
            filter.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            context.registerReceiver(environment, filter, Context.RECEIVER_NOT_EXPORTED);
            environmentRegistered = true;
            for (String key : new String[]{ISLAND, CREATURE, "aware_enabled", "hecker_motion_character", "hecker_motion_bar_height", "hecker_motion_bar_width", "hecker_motion_bar_x", "hecker_motion_bar_y", "hecker_motion_media_events",
                    "hecker_motion_notifications", "hecker_motion_calls", "hecker_motion_weather", "hecker_motion_steps", "hecker_motion_recent", "hecker_motion_morph"})
                context.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(key),
                        false, observer, UserHandle.USER_ALL);
        } catch (RuntimeException unavailable) { close(); throw unavailable; }
    }
    // The native host still owns glow lifecycle. Music visibility is independent of glow fades.
    public void feedbackAdded(View feedback) { refresh(); }
    public void feedbackRemoved(View feedback) { refresh(); }
    public void setAmbient(boolean ambient) { this.ambient = ambient; refresh(); }

    private final BroadcastReceiver actions = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (closed || !ACTION.equals(intent.getAction()) || intent.getIntExtra("version", 0) != 1) return;
            try {
                refresh();
                MediaSession.Token token = intent.getParcelableExtra("session", MediaSession.Token.class);
                HeckerQsMedia.Snapshot target = token == null ? null : music.snapshotFor(token);
                // A pause callback can precede its command event. Only the just-playing music
                // session gets that finite farewell; arbitrary paused/video sessions cannot show it.
                boolean recent = token != null && token.equals(lastPlaying) && now() - lastPlayingAt < 3000;
                int action = intent.getIntExtra("action", 0);
                // Keep a successful PLAY request pending while its callback catches up. Visibility
                // still requires actual playback, so a rejected/delayed play cannot show an idle island.
                if (target == null || !target.active && !recent || !(target.playing || recent || action == MotionIslandState.PLAY)
                        || !state.accept(action, intent.getIntExtra("user", -1),
                                intent.getLongExtra("when", -1), now())) return;
                feedbackToken = token;
                Log.d(TAG, "Gesture accepted: action=" + action + " creature="
                        + setting(CREATURE, 1, ActivityManager.getCurrentUser()));
                if(action==MotionIslandState.NEXT||action==MotionIslandState.PREVIOUS){skipUntil=now()+3500;
                    main.removeCallbacks(settleSkip);main.postDelayed(settleSkip,3500);}
                else if(action==MotionIslandState.PAUSE)skipUntil=0;
                state.direction = Math.max(-1, Math.min(1, intent.getIntExtra("direction", 0)));
                beforeIdentity = intent.getStringExtra("before_identity");
                if (beforeIdentity != null && beforeIdentity.length() > 512) beforeIdentity = null;
                main.removeCallbacks(expire);
                main.postDelayed(expire, Math.max(1, state.when + MotionIslandState.ACTION_DURATION - now()));
                refresh();
            } catch (RuntimeException malformed) {
                state.clear(); refresh();
                Log.w(TAG, "Invalid motion feedback", malformed);
            }
        }
    };
    private final BroadcastReceiver eventReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (closed || !ACTION_EVENT.equals(intent.getAction())) return;
            try {
                handleIslandEvent(intent);
            } catch (RuntimeException malformed) {
                Log.w(TAG, "Invalid island event", malformed);
            }
        }
    };
    private void handleIslandEvent(Intent intent) {
        int user = ActivityManager.getCurrentUser();
        String kind = intent.getStringExtra("event_type");
        if (kind == null) return;
        long time = now();
        String key = intent.getStringExtra("key");
        String pkg = intent.getStringExtra("package");
        String title = intent.getStringExtra("title");
        String text = intent.getStringExtra("text");
        switch (kind) {
            case "notification": {
                if (!setting("hecker_motion_notifications", 1, user) || key == null || key.isEmpty()) return;
                String otp = MotionIslandEvents.extractOtp(title, text);
                android.app.PendingIntent replyIntent = intent.getParcelableExtra("reply_intent", android.app.PendingIntent.class);
                android.app.RemoteInput remoteInput = intent.getParcelableExtra("remote_input", android.app.RemoteInput.class);
                boolean hasReply = replyIntent != null && remoteInput != null;
                if (hasReply) replyActionsMap.put(key, new HeckerMotionIslandDialog.ReplyAction(
                        replyIntent, remoteInput, intent.getStringExtra("reply_label")));
                else replyActionsMap.remove(key);
                android.app.PendingIntent content = intent.getParcelableExtra("content_intent", android.app.PendingIntent.class);
                if (content != null) contentIntentsMap.put(key, content);
                else contentIntentsMap.remove(key);
                int type = otp != null ? MotionIslandEvents.TYPE_OTP : MotionIslandEvents.TYPE_NOTIFICATION;
                long duration = otp != null ? MotionIslandEvents.OTP_DURATION_MS : MotionIslandEvents.NOTIFICATION_DURATION_MS;
                events.put(new MotionIslandEvents.PillEvent(type, key, pkg, title, text, otp,
                        false, false, hasReply, MotionIslandEvents.CALL_SRC_STANDARD, time, time + duration), time);
                scheduleEventPrune(duration);
                break;
            }
            case "call": {
                if (!setting("hecker_motion_calls", 1, user) || key == null || key.isEmpty()) return;
                boolean incoming = intent.getIntExtra("incoming", 0) != 0;
                boolean ongoing = intent.getIntExtra("ongoing", 1) != 0;
                int source = intent.getIntExtra("call_source", MotionIslandEvents.CALL_SRC_STANDARD);
                if (source == MotionIslandEvents.CALL_SRC_STANDARD) {
                    if (MotionIslandEvents.isTelegramPackage(pkg)) source = MotionIslandEvents.CALL_SRC_TELEGRAM;
                    else if (MotionIslandEvents.isWhatsAppPackage(pkg)) source = MotionIslandEvents.CALL_SRC_WHATSAPP;
                }
                android.app.PendingIntent answer = intent.getParcelableExtra("answer_intent", android.app.PendingIntent.class);
                android.app.PendingIntent decline = intent.getParcelableExtra("decline_intent", android.app.PendingIntent.class);
                android.app.PendingIntent hangUp = intent.getParcelableExtra("hangup_intent", android.app.PendingIntent.class);
                callActionsMap.put(key, new HeckerMotionIslandDialog.CallActions(answer, decline, hangUp));
                android.app.PendingIntent content = intent.getParcelableExtra("content_intent", android.app.PendingIntent.class);
                if (content != null) contentIntentsMap.put(key, content);
                events.put(new MotionIslandEvents.PillEvent(MotionIslandEvents.TYPE_CALL, key, pkg, title, text,
                        null, incoming, ongoing, false, source, time, 0L), time);
                break;
            }
            case "weather": {
                if (!setting("hecker_motion_weather", 0, user)) return;
                String summary = MotionIslandEvents.weatherSummary(
                        intent.getStringExtra("temperature"), intent.getStringExtra("condition"));
                if (summary.isEmpty()) return;
                events.put(new MotionIslandEvents.PillEvent(MotionIslandEvents.TYPE_WEATHER, "weather", pkg,
                        title != null ? title : context.getString(R.string.hecker_motion_weather), summary,
                        null, false, false, false, MotionIslandEvents.CALL_SRC_STANDARD,
                        time, time + MotionIslandEvents.WEATHER_DURATION_MS), time);
                scheduleEventPrune(MotionIslandEvents.WEATHER_DURATION_MS);
                break;
            }
            case "steps": {
                if (!setting("hecker_motion_steps", 0, user)) return;
                String summary = MotionIslandEvents.stepsSummary(
                        intent.getIntExtra("steps", 0), intent.getIntExtra("goal", 0));
                events.put(new MotionIslandEvents.PillEvent(MotionIslandEvents.TYPE_STEPS, "steps", pkg,
                        title != null ? title : context.getString(R.string.hecker_motion_steps), summary,
                        null, false, false, false, MotionIslandEvents.CALL_SRC_STANDARD,
                        time, time + MotionIslandEvents.STEPS_DURATION_MS), time);
                scheduleEventPrune(MotionIslandEvents.STEPS_DURATION_MS);
                break;
            }
            case "recent": {
                if (!setting("hecker_motion_recent", 0, user)) return;
                String pkgs = intent.getStringExtra("recent_packages");
                String labels = intent.getStringExtra("recent_labels");
                java.util.List<MotionIslandEvents.RecentEntry> list = new java.util.ArrayList<>();
                if (pkgs != null && !pkgs.isEmpty()) {
                    String[] pArr = pkgs.split(",");
                    String[] lArr = labels == null ? new String[0] : labels.split(",");
                    for (int i = 0; i < pArr.length; i++) {
                        String p = pArr[i].trim();
                        if (p.isEmpty()) continue;
                        String l = i < lArr.length ? lArr[i].trim() : p;
                        list.add(new MotionIslandEvents.RecentEntry(p, l));
                    }
                }
                events.setRecents(list, time);
                if (!list.isEmpty()) {
                    events.put(new MotionIslandEvents.PillEvent(MotionIslandEvents.TYPE_RECENT, "recent", "",
                            context.getString(R.string.hecker_motion_recent), "", null,
                            false, false, false, MotionIslandEvents.CALL_SRC_STANDARD,
                            time, time + MotionIslandEvents.RECENT_DURATION_MS), time);
                    scheduleEventPrune(MotionIslandEvents.RECENT_DURATION_MS);
                }
                break;
            }
            case "notification_removed":
            case "call_ended":
                clearEventData(key, time);
                break;
            case "clear":
                clearAllEvents();
                break;
            default:
                return;
        }
        refresh();
    }
    private void clearEventData(String key, long time) {
        if (key == null) return;
        events.remove(key, time);
        callActionsMap.remove(key);
        replyActionsMap.remove(key);
        contentIntentsMap.remove(key);
        if (key.equals(eventDialogKey)) dismissEventDialog();
    }
    private void clearAllEvents() {
        events.clear();
        callActionsMap.clear();
        replyActionsMap.clear();
        contentIntentsMap.clear();
        dismissEventDialog();
    }
    private void scheduleEventPrune(long delayMs) {
        main.removeCallbacks(pruneEvents);
        main.postDelayed(pruneEvents, Math.max(250L, delayMs + 50L));
    }
    private final BroadcastReceiver environment = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) screenOff = true;
            if (Intent.ACTION_SCREEN_ON.equals(action)) screenOff = false;
            if (Intent.ACTION_USER_SWITCHED.equals(action) || Intent.ACTION_CONFIGURATION_CHANGED.equals(action)) {
                state.clear(); clearAllEvents(); lastPlaying = null; feedbackToken = null;
                music.stop(); media = new HeckerQsMedia.Snapshot(null); mediaObserved = false;
                removeViews(); dismissDialog();
            }
            refresh();
        }
    };
    private boolean setting(String key, int fallback, int user) {
        return Settings.Secure.getIntForUser(context.getContentResolver(), key, fallback, user) != 0;
    }
    private void refresh() {
        if (closed || refreshing) return;
        refreshing = true;
        try {
            int user = ActivityManager.getCurrentUser();
            boolean awake = !ambient && !screenOff && power.isInteractive();
            boolean enabled = setting(ISLAND, 1, user) && setting("aware_enabled", 0, user);
            if (awake && enabled) music.start();
            else {
                music.stop(); media = new HeckerQsMedia.Snapshot(null); mediaObserved = false; lastPlaying = null;
                dismissDialog(); dismissEventDialog();
            }
            if (!awake || !enabled) clearAllEvents();
            else {
                if (!setting("hecker_motion_notifications", 1, user)) {
                    events.clearByType(MotionIslandEvents.TYPE_NOTIFICATION, now());
                    events.clearByType(MotionIslandEvents.TYPE_OTP, now());
                }
                if (!setting("hecker_motion_calls", 1, user)) events.clearByType(MotionIslandEvents.TYPE_CALL, now());
                if (!setting("hecker_motion_weather", 0, user)) events.clearByType(MotionIslandEvents.TYPE_WEATHER, now());
                if (!setting("hecker_motion_steps", 0, user)) events.clearByType(MotionIslandEvents.TYPE_STEPS, now());
                if (!setting("hecker_motion_recent", 0, user)) events.clearByType(MotionIslandEvents.TYPE_RECENT, now());
            }
            int action = state.current(now());
            boolean skipping = action == MotionIslandState.NEXT || action == MotionIslandState.PREVIOUS;
            if (media.playing) transientUntil = now() + 2500;
            boolean holding = awake && lastPlaying != null && (now()<skipUntil
                ||skipping&&now()<transientUntil);
            state.environment(enabled, setting(CREATURE, 1, user), awake, media.playing || holding, user);
            state.character=Math.max(0,Math.min(3,Settings.Secure.getIntForUser(context.getContentResolver(),"hecker_motion_character",0,user)));
            if (!media.active && !holding) { state.clear(); feedbackToken = null; }
            if (dialog != null && (!awake || !enabled || dialogToken == null
                    || !music.snapshotFor(dialogToken).active)) dismissDialog();
            if (eventDialog != null && (eventDialogKey == null || events.primary(now()) == null)) dismissEventDialog();
            if (feedbackToken != null && state.current(now()) != MotionIslandState.NONE) {
                HeckerQsMedia.Snapshot result = music.snapshotFor(feedbackToken);
                boolean confirmed = state.confirmed || state.action == MotionIslandState.PLAY && result.playing
                        || state.action == MotionIslandState.PAUSE && result.paused;
                if (state.action == MotionIslandState.NEXT || state.action == MotionIslandState.PREVIOUS)
                    confirmed |= beforeIdentity != null && result.identity != null && !beforeIdentity.equals(result.identity);
                state.update(state.sequence, confirmed, result.volume);
            }
            render();
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Motion Island refresh unavailable", unavailable); close();
        } finally { refreshing = false; }
    }
    private void render() {
        long time = now();
        int user = ActivityManager.getCurrentUser();
        boolean awake = !ambient && !screenOff && power.isInteractive();
        boolean enabled = setting(ISLAND, 1, user) && setting("aware_enabled", 0, user);
        MotionIslandEvents.PillEvent primaryEvent = awake && enabled ? events.primary(time) : null;
        if (!state.visible(time) && primaryEvent == null) { removeViews(); return; }
        int height=Math.max(26,Math.min(56,Settings.Secure.getIntForUser(context.getContentResolver(),
            "hecker_motion_bar_height",32,user)));
        int width=Math.max(92,Math.min(220,Settings.Secure.getIntForUser(context.getContentResolver(),
            "hecker_motion_bar_width",124,user)));
        int x=Settings.Secure.getIntForUser(context.getContentResolver(),"hecker_motion_bar_x",0,user);
        int y=Settings.Secure.getIntForUser(context.getContentResolver(),"hecker_motion_bar_y",0,user);
        x=Math.max(-160,Math.min(160,x));y=Math.max(0,Math.min(160,y));
        if(height!=renderedHeight||width!=renderedWidth||x!=renderedX||y!=renderedY){
            removeViews();renderedHeight=height;renderedWidth=width;renderedX=x;renderedY=y;
        }
        boolean animate = ValueAnimator.areAnimatorsEnabled() && !power.isPowerSaveMode();
        if (capsule == null) {
            MotionIslandView view = new MotionIslandView(context);
            view.setOnClickListener(v -> openPlayer());
            if (!add(view, dp(width), dp(height), 0, false, "HeckerMotionIsland")) return;
            capsule = view;
        }
        if (primaryEvent != null) {
            int badge = events.notificationCount(time);
            boolean isCall = primaryEvent.type == MotionIslandEvents.TYPE_CALL;
            boolean isOtp = primaryEvent.type == MotionIslandEvents.TYPE_OTP;
            int accent = isCall ? (primaryEvent.incomingCall ? 0xff4be39a : 0xff70d0fb)
                    : isOtp ? 0xffffbe65 : 0xff70d0fb;
            String pillText = isOtp && primaryEvent.otpCode != null
                    ? MotionIslandEvents.formatOtpForDisplay(primaryEvent.otpCode)
                    : !primaryEvent.title.isEmpty() ? primaryEvent.title : primaryEvent.text;
            capsule.updateEvent(pillText, badge, accent, isCall, isOtp, isCall, animate);
            removeAstronaut();
            return;
        }
        String label = state.current(time) == MotionIslandState.NONE
                ? (media.title == null ? context.getString(R.string.hecker_motion_playing) : media.title) : label();
        capsule.update(media, label, animate);
        if (state.creatureVisible(time) && dialog == null) {
            if (astronaut == null) {
                MotionAstronautView view = new MotionAstronautView(context);
                // Match MotionIslandView's painted bottom, including density rounding.
                if (add(view, dp(224 * height/32f), dp(150 * height/32f), dp(height) - dp(3), true, "HeckerMotionAstronaut")) astronaut = view;
            }
            if (astronaut != null) astronaut.update(state, animate);
        } else removeAstronaut();
    }
    private boolean add(View view, int width, int height, int y, boolean decoration, String title) {
        int available = windows.getCurrentWindowMetrics().getBounds().width();
        int capsuleWidth = Math.min(dp(renderedWidth), available - dp(24));
        int anchorX = Math.max(-(available-capsuleWidth)/2, Math.min((available-capsuleWidth)/2, dp(renderedX)));
        if (view instanceof MotionAstronautView) ((MotionAstronautView) view).setAnchorOffset(anchorX);
        // The non-touchable decoration spans the display. Its rope stays under the capsule
        // even near an edge; WindowManager cannot independently clamp the wider companion.
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(decoration ? available : Math.min(width, available - dp(24)),
                height, 2041, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | (decoration ? WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : 0), PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.x = decoration ? 0 : anchorX;
        params.y = Math.min(y + dp(renderedY), Math.max(0, windows.getCurrentWindowMetrics().getBounds().height()-height));
        params.setFitInsetsTypes(0);
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
        params.setTitle(title);
        try {
            WindowManager.LayoutParams.class.getMethod("setTrustedOverlay").invoke(params);
            windows.addView(view, params); return true;
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            Log.w(TAG, "Motion Island window unavailable", unavailable); return false;
        }
    }
    private void openPlayer() {
        long time = now();
        MotionIslandEvents.PillEvent primaryEvent = events.primary(time);
        if (primaryEvent != null) {
            if (eventDialog != null) { dismissEventDialog(); return; }
            dismissDialog();
            try {
                boolean morph = ValueAnimator.areAnimatorsEnabled() && !power.isPowerSaveMode()
                        && setting("hecker_motion_morph", 1, ActivityManager.getCurrentUser());
                eventDialogKey = primaryEvent.key;
                events.setExpanded(true, time);
                eventDialog = HeckerMotionIslandDialog.show(context, primaryEvent,
                        events.notificationCount(time),
                        callActionsMap.get(primaryEvent.key),
                        replyActionsMap.get(primaryEvent.key),
                        events.recents(), morph,
                        new HeckerMotionIslandDialog.Callbacks() {
                            @Override public void onDismissed() {
                                eventDialog = null; eventDialogKey = null;
                                events.setExpanded(false, now()); refresh();
                            }
                            @Override public void onClearEvent(String key) {
                                clearEventData(key, now()); refresh();
                            }
                            @Override public void onOpenContent(String key) {
                                android.app.PendingIntent pi = contentIntentsMap.get(key);
                                if (pi != null) try { pi.send(); } catch (android.app.PendingIntent.CanceledException | RuntimeException ignored) { }
                            }
                            @Override public void onLaunchPackage(String packageName) {
                                Intent launch = context.getPackageManager().getLaunchIntentForPackage(packageName);
                                if (launch != null) {
                                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    try { context.startActivity(launch); } catch (RuntimeException ignored) { }
                                }
                            }
                        });
            } catch (RuntimeException unavailable) {
                eventDialogKey = null; events.setExpanded(false, now());
                Log.w(TAG, "Island event card unavailable", unavailable);
            }
            return;
        }
        if (dialog != null || !state.visible(time) || media.token == null) return;
        try {
            dialogToken = media.token;
            dialog = HeckerMotionMediaDialog.show(context, dialogToken, () -> {
                dialog = null; dialogToken = null; refresh();
            });
            removeAstronaut();
        } catch (RuntimeException unavailable) {
            dialogToken = null; Log.w(TAG, "Media card unavailable", unavailable);
        }
    }
    private void dismissDialog() {
        Dialog old = dialog; dialog = null; dialogToken = null;
        if (old != null) old.dismiss();
    }
    private void dismissEventDialog() {
        Dialog old = eventDialog; eventDialog = null; eventDialogKey = null;
        if (old != null) old.dismiss();
    }
    private String label() {
        switch (state.current(now())) {
            case MotionIslandState.PLAY: return context.getString(state.confirmed ? R.string.hecker_motion_playing : R.string.hecker_motion_play);
            case MotionIslandState.PAUSE: return context.getString(state.confirmed ? R.string.hecker_motion_paused : R.string.hecker_motion_pause);
            case MotionIslandState.NEXT: return context.getString(state.confirmed ? R.string.hecker_motion_skipped : R.string.hecker_motion_next);
            case MotionIslandState.PREVIOUS: return context.getString(state.confirmed ? R.string.hecker_motion_previous_done : R.string.hecker_motion_previous);
            case MotionIslandState.VOLUME_UP:
            case MotionIslandState.VOLUME_DOWN:
                return state.volume >= 0 ? context.getString(R.string.hecker_motion_volume, state.volume)
                        : context.getString(state.action == MotionIslandState.VOLUME_UP ? R.string.hecker_motion_volume_up : R.string.hecker_motion_volume_down);
            case MotionIslandState.SEEK_FORWARD: return context.getString(R.string.hecker_motion_forward);
            case MotionIslandState.SEEK_BACK: return context.getString(R.string.hecker_motion_rewind);
            case MotionIslandState.MODE_TRACK: return context.getString(R.string.hecker_motion_track_mode);
            case MotionIslandState.MODE_VOLUME: return context.getString(R.string.hecker_motion_volume_mode);
            case MotionIslandState.MODE_SEEK: return context.getString(R.string.hecker_motion_seek_mode);
            default: return context.getString(R.string.hecker_motion_playing);
        }
    }
    private final Runnable expire = () -> { state.clear(); feedbackToken = null; refresh(); };
    private final Runnable settleSkip=()->{skipUntil=0;refresh();};
    private final Runnable pruneEvents = () -> { events.prune(now()); refresh(); };
    private void removeAstronaut() {
        if (astronaut == null) return;
        astronaut.stop(); remove(astronaut); astronaut = null;
    }
    private void removeViews() {
        removeAstronaut();
        if (capsule != null) { capsule.stop(); remove(capsule); capsule = null; }
    }
    private void remove(View view) {
        try { windows.removeViewImmediate(view); } catch (IllegalArgumentException alreadyRemoved) { }
    }
    private int dp(float n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }
    @Override public void close() {
        if (closed) return;
        closed = true; main.removeCallbacksAndMessages(null);
        music.stop(); dismissDialog(); clearAllEvents(); removeViews();
        context.getContentResolver().unregisterContentObserver(observer);
        if (actionRegistered) context.unregisterReceiver(actions);
        if (eventRegistered) context.unregisterReceiver(eventReceiver);
        if (environmentRegistered) context.unregisterReceiver(environment);
    }
    private static long now() { return SystemClock.elapsedRealtime(); }
}
