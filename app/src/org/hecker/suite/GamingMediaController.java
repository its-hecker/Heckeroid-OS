// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.List;
import java.util.Locale;

/** Live MediaSession bridge for GameSpace: track metadata, album art colors, playback controls, and seekbar. */
final class GamingMediaController {
    static final class Snapshot {
        final boolean hasSession;
        final boolean permissionMissing;
        final boolean playing;
        final String title;
        final String artist;
        final Bitmap artwork;
        final int accentColor;
        final int secondaryColor;
        final boolean lightForeground;
        final long positionMs;
        final long durationMs;

        Snapshot(boolean hasSession, boolean permissionMissing, boolean playing,
                String title, String artist, Bitmap artwork,
                int accentColor, int secondaryColor, boolean lightForeground,
                long positionMs, long durationMs) {
            this.hasSession = hasSession;
            this.permissionMissing = permissionMissing;
            this.playing = playing;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.artwork = artwork;
            this.accentColor = accentColor;
            this.secondaryColor = secondaryColor;
            this.lightForeground = lightForeground;
            this.positionMs = Math.max(0L, positionMs);
            this.durationMs = Math.max(0L, durationMs);
        }

        static Snapshot empty(boolean permissionMissing) {
            return new Snapshot(false, permissionMissing, false, "", "", null,
                    0xff25334a, 0xff111827, true, 0L, 0L);
        }
    }

    interface Listener {
        void onMediaChanged(Snapshot snapshot);
    }

    private final Context context;
    private final MediaSessionManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private MediaController active;
    private boolean started;
    private boolean permissionMissing;
    private Bitmap lastArtRef;
    private int lastPrimary = 0xff25334a;
    private int lastSecondary = 0xff111827;
    private boolean lastLightFg = true;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            this::pickController;

