# Heckeroid OS bootanimation

`bootanimation/bootanimation.zip` is the custom **Heckeroid OS** boot animation,
wired into `rom/products/heckeroid_coral.mk` via:

```makefile
TARGET_BOOTANIMATION := vendor/hecker/floral/suite/bootanimation/bootanimation.zip
```

LineageOS 24.0 packages it through the built-in `lineage_bootanimation` Soong
config (`vendor/lineage/config/BoardConfigSoong.mk`).

`tools/build_bootanimation.py`, `tools/heckeros2_logo_source.py`,
`tools/heckeros2_package.py`, and `tools/heckeros2_lock_payload.py` are legacy
provenance/recreation tools retained from HeckerOS 2.0 and are not executed
during normal Heckeroid OS builds.
