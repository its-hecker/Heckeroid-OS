// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemProperties;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.Toast;

/** Advanced options: system blur, screen-capture compatibility and per-app signature test configuration. */
public final class CaptureSettingsActivity extends Activity {
    private static final String SECURE_WINDOWS_KEY = "disable_secure_windows";
    // Android's @hide Settings.Global.DISABLE_WINDOW_BLURS is not exported by
    // every android-system.jar host SDK. Use its framework-defined key directly.
    private static final String WINDOW_BLUR_DISABLED_SETTING = "disable_window_blurs";
    private Switch systemBlurToggle;
    private boolean refreshingSystemBlurToggle;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = Ui.page(this, R.string.capture_title);
        Ui.hero(this, page, R.raw.suite_capture, R.string.capture_summary);

        addSystemBlurToggle(page);

        LinearLayout screenshots = Ui.card(this);
        Switch capture = new Switch(this);
        capture.setText(R.string.capture_secure_title);
        capture.setTextColor(getColor(R.color.hecker_foreground));
        capture.setMinHeight(Ui.dp(this, 56));
        capture.setChecked(Settings.Secure.getInt(
                getContentResolver(), SECURE_WINDOWS_KEY, 0) != 0);
        capture.setOnClickListener(button -> {
            boolean checked = capture.isChecked();
            try {
                if (!Settings.Secure.putInt(getContentResolver(),
                        SECURE_WINDOWS_KEY, checked ? 1 : 0)) {
                    capture.setChecked(!checked);
                    Toast.makeText(this, R.string.native_page_unavailable,
                            Toast.LENGTH_LONG).show();
                }
            } catch (SecurityException failure) {
                capture.setChecked(!checked);
                Toast.makeText(this, R.string.native_page_unavailable,
                        Toast.LENGTH_LONG).show();
            }
        });
        screenshots.addView(capture);
        screenshots.addView(Ui.text(this,
                getString(R.string.capture_secure_summary), 14, false));
        page.addView(screenshots);

        // No global signature bypass switch. Always open the searchable per-app picker.
        Ui.actionCard(this, page, R.string.capture_signature_title,
                R.string.capture_signature_summary,
                view -> startActivity(new Intent(this, SignatureTestAppsActivity.class)));
        Ui.scroll(this, page);
    }

    private void addSystemBlurToggle(LinearLayout page) {
        LinearLayout card = Ui.card(this);
        Switch toggle = new Switch(this);
        toggle.setText(R.string.system_blur_title);
        toggle.setEnabled(SystemProperties.getBoolean(
                "ro.surface_flinger.supports_background_blur", false));
        systemBlurToggle = toggle;
        refreshSystemBlurToggle();
        toggle.setOnCheckedChangeListener((button, enabled) -> {
            if (refreshingSystemBlurToggle) return;
            try {
                if (!Settings.Global.putInt(getContentResolver(),
                        WINDOW_BLUR_DISABLED_SETTING, enabled ? 0 : 1)) {
                    Toast.makeText(this, R.string.system_blur_write_failed,
                            Toast.LENGTH_SHORT).show();
                }
            } catch (SecurityException error) {
                Toast.makeText(this, R.string.system_blur_write_failed,
                        Toast.LENGTH_SHORT).show();
            }
            // Read back the framework setting, including when another surface
            // (Developer options/Accessibility) changed it or a write failed.
            refreshSystemBlurToggle();
        });
        card.addView(toggle);
        card.addView(Ui.text(this, getString(toggle.isEnabled()
                ? R.string.system_blur_summary
                : R.string.system_blur_unsupported), 12, false));
        page.addView(card);
    }

    private void refreshSystemBlurToggle() {
        if (systemBlurToggle == null) return;
        refreshingSystemBlurToggle = true;
        try {
            systemBlurToggle.setChecked(Settings.Global.getInt(getContentResolver(),
                    WINDOW_BLUR_DISABLED_SETTING, 0) == 0);
        } finally {
            refreshingSystemBlurToggle = false;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        refreshSystemBlurToggle();
    }
}
