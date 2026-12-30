# Heckeroid OS

**Heckeroid OS** is a custom Android 17 ROM for the **Google Pixel 4 XL (`coral`)**, based on **LineageOS `lineage-24.0`** and evolved from HeckerOS 2.0.

This repository holds the **Heckeroid Lab** suite app (`org.hecker.suite`), ROM product definitions (`heckeroid_coral`), custom boot animation, overlays, themes, fonts, and feature documentation.

| Field | Value |
| :--- | :--- |
| **Target Device** | Google Pixel 4 XL (`coral`, `msm-4.14`) |
| **Base OS** | LineageOS `lineage-24.0` (Android 17) |
| **ROM Version** | `1.0` (`ro.heckeroid.version=1.0`, compat `ro.heckeros.version=2.0`) |
| **Checkout Path** | `vendor/hecker/floral/suite` |
| **Internal Package** | `org.hecker.suite` |
| **Maintainer** | [Hecker (`its-hecker`)](https://github.com/its-hecker) |
| **Build Status** | First full Linux/Soong build (`mka bacon`) pending |

> [!NOTE]
> The internal package name (`org.hecker.suite`), checkout path (`vendor/hecker/floral/suite`), and `ro.heckeros.*` compatibility properties are intentionally preserved so `Android.bp`, SELinux policy, overlays, and plugin scripts stay compatible.

---

## Repository Map

### Core Heckeroid OS Repositories

| Repository | Branch | Checkout Path | Purpose |
| :--- | :--- | :--- | :--- |
| [`Heckeroid-OS`](https://github.com/its-hecker/Heckeroid-OS) | `main` | `vendor/hecker/floral/suite` | Heckeroid Lab suite, product makefiles, boot animation, overlays, themes, docs |
| [`Heckeroid-OS-Coral-Local-Manifest`](https://github.com/its-hecker/Heckeroid-OS-Coral-Local-Manifest) | `main` | `.repo/local_manifests` | `coral.xml` local manifest, `build.sh`, and `tools/prepare.py` |
| [`heckeroid_android`](https://github.com/its-hecker/heckeroid_android) | `lineage-24.0` | `android` | Top-level Android manifest tracking Heckeroid OS forks |
| [`heckeroidos_android_frameworks_base`](https://github.com/its-hecker/heckeroidos_android_frameworks_base) | `lineage-24.0` | `frameworks/base` | Spoofing/attestation stack, CorePatch, app compatibility, SystemUI & display tweaks |
| [`heckeroid_android_packages_apps_Settings`](https://github.com/its-hecker/heckeroid_android_packages_apps_Settings) | `lineage-24.0` | `packages/apps/Settings` | Pixel 4 pose-grid face enrollment and Play Integrity / Spoofing hub UI |
| [`heckeroid_android_vendor_lineage`](https://github.com/its-hecker/heckeroid_android_vendor_lineage) | `lineage-24.0` | `vendor/lineage` | LineageOS vendor fork (currently matches upstream `lineage-24.0`) |
| [`Heckeroid-Coral-DT`](https://github.com/its-hecker/Heckeroid-Coral-DT) | `lineage-24.0` | `device/google/coral` | Pixel 4 XL device tree with Heckeroid `BoardConfig.mk` include |
| [`Heckeroid-Coral-Vendor`](https://github.com/its-hecker/Heckeroid-Coral-Vendor) | `lineage-24.0` | `vendor/google/coral` | Proprietary vendor blobs and Git LFS `radio/*` images |
| [`Heckeroid-Floral-Kernel`](https://github.com/its-hecker/Heckeroid-Floral-Kernel) | `lineage-24.0` | `kernel/google/msm-4.14` | LineageOS 24.0 `msm-4.14` kernel |

### Plugins & External Dependencies

| Repository | Branch | Checkout Path | Purpose |
| :--- | :--- | :--- | :--- |
| [`floral-motionsense-plugin`](https://github.com/its-hecker/floral-motionsense-plugin) | `fix/xda-improvements-20261108` | `vendor/hecker/floral/motionsense` | Soli / Motion Sense integration and settings |
| [`floral-3D-faceid-plugin`](https://github.com/its-hecker/floral-3D-faceid-plugin) | `main` | `vendor/hecker/floral/faceid` | Hardware IR 3D Face Unlock integration |
| [`KernelSU-Next`](https://github.com/its-hecker/KernelSU-Next) | `cnb_latest_stable` | `kernel/google/msm-4.14/KernelSU-Next` | Kernel-based root solution sources |
| [`LineageOS/android_packages_apps_ElmyraService`](https://github.com/LineageOS/android_packages_apps_ElmyraService) | `lineage-24.0` | `packages/apps/ElmyraService` | Active Edge (Elmyra) support |

---

## Features & Architecture

- **Heckeroid Lab Suite (`org.hecker.suite`)**
  - Terminal-styled **Heckeroid Lab** hub (`heckeroid@<device>:~/lab`) with grouped sections and an About / Support page (`~/support`).
  - **Game Space** with floating pill, danmaku notifications, and draggable dashboard scrollbar.
  - **HeckerVPN** with WireGuard profile import, per-profile app routing, QS tile, and terminal-style connection tests.
  - **HeckerVault**, **NetLab**, and **rebranded LineageOS recovery**.
  - English, Russian, and Simplified Chinese localization.
- **System UI, Display & Fonts**
  - Hecker Quick Settings layout, single glass shade surface, one-swipe shade dismiss, and frame-equivalent blur coalescing.
  - Custom `bootanimation/bootanimation.zip` wired via `TARGET_BOOTANIMATION` (LineageOS `lineage_bootanimation` Soong config).
  - Status-bar height overlays, Google Sans Cyrillic fallback, and guarded emoji customization layers.
  - Low-brightness refresh-rate blocking hysteresis and ambient/charging visuals.
- **Spoofing, Integrity & Compatibility**
  - Integrated with `frameworks/base` and `Settings` forks for Play Integrity (PIF), TrickyStore, GameProps, Keybox management, per-app compatibility policies (`ro.hecker.app_compatibility=3`), and root-manager visibility privacy (`ro.hecker.coral_root_privacy=true`).
- **ROM Product Configuration**
  - `rom/products/heckeroid_coral.mk` inherits `vendor/lineage/config/common_full_phone.mk`, `device/google/coral/coral/device.mk`, `vendor/hecker/floral/suite/rom/common.mk`, and `vendor/google/coral/coral-vendor.mk`.
  - Registered lunch targets in `rom/products/AndroidProducts.mk`: `heckeroid_coral-bp2a-userdebug` and `heckeroid_coral-userdebug`.
  - Legacy `hecker_coral.mk` and `hecker_flame.mk` product definitions remain in the directory from the HeckerOS 2.0 history.

---

## Quick Start (Sync & Build)

Run on a Linux build host with `repo`, `git-lfs`, `python3`, and a standard LineageOS build environment:

```bash
mkdir -p ~/heckeroid-coral
cd ~/heckeroid-coral
repo init -u https://github.com/its-hecker/heckeroid_android.git -b lineage-24.0 --git-lfs
git clone https://github.com/its-hecker/Heckeroid-OS-Coral-Local-Manifest.git .repo/local_manifests
repo sync -c --no-clone-bundle --no-tags -j$(nproc)
bash .repo/local_manifests/build.sh
```

`build.sh` pulls vendor LFS blobs, runs `tools/prepare.py` to configure Motion Sense, 3D Face ID, and Suite integration against the LineageOS 24.0 tree, selects `heckeroid_coral-bp2a-${HECKEROID_BUILD_VARIANT:-userdebug}` (falling back to `heckeroid_coral-${HECKEROID_BUILD_VARIANT:-userdebug}`), and runs `mka bacon`.

> [!IMPORTANT]
> `rom/common.mk` currently includes `rom/adb/development_adb.mk`, which enables insecure development USB debugging (`ro.adb.secure=0`) on `userdebug`/`eng` builds. See [rom/adb/README.md](rom/adb/README.md) before shipping public builds.

---

## Repository Layout

| Directory / File | Contents |
| :--- | :--- |
| `app/` | Heckeroid Lab suite Android app (`org.hecker.suite`) |
| `rom/` | `BoardConfig.mk`, `common.mk`, `products/`, `adb/`, and `sepolicy/` |
| `bootanimation/` | Custom `bootanimation.zip` and build notes |
| `settings/`, `themes/`, `fonts/`, `configs/` | Overlays, themes, Cyrillic/emoji fonts, and system configs |
| `motion/`, `launcher/`, `aosp-launcher/`, `ims/` | Motion Island, launcher assets/overlays, and IMS configuration |
| `vault/`, `vpn/`, `netlab/`, `recovery/` | HeckerVault, HeckerVPN, NetLab, and rebranded recovery assets/UI |
| `native-compat/`, `framework/`, `flags/` | Native Bionic compatibility patches, framework helpers, and flags |
| `integration/`, `migration/`, `tools/`, `tests/` | Source integration scripts, validation tools, and host tests |
| `docs/` | Feature specs, design notes, and historical HeckerOS 2.0 logs |

---

## Host Verification Checks

```bash
bash tests/run_host_tests.sh
python3 tools/check_spoofing.py
python3 tools/check_spoofing_hub.py
python3 tools/check_native_ports.py
python3 tools/build_bootanimation.py --check
python3 integration/tools/validate.py
```

---

## Documentation Index

- **Suite & Design:** [Suite overview](docs/Suite.md) · [Origins & provenance](docs/Origins.md) · [Settings design](settings/README.md) · [Boot animation](bootanimation/README.md)
- **Features:** [Game Space](docs/game-booster.md) · [HeckerVPN](docs/heckervpn-2026-11-04.md) · [HeckerVault](docs/heckervault-2026-11-06.md) · [NetLab](docs/network-lab.md) · [Motion Island](docs/motion-island.md) · [Recovery branding](recovery/README.md) · [IMS defaults](ims/README.md)
- **Integrity & Compatibility:** [App compatibility](docs/app-compatibility.md) · [Spoofing hub](docs/spoofing-hub.md) · [Face & integrity](docs/face-integrity.md) · [Coral root privacy](docs/coral-root-privacy.md)
- **Hardware & Build Notes:** [Display flicker mitigation](docs/floral-display-flicker.md) · [Development ADB](rom/adb/README.md)
- **Historical HeckerOS 2.0 Logs:** [Release 1.5 notes](docs/release-1.5-2026-11-06.md) · [XDA improvements (2026-11-08)](docs/xda-improvements-2026-11-08.md)

---

## Known Open Items

- **First Linux/Soong build pending:** Verify there are no remaining PixelOS / `vendor/custom` references in `suite.mk`, `rom/common.mk`, `settings/`, or `themes/`.
- **Vendor LFS config:** `Heckeroid-Coral-Vendor/.lfsconfig` still points to `lfs.undocumented.software`; all 11 radio LFS objects are pushed to GitHub LFS (`its-hecker/Heckeroid-Coral-Vendor.git/info/lfs`).
- **Kernel patches:** `Heckeroid-Floral-Kernel` is currently clean LineageOS `msm-4.14`; `KernelSU-Next` hooks and `selinux_hecker_task_prctl` (`0x484b4350`) / root-privacy patches still need to be ported if desired.
- **Native Bionic compat:** Confirm whether `native-compat/bionic/` patches are wired into the LineageOS 24.0 build via `build.sh` or `tools/prepare.py`.

---

## Credits & License

Licensed under the [Apache License 2.0](LICENSE) where applicable; preserve upstream licenses and notices in `NOTICE` and individual subdirectories.

Built on the work of **LineageOS**, **TheMuppets**, **Google / AOSP**, **Evolution X**, **Axion**, **VoltageOS**, **KernelSU-Next**, and **Hecker (`its-hecker`)**.