    private final MediaController.Callback controllerCallback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { emit(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            emit();
            scheduleTick();
        }
        @Override public void onSessionDestroyed() {
            detachController();
            refreshSessions();
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!started) return;
            emit();
            if (isPlaying(active)) handler.postDelayed(this, 500L);
        }
    };

    GamingMediaController(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.manager = this.context.getSystemService(MediaSessionManager.class);
        this.listener = listener;
    }

    void start() {
        if (started || manager == null) return;
        started = true;
        ComponentName component = listenerComponent();
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component, handler);
            permissionMissing = false;
            pickController(manager.getActiveSessions(component));
        } catch (SecurityException e) {
            permissionMissing = true;
            emit();
        }
    }

    void stop() {
        started = false;
        handler.removeCallbacks(tick);
        if (manager != null) {
            try { manager.removeOnActiveSessionsChangedListener(sessionsListener); }
            catch (RuntimeException ignored) { }
        }
        detachController();
    }

    private ComponentName listenerComponent() {
        return GamingDanmakuService.hasAccess(context)
                ? new ComponentName(context, GamingDanmakuService.class) : null;
    }

    private void refreshSessions() {
        if (!started || manager == null) return;
        try {
            permissionMissing = false;
            pickController(manager.getActiveSessions(listenerComponent()));
        } catch (SecurityException e) {
            permissionMissing = true;
            emit();
        }
    }

    private void pickController(List<MediaController> controllers) {
        MediaController best = null;
        if (controllers != null) {
            for (MediaController controller : controllers) {
                if (best == null) best = controller;
                if (isPlaying(controller)) { best = controller; break; }
            }
        }
        if (best != active) {
            detachController();
            active = best;
            if (active != null) active.registerCallback(controllerCallback, handler);
        }
        emit();
        scheduleTick();
    }

    private void detachController() {
        if (active != null) {
            try { active.unregisterCallback(controllerCallback); }
            catch (RuntimeException ignored) { }
            active = null;
        }
    }

    private void scheduleTick() {
        handler.removeCallbacks(tick);
        if (started && isPlaying(active)) handler.postDelayed(tick, 500L);
    }

    private static boolean isPlaying(MediaController controller) {
        if (controller == null) return false;
        PlaybackState state = controller.getPlaybackState();
        return state != null && state.getState() == PlaybackState.STATE_PLAYING;
    }

    private long computePosition(PlaybackState state, long durationMs) {
        if (state == null) return 0L;
        long pos = state.getPosition();
        if (state.getState() == PlaybackState.STATE_PLAYING) {
            long elapsed = SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime();
            pos += Math.round(elapsed * state.getPlaybackSpeed());
        }
        if (durationMs > 0L) pos = Math.min(durationMs, pos);
        return Math.max(0L, pos);
    }

    void togglePlayPause() {
        if (active == null) return;
        MediaController.TransportControls controls = active.getTransportControls();
        if (isPlaying(active)) controls.pause();
        else controls.play();
    }

    void skipPrevious() {
        if (active != null) active.getTransportControls().skipToPrevious();
    }

    void skipNext() {
        if (active != null) active.getTransportControls().skipToNext();
    }

    void seekTo(long positionMs) {
        if (active == null) return;
        active.getTransportControls().seekTo(Math.max(0L, positionMs));
        handler.postDelayed(this::emit, 120L);
    }

    private void emit() {
        if (listener == null) return;
        if (permissionMissing) {
            listener.onMediaChanged(Snapshot.empty(true));
            return;
        }
        if (active == null) {
            listener.onMediaChanged(Snapshot.empty(false));
            return;
        }
        MediaMetadata meta = active.getMetadata();
        PlaybackState state = active.getPlaybackState();
        String title = meta == null ? "" : firstNonEmpty(
                meta.getString(MediaMetadata.METADATA_KEY_TITLE),
                meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
        String artist = meta == null ? "" : firstNonEmpty(
                meta.getString(MediaMetadata.METADATA_KEY_ARTIST),
                meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
        Bitmap art = meta == null ? null : firstNonNull(
                meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART),
                meta.getBitmap(MediaMetadata.METADATA_KEY_ART),
                meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON));
        long duration = meta == null ? 0L : Math.max(0L, meta.getLong(MediaMetadata.METADATA_KEY_DURATION));
        long position = computePosition(state, duration);

        if (art != null && art != lastArtRef) {
            lastArtRef = art;
            extractColors(art);
        } else if (art == null) {
            lastArtRef = null;
            lastPrimary = 0xff26344b;
            lastSecondary = 0xff101725;
            lastLightFg = true;
        }

        boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        listener.onMediaChanged(new Snapshot(true, false, playing, title, artist, art,
                lastPrimary, lastSecondary, lastLightFg, position, duration));
    }

    private void extractColors(Bitmap source) {
        try {
            Bitmap scaled = Bitmap.createScaledBitmap(source, 16, 16, true);
            long rSum = 0, gSum = 0, bSum = 0;
            int count = 0;
            float[] hsv = new float[3];
            int bestVibrant = 0;
            float bestScore = -1f;
            for (int y = 0; y < scaled.getHeight(); y++) {
                for (int x = 0; x < scaled.getWidth(); x++) {
                    int px = scaled.getPixel(x, y);
                    int r = Color.red(px), g = Color.green(px), b = Color.blue(px);
                    rSum += r; gSum += g; bSum += b; count++;
                    Color.RGBToHSV(r, g, b, hsv);
                    float score = hsv[1] * (1f - Math.abs(hsv[2] - 0.55f));
                    if (score > bestScore && hsv[2] > 0.15f) {
                        bestScore = score;
                        bestVibrant = px;
                    }
                }
            }
            if (scaled != source) scaled.recycle();
            int avg = count > 0
                    ? Color.rgb((int) (rSum / count), (int) (gSum / count), (int) (bSum / count))
                    : 0xff25334a;
            int primary = bestScore > 0.18f ? bestVibrant : avg;
            // Deepen slightly so foreground text & seekbar remain crisp over translucent glass.
            Color.colorToHSV(primary, hsv);
            hsv[1] = Math.min(0.75f, hsv[1] * 0.9f);
            hsv[2] = Math.max(0.24f, Math.min(0.56f, hsv[2] * 0.72f));
            lastPrimary = Color.HSVToColor(hsv);
            hsv[2] = Math.max(0.11f, hsv[2] * 0.44f);
            lastSecondary = Color.HSVToColor(hsv);
            double luma = (0.299 * Color.red(lastPrimary)
                    + 0.587 * Color.green(lastPrimary)
                    + 0.114 * Color.blue(lastPrimary)) / 255.0;
            lastLightFg = luma < 0.72;
        } catch (RuntimeException ignored) {
            lastPrimary = 0xff25334a;
            lastSecondary = 0xff111827;
            lastLightFg = true;
        }
    }

    static String formatTime(long ms) {
        if (ms <= 0L) return "0:00";
        long totalSec = ms / 1000L;
        long mins = totalSec / 60L;
        long secs = totalSec % 60L;
        if (mins >= 60L) {
            long hrs = mins / 60L;
            return String.format(Locale.getDefault(), "%d:%02d:%02d", hrs, mins % 60L, secs);
        }
        return String.format(Locale.getDefault(), "%d:%02d", mins, secs);
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static Bitmap firstNonNull(Bitmap... values) {
        for (Bitmap b : values) if (b != null && !b.isRecycled()) return b;
        return null;
    }
}
