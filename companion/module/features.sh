#!/system/bin/sh
# Hey Google, Android Auto and Live Caption are mirrored from the APK switches; Google systemization stays on.
# Configuration is parsed as data, never sourced as root shell code.
load_features() {
    hey='' auto='' caption=''
    [ -s "$1" ] && [ -f "$1" ] && [ ! -L "$1" ] || return 1
    local line
    while IFS= read -r line || [ -n "$line" ]; do
        case "$line" in
            hey=[01]) [ -z "$hey" ] || return 1; hey=${line#*=} ;;
            auto=[01]) [ -z "$auto" ] || return 1; auto=${line#*=} ;;
            caption=[01]) [ -z "$caption" ] || return 1; caption=${line#*=} ;;
            *) return 1 ;;
        esac
    done < "$1" || return 1
    # Upgrades from before Rev 13 have no caption setting.
    caption=${caption:-0}
    [ -n "$hey" ] && [ -n "$auto" ]
}
save_features() {
    printf 'hey=%s\nauto=%s\ncaption=%s\n' "$hey" "$auto" "$caption" > "$1.tmp" && chmod 0600 "$1.tmp" && mv -f "$1.tmp" "$1"
}

# Called before mounts, or on the new module directory during installation.
# Disabled payloads stay outside system/ so they can be restored without downloads.
select_payload() {
    local enabled=$1 relative=$2 source target
    local active="$MODDIR/$relative" parked="$MODDIR/optional/$relative"
    # A dangling link fails -e and must not be mistaken for a missing payload.
    [ ! -L "$active" ] && [ ! -L "$parked" ] || return 1
    if [ "$enabled" = 1 ]; then source=$parked; target=$active
    else source=$active; target=$parked; fi
    [ -e "$source" ] || return 0
    [ ! -e "$target" ] || { echo "Component path conflict: $relative" >&2; return 1; }
    mkdir -p "${target%/*}" && mv "$source" "$target" || return 1
    changed=1
}
# Keep package dumps off argv. Android sh uses an external printf.
# Consume the full stream so pipefail can detect a failed package query.
read_pkg_dump() {
    pkg_ver='' pkg_flags='' pkg_pflags='' pkg_user=''
    pkg_info=$(set -o pipefail
        dumpsys -t "${2:-10}" package "$1" 2>/dev/null |
            sed -n '
                /^[[:space:]]*Hidden system packages:/,$d
                /^[[:space:]]*User [0-9][0-9]*:/p
                /^[[:space:]]*versionName=/p
                /^[[:space:]]*flags=\[/p
                /^[[:space:]]*privateFlags=\[/p
                /^[[:space:]]*requested permissions:/,/^[[:space:]]*[a-zA-Z0-9_ -]*permissions:/p
            '
    ) || return 1
    while read -r field; do
        case "$field" in
            "User ${check_user:-}:"*) pkg_user="$field" ;;
            versionName=*) pkg_ver=${field#versionName=} ;;
            flags=\[*) pkg_flags=$field ;;
            privateFlags=\[*) pkg_pflags=$field ;;
        esac
    done <<EOF
$pkg_info
EOF
    [ -n "$pkg_ver" ]
}
copy_apk_list() {
    local dest_dir="$1" apk_list="$2" has_base=0 line apk base_name
    while IFS= read -r line; do
        [ -n "$line" ] || continue
        case "$line" in
            package:*) apk=${line#package:} ;;
            *) return 1 ;;
        esac
        [ -s "$apk" ] || return 1
        base_name=${apk##*/}
        case "$base_name" in
            split_*.apk) ;;
            *.apk) has_base=1 ;;
            *) return 1 ;;
        esac
        cp -f "$apk" "$dest_dir/$base_name" && chmod 0644 "$dest_dir/$base_name" || return 1
    done <<EOF
