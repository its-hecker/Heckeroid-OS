// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Heckeroid Lab settings page for Freeform floating windows and the Axion-style Sidebar rail. */
public final class SidebarSettingsActivity extends Activity {
    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = Ui.page(this, R.string.sidebar_title);

        LinearLayout core = Ui.card(this);
        core.addView(Ui.text(this, getString(R.string.sidebar_title), 18, true));
        core.addView(Ui.text(this, getString(R.string.sidebar_summary), 14, false));

        Switch freeform = makeSwitch(
                R.string.sidebar_enable_freeform,
                SidebarPrefs.isFreeformEnabled(this),
                enabled -> SidebarPrefs.setFreeformEnabled(this, enabled));
        core.addView(freeform);
        core.addView(Ui.text(this, getString(R.string.sidebar_enable_freeform_summary), 12, false));

        Switch rail = makeSwitch(
                R.string.sidebar_enable_rail,
                SidebarPrefs.isSidebarEnabled(this),
                enabled -> {
                    if (enabled && !Settings.canDrawOverlays(this)) {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                                .setData(android.net.Uri.parse("package:" + getPackageName())));
                    }
                    SidebarPrefs.setSidebarEnabled(this, enabled);
                });
        core.addView(rail);
        core.addView(Ui.text(this, getString(R.string.sidebar_enable_rail_summary), 12, false));
        page.addView(core);

        LinearLayout behavior = Ui.card(this);
        behavior.addView(Ui.text(this, getString(R.string.sidebar_edge_side), 14, true));
        Spinner side = new Spinner(this);
        side.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{getString(R.string.sidebar_edge_right), getString(R.string.sidebar_edge_left)}));
        side.setSelection(SidebarPrefs.isLeft(this) ? 1 : 0);
        side.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) {}
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                boolean left = pos == 1;
                if (SidebarPrefs.isLeft(SidebarSettingsActivity.this) != left) {
                    SidebarPrefs.setLeft(SidebarSettingsActivity.this, left);
                }
            }
        });
        behavior.addView(side);

        behavior.addView(Ui.text(this, getString(R.string.sidebar_launch_mode), 14, true));
        Spinner launchMode = new Spinner(this);
        launchMode.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{getString(R.string.sidebar_launch_freeform), getString(R.string.sidebar_launch_fullscreen)}));
        launchMode.setSelection(SidebarPrefs.getLaunchMode(this));
        launchMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onNothingSelected(AdapterView<?> parent) {}
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (SidebarPrefs.getLaunchMode(SidebarSettingsActivity.this) != pos) {
                    SidebarPrefs.setLaunchMode(SidebarSettingsActivity.this, pos);
                }
            }
        });
        behavior.addView(launchMode);

        behavior.addView(makeSwitch(
                R.string.sidebar_recent_apps,
                SidebarPrefs.showRecent(this),
                enabled -> SidebarPrefs.setShowRecent(this, enabled)));
        behavior.addView(makeSwitch(
                R.string.sidebar_haptic,
                SidebarPrefs.isHapticEnabled(this),
                enabled -> SidebarPrefs.setHapticEnabled(this, enabled)));
        page.addView(behavior);

        int count = SidebarPrefs.getPinned(this).size();
        Ui.actionCard(this, page,
                R.string.sidebar_pinned_apps,
                R.string.sidebar_pinned_summary,
                v -> showPinnedPicker());
        LinearLayout info = Ui.card(this);
        info.addView(Ui.text(this, getString(R.string.sidebar_pinned_count, count), 13, false));
        page.addView(info);

        Ui.scroll(this, page);
    }

    private Switch makeSwitch(int labelRes, boolean checked, java.util.function.Consumer<Boolean> onChange) {
        Switch sw = new Switch(this);
        sw.setText(labelRes);
        sw.setTextColor(getColor(R.color.hecker_foreground));
        sw.setMinHeight(Ui.dp(this, 48));
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> onChange.accept(isChecked));
        return sw;
    }

    private void showPinnedPicker() {
        PackageManager pm = getPackageManager();
        List<ResolveInfo> resolved = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        List<String> pkgs = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (ResolveInfo info : resolved) {
            if (info.activityInfo == null) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || seen.contains(pkg)) continue;
            seen.add(pkg);
            pkgs.add(pkg);
        }
        Collections.sort(pkgs, Comparator.comparing(p -> {
            try { return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p, 0))); }
            catch (PackageManager.NameNotFoundException e) { return p; }
        }, String.CASE_INSENSITIVE_ORDER));

        List<String> selected = new ArrayList<>(SidebarPrefs.getPinned(this));
        boolean[] checked = new boolean[pkgs.size()];
        for (int i = 0; i < pkgs.size(); i++) {
            String pkg = pkgs.get(i);
            checked[i] = selected.contains(pkg);
            try { labels.add(String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)))); }
            catch (PackageManager.NameNotFoundException e) { labels.add(pkg); }
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.sidebar_pinned_apps)
                .setMultiChoiceItems(labels.toArray(new CharSequence[0]), checked, (dialog, which, isChecked) -> {
                    String pkg = pkgs.get(which);
                    if (isChecked) {
                        if (selected.size() >= SidebarPrefs.MAX_PINNED) {
                            checked[which] = false;
                            ((AlertDialog) dialog).getListView().setItemChecked(which, false);
                            Toast.makeText(this, R.string.sidebar_limit, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (!selected.contains(pkg)) selected.add(pkg);
                    } else {
                        selected.remove(pkg);
                    }
                })
                .setPositiveButton(R.string.sidebar_done, (dialog, which) -> SidebarPrefs.setPinned(this, selected))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }
}
