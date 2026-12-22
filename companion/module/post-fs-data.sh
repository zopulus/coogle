#!/system/bin/sh
MODDIR=${0%/*}
rm -f "$MODDIR/caption-status" "$MODDIR/applied-boot-id" "$MODDIR/features.previous"
. "$MODDIR/features.sh"
. "$MODDIR/mount-google.sh"
load_features "$MODDIR/features.conf"
save_features "$MODDIR/boot-request.conf" || exit 1
audio_fp=$(getprop ro.odm.build.fingerprint 2>/dev/null)
[ -n "$audio_fp" ] || audio_fp=$(getprop ro.build.fingerprint 2>/dev/null)
signal_fp=$(signal_fingerprint "$audio_fp")
if [ -n "$audio_fp$signal_fp" ] && { [ "$(cat "$MODDIR/audio-fingerprint" 2>/dev/null)" != "$audio_fp" ] ||
   [ "$(cat "$MODDIR/signal-fingerprint" 2>/dev/null)" != "$signal_fp" ]; }; then
    if [ "$(cat "$MODDIR/audio-fingerprint" 2>/dev/null)" != "$audio_fp" ]; then
        rm -f "$MODDIR/system/odm/etc/resourcemanager.xml" \
            "$MODDIR/optional/system/odm/etc/resourcemanager.xml" \
            "$MODDIR/audio-original.xml" "$MODDIR/audio-patched.sha256"
    fi
    /system/bin/sh "$MODDIR/prepare-audio.sh"
fi
if ! apply_features || ! prepare_google_mount "$MODDIR"; then
    touch "$MODDIR/component-error" "$MODDIR/skip_mount"
    hey=0
    auto=0
    caption=0
    save_features "$MODDIR/applied-features.conf"
    exit 1
fi
if [ -f "$MODDIR/component-error" ]; then
    rm -f "$MODDIR/component-error" "$MODDIR/skip_mount"
fi
# Release parked copies only after a successful disable, never on a failed mount.
if [ "$auto" = 0 ] && grep -qx 'auto=0' "$MODDIR/boot-request.conf" && [ -n "$MODDIR" ]; then
    rm -rf "$MODDIR/optional/system/priv-app/AndroidAuto"
    rm -f "$MODDIR/optional/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
        "$MODDIR/optional/system/etc/sysconfig/coogle-auto.xml" "$MODDIR/auto-staged-info"
fi
if [ "$caption" = 0 ] && grep -qx 'caption=0' "$MODDIR/boot-request.conf" && [ -n "$MODDIR" ]; then
    rm -rf "$MODDIR/optional/system/priv-app/AndroidSystemIntelligence" \
        "$MODDIR/optional/system/priv-app/PrivateComputeServices"
    rm -f "$MODDIR/optional/system/etc/permissions/privapp-permissions-coogle-caption.xml" \
        "$MODDIR/optional/system/etc/sysconfig/coogle-caption.xml" \
        "$MODDIR/asi-staged-info" "$MODDIR/pcs-staged-info" "$MODDIR/caption-proof"
fi
save_features "$MODDIR/applied-features.conf" || exit 1
# Installation state is independent of the Hey Google choice.
boot_id=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
[ -n "$boot_id" ] || exit 1
printf '%s\n' "$boot_id" > "$MODDIR/applied-boot-id.tmp" &&
    chmod 0600 "$MODDIR/applied-boot-id.tmp" &&
    mv -f "$MODDIR/applied-boot-id.tmp" "$MODDIR/applied-boot-id"