$apk_list
EOF
    [ "$has_base" = 1 ]
}
emit_requested_permissions() {
    sed -nE '/^[[:space:]]*requested permissions:/,/^[[:space:]]*[a-zA-Z0-9_ -]*permissions:/ {
        s/:.*$//
        s/^[[:space:]]*//
        s/[[:space:]]*$//
        /^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$/p
    }'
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
    local dir="$1" manifest="$2" line name file bytes base=0 count=0 ended=0 version=0 seen='|'
    [ -d "$dir" ] && [ ! -L "$dir" ] && [ -f "$manifest" ] && [ ! -L "$manifest" ] && [ -s "$manifest" ] || return 1
    while IFS= read -r line || [ -n "$line" ]; do
        [ "$ended" = 0 ] || return 1
        case "$line" in
            version:?*) [ "$count" = 0 ] && [ "$version" = 0 ] || return 1; version=1; continue ;;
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
has_component_xml() {
    local file
    for file in "$1/system/etc/permissions/privapp-permissions-coogle-$2.xml" \
        "$1/system/etc/sysconfig/coogle-$2.xml"; do
        [ -f "$file" ] && [ ! -L "$file" ] && [ -s "$file" ] || return 1
    done
}
has_auto_payload() {
    has_component_xml "$1" auto &&
        has_apk_set "$1/system/priv-app/AndroidAuto" "$2"
}
# Pairs of staged and final paths. Old values remain recoverable until all
# payloads and manifests have been published. Never discard a failed undo.
publish_group() {
    local work="$1" new dest old index=0 total failed=0
    shift
    total=$#
    [ "$total" -gt 0 ] && [ $((total%2)) = 0 ] || return 1
    for new in "$@"; do
        index=$((index+1))
        [ $((index%2)) = 1 ] || continue
        [ -e "$new" ] || return 1
    done
    index=0
    while [ "$index" -lt "$total" ]; do
        new=$1 dest=$2
        old="$work/previous-$index"
        if [ -e "$dest" ]; then
            mv "$dest" "$old" || break
        fi
        mv "$new" "$dest" || break
        shift 2
        set -- "$@" "$new" "$dest"
        index=$((index+2))
    done
    if [ "$index" = "$total" ]; then
        rm -rf "$work"
        return 0
    fi
    if [ -e "$old" ]; then mv "$old" "$dest" || failed=1; fi
    shift $((total-index))
    index=0
    while [ "$#" -gt 0 ]; do
        new=$1 dest=$2
        old="$work/previous-$index"
        if mv "$dest" "$new"; then
            if [ -e "$old" ]; then mv "$old" "$dest" || failed=1; fi
        else
            failed=1
        fi
        shift 2
        index=$((index+2))
    done
    [ "$failed" = 1 ] || rm -rf "$work"
    return 1
}
caption_hashes() {
    local apk digest values=''
    for apk in "$1"/*.apk; do
        [ -f "$apk" ] && [ ! -L "$apk" ] || return 1
        digest=$(sha256sum "$apk") || return 1
        values="$values${digest%% *}
"
    done
    printf '%s' "$values" | LC_ALL=C sort | paste -sd, -
}
caption_matches() {
    local expected="$2" asi pcs
    [ -n "$expected" ] || return 1
    asi=$(caption_hashes "$1/AndroidSystemIntelligence") &&
        pcs=$(caption_hashes "$1/PrivateComputeServices") &&
        [ -n "$asi" ] && [ -n "$pcs" ] && [ "$asi:$pcs" = "$expected" ]
}
has_caption_payload() {
    local proof="${2%/*}/caption-proof"
    [ -f "$proof" ] && [ ! -L "$proof" ] && [ -s "$proof" ] &&
        has_component_xml "$1" caption &&
        has_apk_set "$1/system/priv-app/AndroidSystemIntelligence" "$2" &&
        has_apk_set "$1/system/priv-app/PrivateComputeServices" "$3"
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
# MediaTek firmware supplies its own enrollment stack, if supported.
is_mediatek() {
    local prop value
    for prop in ro.board.platform ro.hardware ro.soc.manufacturer; do
        value=$(getprop "$prop" 2>/dev/null)
        case "$value" in
            [Mm][Tt][0-9]*|[Mm][Tt][Kk]*|[Mm][Ee][Dd][Ii][Aa][Tt][Ee][Kk]*) return 0 ;;
        esac
    done
    return 1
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
signal_fingerprint() {
    local vendor build
    vendor=$(getprop ro.vendor.build.fingerprint 2>/dev/null)
    build=$(getprop ro.build.fingerprint 2>/dev/null)
    [ -n "$1$vendor$build" ] && printf 'v2:%s:%s:%s\n' "$1" "$vendor" "$build"
}
restore_odm_labels() {
    local bb relative ctx target
    chmod 0755 "$MODDIR/system/odm" "$MODDIR/system/odm/etc" &&
        chmod 0644 "$MODDIR/system/odm/etc/resourcemanager.xml" || return 1
    for relative in odm odm/etc odm/etc/resourcemanager.xml; do
        target="$MODDIR/system/$relative"
        ctx=$(/system/bin/stat -c %C "/$relative" 2>/dev/null) || return 1
        case "$ctx" in u:object_r:*:*) ;; *) return 1 ;; esac
        [ "$(/system/bin/stat -c %C "$target" 2>/dev/null)" != "$ctx" ] || continue
        for bb in /data/adb/ksu/bin/busybox /data/adb/magisk/busybox; do
            [ -x "$bb" ] && "$bb" chcon --reference="/$relative" "$target" 2>/dev/null && break
        done
        if [ "$(/system/bin/stat -c %C "$target" 2>/dev/null)" != "$ctx" ]; then
            /system/bin/chcon "$ctx" "$target" || return 1
            [ "$(/system/bin/stat -c %C "$target" 2>/dev/null)" = "$ctx" ] || return 1
        fi
    done
}
apply_features() {
    local bundled=$hey
    changed=0
    [ "$hey" = 1 ] && is_mediatek && bundled=0
    select_payload 1 system/priv-app/GoogleQuickSearchBox || return 1
    set -- system/product/priv-app/CoogleEnrollmentXGoogle \
        system/product/priv-app/CoogleEnrollmentYGoogle \
        system/framework/com.android.hotwordenrollment.common.util.jar \
        system/etc/sysconfig/coogle-hotword-library.xml \
        system/odm/etc/resourcemanager.xml
    select_group "$bundled" "$@" || return 1
    if [ "$bundled" = 1 ] && ! has_enrollment; then
        hey=0
        select_group 0 "$@" || return 1
    fi
    if [ "$hey" = 1 ] && [ -f "$MODDIR/system/odm/etc/resourcemanager.xml" ]; then
        if restore_odm_labels; then
            if [ "$(cat "$MODDIR/audio-state" 2>/dev/null)" = label-failed ]; then
                printf 'prepared\n' > "$MODDIR/audio-state"
            fi
        else
            select_payload 0 system/odm/etc/resourcemanager.xml || return 1
            rmdir "$MODDIR/system/odm/etc" "$MODDIR/system/odm" 2>/dev/null
            rm -f "$MODDIR/audio-fingerprint"
            printf 'label-failed\n' > "$MODDIR/audio-state"
        fi
    fi
    set -- system/priv-app/AndroidAuto \
        system/etc/permissions/privapp-permissions-coogle-auto.xml \
        system/etc/sysconfig/coogle-auto.xml
    select_group "$auto" "$@" || return 1
    if [ "$auto" = 1 ] && ! has_auto_payload "$MODDIR" "$MODDIR/auto-staged-info"; then
        auto=0
        select_group 0 "$@" || return 1
    fi
    set -- system/priv-app/AndroidSystemIntelligence \
        system/priv-app/PrivateComputeServices \
        system/etc/permissions/privapp-permissions-coogle-caption.xml \
        system/etc/sysconfig/coogle-caption.xml
    select_group "$caption" "$@" || return 1
    if [ "$caption" = 1 ] &&
       { ! has_caption_payload "$MODDIR" "$MODDIR/asi-staged-info" "$MODDIR/pcs-staged-info" ||
         ! caption_matches "$MODDIR/system/priv-app" "$(cat "$MODDIR/caption-proof" 2>/dev/null)"; }; then
        caption=0
        select_group 0 "$@" || return 1
    fi
    # Remove empty mount directories; never remove other payloads or symlinks.
    if [ "$changed" = 1 ]; then
        find "$MODDIR/system" -depth -type d -empty -exec rmdir '{}' \; 2>/dev/null
        mkdir -p "$MODDIR/system"
    fi
}
