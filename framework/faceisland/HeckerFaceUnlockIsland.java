// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.hecker;

import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.biometrics.BiometricSourceType;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import com.android.keyguard.KeyguardUpdateMonitor;
import com.android.keyguard.KeyguardUpdateMonitorCallback;
import com.android.systemui.res.R;

/** Native keyguard feedback: observes face callbacks without delaying or requesting an unlock. */
public final class HeckerFaceUnlockIsland {
    private static final String SETTING = "hecker_face_unlock_island";
    private static final String TAG = "HeckerFaceIsland";
    private static HeckerFaceUnlockIsland instance;
    private final Context context;
    private final KeyguardUpdateMonitor monitor;
    private final WindowManager windows;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final FaceIslandState state = new FaceIslandState();
    private IslandView view;
    private boolean visible;
    private boolean awake;

    public static void start(Context context, KeyguardUpdateMonitor monitor) {
        if (instance != null) return;
        instance = new HeckerFaceUnlockIsland(context, monitor);
    }

    private HeckerFaceUnlockIsland(Context context, KeyguardUpdateMonitor monitor) {
        this.context = context;
        this.monitor = monitor;
        windows = context.getSystemService(WindowManager.class);
        visible = monitor.isKeyguardVisible();
        awake = monitor.isDeviceInteractive();
        context.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(SETTING),
                false, new ContentObserver(handler) {
                    @Override public void onChange(boolean selfChange) { refresh(); }
                }, UserHandle.USER_ALL);
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) {
                remove();
                state.expire();
                refresh();
            }
        }, new IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED), Context.RECEIVER_NOT_EXPORTED);
        monitor.registerCallback(callback);
        refresh();
    }

    private final KeyguardUpdateMonitorCallback callback = new KeyguardUpdateMonitorCallback() {
        @Override public void onKeyguardVisibilityChanged(boolean showing) {
            visible = showing;
            refresh();
        }
        @Override public void onStartedWakingUp() { awake = true; refresh(); }
        @Override public void onStartedGoingToSleep(int why) { awake = false; refresh(); }
        @Override public void onUserSwitchComplete(int userId) {
            // Invalidate an old user's successful session even when keyguard stays visible.
            state.environment(false, false, false, userId);
            remove();
            refresh();
        }
        @Override public void onStrongAuthStateChanged(int userId) {
            if (userId == ActivityManager.getCurrentUser()) {
                state.expire();
                remove();
            }
        }
        @Override public void onBiometricRunningStateChanged(boolean running, BiometricSourceType type) {
            environment();
            state.running(type == BiometricSourceType.FACE, running);
            render();
        }
        @Override public void onBiometricAuthenticated(int userId, BiometricSourceType type, boolean strong) {
            environment();
            if (state.authenticated(type == BiometricSourceType.FACE, userId,
                    monitor.isUnlockingWithBiometricAllowed(strong))) {
                render();
                handler.removeCallbacks(expire);
                handler.postDelayed(expire, 1100);
            }
        }
        @Override public void onBiometricAuthFailed(BiometricSourceType type) {
            state.failed(type == BiometricSourceType.FACE); render();
        }
        @Override public void onBiometricError(int code, String message, BiometricSourceType type) {
            state.failed(type == BiometricSourceType.FACE); render();
        }
    };

    private void environment() {
        boolean enabled = context.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT
                && Settings.Secure.getIntForUser(context.getContentResolver(), SETTING, 1,
                        ActivityManager.getCurrentUser()) != 0;
        state.environment(enabled, visible, awake, ActivityManager.getCurrentUser());
    }

    private void refresh() {
        environment();
        if (monitor.isFaceAuthOrDetectionRunning()) state.running(true, true);
        render();
    }

    private final Runnable expire = () -> { state.expire(); remove(); };

    private void render() {
        if (state.state() == FaceIslandState.HIDDEN) { remove(); return; }
        if (view == null && windows != null) {
            IslandView next = new IslandView(context);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    dp(196), dp(36), WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.setFitInsetsTypes(0);
            params.y = dp(6);
            // Move beneath a central camera cutout; Pixel 4's forehead needs no offset.
            DisplayCutout cutout = windows.getCurrentWindowMetrics().getWindowInsets().getDisplayCutout();
            if (cutout != null) {
                int center = windows.getCurrentWindowMetrics().getBounds().width() / 2;
                for (Rect bounds : cutout.getBoundingRects()) {
                    if (bounds.top == 0 && bounds.left < center + dp(98)
                            && bounds.right > center - dp(98)) {
                        params.y = Math.max(params.y, cutout.getSafeInsetTop() + dp(4));
                    }
                }
            }
            params.setTitle("HeckerFaceUnlockIsland");
            try { windows.addView(next, params); view = next; }
            catch (RuntimeException unavailable) {
                Log.w(TAG, "Face feedback window unavailable", unavailable);
                return;
            }
        }
        if (view != null) view.showState(state.state());
    }

    private void remove() {
        handler.removeCallbacks(expire);
        if (view == null) return;
        view.stop();
        try { windows.removeViewImmediate(view); }
        catch (IllegalArgumentException alreadyRemoved) { }
        view = null;
    }

    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }

    private static final class IslandView extends View {
        private static final int TERM_CARD = 0xF50B1316;
        private static final int TERM_BORDER = 0xFF1C3436;
        private static final int TERM_ACCENT = 0xFF3DF5B4;
        private static final int TERM_PROMPT = 0xFFFFB547;
        private static final int TERM_FG = 0xFFE6FFF6;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();
        private final android.text.TextPaint text = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final String scanningLabel;
        private final String unlockedLabel;
        private ValueAnimator animator;
        private int state;
        private float phase;
        private float progress;

        IslandView(Context context) {
            super(context);
            scanningLabel = context.getString(R.string.hecker_face_island_label);
            unlockedLabel = context.getString(R.string.hecker_face_island_unlocked);
            text.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD));
            text.setTextSize(11f);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        }

        void showState(int value) {
            if (state == value) return;
            stop();
            state = value;
            progress = 0;
            phase = 0;
            setContentDescription(getContext().getString(value == FaceIslandState.SUCCESS
                    ? R.string.hecker_face_island_unlocked : R.string.hecker_face_island_scanning));
            if (!ValueAnimator.areAnimatorsEnabled()) { progress = 1; invalidate(); return; }
            animator = ValueAnimator.ofFloat(0, 1);
            animator.setDuration(value == FaceIslandState.SUCCESS ? 420 : 1100);
            animator.setInterpolator(new DecelerateInterpolator());
            if (value == FaceIslandState.SCANNING) animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.addUpdateListener(animation -> {
                float fraction = (float) animation.getAnimatedValue();
                if (state == FaceIslandState.SUCCESS) progress = fraction; else phase = fraction;
                invalidate();
            });
            animator.start();
        }

        void stop() { if (animator != null) { animator.cancel(); animator = null; } }

        @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float unit = getResources().getDisplayMetrics().density;
            canvas.save();
            canvas.scale(unit, unit);
            float cx = getWidth() / unit / 2f;
            boolean success = state == FaceIslandState.SUCCESS;
            String prefix = success ? "\u2713 " : "> ";
            text.setTextSize(11f * getResources().getConfiguration().fontScale);
            float maxTextWidth = (success ? 168 : 156) - 52;
            CharSequence fitted = android.text.TextUtils.ellipsize(
                    success ? unlockedLabel : scanningLabel, text,
                    Math.max(24, maxTextWidth), android.text.TextUtils.TruncateAt.END);
            float prefixWidth = text.measureText(prefix);
            float labelWidth = text.measureText(fitted.toString());
            float contentWidth = 10 + 16 + 8 + prefixWidth + labelWidth;
            float width = Math.max(success ? 148 : 138, Math.min(192, contentWidth + 28));
            float startX = cx - contentWidth / 2f;
            float dotX = startX + 3f;
            float x = startX + 10f + 8f;

            // Terminal window badge with 12dp corners and crisp 1dp border.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(TERM_CARD);
            rect.set(cx - width / 2f, 2, cx + width / 2f, 34);
            canvas.drawRoundRect(rect, 12, 12, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            paint.setColor(success ? TERM_ACCENT : TERM_BORDER);
            canvas.drawRoundRect(rect, 12, 12, paint);

            // Terminal status dot: pulsing amber while scanning, solid mint on success.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(success ? TERM_ACCENT : TERM_PROMPT);
            if (!success) {
                paint.setAlpha(Math.round(115 + 140 * (float) Math.sin(Math.PI * phase)));
            }
            canvas.drawCircle(dotX, 18, 2.75f, paint);
            paint.setAlpha(255);

            // Scanner brackets / lock-to-check icon in phosphor mint.
            paint.setColor(TERM_ACCENT);
            paint.setStrokeWidth(1.6f);
            paint.setStrokeCap(Paint.Cap.SQUARE);
            paint.setStrokeJoin(Paint.Join.MITER);
            paint.setStyle(Paint.Style.STROKE);
            if (success) {
                paint.setAlpha(Math.round(255 * (1 - progress)));
                rect.set(x - 4.5f, 8 - progress * 2, x + 4.5f, 19 - progress * 2);
                canvas.drawArc(rect, 180 + progress * 45, 180 - progress * 65, false, paint);
                rect.set(x - 6f, 16, x + 6f, 25);
                canvas.drawRoundRect(rect, 2, 2, paint);
                paint.setAlpha(Math.round(255 * progress));
                path.reset();
                path.moveTo(x - 5.5f, 18.5f);
                path.lineTo(x - 1f, 23f);
                path.lineTo(x + 6.5f, 13.5f);
                canvas.drawPath(path, paint);
                paint.setAlpha(255);
            } else {
                path.reset();
                path.moveTo(x - 7, 14); path.lineTo(x - 7, 10.5f); path.lineTo(x - 3.5f, 10.5f);
                path.moveTo(x + 3.5f, 10.5f); path.lineTo(x + 7, 10.5f); path.lineTo(x + 7, 14);
                path.moveTo(x - 7, 22); path.lineTo(x - 7, 25.5f); path.lineTo(x - 3.5f, 25.5f);
                path.moveTo(x + 3.5f, 25.5f); path.lineTo(x + 7, 25.5f); path.lineTo(x + 7, 22);
                canvas.drawPath(path, paint);
                canvas.drawPoint(x - 2.5f, 16, paint);
                canvas.drawPoint(x + 2.5f, 16, paint);
                path.reset();
                path.moveTo(x - 2.5f, 20.5f);
                path.quadTo(x, 22.5f, x + 2.5f, 20.5f);
                canvas.drawPath(path, paint);
                paint.setColor(TERM_ACCENT);
                paint.setAlpha((int) Math.round(90 + 165 * Math.sin(Math.PI * phase)));
                canvas.drawLine(x - 5, 11.5f + phase * 13, x + 5, 11.5f + phase * 13, paint);
                paint.setAlpha(255);
            }

            Paint.FontMetrics metrics = text.getFontMetrics();
            float baseline = 18 - (metrics.ascent + metrics.descent) / 2f;
            float textX = x + 16f;
            text.setColor(success ? TERM_ACCENT : TERM_PROMPT);
            canvas.drawText(prefix, textX, baseline, text);
            text.setColor(success ? TERM_ACCENT : TERM_FG);
            canvas.drawText(fitted.toString(), textX + prefixWidth, baseline, text);
            canvas.restore();
        }
    }
}
