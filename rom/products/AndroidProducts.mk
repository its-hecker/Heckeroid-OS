# SPDX-License-Identifier: Apache-2.0
PRODUCT_MAKEFILES := \
    $(LOCAL_DIR)/heckeroid_coral.mk \
    $(LOCAL_DIR)/hecker_coral.mk \
    $(LOCAL_DIR)/hecker_flame.mk
COMMON_LUNCH_CHOICES := \
    heckeroid_coral-hecker_suite-userdebug \
    heckeroid_coral-userdebug \
    hecker_coral-hecker_suite-userdebug \
    hecker_flame-hecker_suite-userdebug
