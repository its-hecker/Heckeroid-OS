// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.app.Activity;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Hecker's dashboard is the only Quick Settings layout; the native tile editor still owns tiles. */
public final class QuickSettingsActivity extends Activity {
    private static final String DIALOG_BLUR_ENABLED = "dialog_blur_enabled";
    private static final String TOAST_BLUR_ENABLED = "toast_blur_enabled";
    private static final String POWER_MENU_BLUR_ENABLED = "power_menu_blur_enabled";
    private static final String RIM_ENABLED = "ax_blur_rim_enabled";
    private static final String RIM_STYLE = "ax_blur_rim_style";
    private static final String RIM_LIQUID_REFRACTION = "ax_blur_rim_liquid_refraction";
    private static final String RIM_LIQUID_CHROMA = "ax_blur_rim_liquid_chroma";
    private static final String RIM_LIQUID_BEVEL_WIDTH = "ax_blur_rim_liquid_bevel_width";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = Ui.page(this, R.string.qs_title);
        page.addView(Ui.text(this, getString(R.string.qs_description), 15, false));
        LinearLayout preview = Ui.card(this);
        android.widget.ImageView art = new android.widget.ImageView(this);
        art.setImageResource(R.drawable.qs_hecker_preview);
        art.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        art.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        preview.addView(art, new LinearLayout.LayoutParams(-1, Ui.dp(this, 156)));
        preview.addView(Ui.text(this, getString(R.string.qs_dashboard), 16, true));
        page.addView(preview);

        LinearLayout blur = Ui.card(this);
        TextView label = Ui.text(this, getString(R.string.qs_blur_strength), 16, true);
        blur.addView(label);
        SeekBar strength = new SeekBar(this);
        strength.setMax(100);
        strength.setProgress(Math.max(0, Math.min(100, Settings.Secure.getInt(
                getContentResolver(), "hecker_qs_blur_strength", 85))));
        label.setText(getString(R.string.qs_blur_strength) + " · " + strength.getProgress() + "%");
        strength.setContentDescription(getString(R.string.qs_blur_strength));
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                label.setText(getString(R.string.qs_blur_strength) + " · " + value + "%");
                if (user && !Settings.Secure.putInt(getContentResolver(), "hecker_qs_blur_strength", value))
                    bar.setProgress(Settings.Secure.getInt(getContentResolver(), "hecker_qs_blur_strength", 85));
            }
        });
        blur.addView(strength);
        blur.addView(Ui.text(this, getString(R.string.qs_blur_strength_summary), 14, false));
        blur.addView(Ui.text(this, getString(R.string.blur_tile_hint), 13, false));
        page.addView(blur);

        LinearLayout surfaces = Ui.card(this);
        surfaces.addView(Ui.text(this, getString(R.string.blur_surfaces_title), 16, true));
        addSystemToggle(surfaces, R.string.blur_dialogs_title, R.string.blur_dialogs_summary,
                DIALOG_BLUR_ENABLED, 1);
        addSystemToggle(surfaces, R.string.blur_toasts_title, R.string.blur_toasts_summary,
                TOAST_BLUR_ENABLED, 1);
        addSystemToggle(surfaces, R.string.blur_power_menu_title, R.string.blur_power_menu_summary,
                POWER_MENU_BLUR_ENABLED, 1);
        page.addView(surfaces);

        LinearLayout glass = Ui.card(this);
        Switch liquidToggle = new Switch(this);
        liquidToggle.setText(R.string.liquid_glass_title);
        boolean liquidOn = Settings.System.getInt(getContentResolver(), RIM_ENABLED, 0) != 0
                && Settings.System.getInt(getContentResolver(), RIM_STYLE, 0) == 2;
        liquidToggle.setChecked(liquidOn);
        glass.addView(liquidToggle);
        glass.addView(Ui.text(this, getString(R.string.liquid_glass_summary), 13, false));

        SeekBar refraction = addSystemSlider(glass, R.string.liquid_glass_refraction,
                RIM_LIQUID_REFRACTION, 200, 100, "%");
        SeekBar chroma = addSystemSlider(glass, R.string.liquid_glass_chroma,
                RIM_LIQUID_CHROMA, 100, 40, "%");
        SeekBar bevel = addSystemSlider(glass, R.string.liquid_glass_bevel,
                RIM_LIQUID_BEVEL_WIDTH, 400, 180, " (0.1 dp)");
        refraction.setEnabled(liquidOn);
        chroma.setEnabled(liquidOn);
        bevel.setEnabled(liquidOn);

        liquidToggle.setOnCheckedChangeListener((button, checked) -> {
            Settings.System.putInt(getContentResolver(), RIM_ENABLED, checked ? 1 : 0);
            Settings.System.putInt(getContentResolver(), RIM_STYLE, checked ? 2 : 0);
            refraction.setEnabled(checked);
            chroma.setEnabled(checked);
            bevel.setEnabled(checked);
        });
        page.addView(glass);

        Ui.scroll(this, page);
    }

    private void addSystemToggle(LinearLayout parent, int titleRes, int summaryRes,
            String key, int defaultValue) {
        Switch toggle = new Switch(this);
        toggle.setText(titleRes);
        toggle.setChecked(Settings.System.getInt(getContentResolver(), key, defaultValue) != 0);
        toggle.setOnCheckedChangeListener((button, checked) ->
                Settings.System.putInt(getContentResolver(), key, checked ? 1 : 0));
        parent.addView(toggle);
        parent.addView(Ui.text(this, getString(summaryRes), 13, false));
    }

    private SeekBar addSystemSlider(LinearLayout parent, int titleRes, String key,
            int max, int defaultValue, String suffix) {
        TextView label = Ui.text(this, getString(titleRes), 14, true);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        int current = Math.max(0, Math.min(max,
                Settings.System.getInt(getContentResolver(), key, defaultValue)));
        bar.setProgress(current);
        label.setText(getString(titleRes) + " · " + current + suffix);
        bar.setContentDescription(getString(titleRes));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar seekBar) { }
            public void onStopTrackingTouch(SeekBar seekBar) { }
            public void onProgressChanged(SeekBar seekBar, int value, boolean user) {
                label.setText(getString(titleRes) + " · " + value + suffix);
                if (user) {
                    Settings.System.putInt(getContentResolver(), key, value);
                }
            }
        });
        parent.addView(label);
        parent.addView(bar);
        return bar;
    }
}
