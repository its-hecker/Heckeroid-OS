#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Exercise Game Space Wave 1: low-resolution 0.7x scaling, saved-mode auto-apply, and PSS cleanup."""
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]


class GamingWave1Tests(unittest.TestCase):
    def test_low_res_and_pss_cleanup_source_guards(self):
        platform = (ROOT / 'app/src/org/hecker/suite/GamingPlatform.java').read_text(encoding='utf-8')
        service = (ROOT / 'app/src/org/hecker/suite/GamingService.java').read_text(encoding='utf-8')
        activity = (ROOT / 'app/src/org/hecker/suite/GamingActivity.java').read_text(encoding='utf-8')
        self.assertIn('static final float LOW_RESOLUTION_SCALE = 0.7f;', platform)
        self.assertIn('updateResolutionScalingFactor', platform)
        self.assertIn('getProcessMemoryInfo', platform)
        self.assertIn('getTotalPss()', platform)
        self.assertIn('loadModes(true)', service)
        self.assertIn('loadModes(false)', service)
        self.assertIn('cleanDetailed(this,protectedGame)', service)
        self.assertIn('auto_apply_mode', service)
        self.assertIn('auto_apply_mode', activity)
        self.assertIn('gaming_low_resolution', activity)

    def test_low_res_reflection_adapter_behavior(self):
        source = (ROOT / 'app/src/org/hecker/suite/GamingPlatform.java').read_text(encoding='utf-8')
        block = source[source.index('    static final float LOW_RESOLUTION_SCALE'):source.index('    static int clean(')]
        files = {
            'android/os/IBinder.java': 'package android.os; public interface IBinder {}',
            'android/os/Process.java': 'package android.os; public class Process { public static int myUid(){return 10123;} }',
            'android/os/ServiceManager.java': '''package android.os;
public class ServiceManager {
 public static IBinder gameBinder;
 public static IBinder getService(String name){ return "game".equals(name) ? gameBinder : null; }
}''',
            'android/app/ActivityManager.java': '''package android.app;
public class ActivityManager {
 public int forceStops, kills; public String lastPkg;
 public void forceStopPackageAsUser(String pkg, int user){ forceStops++; lastPkg=pkg; }
 public void killBackgroundProcesses(String pkg){ kills++; lastPkg=pkg; }
}''',
            'android/app/IGameManagerService.java': '''package android.app;
public class IGameManagerService {
 public static class Stub {
  public static Object service;
  public static Object asInterface(android.os.IBinder b){ return service; }
 }
}''',
            'android/content/Context.java': '''package android.content;
public class Context {
 public android.app.ActivityManager am = new android.app.ActivityManager();
 public <T> T getSystemService(Class<T> type){ return type.cast(am); }
}''',
            'org/hecker/suite/GamingPrefs.java': '''package org.hecker.suite;
public class GamingPrefs {
 static final Prefs p = new Prefs();
 static Prefs get(android.content.Context c){ return p; }
 public static class Prefs {
  java.util.Map<String,Object> m = new java.util.HashMap<>();
  public int getInt(String k,int d){ return (Integer)m.getOrDefault(k,d); }
  public boolean getBoolean(String k,boolean d){ return (Boolean)m.getOrDefault(k,d); }
  public Prefs edit(){ return this; }
  public Prefs putBoolean(String k,boolean v){ m.put(k,v); return this; }
  public Prefs putInt(String k,int v){ m.put(k,v); return this; }
  public void apply(){}
 }
}''',
            'org/hecker/suite/LowResProbe.java': '''package org.hecker.suite;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Process;
final class Adapter {
''' + block + '''
}
public class LowResProbe {
 static void check(boolean ok){ if(!ok) throw new AssertionError(); }
 public static class MockSvc {
  public java.util.Map<Integer,Float> scales = new java.util.HashMap<>();
  public int modeSet = -1;
  public float getResolutionScalingFactor(String pkg,int mode,int user){ return scales.getOrDefault(mode, -1f); }
  public void updateResolutionScalingFactor(String pkg,int mode,float s,int user){ scales.put(mode, s); }
  public void setGameMode(String pkg,int mode,int user){ modeSet = mode; }
 }
 public static void main(String[] args){
  Context c = new Context();
  android.os.ServiceManager.gameBinder = new android.os.IBinder(){};
  MockSvc svc = new MockSvc();
  android.app.IGameManagerService.Stub.service = svc;
  GamingPrefs.get(c).putInt("profile_game", 2);
  check(Adapter.lowResolutionSupported(c, "game"));
  check(!Adapter.isLowResolution(c, "game"));
  check(Adapter.setLowResolution(c, "game", true, true));
  check(svc.scales.get(1) == 0.7f && svc.scales.get(2) == 0.7f && svc.scales.get(3) == 0.7f);
  check(svc.modeSet == 2 && c.am.forceStops == 1 && "game".equals(c.am.lastPkg));
  check(Adapter.isLowResolution(c, "game"));
  check(!Adapter.setLowResolution(c, "game", true, true)); // idempotent
  check(Adapter.setLowResolution(c, "game", false, false));
  check(svc.scales.get(1) == -1f && svc.scales.get(2) == -1f && svc.scales.get(3) == -1f);
  check(c.am.forceStops == 1);
  System.out.println("Gaming low-res adapter: 0.7x scaling, mode preservation, force-stop & restore PASS");
 }
}''',
        }
        with tempfile.TemporaryDirectory(prefix='hecker-lowres-') as tmp:
            root = Path(tmp)
            paths = []
            for name, text in files.items():
                target = root / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(text)
                paths.append(str(target))
            subprocess.run(['java', '-m', 'jdk.compiler/com.sun.tools.javac.Main', '-d', str(root / 'classes'), *paths], check=True)
            subprocess.run(['java', '-cp', str(root / 'classes'), 'org.hecker.suite.LowResProbe'], check=True)


if __name__ == '__main__':
    unittest.main()
