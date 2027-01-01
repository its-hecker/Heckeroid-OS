// SPDX-License-Identifier: Apache-2.0
package com.android.systemui.hecker;

import android.app.Dialog;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.android.systemui.res.R;
import java.util.List;

/** Expanded Stage-2 morph card for Motion Island events: OTP copy, inline reply, calls, weather/steps/recents. */
final class HeckerMotionIslandDialog {
    static final class CallActions {
        final PendingIntent answer;
        final PendingIntent decline;
        final PendingIntent hangUp;
        CallActions(PendingIntent answer, PendingIntent decline, PendingIntent hangUp) {
            this.answer = answer;
            this.decline = decline;
            this.hangUp = hangUp;
        }
    }

    static final class ReplyAction {
        final PendingIntent intent;
        final RemoteInput remoteInput;
        final CharSequence label;
        ReplyAction(PendingIntent intent, RemoteInput remoteInput, CharSequence label) {
            this.intent = intent;
            this.remoteInput = remoteInput;
            this.label = label;
        }
    }

    interface Callbacks {
        void onDismissed();
        void onClearEvent(String key);
        void onOpenContent(String key);
        void onLaunchPackage(String packageName);
    }

    static Dialog show(Context context, MotionIslandEvents.PillEvent event, int notificationCount,
            CallActions callActions, ReplyAction replyAction,
            List<MotionIslandEvents.RecentEntry> recents,
            boolean morphAnimate, Callbacks callbacks) {
        Dialog dialog = new Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 16);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xf2070c12);
        bg.setCornerRadius(dp(context, 24));
        bg.setStroke(Math.max(1, dp(context, 1)), event.type == MotionIslandEvents.TYPE_CALL ? 0xff3fd48a : 0xff223846);
        card.setBackground(bg);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(context, headerTitle(context, event, notificationCount), 14, 0xfff0f7fa, true);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        if (notificationCount > 1 && (event.type == MotionIslandEvents.TYPE_NOTIFICATION
                || event.type == MotionIslandEvents.TYPE_OTP)) {
            TextView badge = pill(context, Integer.toString(notificationCount), 0xff163d50, 0xffa8e6ff);
            header.addView(badge);
        }
        TextView dismiss = text(context, "×", 18, 0xff8ea6b5, true);
        dismiss.setPadding(dp(context, 12), 0, dp(context, 2), 0);
        dismiss.setContentDescription(context.getString(R.string.hecker_motion_dismiss));
        dismiss.setOnClickListener(v -> {
            callbacks.onClearEvent(event.key);
            dialog.dismiss();
        });
        header.addView(dismiss);
        card.addView(header);

        if (!event.text.isEmpty()) {
            TextView body = text(context, event.text, 12, 0xffc6d7e2, false);
            body.setMaxLines(3);
            body.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
            bp.topMargin = dp(context, 6);
            card.addView(body, bp);
        }

        if (event.type == MotionIslandEvents.TYPE_OTP && event.otpCode != null) {
            LinearLayout otpRow = new LinearLayout(context);
            otpRow.setOrientation(LinearLayout.HORIZONTAL);
            otpRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(context, 12);
            TextView codeView = text(context, MotionIslandEvents.formatOtpForDisplay(event.otpCode), 18, 0xff70d0fb, true);
            otpRow.addView(codeView, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView copyBtn = button(context, context.getString(R.string.hecker_motion_copy_otp), 0xff163d50, 0xffa8e6ff);
            copyBtn.setOnClickListener(v -> {
                if (copySensitive(context, "OTP", event.otpCode)) {
                    Toast.makeText(context, R.string.hecker_motion_otp_copied, Toast.LENGTH_SHORT).show();
                    callbacks.onClearEvent(event.key);
                    dialog.dismiss();
                }
            });
            otpRow.addView(copyBtn);
            card.addView(otpRow, rp);
        }

        if (event.type == MotionIslandEvents.TYPE_CALL && callActions != null) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(context, 12);
            if (event.incomingCall && callActions.decline != null) {
                TextView decline = button(context, context.getString(R.string.hecker_motion_decline), 0xff4d1f26, 0xffff8f9c);
                decline.setOnClickListener(v -> { send(callActions.decline); dialog.dismiss(); });
                row.addView(decline, weighted(context));
            }
            if (event.incomingCall && callActions.answer != null) {
                TextView answer = button(context, context.getString(R.string.hecker_motion_answer), 0xff164731, 0xff7ef5b5);
                answer.setOnClickListener(v -> { send(callActions.answer); dialog.dismiss(); });
                row.addView(answer, weighted(context));
            }
            if (!event.incomingCall && callActions.hangUp != null) {
                TextView hangUp = button(context, context.getString(R.string.hecker_motion_hang_up), 0xff4d1f26, 0xffff8f9c);
                hangUp.setOnClickListener(v -> { send(callActions.hangUp); dialog.dismiss(); });
                row.addView(hangUp, weighted(context));
            }
            if (row.getChildCount() > 0) card.addView(row, rp);
        }

        if (replyAction != null && replyAction.intent != null && replyAction.remoteInput != null) {
            LinearLayout replyRow = new LinearLayout(context);
            replyRow.setOrientation(LinearLayout.HORIZONTAL);
            replyRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(context, 12);
            EditText input = new EditText(context);
            input.setSingleLine();
            input.setHint(R.string.hecker_motion_reply_hint);
            input.setHintTextColor(0xff78909c);
            input.setTextColor(0xfff0f7fa);
            input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            GradientDrawable inputBg = new GradientDrawable();
            inputBg.setColor(0xff0f1821);
            inputBg.setCornerRadius(dp(context, 14));
            inputBg.setStroke(Math.max(1, dp(context, 1)), 0xff223846);
            input.setBackground(inputBg);
            input.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8));
            replyRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView sendBtn = button(context, context.getString(R.string.hecker_motion_reply_send), 0xff163d50, 0xffa8e6ff);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
            sp.leftMargin = dp(context, 8);
            sendBtn.setOnClickListener(v -> {
                String clean = MotionIslandEvents.sanitizeReply(input.getText());
                if (clean == null) return;
                if (sendReply(context, replyAction, clean)) {
                    callbacks.onClearEvent(event.key);
                    dialog.dismiss();
                }
            });
            replyRow.addView(sendBtn, sp);
            card.addView(replyRow, rp);
        }

        if (event.type == MotionIslandEvents.TYPE_RECENT && recents != null && !recents.isEmpty()) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.topMargin = dp(context, 10);
            for (MotionIslandEvents.RecentEntry entry : recents) {
                TextView chip = button(context, entry.label.isEmpty() ? entry.packageName : entry.label, 0xff12202b, 0xffd5e7f2);
                chip.setMaxLines(1);
                chip.setEllipsize(TextUtils.TruncateAt.END);
                chip.setOnClickListener(v -> {
                    callbacks.onLaunchPackage(entry.packageName);
                    dialog.dismiss();
                });
                row.addView(chip, weighted(context));
            }
            card.addView(row, rp);
        }

        if (event.type == MotionIslandEvents.TYPE_NOTIFICATION || event.type == MotionIslandEvents.TYPE_CALL) {
            card.setOnClickListener(v -> {
                callbacks.onOpenContent(event.key);
                dialog.dismiss();
            });
        }

        dialog.setContentView(card);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d -> callbacks.onDismissed());
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.type = 2041;
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = dp(context, 48);
            lp.width = Math.min(context.getResources().getDisplayMetrics().widthPixels - dp(context, 28), dp(context, 360));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = 0f;
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            if (replyAction == null) lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            window.setAttributes(lp);
        }
        dialog.show();
        if (morphAnimate) {
            card.setPivotY(0f);
            card.setScaleX(0.55f);
            card.setScaleY(0.35f);
            card.setAlpha(0f);
            card.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator(2.2f))
                    .start();
        }
        return dialog;
    }

    private static String headerTitle(Context c, MotionIslandEvents.PillEvent e, int count) {
        if (!e.title.isEmpty()) return e.title;
        if (e.type == MotionIslandEvents.TYPE_OTP) return c.getString(R.string.hecker_motion_otp_title);
        if (e.type == MotionIslandEvents.TYPE_CALL) return c.getString(e.incomingCall ? R.string.hecker_motion_call_incoming : R.string.hecker_motion_call_active);
        if (e.type == MotionIslandEvents.TYPE_WEATHER) return c.getString(R.string.hecker_motion_weather);
        if (e.type == MotionIslandEvents.TYPE_STEPS) return c.getString(R.string.hecker_motion_steps);
        if (e.type == MotionIslandEvents.TYPE_RECENT) return c.getString(R.string.hecker_motion_recent);
        return count > 1 ? c.getString(R.string.hecker_motion_notifications, count) : c.getString(R.string.hecker_motion_ready);
    }

    private static boolean copySensitive(Context context, String label, String code) {
        try {
            ClipboardManager cm = context.getSystemService(ClipboardManager.class);
            if (cm == null) return false;
            ClipData clip = ClipData.newPlainText(label, code);
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
            cm.setPrimaryClip(clip);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static boolean sendReply(Context context, ReplyAction action, String message) {
        try {
            Intent fill = new Intent();
            Bundle results = new Bundle();
            results.putCharSequence(action.remoteInput.getResultKey(), message);
            RemoteInput.addResultsToIntent(new RemoteInput[]{action.remoteInput}, fill, results);
            action.intent.send(context, 0, fill);
            return true;
        } catch (PendingIntent.CanceledException | RuntimeException ignored) {
            return false;
        }
    }

    private static void send(PendingIntent intent) {
        if (intent == null) return;
        try { intent.send(); } catch (PendingIntent.CanceledException | RuntimeException ignored) { }
    }

    private static TextView text(Context c, String value, float sp, int color, boolean bold) {
        TextView view = new TextView(c);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        view.setTypeface(android.graphics.Typeface.create(bold ? "sans-serif-medium" : "sans-serif", android.graphics.Typeface.NORMAL));
        return view;
    }

    private static TextView pill(Context c, String value, int bgColor, int fgColor) {
        TextView view = text(c, value, 11, fgColor, true);
        view.setPadding(dp(c, 8), dp(c, 2), dp(c, 8), dp(c, 2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(c, 12));
        view.setBackground(bg);
        return view;
    }

    private static TextView button(Context c, String value, int bgColor, int fgColor) {
        TextView view = text(c, value, 12, fgColor, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(c, 16));
        view.setBackground(bg);
        view.setFocusable(true);
        view.setClickable(true);
        return view;
    }

    private static LinearLayout.LayoutParams weighted(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = dp(c, 4);
        lp.rightMargin = dp(c, 4);
        return lp;
    }

    private static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private HeckerMotionIslandDialog() {}
}
