#!/system/bin/sh
MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
[ -x "$BB" ] || BB=/data/adb/magisk/busybox
SOURCE=/odm/etc/resourcemanager.xml
OLD=/data/adb/modules/coogle_companion
TARGET="$MODDIR/system/odm/etc/resourcemanager.xml"
FINGERPRINT=$(getprop ro.odm.build.fingerprint 2>/dev/null)
[ -n "$FINGERPRINT" ] || FINGERPRINT=$(getprop ro.build.fingerprint 2>/dev/null)

write_hotword_sysconfig() {
    mode=$1
    sysconfig="$MODDIR/system/etc/sysconfig/coogle-hotword-library.xml"
    if [ ! -f "$sysconfig" ] && [ -f "$MODDIR/optional/system/etc/sysconfig/coogle-hotword-library.xml" ]; then
        sysconfig="$MODDIR/optional/system/etc/sysconfig/coogle-hotword-library.xml"
    fi
    [ -f "$sysconfig" ] || return 1
    cat > "$sysconfig.tmp" <<EOF && chmod 0644 "$sysconfig.tmp" && mv -f "$sysconfig.tmp" "$sysconfig"
<?xml version="1.0" encoding="utf-8"?>
<!-- coogle-signal-model: $mode -->
<permissions>
    <library name="com.android.hotwordenrollment.common.util"
             file="/system/framework/com.android.hotwordenrollment.common.util.jar" />
</permissions>
EOF
}

. "$MODDIR/features.sh" || exit 1
is_mediatek && exit 0
SIGNAL_FP=$(signal_fingerprint "$FINGERPRINT")
prepare_signal_model() {
    signal_mode='' scan_error=0
    signal_resolved=0
    if [ -n "$SIGNAL_FP" ] && [ "$(cat "$MODDIR/signal-fingerprint" 2>/dev/null)" = "$SIGNAL_FP" ]; then
        cached_mode=$(cat "$MODDIR/signal-model-mode" 2>/dev/null)
        case "$cached_mode" in
            adapt|passthrough) signal_mode=$cached_mode; signal_resolved=1 ;;
        esac
    fi
    if [ -z "$signal_mode" ] && [ -n "$SIGNAL_FP" ] &&
       [ "$(cat "$OLD/signal-fingerprint" 2>/dev/null)" = "$SIGNAL_FP" ]; then
        cached_mode=$(cat "$OLD/signal-model-mode" 2>/dev/null)
        case "$cached_mode" in
            adapt|passthrough) signal_mode=$cached_mode; signal_resolved=1 ;;
        esac
    fi
    if [ -z "$signal_mode" ]; then
        signal_mode=adapt
        if [ -x /system/bin/grep ]; then
            for adsp_dir in /vendor/firmware_mnt/image /firmware/image /odm/firmware /vendor/firmware; do
                for image in "$adsp_dir"/adsp*; do
                    [ -f "$image" ] && [ -r "$image" ] || continue
                    if LC_ALL=C /system/bin/grep -aEq 'SignalPCAN|SignalFilterBankSpectralSubtraction' "$image" 2>/dev/null; then
                        signal_mode=adapt
                        signal_resolved=1
                        break 2
                    elif [ "$?" -ne 1 ]; then
                        scan_error=1
                    elif LC_ALL=C /system/bin/grep -aFq 'FilterBankSpectralSubtraction' "$image" 2>/dev/null; then
                        signal_mode=passthrough
                        signal_resolved=1
                    elif [ "$?" -ne 1 ]; then
                        scan_error=1
                    fi
                done
            done
            if [ "$scan_error" = 1 ] && [ "$signal_mode" = passthrough ]; then
                signal_resolved=0
                signal_mode=adapt
            fi
        fi
    fi
    write_hotword_sysconfig "$signal_mode" || {
        rm -f "$MODDIR/signal-fingerprint"
        return 1
    }
    printf '%s\n' "$signal_mode" > "$MODDIR/signal-model-mode.tmp" &&
        chmod 0600 "$MODDIR/signal-model-mode.tmp" &&
        mv -f "$MODDIR/signal-model-mode.tmp" "$MODDIR/signal-model-mode" || {
        rm -f "$MODDIR/signal-fingerprint"
        return 1
    }
    if [ "$signal_resolved" = 1 ] && [ -n "$SIGNAL_FP" ]; then
        printf '%s\n' "$SIGNAL_FP" > "$MODDIR/signal-fingerprint.tmp" &&
            chmod 0600 "$MODDIR/signal-fingerprint.tmp" &&
            mv -f "$MODDIR/signal-fingerprint.tmp" "$MODDIR/signal-fingerprint"
    else
        rm -f "$MODDIR/signal-fingerprint"
    fi
}

