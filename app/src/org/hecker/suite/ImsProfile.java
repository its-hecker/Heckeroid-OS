// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure-Java per-SIM IMS override model and global/regional presets.
 * Zero Android framework imports so policy, validation, and serialization are host-tested.
 */
public final class ImsProfile {
    public static final int WFC_MODE_WIFI_ONLY = 0;
    public static final int WFC_MODE_CELLULAR_PREFERRED = 1;
    public static final int WFC_MODE_WIFI_PREFERRED = 2;

    public static final String PROTO_IP = "IP";
    public static final String PROTO_IPV6 = "IPV6";
    public static final String PROTO_IPV4V6 = "IPV4V6";

    private static final Pattern APN_PATTERN = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern HOST_PATTERN = Pattern.compile(
            "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*");
    private static final Pattern IPV6_PATTERN = Pattern.compile("[0-9A-Fa-f:]{2,45}");
    private static final Pattern DIGITS_PATTERN = Pattern.compile("[0-9]+");

    public static final class Preset {
        public final String id;
        public final String label;
        public final String plmnPrefix; // empty for global presets
        public final ImsProfile profile;

        Preset(String id, String label, String plmnPrefix, ImsProfile profile) {
            this.id = id;
            this.label = label;
            this.plmnPrefix = plmnPrefix;
            this.profile = profile;
        }
    }

    public final boolean enabled;
    public final boolean volteAvailable;
    public final boolean enhanced4gDefault;
    public final boolean vowifiAvailable;
    public final boolean vowifiDefaultEnabled;
    public final boolean vowifiRoamingEnabled;
    public final boolean vowifiWifiOnlySupported;
    public final int vowifiMode;
    public final boolean vtAvailable;
    public final boolean utAvailable;
    public final boolean crossSimAvailable;
    public final boolean hideImsApn;
    public final boolean showRegistrationStatus;
    public final boolean overrideProvisioning;
    public final String epdgStaticAddress;
    public final String apnName;
    public final String apnProtocol;
    public final String apnRoamingProtocol;

    public ImsProfile(
            boolean enabled,
            boolean volteAvailable,
            boolean enhanced4gDefault,
            boolean vowifiAvailable,
            boolean vowifiDefaultEnabled,
            boolean vowifiRoamingEnabled,
            boolean vowifiWifiOnlySupported,
            int vowifiMode,
            boolean vtAvailable,
            boolean utAvailable,
            boolean crossSimAvailable,
            boolean hideImsApn,
            boolean showRegistrationStatus,
            boolean overrideProvisioning,
            String epdgStaticAddress,
            String apnName,
            String apnProtocol,
            String apnRoamingProtocol) {
        this.enabled = enabled;
        this.volteAvailable = volteAvailable;
        this.enhanced4gDefault = enhanced4gDefault;
        this.vowifiAvailable = vowifiAvailable;
        this.vowifiDefaultEnabled = vowifiDefaultEnabled;
        this.vowifiRoamingEnabled = vowifiRoamingEnabled;
        this.vowifiWifiOnlySupported = vowifiWifiOnlySupported;
        this.vowifiMode = clampWfcMode(vowifiMode);
        this.vtAvailable = vtAvailable;
        this.utAvailable = utAvailable;
        this.crossSimAvailable = crossSimAvailable;
        this.hideImsApn = hideImsApn;
        this.showRegistrationStatus = showRegistrationStatus;
        this.overrideProvisioning = overrideProvisioning;
        String epdg = epdgStaticAddress == null ? "" : epdgStaticAddress.trim();
        this.epdgStaticAddress = isValidEpdgHost(epdg) ? epdg : "";
        String apn = apnName == null ? "ims" : apnName.trim();
        this.apnName = isValidApn(apn) ? apn : "ims";
        this.apnProtocol = normalizeProtocol(apnProtocol);
        this.apnRoamingProtocol = normalizeProtocol(apnRoamingProtocol);
    }

    public static ImsProfile carrierDefault() {
        return new ImsProfile(
                false, true, true, true, true, false, true, WFC_MODE_WIFI_PREFERRED,
                true, true, true, false, true, false, "", "ims", PROTO_IPV4V6, PROTO_IPV4V6);
    }

