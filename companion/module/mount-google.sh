#!/system/bin/sh
# Reconcile systemized priv-app directories before the selected metamodule mounts them.
prepare_privapp_dir() {
    local app_dir=$1 nomount_active=$2
    [ -d "$app_dir" ] && [ ! -L "$app_dir" ] && [ ! -L "$app_dir/.replace" ] || return 1
    if [ "$nomount_active" = 1 ]; then
        rm -f "$app_dir/.replace"
    else
        : > "$app_dir/.replace"
    fi
}
prepare_google_mount() {
    local google_dir="$1/system/priv-app/GoogleQuickSearchBox" auto_dir="$1/system/priv-app/AndroidAuto"
    local asi_dir="$1/system/priv-app/AndroidSystemIntelligence" pcs_dir="$1/system/priv-app/PrivateComputeServices"
    local backend nomount_active=0
    has_apk_set "$google_dir" "$1/google-staged-info" || return 1
    if [ -d "$auto_dir" ]; then
        has_auto_payload "$1" "$1/auto-staged-info" || return 1
    fi
    if [ -d "$asi_dir" ] || [ -d "$pcs_dir" ]; then
        has_caption_payload "$1" "$1/asi-staged-info" "$1/pcs-staged-info" || return 1
    fi
    backend=$(readlink -f /data/adb/metamodule 2>/dev/null)
    # NoMount can load its driver later in metamount.sh; version probing is too early here.
    if [ -f "$backend/module.prop" ] && grep -q '^id=nomount$' "$backend/module.prop" &&
       [ ! -f "$backend/disable" ] && [ ! -f "$backend/remove" ] &&
       [ ! -f /data/adb/nomount/disable ]; then
        nomount_active=1
    fi
    prepare_privapp_dir "$google_dir" "$nomount_active" || return 1
    if [ -d "$auto_dir" ]; then
        prepare_privapp_dir "$auto_dir" "$nomount_active" || return 1
    fi
    if [ -d "$asi_dir" ]; then
        prepare_privapp_dir "$asi_dir" "$nomount_active" || return 1
    fi
    if [ -d "$pcs_dir" ]; then
        prepare_privapp_dir "$pcs_dir" "$nomount_active" || return 1
    fi
}