prepare_signal_model || exit 1

if [ -n "$FINGERPRINT" ] && [ "$(cat "$MODDIR/audio-fingerprint" 2>/dev/null)" = "$FINGERPRINT" ]; then
    exit 0
fi

save_audio_fingerprint() {
    [ -n "$FINGERPRINT" ] || return 0
    printf '%s\n' "$FINGERPRINT" > "$MODDIR/audio-fingerprint.tmp" &&
        chmod 0600 "$MODDIR/audio-fingerprint.tmp" &&
        mv -f "$MODDIR/audio-fingerprint.tmp" "$MODDIR/audio-fingerprint"
}
skip_audio() {
    rm -f "$TARGET.tmp" "$TARGET" "$MODDIR/optional/system/odm/etc/resourcemanager.xml"
    rmdir "$MODDIR/system/odm/etc" "$MODDIR/system/odm" "$MODDIR/optional/system/odm/etc" "$MODDIR/optional/system/odm" 2>/dev/null
    # A later boot can recover from storage, labeling or temporary mount failures.
    case "$1" in
        unsupported|missing) save_audio_fingerprint ;;
        *) rm -f "$MODDIR/audio-fingerprint" ;;
    esac
    echo "$1" > "$MODDIR/audio-state"
    exit 0
}
mkdir -p "$MODDIR/system/odm/etc" || skip_audio io-failed
# Reuse the original snapshot only when the firmware matches and the mounted file matches our previous output.
if [ -n "$FINGERPRINT" ] && [ "$(cat "$OLD/audio-fingerprint" 2>/dev/null)" = "$FINGERPRINT" ] &&
   [ -r "$OLD/audio-original.xml" ] && [ -r "$OLD/audio-patched.sha256" ]; then
    current=$(sha256sum "$SOURCE"); current=${current%% *}
    previous=$(cat "$OLD/audio-patched.sha256")
    [ "$current" != "$previous" ] || SOURCE="$OLD/audio-original.xml"
fi
if [ "$SOURCE" = /odm/etc/resourcemanager.xml ] && grep -q ' /odm/etc/resourcemanager.xml ' /proc/self/mountinfo; then
    skip_audio inherited-overlay
fi
if [ ! -r "$SOURCE" ]; then
    skip_audio missing
fi
[ -x "$BB" ] || skip_audio io-failed
"$BB" awk -f "$MODDIR/patch-audio.awk" "$SOURCE" > "$TARGET.tmp"
result=$?
case "$result" in
    0) [ -s "$TARGET.tmp" ] || skip_audio unsupported ;;
    2|3|4) skip_audio unsupported ;;
    *) skip_audio io-failed ;;
esac
cp "$SOURCE" "$MODDIR/audio-original.xml" || skip_audio io-failed
mv "$TARGET.tmp" "$TARGET" || skip_audio io-failed
restore_odm_labels || skip_audio label-failed
digest=$(sha256sum "$TARGET") || skip_audio io-failed
echo "${digest%% *}" > "$MODDIR/audio-patched.sha256" || skip_audio io-failed
save_audio_fingerprint || skip_audio io-failed
echo 'prepared' > "$MODDIR/audio-state"
