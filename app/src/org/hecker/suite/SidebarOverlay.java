// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Axion-inspired minimal edge pill, quick-launch sidebar rail, and all-apps freeform drawer. */
final class SidebarOverlay {
    private static final long IDLE_FADE_MS = 3200L;
    private static final long HOLD_DRAG_MS = 280L;

    private final Context c;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable fadeIdle = () -> fadePill(0.38f);

    private View pill;
    private WindowManager.LayoutParams pillParams;
    private View rail;
    private WindowManager.LayoutParams railParams;
    private boolean visible;
    private boolean open;
    private boolean showAllApps;

    SidebarOverlay(Context context) {
        Context display = context.createDisplayContext(
                context.getSystemService(DisplayManager.class).getDisplay(0));
        c = display.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        wm = c.getSystemService(WindowManager.class);
    }

    private int dp(float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    private GradientDrawable surface(int color, float radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) d.setStroke(Math.max(1, dp(1)), strokeColor);
        return d;
    }

    private WindowManager.LayoutParams baseParams(int w, int h, boolean focusable) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | (focusable ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE),
                PixelFormat.TRANSLUCENT);
        p.setTitle("Heckeroid Sidebar");
        p.gravity = Gravity.LEFT | Gravity.TOP;
        p.setFitInsetsTypes(0);
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        return p;
    }

    void show() {
        if (visible) return;
        visible = true;
        buildPill();
    }

    void hide() {
        visible = false;
        handler.removeCallbacks(fadeIdle);
        closeRail(false);
        safeRemove(pill);
        pill = null;
        pillParams = null;
    }

    void refresh() {
        if (!visible) return;
        boolean wasOpen = open;
        boolean wasAll = showAllApps;
        hide();
        show();
        if (wasOpen) {
            showAllApps = wasAll;
            openRail();
        }
    }

    private void fadePill(float alpha) {
        if (pill == null) return;
        pill.animate().alpha(alpha).setDuration(260).start();
    }

    private void scheduleFade() {
        handler.removeCallbacks(fadeIdle);
        if (pill != null) pill.animate().alpha(0.92f).setDuration(140).start();
        handler.postDelayed(fadeIdle, IDLE_FADE_MS);
    }

    private Rect safeBounds() {
        WindowMetrics metrics = wm.getCurrentWindowMetrics();
        Rect screen = metrics.getBounds();
        Insets bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        return new Rect(bars.left, bars.top, screen.width() - bars.right, screen.height() - bars.bottom);
    }

    private void buildPill() {
        boolean left = SidebarPrefs.isLeft(c);
        FrameLayout container = new FrameLayout(c);
        container.setContentDescription(c.getString(R.string.sidebar_handle_desc));
        container.setFocusable(true);

        View bar = new View(c);
        bar.setBackground(surface(0xe6f2f8f8, 3, 0x55000000));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                dp(4), dp(64), (left ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL);
        if (left) bp.leftMargin = dp(2);
        else bp.rightMargin = dp(2);
        container.addView(bar, bp);

        int w = dp(20);
        int h = dp(84);
        WindowManager.LayoutParams p = baseParams(w, h, false);
        Rect safe = safeBounds();
        p.x = left ? safe.left : safe.right - w;
        p.y = safe.top + Math.round((safe.height() - h) * SidebarPrefs.getYFraction(c));

        final int slop = ViewConfiguration.get(c).getScaledTouchSlop();
        container.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startY;
            boolean dragMode, active;
            final Runnable enterDrag = () -> {
                if (!active) return;
                dragMode = true;
                if (SidebarPrefs.isHapticEnabled(c)) {
                    container.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                }
                bar.animate().scaleX(1.6f).scaleY(1.08f).setDuration(140).start();
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (pill == null || !pill.isAttachedToWindow()) {
                    handler.removeCallbacks(enterDrag);
                    active = false;
                    return true;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startY = p.y;
                        dragMode = false;
                        active = true;
                        scheduleFade();
                        handler.postDelayed(enterDrag, HOLD_DRAG_MS);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (!active) return true;
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        boolean isLeft = SidebarPrefs.isLeft(c);
                        if (!dragMode && (isLeft ? dx : -dx) > dp(16) && Math.abs(dx) > Math.abs(dy)) {
                            handler.removeCallbacks(enterDrag);
                            active = false;
                            if (SidebarPrefs.isHapticEnabled(c)) {
                                container.performHapticFeedback(HapticFeedbackConstants.GESTURE_START);
                            }
                            showAllApps = false;
                            openRail();
                            return true;
                        }
                        if (dragMode) {
                            Rect bounds = safeBounds();
                            p.y = Math.max(bounds.top + dp(8),
                                    Math.min(bounds.bottom - p.height - dp(8), startY + Math.round(dy)));
                            wm.updateViewLayout(container, p);
                        } else if (Math.hypot(dx, dy) > slop) {
                            handler.removeCallbacks(enterDrag);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        handler.removeCallbacks(enterDrag);
                        bar.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                        if (active) {
                            if (dragMode) {
                                Rect bounds = safeBounds();
                                float frac = (p.y - bounds.top) / (float) Math.max(1, bounds.height() - p.height);
                                SidebarPrefs.setYFraction(c, frac);
                                boolean snapLeft = event.getRawX() < bounds.centerX();
                                if (snapLeft != SidebarPrefs.isLeft(c)) {
                                    SidebarPrefs.setLeft(c, snapLeft);
                                    refresh();
                                }
                            } else if (Math.hypot(event.getRawX() - downX, event.getRawY() - downY) <= slop) {
                                showAllApps = false;
                                openRail();
                            }
                        }
                        active = false;
                        dragMode = false;
                        scheduleFade();
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        handler.removeCallbacks(enterDrag);
                        bar.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                        active = false;
                        dragMode = false;
                        scheduleFade();
                        return true;
                    default:
                        return true;
                }
            }
        });

        pillParams = p;
        pill = container;
        container.setAlpha(0.7f);
        try {
            wm.addView(container, p);
            scheduleFade();
        } catch (RuntimeException e) {
            pill = null;
            pillParams = null;
        }
    }

    private void openRail() {
        if (!visible || open) return;
        open = true;
        boolean left = SidebarPrefs.isLeft(c);
        Rect safe = safeBounds();
        int width = showAllApps ? Math.min(dp(264), safe.width() - dp(24)) : dp(72);
        int maxH = Math.min(safe.height() - dp(32), showAllApps ? dp(440) : dp(420));

        LinearLayout shell = new LinearLayout(c) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                    closeRail(true);
                    return true;
                }
                return super.dispatchTouchEvent(event);
            }

            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                    if (showAllApps) {
                        showAllApps = false;
                        reopenRail();
                    } else {
                        closeRail(true);
                    }
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }
        };
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(surface(0xe00b101b, 24, 0x448fdcff));
        shell.setPadding(dp(8), dp(10), dp(8), dp(10));
        shell.setElevation(dp(12));
        shell.setFocusableInTouchMode(true);

        if (showAllApps) buildAllAppsDrawer(shell);
        else buildQuickRail(shell);

        WindowManager.LayoutParams p = baseParams(width, maxH, true);
        p.height = WindowManager.LayoutParams.WRAP_CONTENT;
        shell.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
        int desiredH = Math.min(maxH, Math.max(dp(160), shell.getMeasuredHeight()));
        p.height = desiredH;
        p.x = left ? safe.left + dp(8) : safe.right - width - dp(8);
        int anchorY = pillParams != null ? pillParams.y + (pillParams.height / 2) : safe.centerY();
        p.y = Math.max(safe.top + dp(12), Math.min(safe.bottom - desiredH - dp(12), anchorY - desiredH / 2));

        shell.setAlpha(0f);
        shell.setTranslationX(left ? -dp(18) : dp(18));
        try {
            wm.addView(shell, p);
            rail = shell;
            railParams = p;
            if (pill != null) pill.setVisibility(View.GONE);
            shell.requestFocus();
            shell.animate().alpha(1f).translationX(0f)
                    .setDuration(190).setInterpolator(new DecelerateInterpolator(2f)).start();
        } catch (RuntimeException e) {
            open = false;
        }
    }

    private void reopenRail() {
        View old = rail;
        rail = null;
        railParams = null;
        open = false;
        safeRemove(old);
        openRail();
    }

    private void closeRail(boolean animate) {
        if (!open) return;
        open = false;
        View target = rail;
        rail = null;
        railParams = null;
        if (pill != null && visible) {
            pill.setVisibility(View.VISIBLE);
            scheduleFade();
        }
        if (target == null) return;
        if (!animate) {
            safeRemove(target);
            return;
        }
        boolean left = SidebarPrefs.isLeft(c);
        target.animate().alpha(0f).translationX(left ? -dp(14) : dp(14))
                .setDuration(140)
                .withEndAction(() -> safeRemove(target)).start();
    }

    private void buildQuickRail(LinearLayout shell) {
        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setGravity(Gravity.CENTER_HORIZONTAL);

        PackageManager pm = c.getPackageManager();
        List<String> pinned = SidebarPrefs.getPinned(c);
        for (String pkg : pinned) {
            View icon = appChip(pm, pkg, false);
            if (icon != null) list.addView(icon);
        }

        if (SidebarPrefs.showRecent(c)) {
            List<String> recent = loadRecentPackages(pinned);
            if (!recent.isEmpty()) {
                View divider = new View(c);
                divider.setBackgroundColor(0x448fdcff);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(28), dp(1));
                dlp.setMargins(0, dp(6), 0, dp(6));
                list.addView(divider, dlp);
                for (String pkg : recent) {
                    View icon = appChip(pm, pkg, false);
                    if (icon != null) list.addView(icon);
                }
            }
        }

        if (list.getChildCount() == 0) {
            TextView empty = new TextView(c);
            empty.setText(R.string.sidebar_empty);
            empty.setTextColor(0xffa4a7b0);
            empty.setTextSize(10);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(2), dp(8), dp(2), dp(8));
            list.addView(empty);
        }

        scroll.addView(list);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        View bottomDivider = new View(c);
        bottomDivider.setBackgroundColor(0x33ffffff);
        LinearLayout.LayoutParams bdl = new LinearLayout.LayoutParams(dp(32), dp(1));
        bdl.gravity = Gravity.CENTER_HORIZONTAL;
        bdl.setMargins(0, dp(6), 0, dp(4));
        shell.addView(bottomDivider, bdl);

        shell.addView(railAction("apps", R.string.sidebar_all_apps, () -> {
            showAllApps = true;
            reopenRail();
        }));
        shell.addView(railAction("edit", R.string.sidebar_settings, () -> {
            closeRail(false);
            try {
                c.startActivity(new Intent(c, SidebarSettingsActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) { }
        }));
    }

    private void buildAllAppsDrawer(LinearLayout shell) {
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), 0, dp(4), dp(6));

        GamingUi.Icon back = new GamingUi.Icon(c, "back", Color.WHITE);
        FrameLayout backWrap = new FrameLayout(c);
        backWrap.addView(back, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        backWrap.setOnClickListener(v -> {
            showAllApps = false;
            reopenRail();
        });
        header.addView(backWrap, new LinearLayout.LayoutParams(dp(32), dp(32)));

        TextView title = new TextView(c);
        title.setText(R.string.sidebar_all_apps);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14);
        title.setPadding(dp(6), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        shell.addView(header);

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        GridLayout grid = new GridLayout(c);
        grid.setColumnCount(4);

        PackageManager pm = c.getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(query, 0);
        List<ApplicationInfo> apps = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (ResolveInfo info : resolved) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(c.getPackageName()) || seen.contains(pkg)) continue;
            seen.add(pkg);
            apps.add(info.activityInfo.applicationInfo);
        }
        Collections.sort(apps, Comparator.comparing(a -> String.valueOf(pm.getApplicationLabel(a)), String.CASE_INSENSITIVE_ORDER));

        for (ApplicationInfo info : apps) {
            View chip = appChip(pm, info.packageName, true);
            if (chip != null) {
                GridLayout.LayoutParams gp = new GridLayout.LayoutParams();
                gp.width = dp(60);
                gp.height = GridLayout.LayoutParams.WRAP_CONTENT;
                gp.setMargins(dp(1), dp(2), dp(1), dp(2));
                grid.addView(chip, gp);
            }
        }
        scroll.addView(grid);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private View appChip(PackageManager pm, String pkg, boolean withLabel) {
        try {
            Drawable icon = pm.getApplicationIcon(pkg);
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);
            col.setPadding(dp(4), dp(5), dp(4), dp(5));
            col.setFocusable(true);
            col.setContentDescription(label);

            ImageView img = new ImageView(c);
            img.setImageDrawable(icon);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            col.addView(img, new LinearLayout.LayoutParams(dp(40), dp(40)));

            if (withLabel) {
                TextView tv = new TextView(c);
                tv.setText(label);
                tv.setTextColor(0xe6f2f8f8);
                tv.setTextSize(10);
                tv.setSingleLine(true);
                tv.setGravity(Gravity.CENTER);
                tv.setPadding(0, dp(2), 0, 0);
                col.addView(tv, new LinearLayout.LayoutParams(-1, -2));
            }

            col.setOnClickListener(v -> launch(pkg, SidebarPrefs.getLaunchMode(c) == 0));
            col.setOnLongClickListener(v -> {
                launch(pkg, false);
                return true;
            });
            return col;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    private View railAction(String icon, int labelRes, Runnable action) {
        FrameLayout wrap = new FrameLayout(c);
        wrap.setBackground(surface(0x28ffffff, 14, 0));
        wrap.setContentDescription(c.getString(labelRes));
        wrap.setFocusable(true);
        wrap.addView(new GamingUi.Icon(c, icon, 0xfff2f8f8),
                new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        wrap.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(36));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, dp(3), 0, dp(2));
        wrap.setLayoutParams(lp);
        return wrap;
    }

    private List<String> loadRecentPackages(List<String> exclude) {
        List<String> out = new ArrayList<>();
        try {
            ActivityManager am = c.getSystemService(ActivityManager.class);
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(10);
            if (tasks == null) return out;
            PackageManager pm = c.getPackageManager();
            for (ActivityManager.RunningTaskInfo t : tasks) {
                if (t.topActivity == null) continue;
                String pkg = t.topActivity.getPackageName();
                if (pkg.equals(c.getPackageName()) || pkg.equals("com.android.systemui")
                        || exclude.contains(pkg) || out.contains(pkg)) continue;
                if (pm.getLaunchIntentForPackage(pkg) != null) out.add(pkg);
                if (out.size() >= 3) break;
            }
        } catch (RuntimeException ignored) { }
        return out;
    }

    private void launch(String pkg, boolean freeform) {
        closeRail(false);
        Intent intent = GamingCatalog.launch(c, pkg);
        if (intent == null) {
            Toast.makeText(c, R.string.sidebar_launch_error, Toast.LENGTH_SHORT).show();
            return;
        }
        if (freeform && SidebarPrefs.isFreeformEnabled(c)) {
            try {
                GamingPlatform.popup(c, intent);
                return;
            } catch (ReflectiveOperationException | RuntimeException e) {
                // Fall back to standard launch if system freeform is unavailable.
            }
        } else if (freeform && !SidebarPrefs.isFreeformEnabled(c)) {
            Toast.makeText(c, R.string.sidebar_freeform_disabled, Toast.LENGTH_SHORT).show();
        }
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(intent);
        } catch (RuntimeException e) {
            Toast.makeText(c, R.string.sidebar_launch_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void safeRemove(View view) {
        if (view == null) return;
        view.animate().cancel();
        if (view.isAttachedToWindow()) {
            try { wm.removeViewImmediate(view); }
            catch (RuntimeException ignored) { }
        }
    }
}
