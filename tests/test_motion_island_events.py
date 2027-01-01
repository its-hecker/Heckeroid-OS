#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Exercise MotionIslandEvents OTP extraction, Telegram/WhatsApp call parsing, and 2-stage pill queue."""
import unittest
from test_motion_island import ROOT, java_run


class MotionIslandEventsTests(unittest.TestCase):
    def test_otp_calls_replies_and_queue_priority(self):
        sources = {
            'com/android/systemui/hecker/EventsTest.java': r'''
package com.android.systemui.hecker;
import java.util.List;
public class EventsTest {
 static int checks;
 static void check(boolean v) { checks++; if (!v) throw new AssertionError("check " + checks); }
 public static void main(String[] args) {
  // OTP extraction (EN/RU/ZH, prefixed, grouped, year false-positive rejection)
  check("482913".equals(MotionIslandEvents.extractOtp("Bank", "Your OTP code is 482913")));
  check("123456".equals(MotionIslandEvents.extractOtp("Login", "Use 123 456 to verify")));
  check("654321".equals(MotionIslandEvents.extractOtp("Google", "G-654321 is your verification code")));
  check("908172".equals(MotionIslandEvents.extractOtp("Сервис", "Ваш код: 908172")));
  check("556677".equals(MotionIslandEvents.extractOtp("验证码", "您的验证码是 556677")));
  check(MotionIslandEvents.extractOtp("Receipt", "Copyright © 2026 Acme") == null);
  check(MotionIslandEvents.extractOtp("Newsletter", "In 2025 our code improved") == null);
  check("482 913".equals(MotionIslandEvents.formatOtpForDisplay("482913")));
  check("1234 5678".equals(MotionIslandEvents.formatOtpForDisplay("12345678")));
  check(MotionIslandEvents.isCopyOtpActionLabel("Copy OTP code"));
  check(!MotionIslandEvents.isCopyOtpActionLabel("Mark as read"));

  // Telegram & WhatsApp call detection
  check(MotionIslandEvents.isTelegramPackage("org.telegram.messenger"));
  check(MotionIslandEvents.isTelegramPackage("org.thunderdog.challegram"));
  check(MotionIslandEvents.isWhatsAppPackage("com.whatsapp"));
  check(MotionIslandEvents.isWhatsAppPackage("com.whatsapp.w4b"));
  check(MotionIslandEvents.classifyTelegramAction("org.telegram.messenger",
      MotionIslandEvents.TELEGRAM_CALL_RECEIVER, "org.telegram.messenger.ANSWER_CALL") == MotionIslandEvents.CALL_ROLE_ANSWER);
  check(MotionIslandEvents.classifyTelegramAction("org.telegram.messenger",
      MotionIslandEvents.TELEGRAM_CALL_RECEIVER, "org.telegram.messenger.DECLINE_CALL") == MotionIslandEvents.CALL_ROLE_DECLINE);
  check(MotionIslandEvents.classifyTelegramAction("org.telegram.messenger",
      MotionIslandEvents.TELEGRAM_CALL_RECEIVER, "org.telegram.messenger.END_CALL") == MotionIslandEvents.CALL_ROLE_HANG_UP);
  check(MotionIslandEvents.classifyTelegramAction("com.evil", "com.evil.Receiver",
      "com.evil.ANSWER_CALL") == MotionIslandEvents.CALL_ROLE_NONE);
  check(MotionIslandEvents.classifyCallActionLabel("Answer") == MotionIslandEvents.CALL_ROLE_ANSWER);
  check(MotionIslandEvents.classifyCallActionLabel("Decline") == MotionIslandEvents.CALL_ROLE_DECLINE);
  check(MotionIslandEvents.classifyCallActionLabel("Hang up") == MotionIslandEvents.CALL_ROLE_HANG_UP);
  check(MotionIslandEvents.classifyCallActionLabel("Ответить") == MotionIslandEvents.CALL_ROLE_ANSWER);
  check(MotionIslandEvents.classifyCallActionLabel("挂断") == MotionIslandEvents.CALL_ROLE_HANG_UP);

  // Reply, weather, steps
  check(MotionIslandEvents.sanitizeReply("   ") == null);
  check("Hi".equals(MotionIslandEvents.sanitizeReply("  Hi  ")));
  check(MotionIslandEvents.sanitizeReply("x".repeat(600)).length() == MotionIslandEvents.MAX_REPLY);
  check("24°C · Clear".equals(MotionIslandEvents.weatherSummary("24°C", "Clear")));
  check("4500 / 10000".equals(MotionIslandEvents.stepsSummary(4500, 10000)));
  check("1200".equals(MotionIslandEvents.stepsSummary(1200, 0)));

  // 2-stage priority queue & count badge
  MotionIslandEvents q = new MotionIslandEvents();
  check(q.stage(100) == MotionIslandEvents.STAGE_HIDDEN);
  q.put(new MotionIslandEvents.PillEvent(MotionIslandEvents.TYPE_WEATHER, "weather", "wx", "Weather", "24°C", null, false, false, false, 0, 100, 1000), 100);
  check(q.stage(100) == MotionIslandEvents.STAGE_COMPACT && q.notificationCount(100) == 0);
  q.put(new MotionIslandEvents.PillEvent(MotionIslandEvents.TYPE_NOTIFICATION, "n1", "chat", "Alice", "Hey", null, false, false, true, 0, 110, 2000), 110);
  check(q.primary(110).key.equals("n1") && q.notificationCount(110) == 1);
  q.put(new MotionIslandEvents.PillEvent(MotionIslandEvents.TYPE_OTP, "n2", "bank", "Bank", "OTP 482913", "482913", false, false, false, 0, 120, 3000), 120);
  check(q.primary(120).key.equals("n2") && q.notificationCount(120) == 2);
  q.setExpanded(true, 120);
  check(q.isExpanded(120) && q.stage(120) == MotionIslandEvents.STAGE_EXPANDED);
  q.put(new MotionIslandEvents.PillEvent(MotionIslandEvents.TYPE_CALL, "c1", "com.whatsapp", "WhatsApp", "Incoming", null, true, false, false, MotionIslandEvents.CALL_SRC_WHATSAPP, 130, 0), 130);
  check(q.primary(130).key.equals("c1"));
  q.remove("c1", 200);
  check(q.primary(200).key.equals("n2"));
  q.prune(3001);
  check(q.primary(3001) == null && q.stage(3001) == MotionIslandEvents.STAGE_HIDDEN);

  // Recent apps cap
  q.setRecents(List.of(
      new MotionIslandEvents.RecentEntry("a", "A"),
      new MotionIslandEvents.RecentEntry("b", "B"),
      new MotionIslandEvents.RecentEntry("c", "C"),
      new MotionIslandEvents.RecentEntry("d", "D"),
      new MotionIslandEvents.RecentEntry("e", "E"),
      new MotionIslandEvents.RecentEntry("f", "F")), 5000);
  check(q.recents().size() == 5);
  System.out.println("MotionIslandEvents: " + checks + " checks PASS");
 }
}'''
        }
        java_run(sources, [ROOT / 'framework/motionisland/MotionIslandEvents.java'],
                 'com.android.systemui.hecker.EventsTest')


if __name__ == '__main__':
    unittest.main()
