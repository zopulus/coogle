#!/system/bin/sh
MODDIR=${0%/*}
BB=/data/adb/ksu/bin/busybox
SOURCE=/odm/etc/resourcemanager.xml
OLD=/data/adb/modules/coogle_companion
TARGET="$MODDIR/system/odm/etc/resourcemanager.xml"
FINGERPRINT=$(getprop ro.odm.build.fingerprint 2>/dev/null)
[ -n "$FINGERPRINT" ] || FINGERPRINT=$(getprop ro.build.fingerprint 2>/dev/null)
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
chmod 0755 "$MODDIR/system/odm" "$MODDIR/system/odm/etc" &&
    chmod 0644 "$TARGET" || skip_audio io-failed
for relative in odm odm/etc odm/etc/resourcemanager.xml; do
    "$BB" chcon --reference="/$relative" "$MODDIR/system/$relative" || {
        skip_audio label-failed
    }
done
digest=$(sha256sum "$TARGET") || skip_audio io-failed
echo "${digest%% *}" > "$MODDIR/audio-patched.sha256" || skip_audio io-failed
save_audio_fingerprint || skip_audio io-failed
echo 'prepared' > "$MODDIR/audio-state"
