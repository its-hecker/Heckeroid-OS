// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.hecker;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure-Java event model, OTP extractor, call classifier, and 2-stage pill queue for Motion Island. */
final class MotionIslandEvents {
    static final int STAGE_HIDDEN = 0, STAGE_COMPACT = 1, STAGE_EXPANDED = 2;
    static final int TYPE_NONE = 0, TYPE_MEDIA = 1, TYPE_RECENT = 2, TYPE_STEPS = 3,
            TYPE_WEATHER = 4, TYPE_NOTIFICATION = 5, TYPE_OTP = 6, TYPE_CALL = 7;

    static final int MAX_TEXT = 240;
    static final int MAX_REPLY = 500;
    static final int MAX_RECENTS = 5;
    static final long NOTIFICATION_DURATION_MS = 8000L;
    static final long OTP_DURATION_MS = 25000L;
    static final long WEATHER_DURATION_MS = 10000L;
    static final long STEPS_DURATION_MS = 10000L;
    static final long RECENT_DURATION_MS = 12000L;

    static final String TELEGRAM_CALL_RECEIVER = "org.telegram.messenger.voip.VoIPActionsReceiver";
    static final String WHATSAPP_PKG = "com.whatsapp";
    static final String WHATSAPP_BIZ_PKG = "com.whatsapp.w4b";

    // Ported from Lunaris-AOSP NotificationOtpExtractor.kt (Apache-2.0).
    private static final Pattern OTP_CONTEXT = Pattern.compile(
            "\\b(?:otp|one[- ]?time|passcode|verification|verify|verifying|confirm(?:ation)?|"
                    + "security\\s+code|auth(?:entication)?|login\\s+code|sign[- ]?in|2fa|two[- ]?factor|"
                    + "mfa|pin\\s+code|access\\s+code|reset\\s+code|activation\\s+code|validation\\s+code|"
                    + "secret\\s+code|temp(?:orary)?\\s+(?:code|password)|code|pin|token)\\b"
                    + "|验证码|認証コード|인증번호|c[óo]digo|codice|код",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern KEYWORD_BEFORE_CODE = Pattern.compile(
            "(?:otp|code|pin|passcode|token|password|verification|verify|c[óo]digo|codice|код|验证码|認証コード|인증번호)"
                    + "\\s*(?:is|[:=\\-–—]|for\\b[^0-9]{0,20})?\\s*(?:[A-Z]-)?(\\d{3}[\\s\\-]\\d{3}|\\d{4,8})\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern CODE_BEFORE_KEYWORD = Pattern.compile(
            "\\b(?:[A-Z]-)?(\\d{3}[\\s\\-]\\d{3}|\\d{4,8})\\b\\s+(?:is\\s+your|is\\s+the|verification|"
                    + "otp|security|login|sign[- ]?in|passcode|code|pin)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern PREFIXED_CODE = Pattern.compile("\\b[A-Z]-(\\d{4,8})\\b");
    private static final Pattern GROUPED_CODE = Pattern.compile("(?<![\\d+\\-])(\\d{3}[\\s\\-]\\d{3})(?![\\d\\-])");
    private static final Pattern STANDALONE_CODE = Pattern.compile("(?<![\\d$€£₹¥#@+.:/\\-])(\\d{4,8})(?![\\d.,:/%])");
    private static final Pattern DATE_OR_YEAR_PREFIX = Pattern.compile(
            "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|in|since|year|©|\\(c\\))\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern COPY_OTP_LABEL = Pattern.compile(
            "\\bcopy\\b.*(?:\\botp\\b|\\bcode\\b|\\bpin\\b|\\d{4,8})",
            Pattern.CASE_INSENSITIVE);

    static final int CALL_ROLE_NONE = 0, CALL_ROLE_ANSWER = 1, CALL_ROLE_DECLINE = 2, CALL_ROLE_HANG_UP = 3;

    static final class RecentEntry {
        final String packageName;
        final String label;
        RecentEntry(String packageName, String label) {
            this.packageName = clamp(packageName, 160);
            this.label = clamp(label, 48);
        }
    }

    static final class PillEvent {
        final int type;
        final String key;
        final String packageName;
        final String title;
        final String text;
        final String otpCode;
        final boolean incomingCall;
        final boolean ongoingCall;
        final boolean hasReply;
        final int callSource; // 0 = standard CallStyle, 1 = Telegram, 2 = WhatsApp
        final long postedAt;
        final long expiresAt; // 0 = sticky until cleared (active call)

        PillEvent(int type, String key, String packageName, String title, String text,
                String otpCode, boolean incomingCall, boolean ongoingCall, boolean hasReply,
                int callSource, long postedAt, long expiresAt) {
            this.type = type;
            this.key = key == null ? "" : key;
            this.packageName = packageName == null ? "" : packageName;
            this.title = clamp(title, 80);
            this.text = clamp(text, MAX_TEXT);
            this.otpCode = otpCode;
            this.incomingCall = incomingCall;
            this.ongoingCall = ongoingCall;
            this.hasReply = hasReply;
            this.callSource = callSource;
            this.postedAt = postedAt;
            this.expiresAt = expiresAt;
        }

        boolean expired(long now) {
            return expiresAt > 0 && now >= expiresAt;
        }

        int priority() {
            return type;
        }
    }

    static final int CALL_SRC_STANDARD = 0, CALL_SRC_TELEGRAM = 1, CALL_SRC_WHATSAPP = 2;

    private final Map<String, PillEvent> events = new LinkedHashMap<>();
    private final List<RecentEntry> recents = new ArrayList<>();
    private int stage = STAGE_HIDDEN;
    private String focusedKey;

    static String extractOtp(String title, String text) {
        String a = title == null ? "" : title.trim();
        String b = text == null ? "" : text.trim();
        String combined = a.isEmpty() ? b : b.isEmpty() ? a : a + "\n" + b;
        if (combined.isEmpty() || !OTP_CONTEXT.matcher(combined).find()) return null;

        String found = firstNormalized(KEYWORD_BEFORE_CODE.matcher(combined));
        if (found != null) return found;
        found = firstNormalized(CODE_BEFORE_KEYWORD.matcher(combined));
        if (found != null) return found;
        found = firstNormalized(PREFIXED_CODE.matcher(combined));
        if (found != null) return found;
        found = firstNormalized(GROUPED_CODE.matcher(combined));
        if (found != null) return found;

        Matcher standalone = STANDALONE_CODE.matcher(combined);
        while (standalone.find()) {
            String candidate = standalone.group(1);
            if (candidate.length() == 4) {
                int asInt = Integer.parseInt(candidate);
                if (asInt >= 1900 && asInt <= 2099) {
                    String prefix = combined.substring(0, standalone.start());
                    if (DATE_OR_YEAR_PREFIX.matcher(prefix).find()) continue;
                }
            }
            return candidate;
        }
        return null;
    }

    private static String firstNormalized(Matcher matcher) {
        if (!matcher.find()) return null;
        return normalizeDigits(matcher.group(1));
    }

    private static String normalizeDigits(String raw) {
        if (raw == null) return null;
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch >= '0' && ch <= '9') out.append(ch);
        }
        int len = out.length();
        return len >= 4 && len <= 8 ? out.toString() : null;
    }