    public static ImsProfile universal(String protocol) {
        String p = normalizeProtocol(protocol);
        return new ImsProfile(
                true, true, true, true, true, true, true, WFC_MODE_WIFI_PREFERRED,
                true, true, true, false, true, false, "", "ims", p, p);
    }

    public static ImsProfile forPakistan(String plmn) {
        String protocol = ("41001".equals(plmn) || "41007".equals(plmn)) ? PROTO_IP : PROTO_IPV4V6;
        return new ImsProfile(
                true, true, true, true, true, false, true, WFC_MODE_WIFI_PREFERRED,
                true, true, true, false, true, false, "", "ims", protocol, protocol);
    }

    public static final Preset[] PRESETS = new Preset[] {
            new Preset("universal_v4v6", "Universal (IPv4/IPv6)", "", universal(PROTO_IPV4V6)),
            new Preset("universal_v4", "Universal (IPv4)", "", universal(PROTO_IP)),
            new Preset("universal_v6", "Universal (IPv6)", "", universal(PROTO_IPV6)),
            new Preset("pk_41001", "Pakistan · Jazz (41001)", "41001", forPakistan("41001")),
            new Preset("pk_41007", "Pakistan · Jazz/Warid (41007)", "41007", forPakistan("41007")),
            new Preset("pk_41003", "Pakistan · Ufone (41003)", "41003", forPakistan("41003")),
            new Preset("pk_41004", "Pakistan · Zong (41004)", "41004", forPakistan("41004")),
            new Preset("pk_41006", "Pakistan · Telenor (41006)", "41006", forPakistan("41006")),
    };

    public static Preset recommendedForPlmn(String plmn) {
        if (plmn != null && !plmn.isEmpty()) {
            for (Preset preset : PRESETS) {
                if (!preset.plmnPrefix.isEmpty() && plmn.equals(preset.plmnPrefix)) {
                    return preset;
                }
            }
        }
        return PRESETS[0]; // Universal IPv4/IPv6 works as default for any country.
    }

    public static int clampWfcMode(int mode) {
        if (mode == WFC_MODE_WIFI_ONLY || mode == WFC_MODE_CELLULAR_PREFERRED) {
            return mode;
        }
        return WFC_MODE_WIFI_PREFERRED;
    }

    public static String normalizeProtocol(String value) {
        if (value == null) return PROTO_IPV4V6;
        String upper = value.trim().toUpperCase(Locale.ROOT);
        if (PROTO_IP.equals(upper) || "IPV4".equals(upper)) return PROTO_IP;
        if (PROTO_IPV6.equals(upper)) return PROTO_IPV6;
        return PROTO_IPV4V6;
    }

    public static boolean isValidApn(String apn) {
        return apn != null && APN_PATTERN.matcher(apn.trim()).matches();
    }

    public static boolean isValidEpdgHost(String host) {
        if (host == null) return true;
        String trimmed = host.trim();
        if (trimmed.isEmpty()) return true;
        if (trimmed.length() > 253) return false;
        if (trimmed.contains(":")) {
            return IPV6_PATTERN.matcher(trimmed).matches();
        }
        return HOST_PATTERN.matcher(trimmed).matches();
    }

    /** Standard 3GPP ePDG FQDN: epdg.epc.mncXXX.mccYYY.pub.3gppnetwork.org. */
    public static String defaultEpdgFqdn(String mcc, String mnc) {
        if (mcc == null || mnc == null) return "";
        String c = mcc.trim();
        String n = mnc.trim();
        if (c.length() != 3 || !DIGITS_PATTERN.matcher(c).matches()) return "";
        if (n.length() < 2 || n.length() > 3 || !DIGITS_PATTERN.matcher(n).matches()) return "";
        if (n.length() == 2) n = "0" + n;
        return "epdg.epc.mnc" + n + ".mcc" + c + ".pub.3gppnetwork.org";
    }

    public static String plmnKey(int slotIndex, String plmn) {
        String safePlmn = (plmn != null && DIGITS_PATTERN.matcher(plmn).matches()) ? plmn : "unknown";
        return "slot" + Math.max(0, slotIndex) + "_" + safePlmn;
    }

