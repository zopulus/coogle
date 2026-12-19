#!/system/bin/sh
# Hey Google and Android Auto are mirrored from the APK switches; Google/translation support stays on.
# Configuration is parsed as data, never sourced as root shell code.
load_features() {
    hey=0
    auto=0
    [ -f "$1" ] || return 0
    while IFS= read -r line; do
        case "$line" in
            hey=0) hey=0 ;; hey=1) hey=1 ;;
            auto=0) auto=0 ;; auto=1) auto=1 ;;
        esac
    done < "$1"
}
save_features() {
    printf 'hey=%s\nauto=%s\n' "$hey" "$auto" > "$1.tmp" && chmod 0600 "$1.tmp" && mv -f "$1.tmp" "$1"
}

# Called before mounts, or on the new module directory during installation.
# Disabled payloads stay outside system/ so they can be restored without downloads.
select_payload() {
    enabled=$1; relative=$2
    active="$MODDIR/$relative"; parked="$MODDIR/optional/$relative"
    if [ "$enabled" = 1 ]; then source=$parked; target=$active
    else source=$active; target=$parked; fi
    [ -e "$source" ] || return 0
    [ ! -e "$target" ] || { echo "Component path conflict: $relative" >&2; return 1; }
    mkdir -p "${target%/*}" && mv "$source" "$target" || return 1
    changed=1
}
# Keep package dumps off argv. Android sh uses an external printf.
# Consume the full stream so pipefail can detect a failed package query.
read_auto_package() {
    auto_ver='' auto_flags='' auto_pflags=''
    auto_info=$(set -o pipefail
        dumpsys -t 10 package com.google.android.projection.gearhead 2>/dev/null |
            sed -n '
                /^[[:space:]]*Hidden system packages:/,$d
                /^[[:space:]]*versionName=/p
                /^[[:space:]]*flags=\[/p
                /^[[:space:]]*privateFlags=\[/p
                /^[[:space:]]*requested permissions:/,/^[[:space:]]*[a-zA-Z0-9_ -]*permissions:/p
            '
    ) || return 1
    while read -r field; do
        case "$field" in
            versionName=*) auto_ver=${field#versionName=} ;;
            flags=\[*) auto_flags=$field ;;
            privateFlags=\[*) auto_pflags=$field ;;
        esac
    done <<EOF
$auto_info
EOF
    [ -n "$auto_ver" ]
}
# Record source sizes once. Boots only need stat, not a full read of each APK.
apk_manifest() {
    local line path bytes
    while IFS= read -r line; do
        case "$line" in package:/*.apk) path=${line#package:} ;; *) return 1 ;; esac
        bytes=$(stat -c %s "$path") && [ "$bytes" -gt 0 ] || return 1
        printf 'size:%s:%s\n' "$bytes" "$path"
    done
    echo end
}
# The final record distinguishes a complete package list from a truncated one.
has_apk_set() {
    local dir="$1" manifest="$2" line name file bytes base=0 count=0 ended=0 seen='|'
    [ -d "$dir" ] && [ ! -L "$dir" ] && [ -f "$manifest" ] && [ -s "$manifest" ] || return 1
    while IFS= read -r line || [ -n "$line" ]; do
        [ "$ended" = 0 ] || return 1
        case "$line" in
            version:?*) [ "$count" = 0 ] || return 1; continue ;;
            size:*:/*.apk)
                bytes=${line#size:}; bytes=${bytes%%:*}
                name=${line##*/} ;;
            end) ended=1; continue ;;
            *) return 1 ;;
        esac
        case "$name" in *'|'*|.*) return 1 ;; esac
        case "$seen" in *"|$name|"*) return 1 ;; esac
        seen="$seen$name|"
        file="$dir/$name"
        [ -f "$file" ] && [ ! -L "$file" ] && [ -s "$file" ] || return 1
        [ "$(stat -c %s "$file")" = "$bytes" ] || return 1
        case "$name" in split_*.apk) ;; *) base=$((base+1)) ;; esac
        count=$((count+1))
    done < "$manifest"
    [ "$ended" = 1 ] && [ "$base" = 1 ] || return 1
    set -- "$dir"/*.apk
    [ "$#" = "$count" ]
}
has_auto_payload() {
    [ -s "$1/system/etc/permissions/privapp-permissions-coogle-auto.xml" ] &&
        [ -s "$1/system/etc/sysconfig/coogle-auto.xml" ] &&
        has_apk_set "$1/system/priv-app/AndroidAuto" "$2"
}
# Finish any interrupted moves before checking the complete group. Missing
# optional groups stay parked without changing the user's requested switches.
select_group() {
    local enabled_group="$1" item
    shift
    for item in "$@"; do
        select_payload "$enabled_group" "$item" || return 1
    done
}
has_enrollment() {
    local file
    for file in system/product/priv-app/CoogleEnrollmentXGoogle/HotwordEnrollmentXGoogleHEXAGON_WIDEBAND.apk \
        system/product/priv-app/CoogleEnrollmentYGoogle/HotwordEnrollmentYGoogleHEXAGON_WIDEBAND.apk \
        system/framework/com.android.hotwordenrollment.common.util.jar \
        system/etc/sysconfig/coogle-hotword-library.xml; do
        [ -s "$MODDIR/$file" ] && [ -f "$MODDIR/$file" ] && [ ! -L "$MODDIR/$file" ] || return 1
    done
}
# Re-apply odm directory permissions and SELinux contexts after hey=0 -> hey=1 recreates them.
restore_odm_labels() {
    [ "$hey" = 1 ] && [ -e "$MODDIR/system/odm/etc/resourcemanager.xml" ] || return 0
    chmod 0755 "$MODDIR/system/odm" "$MODDIR/system/odm/etc" &&
        chmod 0644 "$MODDIR/system/odm/etc/resourcemanager.xml" || return 1
    local bb=/data/adb/ksu/bin/busybox
    [ -x "$bb" ] || bb=$(command -v busybox 2>/dev/null)
    [ -x "$bb" ] || return 0
    for relative in odm odm/etc odm/etc/resourcemanager.xml; do
        [ -e "/$relative" ] && "$bb" chcon --reference="/$relative" "$MODDIR/system/$relative" 2>/dev/null || true
    done
}
apply_features() {
    changed=0
    select_payload 1 system/priv-app/GoogleQuickSearchBox || return 1
    set -- system/product/priv-app/CoogleEnrollmentXGoogle \
        system/product/priv-app/CoogleEnrollmentYGoogle \
        system/framework/com.android.hotwordenrollment.common.util.jar \
        system/etc/sysconfig/coogle-hotword-library.xml \
        system/odm/etc/resourcemanager.xml
    select_group "$hey" "$@" || return 1
    if [ "$hey" = 1 ] && ! has_enrollment; then
        hey=0
        select_group 0 "$@" || return 1
    fi
    set -- system/priv-app/AndroidAuto \
        system/etc/permissions/privapp-permissions-coogle-auto.xml \
        system/etc/sysconfig/coogle-auto.xml
    select_group "$auto" "$@" || return 1
    if [ "$auto" = 1 ] && ! has_auto_payload "$MODDIR" "$MODDIR/auto-staged-info"; then
        auto=0
        select_group 0 "$@" || return 1
    fi
    select_payload 1 system/product/overlay/CoogleContextualSearch || return 1
    # Remove empty mount directories; never remove other payloads or symlinks.
    if [ "$changed" = 1 ]; then
        find "$MODDIR/system" -depth -type d -empty -exec rmdir '{}' \; 2>/dev/null
        mkdir -p "$MODDIR/system"
    fi
    restore_odm_labels || return 1
}