    static String formatOtpForDisplay(String code) {
        if (code == null) return "";
        if (code.length() == 6) return code.substring(0, 3) + " " + code.substring(3);
        if (code.length() == 8) return code.substring(0, 4) + " " + code.substring(4);
        return code;
    }

    static boolean isCopyOtpActionLabel(String label) {
        return label != null && COPY_OTP_LABEL.matcher(label).find();
    }

    static boolean isTelegramPackage(String packageName) {
        return packageName != null && (packageName.equals("org.telegram.messenger")
                || packageName.equals("org.telegram.messenger.web")
                || packageName.equals("org.thunderdog.challegram")
                || packageName.startsWith("org.telegram."));
    }

    static boolean isWhatsAppPackage(String packageName) {
        return WHATSAPP_PKG.equals(packageName) || WHATSAPP_BIZ_PKG.equals(packageName);
    }

    /** Classifies legacy Telegram VoIP actions matching Lunaris CallNotificationInfo.kt. */
    static int classifyTelegramAction(String packageName, String componentClass, String action) {
        if (packageName == null || action == null || !TELEGRAM_CALL_RECEIVER.equals(componentClass)) {
            return CALL_ROLE_NONE;
        }
        if (action.equals(packageName + ".ANSWER_CALL")) return CALL_ROLE_ANSWER;
        if (action.equals(packageName + ".DECLINE_CALL")) return CALL_ROLE_DECLINE;
        if (action.equals(packageName + ".END_CALL")) return CALL_ROLE_HANG_UP;
        return CALL_ROLE_NONE;
    }

