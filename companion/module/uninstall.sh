#!/system/bin/sh
MODDIR=${0%/*}
. "$MODDIR/features.sh" || exit 1
is_mediatek && exit 0
for package in com.android.hotwordenrollment.xgoogle com.android.hotwordenrollment.okgoogle; do
    am compat reset 255038118 "$package"
done
# User enrollment/model databases are intentionally not erased during uninstall.
