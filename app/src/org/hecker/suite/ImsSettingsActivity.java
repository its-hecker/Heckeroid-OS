// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.provider.Telephony;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.telephony.ims.ImsException;
import android.telephony.ims.ImsManager;
import android.telephony.ims.ImsMmTelManager;
import android.telephony.ims.ImsReasonInfo;
import android.telephony.ims.ImsRegistrationAttributes;
import android.telephony.ims.ProvisioningManager;
import android.telephony.ims.RegistrationManager;
import android.telephony.ims.feature.MmTelFeature.MmTelCapabilities;
import android.telephony.ims.stub.ImsRegistrationImplBase;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Country-agnostic, per-SIM VoLTE / VoWiFi / IMS configurator in Heckeroid Lab.
 * Uses Android's persistent CarrierConfigManager.overrideConfig, ImsMmTelManager,
 * optional opt-in ProvisioningManager overrides, and dedicated IMS-only APNs.
 */
public final class ImsSettingsActivity extends Activity {
    private static final String PREFS = "hecker_ims_profiles";
    private static final String[] PROTOCOLS = {
            ImsProfile.PROTO_IPV4V6, ImsProfile.PROTO_IP, ImsProfile.PROTO_IPV6
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor mainExecutor = main::post;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<SubscriptionInfo> activeSims = new ArrayList<>();

    private SharedPreferences prefs;
    private LinearLayout page;
    private int selectedIndex;

    // Live IMS listener bound to the currently selected SIM.
    private ImsMmTelManager boundManager;
    private RegistrationManager.RegistrationCallback regCallback;
    private ImsMmTelManager.CapabilityCallback capCallback;
    private int regTech = ImsRegistrationImplBase.REGISTRATION_TECH_NONE;
    private boolean registered;
    private boolean registering;
    private boolean capVoice;
    private boolean capVideo;
    private boolean capUt;
    private boolean capSms;
    private TextView liveRegText;
    private TextView liveCapText;
    private TextView liveProvText;
    private TextView liveApnText;
    private TextView feedbackText;

    // Editable controls for the selected SIM.
    private Switch swVolte;
    private Switch swEnhanced4g;
    private Switch swVowifi;
    private Switch swVowifiOn;
    private Switch swVowifiRoaming;
    private Switch swVowifiWifiOnly;
    private Spinner spWfcMode;
    private Switch swVt;
    private Switch swUt;
    private Switch swCrossSim;
    private Switch swShowApn;
    private Switch swShowRegStatus;
    private Switch swProvisioning;
    private EditText etEpdg;
    private EditText etApn;
    private Spinner spProto;
    private Spinner spRoamingProto;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (state != null) {
            selectedIndex = state.getInt("selected_sim", 0);
        }
        page = Ui.page(this, R.string.ims_settings_title);
        Ui.scroll(this, page);
        loadSimsAndRender();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt("selected_sim", selectedIndex);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!activeSims.isEmpty() && selectedIndex < activeSims.size()) {
            attachImsListeners(activeSims.get(selectedIndex));
            refreshAsyncDiagnostics(activeSims.get(selectedIndex));
        }
    }

    @Override
    protected void onPause() {
        detachImsListeners();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        detachImsListeners();
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void loadSimsAndRender() {
        detachImsListeners();
        activeSims.clear();
        SubscriptionManager sm = getSystemService(SubscriptionManager.class);
        if (sm != null) {
            try {
                List<SubscriptionInfo> list = sm.getActiveSubscriptionInfoList();
                if (list != null) {
                    for (SubscriptionInfo info : list) {
                        if (!info.isOpportunistic()) {
                            activeSims.add(info);
                        }
                    }
                }
            } catch (RuntimeException error) {
                // Handled by empty-state card below.
            }
        }
        activeSims.sort((a, b) -> Integer.compare(a.getSimSlotIndex(), b.getSimSlotIndex()));
        if (selectedIndex >= activeSims.size()) selectedIndex = 0;
        renderPage();
    }

    private void renderPage() {
        page.removeAllViews();
        LinearLayout intro = Ui.card(this);
        intro.addView(Ui.text(this, getString(R.string.ims_settings_intro), 14, false));
        page.addView(intro);

        if (activeSims.isEmpty()) {
            LinearLayout empty = Ui.card(this);
            empty.addView(Ui.text(this, getString(R.string.ims_no_sim), 16, true));
            Button retry = Ui.button(this);
            retry.setText(R.string.ims_refresh);
            retry.setOnClickListener(v -> loadSimsAndRender());
            empty.addView(retry);
            page.addView(empty);
            Ui.styleControls(this, page);
            return;
        }

        if (activeSims.size() > 1) {
            Button[] tabs = new Button[activeSims.size()];
            for (int i = 0; i < activeSims.size(); i++) {
                final int idx = i;
                SubscriptionInfo info = activeSims.get(i);
                Button tab = Ui.button(this);
                String name = simDisplayName(info);
                tab.setText(getString(R.string.ims_sim_tab, info.getSimSlotIndex() + 1, name));
                tab.setSelected(i == selectedIndex);
                tab.setOnClickListener(v -> {
                    if (selectedIndex == idx) return;
                    selectedIndex = idx;
                    renderPage();
                });
                tabs[i] = tab;
            }
            page.addView(Ui.chips(this, tabs));
        }

        SubscriptionInfo sim = activeSims.get(selectedIndex);
        String plmn = simPlmn(sim);
        ImsProfile current = loadProfile(sim);
        int defaultDataSub = SubscriptionManager.getDefaultDataSubscriptionId();

        // Live status card
        page.addView(Ui.section(this, getString(R.string.ims_section_status)));
        LinearLayout statusCard = Ui.card(this);
        String role = sim.getSubscriptionId() == defaultDataSub
                ? getString(R.string.ims_role_data) : getString(R.string.ims_role_secondary);
        statusCard.addView(Ui.text(this, getString(R.string.ims_sim_header,
                sim.getSimSlotIndex() + 1, simDisplayName(sim), plmn.isEmpty() ? "—" : plmn), 16, true));
        statusCard.addView(Ui.text(this, getString(R.string.ims_sim_meta,
                sim.getSubscriptionId(), role,
                current.enabled ? getString(R.string.ims_mode_override) : getString(R.string.ims_mode_default)),
                13, false));
        liveRegText = Ui.text(this, getString(R.string.ims_status_loading), 14, true);
        liveCapText = Ui.text(this, "", 13, false);
        liveProvText = Ui.text(this, "", 13, false);
        liveApnText = Ui.text(this, "", 13, false);
        statusCard.addView(liveRegText);
        statusCard.addView(liveCapText);
        statusCard.addView(liveProvText);
        statusCard.addView(liveApnText);

        Button refresh = Ui.button(this);
        refresh.setText(R.string.ims_refresh);
        refresh.setOnClickListener(v -> {
            attachImsListeners(sim);
            refreshAsyncDiagnostics(sim);
        });
        Button phoneInfo = Ui.button(this);
        phoneInfo.setText(R.string.ims_open_phone_info);
        phoneInfo.setOnClickListener(v -> openPhoneInfo());
        Button simSettings = Ui.button(this);
        simSettings.setText(R.string.ims_open_sim_settings);
        simSettings.setOnClickListener(v -> openSimSettings());
        statusCard.addView(Ui.actions(this, refresh, phoneInfo, simSettings));
        page.addView(statusCard);

        // Preset card (global + Pakistan)
        page.addView(Ui.section(this, getString(R.string.ims_section_presets)));
        LinearLayout presetCard = Ui.card(this);
        ImsProfile.Preset recommended = ImsProfile.recommendedForPlmn(plmn);
        presetCard.addView(Ui.text(this,
                getString(R.string.ims_preset_hint, recommended.label), 13, false));
        Button[] presetButtons = new Button[ImsProfile.PRESETS.length];
        for (int i = 0; i < ImsProfile.PRESETS.length; i++) {
            final ImsProfile.Preset preset = ImsProfile.PRESETS[i];
            Button chip = Ui.button(this);
            chip.setText(preset.label);
            chip.setSelected(preset == recommended);
            chip.setOnClickListener(v -> {
                populateControls(preset.profile);
                setFeedback(getString(R.string.ims_preset_loaded, preset.label));
            });
            presetButtons[i] = chip;
        }
        presetCard.addView(Ui.chips(this, presetButtons));
        page.addView(presetCard);

        // Features card
        page.addView(Ui.section(this, getString(R.string.ims_section_features)));
        LinearLayout featCard = Ui.card(this);
        swVolte = makeSwitch(featCard, R.string.ims_opt_volte, current.volteAvailable);
        swEnhanced4g = makeSwitch(featCard, R.string.ims_opt_enhanced_4g, current.enhanced4gDefault);
        swVowifi = makeSwitch(featCard, R.string.ims_opt_vowifi, current.vowifiAvailable);
        swVowifiOn = makeSwitch(featCard, R.string.ims_opt_vowifi_default_on, current.vowifiDefaultEnabled);
        swVowifiRoaming = makeSwitch(featCard, R.string.ims_opt_vowifi_roaming, current.vowifiRoamingEnabled);
        swVowifiWifiOnly = makeSwitch(featCard, R.string.ims_opt_vowifi_wifi_only, current.vowifiWifiOnlySupported);
        featCard.addView(Ui.text(this, getString(R.string.ims_opt_wfc_mode), 14, false));
        spWfcMode = new Spinner(this);
        spWfcMode.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[] {
                        getString(R.string.ims_wfc_wifi_only),
                        getString(R.string.ims_wfc_cell_pref),
                        getString(R.string.ims_wfc_wifi_pref)
                }));
        spWfcMode.setSelection(ImsProfile.clampWfcMode(current.vowifiMode));
        featCard.addView(spWfcMode);
        swVt = makeSwitch(featCard, R.string.ims_opt_vt, current.vtAvailable);
        swUt = makeSwitch(featCard, R.string.ims_opt_ut, current.utAvailable);
        swCrossSim = makeSwitch(featCard, R.string.ims_opt_cross_sim, current.crossSimAvailable);
        swShowApn = makeSwitch(featCard, R.string.ims_opt_show_apn, !current.hideImsApn);
        swShowRegStatus = makeSwitch(featCard, R.string.ims_opt_show_reg_status, current.showRegistrationStatus);
        swProvisioning = makeSwitch(featCard, R.string.ims_opt_override_provisioning, current.overrideProvisioning);
        featCard.addView(Ui.text(this, getString(R.string.ims_opt_override_provisioning_hint), 12, false));
        page.addView(featCard);

        // ePDG & IMS APN card
        page.addView(Ui.section(this, getString(R.string.ims_section_apn_epdg)));
        LinearLayout apnCard = Ui.card(this);
        apnCard.addView(Ui.text(this, getString(R.string.ims_epdg_label), 14, true));
        String autoFqdn = ImsProfile.defaultEpdgFqdn(sim.getMccString(), sim.getMncString());
        apnCard.addView(Ui.text(this, getString(R.string.ims_epdg_hint,
                autoFqdn.isEmpty() ? "epdg.epc.mncXXX.mccYYY.pub.3gppnetwork.org" : autoFqdn), 12, false));
        etEpdg = new EditText(this);
        etEpdg.setSingleLine(true);
        etEpdg.setTextColor(getColor(R.color.hecker_foreground));
        etEpdg.setHintTextColor(getColor(R.color.hecker_secondary));
        etEpdg.setHint(autoFqdn.isEmpty() ? "epdg.epc.mncXXX.mccYYY.pub.3gppnetwork.org" : autoFqdn);
        etEpdg.setText(current.epdgStaticAddress);
        apnCard.addView(etEpdg);

        apnCard.addView(Ui.text(this, getString(R.string.ims_apn_label), 14, true));
        etApn = new EditText(this);
        etApn.setSingleLine(true);
        etApn.setTextColor(getColor(R.color.hecker_foreground));
        etApn.setHintTextColor(getColor(R.color.hecker_secondary));
        etApn.setHint("ims");
        etApn.setText(current.apnName);
        apnCard.addView(etApn);

        apnCard.addView(Ui.text(this, getString(R.string.ims_apn_protocol), 14, false));
        spProto = makeProtocolSpinner(apnCard, current.apnProtocol);
        apnCard.addView(Ui.text(this, getString(R.string.ims_apn_roaming_protocol), 14, false));
        spRoamingProto = makeProtocolSpinner(apnCard, current.apnRoamingProtocol);
        page.addView(apnCard);

        // Apply actions card
        LinearLayout actionCard = Ui.card(this);
        feedbackText = Ui.text(this, getString(R.string.ims_apply_hint), 13, false);
        actionCard.addView(feedbackText);
        Button applyOne = Ui.button(this);
        applyOne.setText(getString(R.string.ims_apply_sim, sim.getSimSlotIndex() + 1));
        applyOne.setOnClickListener(v -> applyFromUi(false));
        Button applyAll = Ui.button(this);
        applyAll.setText(R.string.ims_apply_both);
        applyAll.setVisibility(activeSims.size() > 1 ? View.VISIBLE : View.GONE);
        applyAll.setOnClickListener(v -> applyFromUi(true));
        Button saveApnOnly = Ui.button(this);
        saveApnOnly.setText(R.string.ims_save_apn);
        saveApnOnly.setOnClickListener(v -> saveApnFromUi());
        Button reset = Ui.button(this);
        reset.setText(R.string.ims_reset_defaults);
        reset.setOnClickListener(v -> resetSim(sim));
        actionCard.addView(Ui.actions(this, applyOne, applyAll, saveApnOnly, reset));
        page.addView(actionCard);

        Ui.styleControls(this, page);
        highlightSelectedChips(page);
        updateLiveText(sim);
        attachImsListeners(sim);
        refreshAsyncDiagnostics(sim);
    }

    private void highlightSelectedChips(View view) {
        if (view instanceof Button && view.isSelected()) {
            Button b = (Button) view;
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.hecker_accent)));
            b.setTextColor(getColor(R.color.hecker_on_accent));
        } else if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                highlightSelectedChips(group.getChildAt(i));
            }
        }
    }

    private Switch makeSwitch(LinearLayout parent, int labelRes, boolean checked) {
        Switch sw = new Switch(this);
        sw.setText(labelRes);
        sw.setTextColor(getColor(R.color.hecker_foreground));
        sw.setChecked(checked);
        parent.addView(sw);
        return sw;
    }

    private Spinner makeProtocolSpinner(LinearLayout parent, String selected) {
        Spinner spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, PROTOCOLS));
        int idx = 0;
        for (int i = 0; i < PROTOCOLS.length; i++) {
            if (PROTOCOLS[i].equals(selected)) idx = i;
        }
        spinner.setSelection(idx);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {}
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        parent.addView(spinner);
        return spinner;
    }

    private void populateControls(ImsProfile profile) {
        swVolte.setChecked(profile.volteAvailable);
        swEnhanced4g.setChecked(profile.enhanced4gDefault);
        swVowifi.setChecked(profile.vowifiAvailable);
        swVowifiOn.setChecked(profile.vowifiDefaultEnabled);
        swVowifiRoaming.setChecked(profile.vowifiRoamingEnabled);
        swVowifiWifiOnly.setChecked(profile.vowifiWifiOnlySupported);
        spWfcMode.setSelection(ImsProfile.clampWfcMode(profile.vowifiMode));
        swVt.setChecked(profile.vtAvailable);
        swUt.setChecked(profile.utAvailable);
        swCrossSim.setChecked(profile.crossSimAvailable);
        swShowApn.setChecked(!profile.hideImsApn);
        swShowRegStatus.setChecked(profile.showRegistrationStatus);
        swProvisioning.setChecked(profile.overrideProvisioning);
        etEpdg.setText(profile.epdgStaticAddress);
        etApn.setText(profile.apnName);
        spProto.setSelection(protocolIndex(profile.apnProtocol));
        spRoamingProto.setSelection(protocolIndex(profile.apnRoamingProtocol));
    }

    private static int protocolIndex(String proto) {
        for (int i = 0; i < PROTOCOLS.length; i++) {
            if (PROTOCOLS[i].equals(proto)) return i;
        }
        return 0;
    }

    private ImsProfile readProfileFromUi() {
        String epdg = etEpdg.getText() == null ? "" : etEpdg.getText().toString().trim();
        if (!ImsProfile.isValidEpdgHost(epdg)) {
            setFeedback(getString(R.string.ims_invalid_epdg));
            return null;
        }
        String apn = etApn.getText() == null ? "ims" : etApn.getText().toString().trim();
        if (!ImsProfile.isValidApn(apn)) {
            setFeedback(getString(R.string.ims_invalid_apn));
            return null;
        }
        return new ImsProfile(
                true,
                swVolte.isChecked(),
                swEnhanced4g.isChecked(),
                swVowifi.isChecked(),
                swVowifiOn.isChecked(),
                swVowifiRoaming.isChecked(),
                swVowifiWifiOnly.isChecked(),
                spWfcMode.getSelectedItemPosition(),
                swVt.isChecked(),
                swUt.isChecked(),
                swCrossSim.isChecked(),
                !swShowApn.isChecked(),
                swShowRegStatus.isChecked(),
                swProvisioning.isChecked(),
                epdg,
                apn,
                PROTOCOLS[Math.max(0, Math.min(PROTOCOLS.length - 1, spProto.getSelectedItemPosition()))],
                PROTOCOLS[Math.max(0, Math.min(PROTOCOLS.length - 1, spRoamingProto.getSelectedItemPosition()))]);
    }

    private void applyFromUi(boolean allSims) {
        ImsProfile profile = readProfileFromUi();
        if (profile == null) return;
        List<SubscriptionInfo> targets = new ArrayList<>();
        if (allSims) targets.addAll(activeSims);
        else targets.add(activeSims.get(selectedIndex));
        setFeedback(getString(R.string.ims_applying));
        worker.execute(() -> {
            StringBuilder summary = new StringBuilder();
            for (SubscriptionInfo sim : targets) {
                String result = applyToSim(sim, profile, true);
                if (summary.length() > 0) summary.append('\n');
                summary.append("SIM ").append(sim.getSimSlotIndex() + 1).append(": ").append(result);
            }
            String message = summary.toString();
            main.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                setFeedback(message);
                Toast.makeText(this, R.string.ims_applied_toast, Toast.LENGTH_SHORT).show();
                if (!activeSims.isEmpty() && selectedIndex < activeSims.size()) {
                    refreshAsyncDiagnostics(activeSims.get(selectedIndex));
                }
            });
        });
    }

    private void saveApnFromUi() {
        ImsProfile profile = readProfileFromUi();
        if (profile == null) return;
        SubscriptionInfo sim = activeSims.get(selectedIndex);
        worker.execute(() -> {
            String result = upsertImsApn(sim, profile);
            main.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                setFeedback(result);
                refreshAsyncDiagnostics(sim);
            });
        });
    }

    private void resetSim(SubscriptionInfo sim) {
        worker.execute(() -> {
            String status;
            try {
                CarrierConfigManager ccm = getSystemService(CarrierConfigManager.class);
                if (ccm != null) {
                    ccm.overrideConfig(sim.getSubscriptionId(), null, true);
                }
                prefs.edit().remove(ImsProfile.plmnKey(sim.getSimSlotIndex(), simPlmn(sim))).apply();
                status = getString(R.string.ims_reset_done, sim.getSimSlotIndex() + 1);
            } catch (RuntimeException error) {
                status = getString(R.string.ims_apply_error, error.getMessage());
            }
            String message = status;
            main.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                renderPage();
                setFeedback(message);
            });
        });
    }

    private String applyToSim(SubscriptionInfo sim, ImsProfile profile, boolean includeApn) {
        int subId = sim.getSubscriptionId();
        List<String> notes = new ArrayList<>();
        try {
            CarrierConfigManager ccm = getSystemService(CarrierConfigManager.class);
            if (ccm == null) return getString(R.string.ims_apply_error, "CarrierConfigManager unavailable");
            PersistableBundle bundle = new PersistableBundle();
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_VOLTE_AVAILABLE_BOOL, profile.volteAvailable);
            bundle.putBoolean(CarrierConfigManager.KEY_ENHANCED_4G_LTE_ON_BY_DEFAULT_BOOL, profile.enhanced4gDefault);
            bundle.putBoolean(CarrierConfigManager.KEY_EDITABLE_ENHANCED_4G_LTE_BOOL, true);
            bundle.putBoolean(CarrierConfigManager.KEY_HIDE_ENHANCED_4G_LTE_BOOL, false);
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_WFC_IMS_AVAILABLE_BOOL, profile.vowifiAvailable);
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_DEFAULT_WFC_IMS_ENABLED_BOOL, profile.vowifiDefaultEnabled);
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_DEFAULT_WFC_IMS_ROAMING_ENABLED_BOOL, profile.vowifiRoamingEnabled);
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_WFC_SUPPORTS_WIFI_ONLY_BOOL, profile.vowifiWifiOnlySupported);
            bundle.putInt(CarrierConfigManager.KEY_CARRIER_DEFAULT_WFC_IMS_MODE_INT, profile.vowifiMode);
            bundle.putInt(CarrierConfigManager.KEY_CARRIER_DEFAULT_WFC_IMS_ROAMING_MODE_INT, profile.vowifiMode);
            bundle.putBoolean(CarrierConfigManager.KEY_EDITABLE_WFC_MODE_BOOL, true);
            bundle.putBoolean(CarrierConfigManager.KEY_EDITABLE_WFC_ROAMING_MODE_BOOL, true);
            bundle.putBoolean(CarrierConfigManager.KEY_USE_WFC_HOME_NETWORK_MODE_IN_ROAMING_NETWORK_BOOL, true);
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_VOLTE_OVERRIDE_WFC_PROVISIONING_BOOL, false);
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_VT_AVAILABLE_BOOL, profile.vtAvailable);
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_SUPPORTS_SS_OVER_UT_BOOL, profile.utAvailable);
            bundle.putBoolean(CarrierConfigManager.KEY_CARRIER_CROSS_SIM_IMS_AVAILABLE_BOOL, profile.crossSimAvailable);
            bundle.putBoolean(CarrierConfigManager.KEY_HIDE_IMS_APN_BOOL, profile.hideImsApn);
            bundle.putBoolean(CarrierConfigManager.KEY_SHOW_IMS_REGISTRATION_STATUS_BOOL, profile.showRegistrationStatus);
            if (!profile.epdgStaticAddress.isEmpty()) {
                bundle.putString(CarrierConfigManager.Iwlan.KEY_EPDG_STATIC_ADDRESS_STRING, profile.epdgStaticAddress);
                bundle.putIntArray(CarrierConfigManager.Iwlan.KEY_EPDG_ADDRESS_PRIORITY_INT_ARRAY, new int[] {
                        CarrierConfigManager.Iwlan.EPDG_ADDRESS_STATIC,
                        CarrierConfigManager.Iwlan.EPDG_ADDRESS_PLMN
                });
            }
            ccm.overrideConfig(subId, bundle, true);
            prefs.edit().putString(ImsProfile.plmnKey(sim.getSimSlotIndex(), simPlmn(sim)), profile.encode()).apply();
            notes.add("config OK");
        } catch (RuntimeException error) {
            return getString(R.string.ims_apply_error, error.getClass().getSimpleName() + ": " + error.getMessage());
        }

        try {
            ImsManager ims = getSystemService(ImsManager.class);
            if (ims != null) {
                ImsMmTelManager mmTel = ims.getImsMmTelManager(subId);
                mmTel.setAdvancedCallingSettingEnabled(profile.volteAvailable && profile.enhanced4gDefault);
                mmTel.setVoWiFiSettingEnabled(profile.vowifiAvailable && profile.vowifiDefaultEnabled);
                mmTel.setVoWiFiModeSetting(profile.vowifiMode);
                mmTel.setVoWiFiRoamingSettingEnabled(profile.vowifiRoamingEnabled);
                mmTel.setVoWiFiRoamingModeSetting(profile.vowifiMode);
                mmTel.setVtSettingEnabled(profile.vtAvailable);
                try {
                    mmTel.setCrossSimCallingEnabled(profile.crossSimAvailable);
                } catch (ImsException | RuntimeException ignored) { }
                notes.add("IMS toggles OK");
            }
        } catch (RuntimeException error) {
            notes.add("IMS toggle skipped (" + error.getClass().getSimpleName() + ")");
        }

        if (profile.overrideProvisioning) {
            try {
                ProvisioningManager prov = ProvisioningManager.createForSubscriptionId(subId);
                prov.setProvisioningIntValue(ProvisioningManager.KEY_VOLTE_PROVISIONING_STATUS,
                        profile.volteAvailable ? ProvisioningManager.PROVISIONING_VALUE_ENABLED
                                : ProvisioningManager.PROVISIONING_VALUE_DISABLED);
                prov.setProvisioningIntValue(ProvisioningManager.KEY_VT_PROVISIONING_STATUS,
                        profile.vtAvailable ? ProvisioningManager.PROVISIONING_VALUE_ENABLED
                                : ProvisioningManager.PROVISIONING_VALUE_DISABLED);
                prov.setProvisioningIntValue(ProvisioningManager.KEY_VOICE_OVER_WIFI_ENABLED_OVERRIDE,
                        profile.vowifiAvailable ? ProvisioningManager.PROVISIONING_VALUE_ENABLED
                                : ProvisioningManager.PROVISIONING_VALUE_DISABLED);
                prov.setProvisioningIntValue(ProvisioningManager.KEY_VOICE_OVER_WIFI_MODE_OVERRIDE,
                        profile.vowifiMode);
                prov.setProvisioningStatusForCapability(MmTelCapabilities.CAPABILITY_TYPE_VOICE,
                        ImsRegistrationImplBase.REGISTRATION_TECH_LTE, profile.volteAvailable);
                prov.setProvisioningStatusForCapability(MmTelCapabilities.CAPABILITY_TYPE_VOICE,
                        ImsRegistrationImplBase.REGISTRATION_TECH_IWLAN, profile.vowifiAvailable);
                prov.setProvisioningStatusForCapability(MmTelCapabilities.CAPABILITY_TYPE_VIDEO,
                        ImsRegistrationImplBase.REGISTRATION_TECH_LTE, profile.vtAvailable);
                prov.setProvisioningStatusForCapability(MmTelCapabilities.CAPABILITY_TYPE_UT,
                        ImsRegistrationImplBase.REGISTRATION_TECH_LTE, profile.utAvailable);
                notes.add("provisioning override OK");
            } catch (RuntimeException error) {
                notes.add("provisioning skipped (" + error.getClass().getSimpleName() + ")");
            }
        }

        if (includeApn) {
            notes.add(upsertImsApn(sim, profile));
        }
        return String.join(" · ", notes);
    }

    private String upsertImsApn(SubscriptionInfo sim, ImsProfile profile) {
        String mcc = sim.getMccString();
        String mnc = sim.getMncString();
        String numeric = simPlmn(sim);
        if (mcc == null || mnc == null || numeric.isEmpty()) {
            return getString(R.string.ims_apn_no_plmn);
        }
        long mask = TelephonyManager.NETWORK_TYPE_BITMASK_LTE
                | TelephonyManager.NETWORK_TYPE_BITMASK_IWLAN
                | TelephonyManager.NETWORK_TYPE_BITMASK_NR;
        ContentValues values = new ContentValues();
        values.put(Telephony.Carriers.NAME, simDisplayName(sim) + " IMS");
        values.put(Telephony.Carriers.APN, profile.apnName);
        values.put(Telephony.Carriers.TYPE, "ims");
        values.put(Telephony.Carriers.NUMERIC, numeric);
        values.put(Telephony.Carriers.MCC, mcc);
        values.put(Telephony.Carriers.MNC, mnc);
        values.put(Telephony.Carriers.PROTOCOL, profile.apnProtocol);
        values.put(Telephony.Carriers.ROAMING_PROTOCOL, profile.apnRoamingProtocol);
        values.put(Telephony.Carriers.NETWORK_TYPE_BITMASK, mask);
        values.put(Telephony.Carriers.CARRIER_ENABLED, 1);
        values.put(Telephony.Carriers.USER_VISIBLE, 1);
        values.put(Telephony.Carriers.USER_EDITABLE, 1);
        values.put(Telephony.Carriers.SUBSCRIPTION_ID, sim.getSubscriptionId());
        try {
            String existingId = findImsApnId(numeric, sim.getSubscriptionId());
            if (existingId != null) {
                Uri row = Uri.withAppendedPath(Telephony.Carriers.CONTENT_URI, existingId);
                getContentResolver().update(row, values, null, null);
                return getString(R.string.ims_apn_updated, profile.apnName, profile.apnProtocol);
            }
            Uri inserted = getContentResolver().insert(Telephony.Carriers.CONTENT_URI, values);
            return inserted != null
                    ? getString(R.string.ims_apn_created, profile.apnName, profile.apnProtocol)
                    : getString(R.string.ims_apn_error, "insert returned null");
        } catch (RuntimeException error) {
            return getString(R.string.ims_apn_error, error.getClass().getSimpleName());
        }
    }

    private String findImsApnId(String numeric, int subId) {
        String[] proj = { Telephony.Carriers._ID };
        try (Cursor c = getContentResolver().query(
                Telephony.Carriers.CONTENT_URI, proj,
                Telephony.Carriers.NUMERIC + "=? AND " + Telephony.Carriers.TYPE + "='ims' AND "
                        + Telephony.Carriers.SUBSCRIPTION_ID + "=?",
                new String[] { numeric, String.valueOf(subId) }, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (RuntimeException ignored) { }
        try (Cursor c = getContentResolver().query(
                Telephony.Carriers.CONTENT_URI, proj,
                Telephony.Carriers.NUMERIC + "=? AND " + Telephony.Carriers.TYPE + "='ims'",
                new String[] { numeric }, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (RuntimeException ignored) { }
        return null;
    }

    private void attachImsListeners(SubscriptionInfo sim) {
        detachImsListeners();
        try {
            ImsManager ims = getSystemService(ImsManager.class);
            if (ims == null) return;
            ImsMmTelManager mmTel = ims.getImsMmTelManager(sim.getSubscriptionId());
            RegistrationManager.RegistrationCallback reg = new RegistrationManager.RegistrationCallback() {
                @Override public void onRegistered(ImsRegistrationAttributes attrs) {
                    registered = true;
                    registering = false;
                    regTech = attrs.getRegistrationTechnology();
                    updateLiveText(sim);
                }
                @Override public void onRegistering(ImsRegistrationAttributes attrs) {
                    registered = false;
                    registering = true;
                    regTech = attrs.getRegistrationTechnology();
                    updateLiveText(sim);
                }
                @Override public void onUnregistered(ImsReasonInfo info) {
                    registered = false;
                    registering = false;
                    regTech = ImsRegistrationImplBase.REGISTRATION_TECH_NONE;
                    updateLiveText(sim);
                }
            };
            ImsMmTelManager.CapabilityCallback cap = new ImsMmTelManager.CapabilityCallback() {
                @Override public void onCapabilitiesStatusChanged(MmTelCapabilities caps) {
                    capVoice = caps.isCapable(MmTelCapabilities.CAPABILITY_TYPE_VOICE);
                    capVideo = caps.isCapable(MmTelCapabilities.CAPABILITY_TYPE_VIDEO);
                    capUt = caps.isCapable(MmTelCapabilities.CAPABILITY_TYPE_UT);
                    capSms = caps.isCapable(MmTelCapabilities.CAPABILITY_TYPE_SMS);
                    updateLiveText(sim);
                }
            };
            mmTel.registerImsRegistrationCallback(mainExecutor, reg);
            mmTel.registerMmTelCapabilityCallback(mainExecutor, cap);
            boundManager = mmTel;
            regCallback = reg;
            capCallback = cap;
        } catch (ImsException | RuntimeException error) {
            if (liveRegText != null) {
                liveRegText.setText(getString(R.string.ims_reg_unavailable));
            }
        }
    }

    private void detachImsListeners() {
        registered = false;
        registering = false;
        regTech = ImsRegistrationImplBase.REGISTRATION_TECH_NONE;
        capVoice = capVideo = capUt = capSms = false;
        if (boundManager != null && regCallback != null) {
            try { boundManager.unregisterImsRegistrationCallback(regCallback); } catch (RuntimeException ignored) { }
        }
        if (boundManager != null && capCallback != null) {
            try { boundManager.unregisterMmTelCapabilityCallback(capCallback); } catch (RuntimeException ignored) { }
        }
        boundManager = null;
        regCallback = null;
        capCallback = null;
    }

    private void refreshAsyncDiagnostics(SubscriptionInfo sim) {
        worker.execute(() -> {
            int subId = sim.getSubscriptionId();
            String provLine;
            try {
                ProvisioningManager prov = ProvisioningManager.createForSubscriptionId(subId);
                boolean pVolte = prov.getProvisioningStatusForCapability(
                        MmTelCapabilities.CAPABILITY_TYPE_VOICE, ImsRegistrationImplBase.REGISTRATION_TECH_LTE);
                boolean pWfc = prov.getProvisioningStatusForCapability(
                        MmTelCapabilities.CAPABILITY_TYPE_VOICE, ImsRegistrationImplBase.REGISTRATION_TECH_IWLAN);
                boolean pUt = prov.getProvisioningStatusForCapability(
                        MmTelCapabilities.CAPABILITY_TYPE_UT, ImsRegistrationImplBase.REGISTRATION_TECH_LTE);
                provLine = getString(R.string.ims_prov_status,
                        yn(pVolte), yn(pWfc), yn(pUt));
            } catch (RuntimeException error) {
                provLine = getString(R.string.ims_prov_unavailable);
            }

            String apnLine = getString(R.string.ims_apn_missing);
            String numeric = simPlmn(sim);
            if (!numeric.isEmpty()) {
                try (Cursor c = getContentResolver().query(
                        Telephony.Carriers.CONTENT_URI,
                        new String[] { Telephony.Carriers.APN, Telephony.Carriers.PROTOCOL,
                                Telephony.Carriers.ROAMING_PROTOCOL },
                        Telephony.Carriers.NUMERIC + "=? AND " + Telephony.Carriers.TYPE + " LIKE '%ims%'",
                        new String[] { numeric }, null)) {
                    if (c != null && c.moveToFirst()) {
                        apnLine = getString(R.string.ims_apn_present, c.getString(0),
                                c.getString(1) == null ? "—" : c.getString(1),
                                c.getString(2) == null ? "—" : c.getString(2));
                    }
                } catch (RuntimeException error) {
                    apnLine = getString(R.string.ims_apn_error, error.getClass().getSimpleName());
                }
            }
            String finalProv = provLine;
            String finalApn = apnLine;
            main.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (liveProvText != null) liveProvText.setText(finalProv);
                if (liveApnText != null) liveApnText.setText(finalApn);
            });
        });
    }

    private void updateLiveText(SubscriptionInfo sim) {
        if (liveRegText == null || liveCapText == null) return;
        String tech;
        if (regTech == ImsRegistrationImplBase.REGISTRATION_TECH_LTE) tech = "LTE";
        else if (regTech == ImsRegistrationImplBase.REGISTRATION_TECH_IWLAN) tech = "IWLAN (Wi-Fi)";
        else if (regTech == ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM) tech = "Cross-SIM";
        else if (regTech == ImsRegistrationImplBase.REGISTRATION_TECH_NR) tech = "NR";
        else tech = "—";
        String state = registered
                ? getString(R.string.ims_reg_yes, tech)
                : registering ? getString(R.string.ims_reg_ing, tech)
                : getString(R.string.ims_reg_no);
        liveRegText.setText(state);
        liveCapText.setText(getString(R.string.ims_cap_status,
                yn(capVoice), yn(capVideo), yn(capUt), yn(capSms)));
    }

    private String yn(boolean value) { return value ? "ON" : "OFF"; }

    private void setFeedback(String message) {
        if (feedbackText != null) feedbackText.setText(message);
    }

    private ImsProfile loadProfile(SubscriptionInfo sim) {
        String key = ImsProfile.plmnKey(sim.getSimSlotIndex(), simPlmn(sim));
        String encoded = prefs.getString(key, null);
        return encoded == null ? ImsProfile.carrierDefault() : ImsProfile.decode(encoded);
    }

    private static String simPlmn(SubscriptionInfo sim) {
        String mcc = sim.getMccString();
        String mnc = sim.getMncString();
        if (mcc == null || mnc == null) return "";
        return mcc + mnc;
    }

    private static String simDisplayName(SubscriptionInfo sim) {
        CharSequence name = sim.getCarrierName();
        if (name != null && name.length() > 0) return name.toString();
        CharSequence disp = sim.getDisplayName();
        return disp != null && disp.length() > 0 ? disp.toString() : "SIM";
    }

    private void openPhoneInfo() {
        try {
            startActivity(new Intent().setClassName("com.android.phone", "com.android.phone.settings.RadioInfo"));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            openSimSettings();
        }
    }

    private void openSimSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, R.string.native_page_unavailable, Toast.LENGTH_LONG).show();
        }
    }
}
