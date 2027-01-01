// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reworked GameSpace overlay: docked side rail, album-art music card, live FPS graph, synced QS, and smooth gestures. */
final class GamingOverlay {
    private static final long HOLD_DRAG_MS = 280L;
    private static final long COLLAPSE_MS = 3800L;

    interface Actions {
        void panelChanged(boolean open);
        void clean(); void screenshot(); void record(); void focus(); void internet();
        void shortcut(String pkg); void chooseShortcuts(); void toggleShortcut(String pkg);
        void brightness(float brightness); int brightnessLevel();
        boolean performanceSupported(); boolean modeSupported(int mode); int gameMode(); void gameMode(int mode);
        String gameLabel(); android.graphics.drawable.Drawable gameIcon(); void gameSpace();
        int bypassState(); void toggle(String key);
        boolean toggleQsTile(String id); boolean isQsTileActive(String id);
        float[] fpsHistory();
    }

    private final Context c;
    private final WindowManager wm;
    private final Actions actions;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private View handle, panel, touchLock;
    private ScrollView content;
    private GamingScrollBar scrollBar;
    private GamingBoosterUi.MetricPill hud;
    private TextView clockText, fpsText, ramText, systemText, bypassText, fpsStatsText;
    private GamingBoosterUi.LoadBar cpuBar, gpuBar;
    private GamingUi.Chart chart, miniChart;
    private GamingBoosterUi.GlassSlider volumeSlider, brightnessSlider;
    private final Map<String, TextView> qsTileViews = new HashMap<>();

    // Music card views updated in place (zero flicker).
    private LinearLayout musicCard;
    private ImageView musicArt;
    private TextView musicTitle, musicArtist, musicPos, musicDur;
    private SeekBar musicSeek;
    private FrameLayout musicPlayBtn;
    private GamingUi.Icon musicPlayIcon;
    private boolean userSeeking;
    private GamingMediaController.Snapshot lastMedia = GamingMediaController.Snapshot.empty(false);
    private GamingMediaController media;

    private int cpu = -1, gpu = -1, ram = -1, page;
    private WindowManager.LayoutParams hudParams;
    private WindowManager.LayoutParams panelParams;
    private String fps = "—", temperature = "—", battery = "—", wifi = "—";
    private boolean visible, open, captureHidden, closing;
    private List<GamingCatalog.App> picker;
    private final Runnable unlock = this::unlock;

    // Handle edge tab & smooth fade animations.
    private View handleIcon, handleArrow;
    private WindowManager.LayoutParams handleParams;
    private boolean handleCollapsed;
    private final Runnable collapseHandle = () -> setHandleCollapsed(true);

    // Danmaku: a non-touchable, non-focusable layer that scrolls notification lines across the game.
    private FrameLayout danmakuLayer;
    private final long[] danmakuFree = new long[3];
    private int danmakuActive;
    private final Runnable removeDanmaku = this::removeDanmakuLayer;

    GamingOverlay(Context context, Actions actions) {
        Context display = context.createDisplayContext(
                context.getSystemService(DisplayManager.class).getDisplay(0));
        c = display.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        wm = c.getSystemService(WindowManager.class);
        this.actions = actions;
        this.media = new GamingMediaController(c, snapshot -> {
            lastMedia = snapshot;
            bindMusicCard();
        });
    }

    boolean isOpen() { return open; }
    private int dp(float value) { return GamingUi.dp(c, value); }
    private boolean left() { return GamingPrefs.get(c).getBoolean("left", false); }

