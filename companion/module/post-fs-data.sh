#!/system/bin/sh
MODDIR=${0%/*}
# Only a pause created by abort_boot belongs to us. Respect a manual or backend pause.
if [ -f "$MODDIR/skip_mount" ] && [ ! -f "$MODDIR/component-error" ]; then
    rm -f "$MODDIR/applied-boot-id" "$MODDIR/applied-features.conf" || exit 1
    exit 0
fi
# Publish the boot ID last. A failed write must not leave last boot's choices usable.
abort_boot() {
    rm -f "$MODDIR/applied-boot-id" "$MODDIR/applied-features.conf"
    touch "$MODDIR/skip_mount" "$MODDIR/component-error"
}
trap abort_boot EXIT
rm -f "$MODDIR/caption-status" "$MODDIR/auto-status" "$MODDIR/applied-boot-id" \
    "$MODDIR/features.previous" "$MODDIR/auto-pending" "$MODDIR/caption-pending" || exit 1
. "$MODDIR/features.sh" || exit 1
. "$MODDIR/mount-google.sh" || exit 1
load_features "$MODDIR/features.conf" || exit 1
save_features "$MODDIR/boot-request.conf" || exit 1
if [ "$hey" = 1 ] && ! is_mediatek; then
    audio_fp=$(getprop ro.odm.build.fingerprint 2>/dev/null)
    [ -n "$audio_fp" ] || audio_fp=$(getprop ro.build.fingerprint 2>/dev/null)
    signal_fp=$(signal_fingerprint "$audio_fp")
    active_xml="$MODDIR/system/odm/etc/resourcemanager.xml"
    parked_xml="$MODDIR/optional/system/odm/etc/resourcemanager.xml"
    if [ -z "$audio_fp" ] || [ "$(cat "$MODDIR/audio-fingerprint" 2>/dev/null)" != "$audio_fp" ] ||
       { [ "$(cat "$MODDIR/audio-state" 2>/dev/null)" = prepared ] &&
         [ ! -s "$active_xml" ] && [ ! -s "$parked_xml" ]; }; then
        rm -f "$active_xml" "$parked_xml" "$MODDIR/audio-fingerprint" \
            "$MODDIR/audio-original.xml" "$MODDIR/audio-patched.sha256" || exit 1
    fi
    if [ ! -s "$MODDIR/audio-fingerprint" ] || [ -z "$signal_fp" ] ||
       [ "$(cat "$MODDIR/signal-fingerprint" 2>/dev/null)" != "$signal_fp" ]; then
        # An incomplete optional voice payload must not disable other components.
        /system/bin/sh "$MODDIR/prepare-audio.sh" || hey=0
    fi
fi
apply_features && prepare_google_mount "$MODDIR" || exit 1
save_features "$MODDIR/applied-features.conf" || exit 1
# Release parked copies only after a successful disable, never on a failed mount.
if [ "$auto" = 0 ] && grep -qx 'auto=0' "$MODDIR/boot-request.conf" && [ -n "$MODDIR" ]; then
    rm -rf "$MODDIR/optional/system/priv-app/AndroidAuto"
    rm -f "$MODDIR/optional/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
        "$MODDIR/optional/system/etc/sysconfig/coogle-auto.xml" "$MODDIR/auto-staged-info" "$MODDIR/auto-proof"
fi
if [ "$caption" = 0 ] && grep -qx 'caption=0' "$MODDIR/boot-request.conf" && [ -n "$MODDIR" ]; then
    rm -rf "$MODDIR/optional/system/priv-app/AndroidSystemIntelligence" \
        "$MODDIR/optional/system/priv-app/PrivateComputeServices"
    rm -f "$MODDIR/optional/system/etc/permissions/privapp-permissions-coogle-caption.xml" \
        "$MODDIR/optional/system/etc/sysconfig/coogle-caption.xml" \
        "$MODDIR/asi-staged-info" "$MODDIR/pcs-staged-info" "$MODDIR/caption-proof"
fi
# Installation state is independent of the Hey Google choice.
boot_id=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
[ -n "$boot_id" ] || exit 1
printf '%s\n' "$boot_id" > "$MODDIR/applied-boot-id.tmp" &&
    chmod 0600 "$MODDIR/applied-boot-id.tmp" &&
    mv -f "$MODDIR/applied-boot-id.tmp" "$MODDIR/applied-boot-id" || exit 1
if [ -f "$MODDIR/component-error" ]; then
    rm -f "$MODDIR/skip_mount" "$MODDIR/component-error" || exit 1
fi
trap - EXIT