    /** Compact key=value serialization (newline-free, safe for Settings.Secure or SharedPreferences). */
    public String encode() {
        return "v=1"
                + ";en=" + b(enabled)
                + ";volte=" + b(volteAvailable)
                + ";e4g=" + b(enhanced4gDefault)
                + ";wfc=" + b(vowifiAvailable)
                + ";wfcon=" + b(vowifiDefaultEnabled)
                + ";wfcr=" + b(vowifiRoamingEnabled)
                + ";wfco=" + b(vowifiWifiOnlySupported)
                + ";wfcm=" + vowifiMode
                + ";vt=" + b(vtAvailable)
                + ";ut=" + b(utAvailable)
                + ";xsim=" + b(crossSimAvailable)
                + ";hideapn=" + b(hideImsApn)
                + ";regst=" + b(showRegistrationStatus)
                + ";prov=" + b(overrideProvisioning)
                + ";epdg=" + epdgStaticAddress
                + ";apn=" + apnName
                + ";proto=" + apnProtocol
                + ";rproto=" + apnRoamingProtocol;
    }

    public static ImsProfile decode(String encoded) {
        if (encoded == null || encoded.isEmpty()) return carrierDefault();
        ImsProfile base = carrierDefault();
        boolean en = base.enabled, volte = base.volteAvailable, e4g = base.enhanced4gDefault;
        boolean wfc = base.vowifiAvailable, wfcon = base.vowifiDefaultEnabled;
        boolean wfcr = base.vowifiRoamingEnabled, wfco = base.vowifiWifiOnlySupported;
        int wfcm = base.vowifiMode;
        boolean vt = base.vtAvailable, ut = base.utAvailable, xsim = base.crossSimAvailable;
        boolean hideApn = base.hideImsApn, regst = base.showRegistrationStatus;
        boolean prov = base.overrideProvisioning;
        String epdg = base.epdgStaticAddress, apn = base.apnName;
        String proto = base.apnProtocol, rproto = base.apnRoamingProtocol;
        for (String pair : encoded.split(";")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String k = pair.substring(0, eq);
            String v = pair.substring(eq + 1);
            switch (k) {
                case "en": en = parseBool(v, en); break;
                case "volte": volte = parseBool(v, volte); break;
                case "e4g": e4g = parseBool(v, e4g); break;
                case "wfc": wfc = parseBool(v, wfc); break;
                case "wfcon": wfcon = parseBool(v, wfcon); break;
                case "wfcr": wfcr = parseBool(v, wfcr); break;
                case "wfco": wfco = parseBool(v, wfco); break;
                case "wfcm": wfcm = parseInt(v, wfcm); break;
                case "vt": vt = parseBool(v, vt); break;
                case "ut": ut = parseBool(v, ut); break;
                case "xsim": xsim = parseBool(v, xsim); break;
                case "hideapn": hideApn = parseBool(v, hideApn); break;
                case "regst": regst = parseBool(v, regst); break;
                case "prov": prov = parseBool(v, prov); break;
                case "epdg": epdg = isValidEpdgHost(v) ? v.trim() : ""; break;
                case "apn": apn = isValidApn(v) ? v.trim() : "ims"; break;
                case "proto": proto = normalizeProtocol(v); break;
                case "rproto": rproto = normalizeProtocol(v); break;
                default: break;
            }
        }
        return new ImsProfile(en, volte, e4g, wfc, wfcon, wfcr, wfco, wfcm,
                vt, ut, xsim, hideApn, regst, prov, epdg, apn, proto, rproto);
    }

    private static String b(boolean value) { return value ? "1" : "0"; }
    private static boolean parseBool(String value, boolean fallback) {
        if ("1".equals(value) || "true".equalsIgnoreCase(value)) return true;
        if ("0".equals(value) || "false".equalsIgnoreCase(value)) return false;
        return fallback;
    }
    private static int parseInt(String value, int fallback) {
        try { return Integer.parseInt(value); } catch (NumberFormatException ignored) { return fallback; }
    }
}
