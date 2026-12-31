// SPDX-License-Identifier: Apache-2.0
package org.hecker.suite;

public final class ImsProfileTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void eq(Object actual, Object expected, String message) {
        if (!expected.equals(actual)) {
            throw new AssertionError(message + ": expected=" + expected + " actual=" + actual);
        }
    }

    public static void main(String[] args) {
        // Default profile is disabled (carrier/build defaults untouched).
        ImsProfile def = ImsProfile.carrierDefault();
        check(!def.enabled, "Carrier default should be disabled");
        check(!def.overrideProvisioning, "Provisioning override must be opt-in");
        eq(def.apnName, "ims", "Default IMS APN");
        eq(def.apnProtocol, ImsProfile.PROTO_IPV4V6, "Default protocol");

        // Round-trip encode/decode preserves every field.
        ImsProfile custom = new ImsProfile(
                true, true, false, true, true, true, false,
                ImsProfile.WFC_MODE_CELLULAR_PREFERRED,
                false, true, true, true, false, true,
                "epdg.example.com", "ims_custom", "ipv4", "IPV6");
        ImsProfile decoded = ImsProfile.decode(custom.encode());
        check(decoded.enabled, "enabled");
        check(decoded.volteAvailable, "volte");
        check(!decoded.enhanced4gDefault, "e4g");
        check(decoded.vowifiAvailable, "wfc");
        check(decoded.vowifiDefaultEnabled, "wfcon");
        check(decoded.vowifiRoamingEnabled, "wfcr");
        check(!decoded.vowifiWifiOnlySupported, "wfco");
        eq(decoded.vowifiMode, ImsProfile.WFC_MODE_CELLULAR_PREFERRED, "wfcm");
        check(!decoded.vtAvailable, "vt");
        check(decoded.utAvailable, "ut");
        check(decoded.crossSimAvailable, "xsim");
        check(decoded.hideImsApn, "hideapn");
        check(!decoded.showRegistrationStatus, "regst");
        check(decoded.overrideProvisioning, "prov");
        eq(decoded.epdgStaticAddress, "epdg.example.com", "epdg");
        eq(decoded.apnName, "ims_custom", "apn");
        eq(decoded.apnProtocol, ImsProfile.PROTO_IP, "proto normalized");
        eq(decoded.apnRoamingProtocol, ImsProfile.PROTO_IPV6, "rproto normalized");

        // Validation rejects unsafe/malformed hostnames and APNs.
        check(!ImsProfile.isValidApn(""), "Empty APN invalid");
        check(!ImsProfile.isValidApn("ims;bad"), "Semicolon APN invalid");
        check(ImsProfile.isValidApn("ims.mnc004.mcc410"), "Dotted APN valid");
        check(ImsProfile.isValidEpdgHost(""), "Blank ePDG valid (auto DNS)");
        check(ImsProfile.isValidEpdgHost("epdg.epc.mnc004.mcc410.pub.3gppnetwork.org"), "3GPP FQDN valid");
        check(ImsProfile.isValidEpdgHost("2001:db8::1"), "IPv6 ePDG valid");
        check(!ImsProfile.isValidEpdgHost("bad host;rm -rf /"), "Malformed ePDG rejected");

        // Decoding malformed strings fails safely back to defaults.
        ImsProfile broken = ImsProfile.decode("en=1;epdg=bad host;apn=bad/apn;wfcm=99;proto=bogus");
        check(broken.enabled, "Valid token still parsed");
        eq(broken.epdgStaticAddress, "", "Invalid ePDG sanitized");
        eq(broken.apnName, "ims", "Invalid APN sanitized");
        eq(broken.vowifiMode, ImsProfile.WFC_MODE_WIFI_PREFERRED, "Out-of-range mode clamped");
        eq(broken.apnProtocol, ImsProfile.PROTO_IPV4V6, "Invalid protocol defaulted");

        // 3GPP ePDG FQDN helper pads 2-digit MNCs.
        eq(ImsProfile.defaultEpdgFqdn("410", "04"),
                "epdg.epc.mnc004.mcc410.pub.3gppnetwork.org", "2-digit MNC padded");
        eq(ImsProfile.defaultEpdgFqdn("310", "260"),
                "epdg.epc.mnc260.mcc310.pub.3gppnetwork.org", "3-digit MNC kept");
        eq(ImsProfile.defaultEpdgFqdn("41", "04"), "", "Invalid MCC empty");

        // Presets work for Pakistan and foreign countries alike.
        eq(ImsProfile.recommendedForPlmn("41001").id, "pk_41001", "Jazz preset");
        eq(ImsProfile.recommendedForPlmn("41001").profile.apnProtocol, ImsProfile.PROTO_IP, "Jazz IPv4");
        eq(ImsProfile.recommendedForPlmn("41004").profile.apnProtocol, ImsProfile.PROTO_IPV4V6, "Zong IPv4v6");
        eq(ImsProfile.recommendedForPlmn("23415").id, "universal_v4v6", "Foreign SIM gets universal preset");
        eq(ImsProfile.recommendedForPlmn(null).id, "universal_v4v6", "Missing PLMN gets universal preset");
        eq(ImsProfile.plmnKey(1, "41006"), "slot1_41006", "Slot+PLMN key");
        eq(ImsProfile.plmnKey(0, "bad"), "slot0_unknown", "Sanitized PLMN key");

        System.out.println("IMS profile validation, encoding, presets and ePDG helpers: PASS");
    }
}
