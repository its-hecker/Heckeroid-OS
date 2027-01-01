#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

# Heckeroid OS inherits LineageOS 24.0 (Android 17) configuration.
# The real IR hardware provider is supplied by the Floral Face ID plugin.
TARGET_FACE_UNLOCK_SUPPORTED := false
TARGET_PROVIDES_FACE_UNLOCK_HAL := true
PRODUCT_NO_CAMERA := true
TARGET_EXCLUDES_AUDIOFX := true
TARGET_SCREEN_WIDTH := 1440
TARGET_SCREEN_HEIGHT := 3040
TARGET_BOOTANIMATION := vendor/hecker/floral/suite/bootanimation/bootanimation.zip
CUSTOM_BUILD := coral
IS_OFFICIAL := true
HECKER_BUILD_TYPE ?= OFFICIAL

$(call inherit-product, vendor/lineage/config/common_full_phone.mk)

$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/generic_system.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/handheld_system_ext.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/telephony_system_ext.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/aosp_product.mk)

TARGET_SUPPORTS_OMX_SERVICE := false
$(call inherit-product, $(SRC_TARGET_DIR)/product/handheld_vendor.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/telephony_vendor.mk)

include device/google/coral/coral/device.mk

# Core minimal Google Apps (MindTheGapps Android 17 / cinnamonbun).
$(call inherit-product, vendor/gapps/arm64/arm64-vendor.mk)

$(call inherit-product, vendor/hecker/floral/suite/rom/common.mk)

PRODUCT_BRAND := google
PRODUCT_DEVICE := coral
PRODUCT_MANUFACTURER := Google
PRODUCT_MODEL := Pixel 4 XL
PRODUCT_NAME := heckeroid_coral
PRODUCT_SYSTEM_EXT_PROPERTIES += ro.hecker.coral_root_privacy=true
PRODUCT_SYSTEM_EXT_PROPERTIES += ro.hecker.app_compatibility=3

PRODUCT_BUILD_PROP_OVERRIDES += \
    BuildDesc="coral-user 13 TP1A.221005.002.B2 9382335 release-keys" \
    BuildFingerprint=google/coral/coral:13/TP1A.221005.002.B2/9382335:user/release-keys \
    DeviceProduct=coral

$(call inherit-product, vendor/google/coral/coral-vendor.mk)

# Standalone plugins own the enhanced Motion Sense and 3D Face Unlock packages.
# Keep these AFTER every base device/vendor product.
$(call inherit-product, vendor/hecker/floral/motionsense/motionsense.mk)
$(call inherit-product, vendor/hecker/floral/faceid/faceid.mk)

# Original Google Camera 8.7.250 split set; remove LineageOS Aperture, AOSP Camera2, and AudioFX.
$(call inherit-product, vendor/hecker/floral/suite/prebuilts/google-camera/camera.mk)
PRODUCT_PACKAGES := $(filter-out Aperture Camera2 AudioFX,$(PRODUCT_PACKAGES))
PRODUCT_PACKAGES += HeckerLibrePods Dialer
