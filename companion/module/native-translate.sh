#!/system/bin/sh
# Pre-mount check only; no Binder calls, runtime hooks or background polling.
prepare_native_translation() {
    overlay="$MODDIR/system/product/overlay/CoogleContextualSearch/CoogleContextualSearch.apk"
    feature=system/etc/permissions/coogle-live-translate.xml
    [ -r "$overlay" ] && { [ -r "$MODDIR/$feature" ] || [ -r "$MODDIR/optional/$feature" ]; } || return 1
    fingerprint=$(getprop ro.build.fingerprint 2>/dev/null)
    [ -z "$fingerprint" ] || fingerprint="v2:$fingerprint"
    if [ -n "$fingerprint" ] && [ "$(cat "$MODDIR/translation-fingerprint" 2>/dev/null)" = "$fingerprint" ]; then
        if [ -f "$MODDIR/translation-error" ]; then
            [ -r "$MODDIR/optional/$feature" ] && [ ! -e "$MODDIR/$feature" ] && return 0
        else
            [ -r "$MODDIR/$feature" ] && [ ! -e "$MODDIR/optional/$feature" ] && return 0
        fi
    fi
    idmap="$MODDIR/native-translate.idmap.tmp"
    native_ready=0
    resolved=0
    if /system/bin/idmap2 create --target-apk-path /system/framework/framework-res.apk \
        --overlay-apk-path "$overlay" --idmap-path "$idmap" \
        --policy public --policy system --policy product >/dev/null 2>&1; then
        if value=$(/system/bin/idmap2 lookup --idmap-path "$idmap" --config en \
            --resid android:string/config_defaultContextualSearchPackageName 2>/dev/null); then
            value=${value#*value=\"}
            value=${value%\"}
            case "$value" in
                com.google.android.googlequicksearchbox) native_ready=1; resolved=1 ;;
                ''|*[!A-Za-z0-9_.]*) ;;
                *.*) resolved=1 ;;
            esac
        fi
    fi
    rm -f "$idmap"
    # Unsupported firmware keeps the rest of the companion active.
    select_payload "$native_ready" "$feature" || return 1
    if [ "$resolved" = 0 ]; then
        rm -f "$MODDIR/translation-fingerprint" || return 1
        printf 'probe-failed\n' > "$MODDIR/translation-error" || return 1
        return 0
    fi
    if [ "$native_ready" = 1 ]; then
        rm -f "$MODDIR/translation-error"
    else
        printf 'overlay-incompatible\n' > "$MODDIR/translation-error" || return 1
    fi
    if [ -n "$fingerprint" ]; then
        printf '%s\n' "$fingerprint" > "$MODDIR/translation-fingerprint.tmp" &&
            chmod 0600 "$MODDIR/translation-fingerprint.tmp" &&
            mv -f "$MODDIR/translation-fingerprint.tmp" "$MODDIR/translation-fingerprint" || return 1
    fi
}