    /** Classifies WhatsApp / generic call notification action labels as a safe fallback. */
    static int classifyCallActionLabel(String label) {
        if (label == null) return CALL_ROLE_NONE;
        String lower = label.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) return CALL_ROLE_NONE;
        if (lower.contains("answer") || lower.contains("accept") || lower.contains("ответить")
                || lower.contains("принять") || lower.contains("接听")) {
            return CALL_ROLE_ANSWER;
        }
        if (lower.contains("decline") || lower.contains("reject") || lower.contains("dismiss")
                || lower.contains("отклонить") || lower.contains("сбросить") || lower.contains("拒接")) {
            return CALL_ROLE_DECLINE;
        }
        if (lower.contains("hang up") || lower.contains("hangup") || lower.contains("end call")
                || lower.contains("finish") || lower.contains("завершить") || lower.contains("挂断")) {
            return CALL_ROLE_HANG_UP;
        }
        return CALL_ROLE_NONE;
    }

    static String sanitizeReply(CharSequence raw) {
        if (raw == null) return null;
        String trimmed = raw.toString().trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() > MAX_REPLY ? trimmed.substring(0, MAX_REPLY) : trimmed;
    }

    static String weatherSummary(String temperature, String condition) {
        String temp = clamp(temperature, 16);
        String cond = clamp(condition, 40);
        if (temp.isEmpty()) return cond;
        if (cond.isEmpty()) return temp;
        return temp + " · " + cond;
    }

    static String stepsSummary(int steps, int goal) {
        int safeSteps = Math.max(0, steps);
        int safeGoal = Math.max(0, goal);
        if (safeGoal > 0) return safeSteps + " / " + safeGoal;
        return Integer.toString(safeSteps);
    }

    void put(PillEvent event, long now) {
        prune(now);
        if (event == null || event.key.isEmpty()) return;
        events.put(event.key, event);
        if (stage == STAGE_HIDDEN) stage = STAGE_COMPACT;
        if (event.type == TYPE_CALL || event.type == TYPE_OTP) focusedKey = event.key;
    }

    void remove(String key, long now) {
        if (key != null) events.remove(key);
        if (key != null && key.equals(focusedKey)) focusedKey = null;
        prune(now);
        if (events.isEmpty()) stage = STAGE_HIDDEN;
    }

    void setRecents(List<RecentEntry> next, long now) {
        recents.clear();
        if (next != null) {
            for (RecentEntry entry : next) {
                if (entry == null || entry.packageName.isEmpty()) continue;
                recents.add(entry);
                if (recents.size() >= MAX_RECENTS) break;
            }
        }
        if (recents.isEmpty()) remove("recent", now);
    }

    List<RecentEntry> recents() {
        return new ArrayList<>(recents);
    }

    void clear() {
        events.clear();
        recents.clear();
        focusedKey = null;
        stage = STAGE_HIDDEN;
    }

    void prune(long now) {
        events.entrySet().removeIf(entry -> entry.getValue().expired(now));
        if (focusedKey != null && !events.containsKey(focusedKey)) focusedKey = null;
        if (events.isEmpty()) stage = STAGE_HIDDEN;
    }

    int notificationCount(long now) {
        prune(now);
        int count = 0;
        for (PillEvent event : events.values()) {
            if (event.type == TYPE_NOTIFICATION || event.type == TYPE_OTP) count++;
        }
        return count;
    }

    PillEvent primary(long now) {
        prune(now);
        PillEvent best = null;
        for (PillEvent event : events.values()) {
            if (best == null || event.priority() > best.priority()
                    || (event.priority() == best.priority() && event.postedAt >= best.postedAt)) {
                best = event;
            }
        }
        return best;
    }

    List<PillEvent> notifications(long now) {
        prune(now);
        List<PillEvent> list = new ArrayList<>();
        for (PillEvent event : events.values()) {
            if (event.type == TYPE_NOTIFICATION || event.type == TYPE_OTP) list.add(event);
        }
        list.sort((a, b) -> {
            int p = Integer.compare(b.priority(), a.priority());
            return p != 0 ? p : Long.compare(b.postedAt, a.postedAt);
        });
        return list;
    }

    int stage(long now) {
        if (primary(now) == null) return STAGE_HIDDEN;
        return stage == STAGE_EXPANDED ? STAGE_EXPANDED : STAGE_COMPACT;
    }

    void setExpanded(boolean expanded, long now) {
        if (primary(now) == null) { stage = STAGE_HIDDEN; return; }
        stage = expanded ? STAGE_EXPANDED : STAGE_COMPACT;
    }

    boolean isExpanded(long now) {
        return stage(now) == STAGE_EXPANDED;
    }

    void clearByType(int type, long now) {
        events.entrySet().removeIf(entry -> entry.getValue().type == type);
        prune(now);
    }

    private static String clamp(String value, int max) {
        if (value == null) return "";
        String clean = value.replaceAll("\\s+", " ").trim();
        return clean.length() > max ? clean.substring(0, max - 1) + "\u2026" : clean;
    }
}