    private WindowManager.LayoutParams params(int width, int height, boolean focusable) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | (focusable ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE),
                PixelFormat.TRANSLUCENT);
        p.setTitle("Hecker Game Space");
        p.gravity = Gravity.LEFT | Gravity.TOP;
        p.setFitInsetsTypes(0);
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        return p;
    }

    void show() { show(true); }

    private void show(boolean expanded) {
        if (visible) return;
        visible = true;
        try {
            buildHandle();
            if (GamingPrefs.get(c).getBoolean("fps", true)) buildHud();
            if (expanded) openPanel();
        } catch (RuntimeException e) { hide(); throw e; }
    }

    void hide() {
        visible = false;
        captureHidden = false;
        closing = false;
        handler.removeCallbacks(collapseHandle);
        media.stop();
        closePanelImmediate();
        unlock();
        remove(handle);
        remove(hud);
        removeDanmakuLayer();
        handle = null; hud = null; handleIcon = null; handleArrow = null; handleParams = null;
    }

    void restyle() {
        boolean wasVisible = visible, wasOpen = open;
        List<GamingCatalog.App> oldPicker = picker;
        int oldPage = page, oldScroll = content == null ? 0 : content.getScrollY();
        hide();
        page = oldPage;
        if (wasVisible) {
            show(wasOpen);
            if (wasOpen && oldPicker != null) showShortcutPicker(oldPicker);
            else if (content != null) {
                final ScrollView target = content;
                target.post(() -> { if (content == target) target.scrollTo(0, oldScroll); });
            }
        }
    }

    /** In-place state refresh avoids flickering rebuilds when tiles, modes, or QS states change. */
    void refresh() {
        if (!open || content == null) return;
        if (picker != null) { showShortcutPicker(picker); return; }
        if (page == 0) {
            syncQsTileVisuals();
            updateClock();
            update(fps, temperature, battery, wifi);
            bindMusicCard();
            if (scrollBar != null) scrollBar.sync();
            return;
        }
        ScrollView target = content;
        int scroll = target.getScrollY();
        showPage();
        target.post(() -> {
            if (open && content == target) {
                target.scrollTo(0, scroll);
                if (scrollBar != null) scrollBar.sync();
            }
        });
    }

    void refreshQsStates() {
        if (!open) return;
        syncQsTileVisuals();
        updateClock();
    }

    void updateClock() {
        if (clockText == null) return;
        boolean is24 = DateFormat.is24HourFormat(c);
        CharSequence formatted = DateFormat.format(is24 ? "HH:mm" : "h:mm a", Calendar.getInstance());
        clockText.setText(formatted);
    }

    void setFpsHistory(float[] history) {
        if (chart != null) chart.setHistory(history);
        if (miniChart != null) miniChart.setHistory(history);
        updateFpsStatsText();
    }

    private String sizeKey(String dimension) {
        return positionKey("panel", dimension);
    }

    private String positionKey(String surface, String dimension) {
        Rect screen = wm.getCurrentWindowMetrics().getBounds();
        return surface + "_" + dimension + (screen.width() > screen.height() ? "_landscape" : "_portrait");
    }

    private GamingWindowBounds placement(String surface, WindowManager.LayoutParams p) {
        WindowMetrics metrics = wm.getCurrentWindowMetrics();
        Rect screen = metrics.getBounds();
        Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int margin = dp("handle".equals(surface) ? 2 : "panel".equals(surface) ? 8 : 6);
        int verticalMargin = "panel".equals(surface) ? dp(4) : margin;
        return new GamingWindowBounds(bars.left + margin, bars.top + verticalMargin,
                screen.width() - bars.right - margin, screen.height() - bars.bottom - verticalMargin,
                p.width, p.height);
    }

    private void restorePosition(String surface, WindowManager.LayoutParams p, float x, float y) {
        GamingWindowBounds bounds = placement(surface, p);
        float legacyX = "hud".equals(surface) ? GamingPrefs.get(c).getFloat("hud_x", x) : x;
        float legacyY = "hud".equals(surface) ? GamingPrefs.get(c).getFloat("hud_y", y) : y;
        p.x = bounds.fromX(GamingPrefs.get(c).getFloat(positionKey(surface, "x"), legacyX));
        p.y = bounds.fromY(GamingPrefs.get(c).getFloat(positionKey(surface, "y"), legacyY));
    }

    private void savePosition(String surface, WindowManager.LayoutParams p) {
        GamingWindowBounds bounds = placement(surface, p);
        GamingPrefs.get(c).edit()
                .putFloat(positionKey(surface, "x"), bounds.fractionX(p.x))
                .putFloat(positionKey(surface, "y"), bounds.fractionY(p.y))
                .apply();
        if ("handle".equals(surface) && autohide() && handle != null && p == handleParams) {
            dockHandle(p);
        }
    }

    private void move(String surface, View window, WindowManager.LayoutParams p, int x, int y) {
        if (!window.isAttachedToWindow()) return;
        GamingWindowBounds bounds = placement(surface, p);
        p.x = bounds.x(x);
        p.y = bounds.y(y);
        wm.updateViewLayout(window, p);
    }

    /** Grip drag handler. Handle uses inward swipe to open + hold-to-drag (~280ms) with haptics. */
    private void draggable(View grip, View window, WindowManager.LayoutParams p, String surface, boolean handleMode) {
        final int slop = ViewConfiguration.get(c).getScaledTouchSlop();
        grip.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int px, py;
            boolean moved, active, dragArmed;
            final Runnable armDrag = () -> {
                if (!active || !handleMode) return;
                dragArmed = true;
                grip.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                grip.animate().scaleX(1.12f).scaleY(1.12f).alpha(0.95f).setDuration(120).start();
            };

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (!window.isAttachedToWindow()) {
                    handler.removeCallbacks(armDrag);
                    active = false;
                    return true;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        px = p.x;
                        py = p.y;
                        moved = false;
                        dragArmed = !handleMode;
                        active = true;
                        if (handleMode) {
                            handler.removeCallbacks(collapseHandle);
                            grip.animate().alpha(0.96f).setDuration(120).start();
                            handler.postDelayed(armDrag, HOLD_DRAG_MS);
                        }
                        return true;
                    case MotionEvent.ACTION_POINTER_DOWN:
                    case MotionEvent.ACTION_CANCEL:
                        handler.removeCallbacks(armDrag);
                        if (handleMode) {
                            grip.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        }
                        if (active && moved) move(surface, window, p, px, py);
                        active = false;
                        dragArmed = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (!active) return true;
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        if (handleMode && !dragArmed) {
                            boolean onLeft = GamingPrefs.get(c).getFloat(positionKey("handle", "x"), left() ? 0f : 1f) < 0.5f;
                            if ((onLeft ? dx : -dx) > dp(14) && Math.abs(dx) > Math.abs(dy)) {
                                handler.removeCallbacks(armDrag);
                                active = false;
                                grip.performHapticFeedback(HapticFeedbackConstants.GESTURE_START);
                                openPanel();
                                return true;
                            }
                            if (Math.hypot(dx, dy) > slop) {
                                handler.removeCallbacks(armDrag);
                            }
                            return true;
                        }
                        moved |= Math.hypot(dx, dy) > slop;
                        if (moved) move(surface, window, p, px + Math.round(dx), py + Math.round(dy));
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        handler.removeCallbacks(armDrag);
                        if (handleMode) {
                            grip.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        }
                        if (active) {
                            if (moved) savePosition(surface, p);
                            else if (Math.hypot(event.getRawX() - downX, event.getRawY() - downY) <= slop) {
                                view.performClick();
                            }
                            if (handleMode && autohide() && !open && !handleCollapsed) {
                                handler.removeCallbacks(collapseHandle);
                                handler.postDelayed(collapseHandle, COLLAPSE_MS);
                            }
                        }
                        active = false;
                        dragArmed = false;
                        return true;
                    default:
                        return true;
                }
            }
        });

        grip.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT);
            }
            @Override public boolean performAccessibilityAction(View host, int action, android.os.Bundle arguments) {
                if (!window.isAttachedToWindow()) return false;
                int dx = 0, dy = 0, step = dp(24);
                if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId()) dy = -step;
                else if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId()) dy = step;
                else if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.getId()) dx = -step;
                else if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.getId()) dx = step;
                else return super.performAccessibilityAction(host, action, arguments);
                move(surface, window, p, p.x + dx, p.y + dy);
                savePosition(surface, p);
                return true;
            }
        });
    }

    private GamingPanelLayout panelSize(int width, int height) {
        WindowMetrics metrics = wm.getCurrentWindowMetrics();
        Rect screen = metrics.getBounds();
        Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        float density = c.getResources().getDisplayMetrics().density;
        return GamingPanelLayout.resize(
                (int) ((screen.width() - bars.left - bars.right) / density),
                (int) ((screen.height() - bars.top - bars.bottom) / density),
                width, height);
    }

    private void resize(int width, int height, boolean save) {
        if (!open || panel == null || panelParams == null) return;
        GamingPanelLayout bounds = panelSize(width, height);
        panelParams.width = dp(bounds.width);
        panelParams.height = dp(bounds.height);
        move("panel", panel, panelParams, panelParams.x, panelParams.y);
        if (scrollBar != null) scrollBar.post(scrollBar::sync);
        if (save) {
            GamingPrefs.get(c).edit()
                    .putInt(sizeKey("width"), bounds.width)
                    .putInt(sizeKey("height"), bounds.height)
                    .apply();
            savePosition("panel", panelParams);
        }
    }

    private void buildHandle() {
        FrameLayout v = new FrameLayout(c);
        v.setBackground(GamingBoosterUi.glass(c, 0xd90b101b, 16));
        GamingUi.Icon icon = new GamingUi.Icon(c, "gamepad", Color.WHITE);
        v.addView(icon, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        GamingUi.Icon arrow = new GamingUi.Icon(c, "back", Color.WHITE);
        v.addView(arrow, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        v.setFocusable(true);
        v.setOnClickListener(w -> {
            if (handleCollapsed) setHandleCollapsed(false);
            else openPanel();
        });
        WindowManager.LayoutParams p = params(dp(44), dp(44), false);
        restorePosition("handle", p, left() ? 0f : 1f, 0.5f);
        draggable(v, v, p, "handle", true);
        handleIcon = icon;
        handleArrow = arrow;
        handleParams = p;
        handleCollapsed = autohide();
        applyHandleState(v, p, false);
        wm.addView(v, p);
        handle = v;
    }

    private boolean autohide() {
        return GamingPrefs.get(c).getBoolean("autohide_handle", true);
    }

    private void applyHandleState(View v, WindowManager.LayoutParams p, boolean animate) {
        boolean tab = handleCollapsed;
        boolean onLeft = GamingPrefs.get(c).getFloat(positionKey("handle", "x"), left() ? 0f : 1f) < 0.5f;
        handleIcon.setVisibility(tab ? View.GONE : View.VISIBLE);
        handleArrow.setVisibility(tab ? View.VISIBLE : View.GONE);
        handleArrow.setRotation(onLeft ? 180f : 0f);
        float targetAlpha = tab ? 0.42f : 0.96f;
        if (animate) v.animate().alpha(targetAlpha).setDuration(240).start();
        else v.setAlpha(targetAlpha);
        v.setContentDescription(c.getString(R.string.gaming_handle_hint));
        p.width = tab ? dp(20) : dp(44);
        p.height = tab ? dp(52) : dp(44);
        if (autohide()) {
            GamingWindowBounds bounds = placement("handle", p);
            p.x = bounds.fromX(onLeft ? 0f : 1f);
            p.y = bounds.fromY(GamingPrefs.get(c).getFloat(positionKey("handle", "y"), 0.5f));
        } else {
            restorePosition("handle", p, left() ? 0f : 1f, 0.5f);
        }
        if (v.isAttachedToWindow()) wm.updateViewLayout(v, p);
    }

    private void setHandleCollapsed(boolean collapsed) {
        handler.removeCallbacks(collapseHandle);
        if (handle == null || handleParams == null) return;
        handleCollapsed = collapsed && autohide();
        applyHandleState(handle, handleParams, true);
        if (!handleCollapsed && autohide() && !open) {
            handler.postDelayed(collapseHandle, COLLAPSE_MS);
        }
    }

    private void dockHandle(WindowManager.LayoutParams p) {
        boolean onLeft = GamingPrefs.get(c).getFloat(positionKey("handle", "x"), 1f) < 0.5f;
        GamingPrefs.get(c).edit().putFloat(positionKey("handle", "x"), onLeft ? 0f : 1f).apply();
        applyHandleState(handle, p, true);
        handler.removeCallbacks(collapseHandle);
        if (!handleCollapsed && !open) handler.postDelayed(collapseHandle, COLLAPSE_MS);
    }

    private void buildHud() {
        hud = new GamingBoosterUi.MetricPill(c);
        hud.setFocusable(true);
        hud.setContentDescription(c.getString(R.string.gaming_open_dashboard));
        WindowMetrics metrics = wm.getCurrentWindowMetrics();
        Rect screen = metrics.getBounds();
        Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        final int width = Math.min(dp(246), Math.max(1, screen.width() - insets.left - insets.right - dp(12)));
        hudParams = params(width,
                Math.min(GamingBoosterUi.MetricPill.height(c), Math.max(1, screen.height() - insets.top - insets.bottom - dp(12))),
                false);
        restorePosition("hud", hudParams, 1f, 0f);
        hud.setOnClickListener(v -> openPanel());
        draggable(hud, hud, hudParams, "hud", false);
        wm.addView(hud, hudParams);
        update(fps, temperature, battery, wifi);
    }

    void openPanel() {
        if (!visible || open || captureHidden) return;
        handler.removeCallbacks(collapseHandle);
        closing = false;
        open = true;
        picker = null;

        GamingPanelLayout bounds = panelSize(
                GamingPrefs.get(c).getInt(sizeKey("width"), 0),
                GamingPrefs.get(c).getInt(sizeKey("height"), 0));

        // Root horizontal layout: main dashboard + docked quick-start vertical side rail.
        LinearLayout shell = new LinearLayout(c) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { closePanel(); return true; }
                return super.dispatchTouchEvent(event);
            }
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_UP) {
                        if (page != 0 || picker != null) { page = 0; picker = null; showPage(); }
                        else closePanel();
                    }
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
        };
        shell.setOrientation(LinearLayout.HORIZONTAL);
        shell.setBackground(GamingBoosterUi.glass(c, 0xd40a0f1a, 22));
        shell.setClipToOutline(true);
        shell.setElevation(dp(12));
        shell.setFocusableInTouchMode(true);

        LinearLayout mainColumn = GamingUi.column(c);
        mainColumn.setPadding(dp(10), dp(6), dp(8), dp(6));

        // Header bar with drag grip and system-format clock.
        LinearLayout topBar = GamingUi.row(c);
        topBar.setPadding(dp(4), dp(2), dp(4), dp(2));
        clockText = GamingUi.text(c, "", 12, 0xe6f2f8f8, true);
        clockText.setSingleLine();
        updateClock();
        topBar.addView(clockText, new LinearLayout.LayoutParams(-2, -2));

        TextView drag = GamingUi.text(c, "━━━", 12, 0x88a4a7b0, false);
        drag.setGravity(Gravity.CENTER);
        drag.setFocusable(true);
        drag.setContentDescription(c.getString(R.string.gaming_dashboard_move));
        drag.setOnClickListener(v -> drag.announceForAccessibility(c.getString(R.string.gaming_dashboard_move)));
        topBar.addView(drag, new LinearLayout.LayoutParams(0, dp(28), 1));

        topBar.addView(iconButton("close", R.string.gaming_close_dashboard, this::closePanel),
                new LinearLayout.LayoutParams(dp(28), dp(28)));

        WindowManager.LayoutParams p = params(dp(bounds.width), dp(bounds.height), true);
        restorePosition("panel", p, left() ? 0f : 1f, 0.5f);
        draggable(drag, shell, p, "panel", false);
        mainColumn.addView(topBar, new LinearLayout.LayoutParams(-1, dp(30)));

        content = new ScrollView(c);
        content.setFillViewport(false);
        content.setVerticalScrollBarEnabled(false);
        content.setHorizontalScrollBarEnabled(false);
        content.setOverScrollMode(View.OVER_SCROLL_NEVER);
        content.setClipToPadding(false);

        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(content, new LinearLayout.LayoutParams(0, -1, 1));
        scrollBar = new GamingScrollBar(c, content);
        body.addView(scrollBar, new LinearLayout.LayoutParams(dp(12), -1));
        mainColumn.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        buildResizeGrip(mainColumn);

        // Place docked side rail on the outer edge (left side if panel sits left, right side if right).
        View rail = buildSideRail();
        if (left()) {
            shell.addView(rail, new LinearLayout.LayoutParams(dp(GamingPanelLayout.RAIL_WIDTH_DP), -1));
            shell.addView(mainColumn, new LinearLayout.LayoutParams(0, -1, 1));
        } else {
            shell.addView(mainColumn, new LinearLayout.LayoutParams(0, -1, 1));
            shell.addView(rail, new LinearLayout.LayoutParams(dp(GamingPanelLayout.RAIL_WIDTH_DP), -1));
        }

        showPage();
        media.start();

        float slideFrom = left() ? -dp(20) : dp(20);
        shell.setAlpha(0f);
        shell.setTranslationX(slideFrom);
        shell.setScaleX(0.96f);
        shell.setScaleY(0.96f);
        try {
            wm.addView(shell, p);
            panel = shell;
            panelParams = p;
            shell.requestFocus();
            if (handle != null) handle.setVisibility(View.GONE);
            if (hud != null) hud.setVisibility(View.GONE);
            shell.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f)
                    .setDuration(200).setInterpolator(new DecelerateInterpolator(2.1f)).start();
            actions.panelChanged(true);
        } catch (RuntimeException e) {
            open = false;
            media.stop();
            throw e;
        }
    }

    /** Docked vertical side rail for quick-start pinned apps (replaces the old bottom dock). */
    private View buildSideRail() {
        LinearLayout rail = GamingUi.column(c);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setBackgroundColor(0x8a040812);
        rail.setPadding(dp(4), dp(8), dp(4), dp(8));

        ScrollView railScroll = new ScrollView(c);
        railScroll.setVerticalScrollBarEnabled(false);
        railScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout apps = GamingUi.column(c);
        apps.setGravity(Gravity.CENTER_HORIZONTAL);

        for (String pkg : GamingPrefs.shortcuts(c)) {
            try {
                ImageView icon = new ImageView(c);
                icon.setImageDrawable(c.getPackageManager().getApplicationIcon(pkg));
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                icon.setPadding(dp(5), dp(5), dp(5), dp(5));
                icon.setContentDescription(c.getString(R.string.gaming_open_popup, GamingCatalog.label(c, pkg)));
                icon.setFocusable(true);
                icon.setBackground(GamingBoosterUi.glass(c, 0x22ffffff, 12));
                icon.setOnClickListener(v -> { closePanel(); actions.shortcut(pkg); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(42));
                lp.bottomMargin = dp(6);
                apps.addView(icon, lp);
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        if (apps.getChildCount() == 0) {
            FrameLayout add = new FrameLayout(c);
            add.setBackground(GamingBoosterUi.glass(c, 0x33ffffff, 12));
            add.addView(new GamingUi.Icon(c, "plus", Color.WHITE),
                    new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
            add.setContentDescription(c.getString(R.string.gaming_shortcuts));
            add.setOnClickListener(v -> actions.chooseShortcuts());
            apps.addView(add, new LinearLayout.LayoutParams(dp(42), dp(42)));
        }

        railScroll.addView(apps);
        rail.addView(railScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        View divider = new View(c);
        divider.setBackgroundColor(0x448fdcff);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(28), dp(1));
        dlp.setMargins(0, dp(6), 0, dp(6));
        rail.addView(divider, dlp);

        rail.addView(railIconBtn("edit", R.string.gaming_shortcuts, actions::chooseShortcuts));
        rail.addView(railIconBtn("more", R.string.gaming_booster_settings, () -> { page = 1; showPage(); }));
        return rail;
    }

    private View railIconBtn(String icon, int desc, Runnable action) {
        FrameLayout btn = new FrameLayout(c);
        btn.setBackground(GamingBoosterUi.glass(c, 0x24ffffff, 12));
        btn.setContentDescription(c.getString(desc));
        btn.setFocusable(true);
        btn.addView(new GamingUi.Icon(c, icon, 0xfff2f8f8),
                new FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER));
        btn.setOnClickListener(v -> { if (open && v.isAttachedToWindow()) action.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(36));
        lp.bottomMargin = dp(4);
        btn.setLayoutParams(lp);
        return btn;
    }

    private void showPage() {
        ScrollView target = content;
        if (!open || target == null) return;
        clearTelemetry();
        LinearLayout main = GamingUi.column(c);
        main.setPadding(0, dp(2), 0, dp(6));
        if (page == 1) buildSettings(main);
        else if (page == 2) buildMonitor(main);
        else if (page == 3) buildTileCustomizer(main);
        else buildTools(main);
        if (!open || content != target) return;
        target.removeAllViews();
        target.addView(main, new FrameLayout.LayoutParams(-1, -2));
        target.scrollTo(0, 0);
        if (scrollBar != null) target.post(scrollBar::sync);
        update(fps, temperature, battery, wifi);
        setFpsHistory(actions.fpsHistory());
        bindMusicCard();
    }

    private View iconButton(String icon, int title, Runnable action) {
        FrameLayout v = new FrameLayout(c);
        v.addView(new GamingUi.Icon(c, icon, GamingUi.MUTED),
                new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        v.setContentDescription(c.getString(title));
        v.setFocusable(true);
        v.setOnClickListener(w -> { if (open && w.isAttachedToWindow()) action.run(); });
        return v;
    }

    private void buildTools(LinearLayout main) {
        Rect bounds = wm.getCurrentWindowMetrics().getBounds();
        boolean compact = bounds.width() > bounds.height();

        // Header card with performance rings, CPU/GPU bars, FPS/RAM, and mode selector.
        if (compact) {
            LinearLayout metrics = GamingUi.row(c);
            cpuBar = new GamingBoosterUi.LoadBar(c, "CPU", actions.gameMode());
            metrics.addView(cpuBar, new LinearLayout.LayoutParams(dp(24), dp(50)));
            LinearLayout frames = metric("FPS", fps, 20); fpsText = (TextView) frames.getChildAt(1);
            metrics.addView(frames, new LinearLayout.LayoutParams(0, dp(44), 1));
            ImageView game = new ImageView(c); game.setImageDrawable(actions.gameIcon()); game.setContentDescription(actions.gameLabel());
            metrics.addView(game, new LinearLayout.LayoutParams(dp(30), dp(30)));
            LinearLayout memory = metric("RAM", number(ram), 20); ramText = (TextView) memory.getChildAt(1);
            metrics.addView(memory, new LinearLayout.LayoutParams(0, dp(44), 1));
            gpuBar = new GamingBoosterUi.LoadBar(c, "GPU", actions.gameMode());
            metrics.addView(gpuBar, new LinearLayout.LayoutParams(dp(24), dp(50)));
            main.addView(metrics);
            LinearLayout modes = GamingUi.row(c);
            mode(modes, R.string.gaming_performance, 2);
            mode(modes, R.string.gaming_balanced, 1);
            mode(modes, R.string.gaming_battery_saver, 3);
            main.addView(modes, new LinearLayout.LayoutParams(-1, dp(40)));
        } else {
            FrameLayout header = new FrameLayout(c);
            header.addView(new GamingBoosterUi.Rings(c, actions.gameMode()), new FrameLayout.LayoutParams(-1, -1));
            LinearLayout top = GamingUi.row(c); top.setPadding(dp(8), dp(6), dp(8), 0);
            cpuBar = new GamingBoosterUi.LoadBar(c, "CPU", actions.gameMode());
            top.addView(cpuBar, new LinearLayout.LayoutParams(dp(24), dp(52)));
            LinearLayout frames = metric("FPS", fps, 22); fpsText = (TextView) frames.getChildAt(1);
            top.addView(frames, new LinearLayout.LayoutParams(0, dp(52), 1));
            ImageView game = new ImageView(c); game.setImageDrawable(actions.gameIcon()); game.setContentDescription(actions.gameLabel());
            top.addView(game, new LinearLayout.LayoutParams(dp(42), dp(42)));
            LinearLayout memory = metric("RAM", number(ram), 22); ramText = (TextView) memory.getChildAt(1);
            top.addView(memory, new LinearLayout.LayoutParams(0, dp(52), 1));
            gpuBar = new GamingBoosterUi.LoadBar(c, "GPU", actions.gameMode());
            top.addView(gpuBar, new LinearLayout.LayoutParams(dp(24), dp(52)));
            header.addView(top, new FrameLayout.LayoutParams(-1, dp(56), Gravity.TOP));
            LinearLayout modes = GamingUi.row(c); modes.setPadding(dp(6), 0, dp(6), dp(6));
            mode(modes, R.string.gaming_performance, 2);
            mode(modes, R.string.gaming_balanced, 1);
            mode(modes, R.string.gaming_battery_saver, 3);
            header.addView(modes, new FrameLayout.LayoutParams(-1, dp(42), Gravity.BOTTOM));
            main.addView(header, new LinearLayout.LayoutParams(-1, dp(96)));
        }
        GamingUi.gap(main, 8);

        // Reworked dynamic album-art music card with seekbar.
        main.addView(buildMusicCard());
        GamingUi.gap(main, 8);

        // Reworked volume and brightness sliders.
        AudioManager audio = c.getSystemService(AudioManager.class);
        LinearLayout sliders = GamingUi.row(c);
        brightnessSlider = new GamingBoosterUi.GlassSlider(c, "sun", c.getString(R.string.gaming_brightness),
                0, 255, actions.brightnessLevel(), value -> actions.brightness(Math.max(0.01f, value / 255f)));
        volumeSlider = new GamingBoosterUi.GlassSlider(c, "volume", c.getString(R.string.gaming_volume),
                audio.getStreamMinVolume(AudioManager.STREAM_MUSIC), audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                audio.getStreamVolume(AudioManager.STREAM_MUSIC),
                value -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0));
        int modeAccent = GamingBoosterUi.accent(actions.gameMode());
        brightnessSlider.accentColor(0xebf2f8f8);
        volumeSlider.accentColor(Color.argb(230, Color.red(modeAccent) / 2 + 127,
                Color.green(modeAccent) / 2 + 127, Color.blue(modeAccent) / 2 + 127));
        for (View slider : new View[]{brightnessSlider, volumeSlider}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            lp.setMargins(dp(2), 0, dp(2), 0);
            sliders.addView(slider, lp);
        }
        main.addView(sliders);
        GamingUi.gap(main, 8);

        // Compact live FPS graph preview card (tap to open full System Monitor).
        LinearLayout fpsCard = GamingUi.column(c);
        fpsCard.setPadding(dp(8), dp(6), dp(8), dp(6));
        fpsCard.setBackground(GamingBoosterUi.glass(c, 0x99050a14, 16));
        fpsCard.setOnClickListener(v -> { page = 2; showPage(); });
        LinearLayout fpsHeader = GamingUi.row(c);
        fpsHeader.addView(GamingUi.text(c, "FPS", 9, GamingBoosterUi.MUTED, true),
                new LinearLayout.LayoutParams(-2, -2));
        fpsStatsText = GamingUi.text(c, "—", 9, 0xccf2f8f8, false);
        fpsStatsText.setGravity(Gravity.END);
        fpsHeader.addView(fpsStatsText, new LinearLayout.LayoutParams(0, -2, 1));
        fpsCard.addView(fpsHeader);
        miniChart = new GamingUi.Chart(c);
        fpsCard.addView(miniChart, new LinearLayout.LayoutParams(-1, dp(52)));
        main.addView(fpsCard);
        GamingUi.gap(main, 8);

        // Synced Quick Settings & custom tile grid.
        LinearLayout qsHeader = GamingUi.row(c);
        qsHeader.setPadding(dp(4), 0, dp(4), dp(2));
        qsHeader.addView(GamingUi.text(c, c.getString(R.string.gaming_qs_section), 11, GamingBoosterUi.MUTED, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView customize = GamingUi.text(c, c.getString(R.string.gaming_qs_customize), 10, GamingUi.accent(c), true);
        customize.setPadding(dp(6), dp(2), dp(6), dp(2));
        customize.setOnClickListener(v -> { page = 3; showPage(); });
        qsHeader.addView(customize);
        main.addView(qsHeader);

        qsTileViews.clear();
        List<String> selected = GamingQsSync.selectedTiles(c);
        LinearLayout row = null;
        for (int i = 0; i < selected.size(); i++) {
            if (i % 3 == 0) {
                row = GamingUi.row(c);
                main.addView(row);
                GamingUi.gap(main, 5);
            }
            String id = selected.get(i);
            TextView tv = qsTile(row, id);
            qsTileViews.put(id, tv);
            if (i == selected.size() - 1) {
                int rem = (3 - (selected.size() % 3)) % 3;
                for (int pad = 0; pad < rem; pad++) {
                    row.addView(new android.widget.Space(c), new LinearLayout.LayoutParams(0, dp(1), 1));
                }
            }
        }
        syncQsTileVisuals();
    }

    private LinearLayout buildMusicCard() {
        musicCard = GamingUi.column(c);
        musicCard.setPadding(dp(10), dp(8), dp(10), dp(8));
        musicCard.setBackground(GamingBoosterUi.glass(c, 0xbb182438, 18));

        LinearLayout top = GamingUi.row(c);
        musicArt = new ImageView(c);
        musicArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        musicArt.setBackground(GamingBoosterUi.glass(c, 0x33ffffff, 10));
        musicArt.setClipToOutline(true);
        top.addView(musicArt, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout meta = GamingUi.column(c);
        meta.setPadding(dp(10), 0, dp(6), 0);
        musicTitle = GamingUi.text(c, c.getString(R.string.gaming_music_idle), 12, Color.WHITE, true);
        musicTitle.setSingleLine();
        musicTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        musicArtist = GamingUi.text(c, "", 10, 0xc8ffffff, false);
        musicArtist.setSingleLine();
        musicArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.addView(musicTitle);
        meta.addView(musicArtist);
        top.addView(meta, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout controls = GamingUi.row(c);
        controls.addView(mediaBtn("prev", R.string.gaming_music_prev, () -> media.skipPrevious()));
        musicPlayBtn = new FrameLayout(c);
        musicPlayBtn.setBackground(GamingBoosterUi.glass(c, 0x44ffffff, 16));
        musicPlayIcon = new GamingUi.Icon(c, "play", Color.WHITE);
        musicPlayBtn.addView(musicPlayIcon, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        musicPlayBtn.setContentDescription(c.getString(R.string.gaming_music_play));
        musicPlayBtn.setOnClickListener(v -> {
            if (lastMedia.permissionMissing) openMediaAccess();
            else media.togglePlayPause();
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(34), dp(34));
        plp.setMargins(dp(2), 0, dp(2), 0);
        controls.addView(musicPlayBtn, plp);
        controls.addView(mediaBtn("next", R.string.gaming_music_next, () -> media.skipNext()));
        top.addView(controls);
        musicCard.addView(top);

        // Live seekbar + elapsed / duration readout.
        LinearLayout seekRow = GamingUi.row(c);
        seekRow.setPadding(0, dp(4), 0, 0);
        musicPos = GamingUi.text(c, "0:00", 9, 0xccffffff, false);
        musicDur = GamingUi.text(c, "0:00", 9, 0xccffffff, false);
        musicSeek = new SeekBar(c);
        musicSeek.setContentDescription(c.getString(R.string.gaming_music_seek));
        musicSeek.setPadding(dp(6), 0, dp(6), 0);
        musicSeek.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
        musicSeek.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        musicSeek.setProgressBackgroundTintList(ColorStateList.valueOf(0x44ffffff));
        musicSeek.setMax(1000);
        musicSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { userSeeking = true; }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && lastMedia.durationMs > 0) {
                    long target = (lastMedia.durationMs * progress) / 1000L;
                    musicPos.setText(GamingMediaController.formatTime(target));
                }
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                userSeeking = false;
                if (lastMedia.durationMs > 0) {
                    media.seekTo((lastMedia.durationMs * bar.getProgress()) / 1000L);
                }
            }
        });
        seekRow.addView(musicPos);
        seekRow.addView(musicSeek, new LinearLayout.LayoutParams(0, dp(22), 1));
        seekRow.addView(musicDur);
        musicCard.addView(seekRow);

        bindMusicCard();
        return musicCard;
    }

    private View mediaBtn(String icon, int desc, Runnable action) {
        FrameLayout btn = new FrameLayout(c);
        btn.setContentDescription(c.getString(desc));
        btn.addView(new GamingUi.Icon(c, icon, Color.WHITE),
                new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER));
        btn.setOnClickListener(v -> action.run());
        btn.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(32)));
        return btn;
    }

    private void openMediaAccess() {
        closePanel();
        try {
            c.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) { }
    }

    private void bindMusicCard() {
        if (musicCard == null || musicTitle == null) return;
        GamingMediaController.Snapshot s = lastMedia;
        int fg = s.lightForeground ? 0xfff8fafc : 0xff0f172a;
        int muted = s.lightForeground ? 0xc2f8fafc : 0xb80f172a;

        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(228, Color.red(s.accentColor), Color.green(s.accentColor), Color.blue(s.accentColor)),
                        Color.argb(232, Color.red(s.secondaryColor), Color.green(s.secondaryColor), Color.blue(s.secondaryColor))});
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.argb(95, Color.red(fg), Color.green(fg), Color.blue(fg)));
        musicCard.setBackground(bg);

        if (s.artwork != null && !s.artwork.isRecycled()) {
            musicArt.setImageBitmap(s.artwork);
        } else {
            musicArt.setImageResource(R.drawable.ic_gaming);
        }

        if (s.permissionMissing) {
            musicTitle.setText(R.string.gaming_music_grant);
            musicArtist.setText("");
        } else if (!s.hasSession) {
            musicTitle.setText(R.string.gaming_music_idle);
            musicArtist.setText("");
        } else {
            musicTitle.setText(s.title.isEmpty() ? c.getString(R.string.gaming_music_idle) : s.title);
            musicArtist.setText(s.artist);
        }
        musicTitle.setTextColor(fg);
        musicArtist.setTextColor(muted);
        musicPos.setTextColor(muted);
        musicDur.setTextColor(muted);

        if (musicPlayIcon != null) {
            boolean wantPause = s.playing;
            if (!((wantPause && "pause".equals(musicPlayIcon.type))
                    || (!wantPause && "play".equals(musicPlayIcon.type)))) {
                musicPlayBtn.removeAllViews();
                musicPlayIcon = new GamingUi.Icon(c, wantPause ? "pause" : "play", fg);
                musicPlayBtn.addView(musicPlayIcon, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
            } else {
                musicPlayIcon.color = fg;
                musicPlayIcon.invalidate();
            }
            musicPlayBtn.setContentDescription(c.getString(wantPause ? R.string.gaming_music_pause : R.string.gaming_music_play));
        }

        musicSeek.setEnabled(s.hasSession && s.durationMs > 0);
        musicSeek.setProgressTintList(ColorStateList.valueOf(fg));
        musicSeek.setThumbTintList(ColorStateList.valueOf(fg));
        musicSeek.setProgressBackgroundTintList(ColorStateList.valueOf(Color.argb(68, Color.red(fg), Color.green(fg), Color.blue(fg))));
        if (!userSeeking) {
            musicPos.setText(GamingMediaController.formatTime(s.positionMs));
            musicDur.setText(GamingMediaController.formatTime(s.durationMs));
            int progress = s.durationMs > 0
                    ? (int) Math.max(0L, Math.min(1000L, (s.positionMs * 1000L) / s.durationMs)) : 0;
            musicSeek.setProgress(progress);
        }
    }

    private TextView qsTile(LinearLayout row, String id) {
        TextView v = GamingUi.text(c, c.getString(GamingQsSync.labelFor(id)), 11, Color.WHITE, false);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(4), dp(4), dp(4), dp(4));
        v.setMaxLines(2);
        v.setMinHeight(dp(44));
        v.setFocusable(true);
        v.setOnClickListener(w -> handleQsClick(id));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), 1);
        p.setMargins(dp(2), 0, dp(2), 0);
        row.addView(v, p);
        return v;
    }

    private void handleQsClick(String id) {
        switch (id) {
            case "focus": actions.focus(); break;
            case "screenshot": actions.screenshot(); break;
            case "record": actions.record(); break;
            case "touch_lock": lock(); break;
            case "block_navigation":
            case "block_edge":
            case "block_assistant":
            case "block_brightness":
            case "fps":
            case "danmaku":
            case "autohide_handle":
                actions.toggle(id);
                break;
            default:
                if (!actions.toggleQsTile(id) && "wifi".equals(id)) actions.internet();
                break;
        }
        handler.postDelayed(this::syncQsTileVisuals, 140);
    }

    private void syncQsTileVisuals() {
        for (Map.Entry<String, TextView> entry : qsTileViews.entrySet()) {
            String id = entry.getKey();
            TextView tv = entry.getValue();
            boolean active = actions.isQsTileActive(id);
            tv.setText(GamingQsSync.labelFor(id));
            tv.setSelected(active);
            tv.setBackground(GamingBoosterUi.glass(c, active ? 0xd0465a8e : 0xec232b3a, 18));
            tv.setTextColor(active ? Color.WHITE : 0xdfe2e8f0);
        }
    }

    private String number(int value) { return value < 0 ? "—" : Integer.toString(value); }

    private LinearLayout metric(String label, String value, int size) {
        LinearLayout v = GamingUi.column(c); v.setGravity(Gravity.CENTER);
        TextView name = GamingUi.text(c, label, 9, GamingBoosterUi.MUTED, false); name.setGravity(Gravity.CENTER); v.addView(name);
        TextView n = GamingUi.text(c, value, size, Color.WHITE, false); n.setGravity(Gravity.CENTER); n.setSingleLine(); v.addView(n);
        return v;
    }

    private void mode(LinearLayout row, int label, int mode) {
        boolean selected = actions.gameMode() == mode, supported = actions.modeSupported(mode);
        TextView v = GamingUi.text(c, c.getString(label), 11, selected ? Color.WHITE : GamingBoosterUi.MUTED, false);
        v.setGravity(Gravity.CENTER); v.setSingleLine(); v.setTextScaleX(0.92f); v.setFocusable(true); v.setSelected(selected);
        v.setBackground(GamingBoosterUi.mode(c, mode, selected)); v.setEnabled(supported); v.setAlpha(supported ? 1f : 0.46f);
        v.setOnClickListener(w -> { if (open && w.isAttachedToWindow()) actions.gameMode(mode); });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(selected ? 32 : 26), selected ? 1.2f : 1f);
        p.setMargins(dp(3), 0, dp(3), 0);
        row.addView(v, p);
    }

    private TextView tile(LinearLayout row, int label, boolean selected, Runnable action) {
        TextView v = GamingUi.text(c, c.getString(label), 11, Color.WHITE, false);
        v.setGravity(Gravity.CENTER); v.setPadding(dp(6), dp(4), dp(6), dp(4)); v.setMaxLines(2); v.setMinHeight(dp(44));
        v.setBackground(GamingBoosterUi.glass(c, selected ? 0xc546527c : 0xef272e3d, 22));
        v.setFocusable(true); v.setSelected(selected); v.setOnClickListener(w -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.setMargins(dp(3), 0, dp(3), 0);
        row.addView(v, p);
        return v;
    }

    private void title(LinearLayout main, int label) {
        LinearLayout row = GamingUi.row(c);
        row.addView(iconButton("back", R.string.back, () -> { page = 0; showPage(); }),
                new LinearLayout.LayoutParams(dp(32), dp(40)));
        GamingUi.weighted(row, GamingUi.text(c, c.getString(label), 16, Color.WHITE, true));
        row.addView(iconButton("close", R.string.gaming_close_dashboard, this::closePanel),
                new LinearLayout.LayoutParams(dp(32), dp(40)));
        main.addView(row);
        GamingUi.gap(main, 8);
    }

    private boolean pref(String key) { return GamingPrefs.get(c).getBoolean(key, false); }

    private int bypassMessage(int state) {
        return state < 0 ? R.string.gaming_bypass_missing : state == 5 ? R.string.gaming_bypass_permission
                : state == 1 ? R.string.gaming_bypass_active : state == 2 ? R.string.gaming_bypass_connect
                : state == 3 ? R.string.gaming_bypass_battery : state == 4 ? R.string.gaming_bypass_error
                : R.string.gaming_bypass_ready;
    }

    private void buildSettings(LinearLayout main) {
        title(main, R.string.gaming_booster_settings);
        sizeControl(main, R.string.gaming_dashboard_width, true);
        sizeControl(main, R.string.gaming_dashboard_height, false);
        main.addView(GamingUi.button(c, c.getString(R.string.gaming_qs_customize), false, () -> { page = 3; showPage(); }));
        GamingUi.gap(main, 8);
        LinearLayout charging = GamingUi.column(c);
        charging.setPadding(dp(12), dp(12), dp(12), dp(12));
        charging.setBackground(GamingBoosterUi.glass(c, 0xa6000000, 18));
        charging.addView(GamingUi.text(c, c.getString(R.string.gaming_bypass), 13, Color.WHITE, true));
        GamingUi.gap(charging, 6);
        int state = actions.bypassState();
        bypassText = GamingUi.text(c, c.getString(bypassMessage(state)), 11, GamingBoosterUi.MUTED, false);
        charging.addView(bypassText);
        GamingUi.gap(charging, 8);
        LinearLayout options = GamingUi.row(c);
        tile(options, R.string.gaming_bypass_off, !pref("bypass"), () -> { if (pref("bypass")) actions.toggle("bypass"); });
        TextView on = tile(options, R.string.gaming_bypass_on, pref("bypass"), () -> { if (!pref("bypass")) actions.toggle("bypass"); });
        on.setEnabled(state >= 0 && state != 5);
        on.setAlpha(state < 0 || state == 5 ? 0.4f : 1f);
        charging.addView(options);
        main.addView(charging);
        GamingUi.gap(main, 10);
        main.addView(GamingUi.button(c, c.getString(R.string.gaming_open_library), false, () -> { closePanel(); actions.gameSpace(); }));
    }

    private void buildTileCustomizer(LinearLayout main) {
        title(main, R.string.gaming_qs_customize);
        main.addView(GamingUi.text(c, c.getString(R.string.gaming_qs_customize_summary), 11, GamingBoosterUi.MUTED, false));
        GamingUi.gap(main, 8);
        List<String> selected = GamingQsSync.selectedTiles(c);
        for (String id : GamingQsSync.ALL_TILES) {
            boolean on = selected.contains(id);
            main.addView(GamingUi.button(c, (on ? "✓  " : "") + c.getString(GamingQsSync.labelFor(id)), on, () -> {
                GamingQsSync.toggleTileSelection(c, id);
                showPage();
            }));
            GamingUi.gap(main, 5);
        }
    }

    private void sizeControl(LinearLayout main, int label, boolean width) {
        main.addView(GamingUi.text(c, c.getString(label), 11, GamingBoosterUi.MUTED, false));
        GamingPanelLayout max = panelSize(Integer.MAX_VALUE, Integer.MAX_VALUE);
        GamingPanelLayout saved = panelSize(
                GamingPrefs.get(c).getInt(sizeKey("width"), 0),
                GamingPrefs.get(c).getInt(sizeKey("height"), 0));
        int limit = width ? max.width : max.height;
        int minimum = Math.min(width ? 286 : 300, limit);
        SeekBar bar = new SeekBar(c);
        bar.setContentDescription(c.getString(label));
        bar.setMin(minimum);
        bar.setMax(limit);
        bar.setProgress(width ? saved.width : saved.height);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            boolean tracking;
            @Override public void onStartTrackingTouch(SeekBar b) { tracking = true; }
            @Override public void onProgressChanged(SeekBar b, int value, boolean user) {
                if (user && panelParams != null) {
                    float d = c.getResources().getDisplayMetrics().density;
                    resize(width ? value : Math.round(panelParams.width / d),
                            width ? Math.round(panelParams.height / d) : value, !tracking);
                }
            }
            @Override public void onStopTrackingTouch(SeekBar b) {
                tracking = false;
                if (panelParams != null) {
                    float d = c.getResources().getDisplayMetrics().density;
                    resize(Math.round(panelParams.width / d), Math.round(panelParams.height / d), true);
                }
            }
        });
        main.addView(bar, new LinearLayout.LayoutParams(-1, dp(42)));
    }

    private void buildResizeGrip(LinearLayout mainColumn) {
        TextView grip = GamingUi.text(c, "↔  ↕", 13, 0x99a4a7b0, false);
        grip.setGravity(Gravity.CENTER);
        grip.setFocusable(true);
        grip.setContentDescription(c.getString(R.string.gaming_dashboard_resize));
        grip.setOnClickListener(v -> { if (open) { page = 1; showPage(); } });
        grip.setOnTouchListener(new View.OnTouchListener() {
            float x, y; int width, height; boolean moved;
            @Override public boolean onTouch(View view, MotionEvent e) {
                if (!open || panelParams == null) return false;
                float d = c.getResources().getDisplayMetrics().density;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    x = e.getRawX(); y = e.getRawY(); width = panelParams.width; height = panelParams.height; moved = false; return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    moved |= Math.hypot(e.getRawX() - x, e.getRawY() - y) > dp(8);
                    if (moved) resize(Math.round((width + (left() ? 1 : -1) * (e.getRawX() - x)) / d),
                            Math.round((height + 2 * (e.getRawY() - y)) / d), false);
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    if (moved) resize(Math.round(panelParams.width / d), Math.round(panelParams.height / d), true);
                    else view.performClick();
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    resize(Math.round(width / d), Math.round(height / d), false); return true;
                }
                return true;
            }
        });
        mainColumn.addView(grip, new LinearLayout.LayoutParams(-1, dp(28)));
    }

    private void buildMonitor(LinearLayout main) {
        title(main, R.string.gaming_system_monitor);
        systemText = GamingUi.text(c, "", 13, Color.WHITE, false);
        systemText.setPadding(dp(10), dp(8), dp(10), dp(8));
        main.addView(systemText);
        fpsStatsText = GamingUi.text(c, "—", 11, 0xccf2f8f8, true);
        fpsStatsText.setPadding(dp(10), 0, dp(10), dp(4));
        main.addView(fpsStatsText);
        chart = new GamingUi.Chart(c);
        main.addView(chart, new LinearLayout.LayoutParams(-1, dp(116)));
        GamingUi.gap(main, 10);
        main.addView(GamingUi.text(c, c.getString(R.string.gaming_frame_note), 11, GamingBoosterUi.MUTED, false));
        GamingUi.gap(main, 10);
        main.addView(GamingUi.button(c, c.getString(R.string.gaming_clean), false, actions::clean));
        GamingUi.gap(main, 8);
        main.addView(GamingUi.button(c, c.getString(R.string.gaming_touch_lock), false, this::lock));
        GamingUi.gap(main, 8);
        main.addView(GamingUi.button(c, c.getString(R.string.gaming_wifi), false, actions::internet));
    }

    private void updateFpsStatsText() {
        if (fpsStatsText == null) return;
        GamingUi.Chart ref = chart != null ? chart : miniChart;
        if (ref == null) return;
        float avg = ref.average(), min = ref.min(), max = ref.max();
        if (!Float.isFinite(avg)) {
            fpsStatsText.setText("—");
            return;
        }
        fpsStatsText.setText(c.getString(R.string.gaming_fps_stats,
                String.format(Locale.getDefault(), "%.0f", avg),
                String.format(Locale.getDefault(), "%.0f", min),
                String.format(Locale.getDefault(), "%.0f", max)));
    }

    private void clearTelemetry() {
        volumeSlider = null; brightnessSlider = null;
        fpsText = null; ramText = null; cpuBar = null; gpuBar = null;
        chart = null; miniChart = null; fpsStatsText = null;
        systemText = null; bypassText = null;
        qsTileViews.clear();
        musicCard = null; musicArt = null; musicTitle = null; musicArtist = null;
        musicPos = null; musicDur = null; musicSeek = null; musicPlayBtn = null; musicPlayIcon = null;
    }

    void closePanel() {
        if (!open || closing) return;
        closing = true;
        final View target = panel;
        if (target == null) {
            closePanelImmediate();
            return;
        }
        media.stop();
        float slideTo = left() ? -dp(16) : dp(16);
        target.animate().alpha(0f).translationX(slideTo).scaleX(0.96f).scaleY(0.96f)
                .setDuration(150)
                .withEndAction(() -> {
                    closing = false;
                    closePanelImmediate();
                }).start();
    }

    private void closePanelImmediate() {
        boolean wasOpen = open;
        open = false;
        closing = false;
        picker = null;
        media.stop();
        remove(panel);
        panel = null;
        panelParams = null;
        content = null;
        scrollBar = null;
        clockText = null;
        clearTelemetry();
        if (handle != null) handle.setVisibility(visible && !captureHidden ? View.VISIBLE : View.GONE);
        if (hud != null) hud.setVisibility(visible && !captureHidden ? View.VISIBLE : View.GONE);
        if (wasOpen && visible && !captureHidden && autohide()) setHandleCollapsed(true);
        if (wasOpen) actions.panelChanged(false);
    }

    void update(String fps, String temperature, String battery, String wifi) {
        this.fps = fps;
        this.temperature = temperature;
        this.battery = battery;
        this.wifi = wifi;
        if (hud != null) hud.update(fps, cpu, gpu, ram, temperature);
        if (volumeSlider != null) {
            volumeSlider.external(c.getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_MUSIC));
        }
        if (brightnessSlider != null) brightnessSlider.external(actions.brightnessLevel());
        if (fpsText != null) fpsText.setText(fps);
        if (ramText != null) ramText.setText(number(ram));
        if (cpuBar != null) cpuBar.value(cpu);
        if (gpuBar != null) gpuBar.value(gpu);
        if (bypassText != null) bypassText.setText(bypassMessage(actions.bypassState()));
        if (systemText != null) {
            systemText.setText("FPS  " + fps
                    + "\nCPU  " + number(cpu) + " %"
                    + "\nGPU  " + number(gpu) + " %"
                    + "\nRAM  " + number(ram) + " %"
                    + "\n" + c.getString(R.string.gaming_battery_temp) + "  " + temperature
                    + "\n" + c.getString(R.string.gaming_battery_label) + "  " + battery + "   ·   " + wifi);
        }
        syncQsTileVisuals();
    }

    void telemetry(int cpu, int gpu, int ram) {
        this.cpu = cpu;
        this.gpu = gpu;
        this.ram = ram;
        update(fps, temperature, battery, wifi);
    }

    void sample(float value) {
        if (chart != null) chart.sample(value);
        if (miniChart != null) miniChart.sample(value);
        updateFpsStatsText();
    }

    void showShortcutPicker(List<GamingCatalog.App> apps) {
        if (!open || content == null) return;
        picker = apps;
        clearTelemetry();
        LinearLayout list = GamingUi.column(c);
        list.addView(GamingUi.text(c, c.getString(R.string.gaming_shortcuts_summary), 11, GamingUi.MUTED, false));
        GamingUi.gap(list, 8);
        list.addView(GamingUi.button(c, c.getString(R.string.gaming_done), true, () -> { picker = null; restyle(); }));
        GamingUi.gap(list, 8);
        for (GamingCatalog.App app : apps) {
            boolean selected = GamingPrefs.shortcuts(c).contains(app.info.packageName);
            list.addView(GamingUi.button(c, (selected ? "✓  " : "") + app.label, selected,
                    () -> actions.toggleShortcut(app.info.packageName)));
            GamingUi.gap(list, 5);
        }
        content.removeAllViews();
        content.addView(list, new FrameLayout.LayoutParams(-1, -2));
        if (scrollBar != null) content.post(scrollBar::sync);
    }

    void captureHidden(boolean hidden) {
        captureHidden = hidden;
        if (hidden) closePanelImmediate();
        if (handle != null) handle.setVisibility(visible && !hidden ? View.VISIBLE : View.INVISIBLE);
        if (hud != null) hud.setVisibility(visible && !hidden ? View.VISIBLE : View.INVISIBLE);
        if (hidden) removeDanmakuLayer();
    }

    private void lock() {
        closePanelImmediate();
        unlock();
        FrameLayout veil = new FrameLayout(c);
        veil.setBackgroundColor(0x10000000);
        TextView instruction = GamingUi.text(c, c.getString(R.string.gaming_hold_unlock), 16, GamingUi.TEXT, true);
        instruction.setPadding(dp(18), dp(14), dp(18), dp(14));
        instruction.setBackground(GamingUi.engineBackground(c, 240));
        veil.addView(instruction, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        veil.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                handler.postDelayed(unlock, 2000);
                instruction.setAlpha(0.6f);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(unlock);
                instruction.setAlpha(1f);
            }
            return true;
        });
        veil.setContentDescription(c.getString(R.string.gaming_hold_unlock));
        WindowManager.LayoutParams p = params(-1, -1, false);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        wm.addView(veil, p);
        touchLock = veil;
    }

    private void unlock() {
        handler.removeCallbacks(unlock);
        remove(touchLock);
        touchLock = null;
    }

    void danmaku(CharSequence label, CharSequence message) {
        if (!visible || captureHidden || message == null || message.length() == 0) return;
        if (danmakuLayer == null && !addDanmakuLayer()) return;
        handler.removeCallbacks(removeDanmaku);
        long now = android.os.SystemClock.uptimeMillis();
        int lane = 0;
        for (int i = 1; i < danmakuFree.length; i++) if (danmakuFree[i] < danmakuFree[lane]) lane = i;
        long start = Math.max(now, danmakuFree[lane]);
        if (start - now > 6000 || danmakuActive >= 8) {
            if (danmakuActive == 0) scheduleDanmakuRemoval();
            return;
        }
        int screenWidth = wm.getCurrentWindowMetrics().getBounds().width();
        TextView line = new TextView(c);
        line.setText(label == null || label.length() == 0 ? message : label + ": " + message);
        line.setTextColor(Color.WHITE);
        line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        line.setSingleLine(true);
        line.setPadding(dp(12), dp(5), dp(12), dp(5));
        line.setBackground(GamingBoosterUi.glass(c, 0xc00b101b, 14));
        line.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int width = line.getMeasuredWidth();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = lane * dp(34);
        danmakuLayer.addView(line, lp);
        line.setTranslationX(screenWidth);
        float pxPerMs = dp(110) / 1000f;
        danmakuFree[lane] = start + (long) ((width + dp(28)) / pxPerMs);
        danmakuActive++;
        line.animate().translationX(-width).setStartDelay(start - now)
                .setDuration((long) ((screenWidth + width) / pxPerMs))
                .setInterpolator(new android.view.animation.LinearInterpolator())
                .withEndAction(() -> danmakuDone(line)).start();
    }

    private boolean addDanmakuLayer() {
        FrameLayout layer = new FrameLayout(c);
        layer.setClipChildren(true);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                dp(34) * danmakuFree.length,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.setTitle("Hecker Game Space danmaku");
        p.gravity = Gravity.LEFT | Gravity.TOP;
        p.setFitInsetsTypes(0);
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        Insets bars = wm.getCurrentWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        p.y = bars.top + dp(56);
        try { wm.addView(layer, p); danmakuLayer = layer; return true; }
        catch (RuntimeException e) { return false; }
    }

    private void danmakuDone(View line) {
        if (danmakuLayer != null) danmakuLayer.removeView(line);
        if (--danmakuActive <= 0) { danmakuActive = 0; scheduleDanmakuRemoval(); }
    }

    private void scheduleDanmakuRemoval() {
        handler.removeCallbacks(removeDanmaku);
        handler.postDelayed(removeDanmaku, 1500);
    }

    private void removeDanmakuLayer() {
        handler.removeCallbacks(removeDanmaku);
        FrameLayout layer = danmakuLayer;
        danmakuLayer = null; danmakuActive = 0;
        java.util.Arrays.fill(danmakuFree, 0L);
        if (layer == null) return;
        for (int i = 0; i < layer.getChildCount(); i++) layer.getChildAt(i).animate().cancel();
        remove(layer);
    }

    private void remove(View view) {
        if (view != null) {
            view.animate().cancel();
            if (view.isAttachedToWindow()) {
                try { wm.removeViewImmediate(view); }
                catch (RuntimeException ignored) { }
            }
        }
    }
}
