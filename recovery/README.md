# Heckeroid OS Recovery branding

Heckeroid OS uses **LineageOS / AOSP recovery** with Heckeroid OS branding
(the hybrid OrangeFox-based Recovery 2.0 setup has been removed).

Flashing, wiping, sideloading, and verification behavior are retained from
`bootable/recovery`.

## Logo Assets

`res-*/images/logo_image.png` contains the custom branding and approved caracal
mascot. The five density assets match the original dimensions and RGB PNG format.
Regenerate them with `python3 tools/build_recovery_art.py`.

`tools/recovery_port.py` contributes the binary asset replacements to the atomic
prepare/backup/revert plan. It accepts only the reviewed original or branded
asset and refuses unrelated local artwork. Originals are retained under
`upstream/` solely for exact restoration; they are not installed in the image.

Coral uses `BOARD_USES_RECOVERY_AS_BOOT`, so updated recovery artwork requires a
rebuilt `boot.img`.

## Phase 1: clean installation and ADB sideload UI

`tools/recovery_phase1.py` applies a guarded source overlay to
`bootable/recovery/recovery_ui/screen_ui.cpp` and header during preparation:

- **Black background** with the custom caracal recovery logo.
- Centered install/sideload title and real progress percentage, where supplied.
- Thin accent-colored progress track with an indeterminate back-and-forth
  indicator while waiting for an ADB package.
- Text statuses derived from recovery's actual messages (receive, verify,
  install), stage labels, and optional OTA stage indicators.
- Compact bottom log panel while keeping the full log buffer and stock menus
  accessible.
- Error screens and menu selection logic remain stock.

The patch applies only to the exact reviewed source shapes (currently pinned
against PixelOS `bootable/recovery` commit
`410707c908dc61faec79bf9fec2ef17712fde8ce`). Unrecognized upstream changes in
LineageOS 24.0 stop preparation rather than forcing an unsafe rewrite. Both
`--check` and `--verify` detect drift; `--revert` restores the original C++
source and recovery bitmap assets.
