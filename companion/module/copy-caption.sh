#!/system/bin/sh
# Stages user-installed Android System Intelligence and Private Compute Services as privileged apps.
caption_proof_version=1
ASI_PACKAGE=com.google.android.as
PCS_PACKAGE=com.google.android.as.oss

clean_parked_caption() {
    target_root=$1
    rm -rf "$target_root/system/priv-app/AndroidSystemIntelligence" \
        "$target_root/optional/system/priv-app/AndroidSystemIntelligence" \
        "$target_root/system/priv-app/PrivateComputeServices" \
        "$target_root/optional/system/priv-app/PrivateComputeServices" \
        "$target_root/system/etc/permissions/privapp-permissions-coogle-caption.xml" \
        "$target_root/optional/system/etc/permissions/privapp-permissions-coogle-caption.xml" \
        "$target_root/system/etc/sysconfig/coogle-caption.xml" \
        "$target_root/optional/system/etc/sysconfig/coogle-caption.xml" \
        "$target_root/asi-staged-info" \
        "$target_root/pcs-staged-info" \
        "$target_root/caption-proof"
}

prepare_live_caption() {
    target_root=$1
    require_installed=${2:-0}
    [ -n "$target_root" ] || return 1

    . "$target_root/features.sh" || return 1
    local proof="${3:-}"
    if [ "$require_installed" != 1 ]; then
        # Standalone upgrades may only reuse a previous app-verified APK set.
        proof=$(cat /data/adb/modules/coogle_companion/caption-proof 2>/dev/null) || return 0
    fi
    [ -n "$proof" ] || return 1

    asi_apks=$(cmd package path "$ASI_PACKAGE" 2>/dev/null) || asi_apks=''
    if [ -z "$asi_apks" ]; then
        packages=$(cmd package list packages "$ASI_PACKAGE" 2>/dev/null) || return 3
        for entry in $packages; do
            [ "$entry" != "package:$ASI_PACKAGE" ] || return 3
        done
    fi
    asi_ver=''
    if [ -n "$asi_apks" ]; then
        read_pkg_dump "$ASI_PACKAGE" || return 3
        asi_ver=$pkg_ver
    fi
    case "$asi_ver" in ''|*-stub*)
        [ "$require_installed" != 1 ] || return 2
        clean_parked_caption "$target_root"
        return 0 ;;
    esac

    pcs_apks=$(cmd package path "$PCS_PACKAGE" 2>/dev/null) || pcs_apks=''
    if [ -z "$pcs_apks" ]; then
        packages=$(cmd package list packages "$PCS_PACKAGE" 2>/dev/null) || return 3
        for entry in $packages; do
            [ "$entry" != "package:$PCS_PACKAGE" ] || return 3
        done
    fi
    pcs_ver=''
    if [ -n "$pcs_apks" ]; then
        read_pkg_dump "$PCS_PACKAGE" || return 3
        pcs_ver=$pkg_ver
    fi
    case "$pcs_ver" in ''|*-stub*)
        [ "$require_installed" != 1 ] || return 4
        clean_parked_caption "$target_root"
        return 0 ;;
    esac

    asi_manifest="$target_root/asi-staged-info"
    pcs_manifest="$target_root/pcs-staged-info"
    # Never replace a live mount. A damaged active copy needs a reinstall.
    if [ "$target_root" = "/data/adb/modules/coogle_companion" ] &&
       { [ -d "$target_root/system/priv-app/AndroidSystemIntelligence" ] ||
         [ -d "$target_root/system/priv-app/PrivateComputeServices" ]; }; then
        has_caption_payload "$target_root" "$asi_manifest" "$pcs_manifest" &&
            caption_matches "$target_root/system/priv-app" "$proof"
        return $?
    fi

    asi_sig=$(printf 'version:%s\n' "$asi_ver"; apk_manifest <<EOF
$asi_apks
EOF
    ) || return 3
    pcs_sig=$(printf 'version:%s\n' "$pcs_ver"; apk_manifest <<EOF
$pcs_apks
EOF
    ) || return 3

    dest_base="$target_root/optional"
    if [ -d "$target_root/system/priv-app/AndroidSystemIntelligence" ] ||
       [ -d "$target_root/system/priv-app/PrivateComputeServices" ]; then
        dest_base="$target_root"
    fi

    # The module installer may already have staged this exact verified set.
    if [ "$(cat "$target_root/caption-proof" 2>/dev/null)" = "$proof" ] &&
       [ "$(cat "$asi_manifest" 2>/dev/null)" = "$asi_sig" ] &&
       [ "$(cat "$pcs_manifest" 2>/dev/null)" = "$pcs_sig" ] &&
       has_caption_payload "$dest_base" "$asi_manifest" "$pcs_manifest" &&
       caption_matches "$dest_base/system/priv-app" "$proof"; then
        return 0
    fi

    stage="$target_root/.caption-stage"
    [ ! -e "$stage" ] || return 1
    mkdir -p "$stage/AndroidSystemIntelligence" "$stage/PrivateComputeServices" \
        "$stage/permissions" "$stage/sysconfig" || { rm -rf "$stage"; return 1; }

    copy_apk_list "$stage/AndroidSystemIntelligence" "$asi_apks" &&
        copy_apk_list "$stage/PrivateComputeServices" "$pcs_apks" || {
        rm -rf "$stage"
        return 1
    }

    if ! caption_matches "$stage" "$proof"; then
        rm -rf "$stage"
        [ "$require_installed" != 1 ] && return 0
        return 1
    fi
    printf '%s\n' "$proof" > "$stage/proof" && chmod 0600 "$stage/proof" ||
        { rm -rf "$stage"; return 1; }

    perm_file="$stage/permissions/privapp-permissions-coogle-caption.xml"
    cat > "$perm_file" <<EOF || { rm -rf "$stage"; return 1; }
<?xml version="1.0" encoding="utf-8"?>
<permissions>
    <privapp-permissions package="$ASI_PACKAGE">
        <permission name="android.permission.ACCESS_CONTEXT_HUB"/>
        <permission name="android.permission.ACCESS_NETWORK_STATE"/>
        <permission name="android.permission.ACCESS_TEXT_CLASSIFIER_BY_TYPE"/>
        <permission name="android.permission.ACCESS_ULTRASOUND"/>
        <permission name="android.permission.BLUETOOTH_PRIVILEGED"/>
        <permission name="android.permission.CAPTURE_AUDIO_HOTWORD"/>
        <permission name="android.permission.CAPTURE_AUDIO_OUTPUT"/>
        <permission name="android.permission.CAPTURE_MEDIA_OUTPUT"/>
        <permission name="android.permission.CAPTURE_VOICE_COMMUNICATION_OUTPUT"/>
        <permission name="android.permission.CHANGE_COMPONENT_ENABLED_STATE"/>
        <permission name="android.permission.CONTROL_INCALL_EXPERIENCE"/>
        <permission name="android.permission.EXEMPT_FROM_AUDIO_RECORD_RESTRICTIONS"/>
        <permission name="android.permission.INTERACT_ACROSS_USERS"/>
        <permission name="android.permission.LOCATION_HARDWARE"/>
        <permission name="android.permission.MANAGE_APP_PREDICTIONS"/>
        <permission name="android.permission.MANAGE_CLOUDSEARCH"/>
        <permission name="android.permission.MANAGE_MUSIC_RECOGNITION"/>
        <permission name="android.permission.MANAGE_SOUND_TRIGGER"/>
        <permission name="android.permission.MANAGE_UI_TRANSLATION"/>
        <permission name="android.permission.MODIFY_AUDIO_ROUTING"/>
        <permission name="android.permission.MODIFY_PHONE_STATE"/>
        <permission name="android.permission.MONITOR_DEFAULT_SMS_PACKAGE"/>
        <permission name="android.permission.PACKAGE_USAGE_STATS"/>
        <permission name="android.permission.PERSONAL_CONTEXT_PUBLISH_HINTS"/>
        <permission name="android.permission.PERSONAL_CONTEXT_RECEIVE_HINTS"/>
        <permission name="android.permission.QUERY_ADVANCED_PROTECTION_MODE"/>
        <permission name="android.permission.READ_DEVICE_CONFIG"/>
        <permission name="android.permission.READ_OEM_UNLOCK_STATE"/>
        <permission name="android.permission.READ_SYSTEM_GRAMMATICAL_GENDER"/>
        <permission name="android.permission.REQUEST_NOTIFICATION_ASSISTANT_SERVICE"/>
        <permission name="android.permission.SET_SYSTEM_AUDIO_CAPTION"/>
        <permission name="android.permission.START_ACTIVITIES_FROM_BACKGROUND"/>
        <permission name="android.permission.SUBSTITUTE_NOTIFICATION_APP_NAME"/>
        <permission name="android.permission.SYSTEM_APPLICATION_OVERLAY"/>
        <permission name="android.permission.SYSTEM_CAMERA"/>
        <permission name="android.permission.UNLIMITED_SHORTCUTS_API_CALLS"/>
        <permission name="android.permission.UPDATE_APP_OPS_STATS"/>
        <permission name="android.permission.UPDATE_DEVICE_STATS"/>
        <permission name="android.permission.USE_ON_DEVICE_INTELLIGENCE"/>
        <permission name="android.permission.WRITE_SECURE_SETTINGS"/>
    </privapp-permissions>
    <privapp-permissions package="$PCS_PACKAGE">
        <permission name="android.permission.ACCESS_NETWORK_STATE"/>
        <permission name="android.permission.MANAGE_VIRTUAL_MACHINE"/>
        <permission name="android.permission.PERSONAL_CONTEXT_RECEIVE_INSIGHTS"/>
        <permission name="android.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES"/>
        <permission name="android.permission.READ_DEVICE_CONFIG"/>
        <permission name="android.permission.READ_RESTRICTED_STATS"/>
        <permission name="android.permission.READ_SYSTEM_GRAMMATICAL_GENDER"/>
        <permission name="android.permission.WRITE_SECURE_SETTINGS"/>
    </privapp-permissions>
</permissions>
EOF

    sysconfig_file="$stage/sysconfig/coogle-caption.xml"
    cat > "$sysconfig_file" <<EOF || { rm -rf "$stage"; return 1; }
<?xml version="1.0" encoding="utf-8"?>
<config>
    <feature name="com.google.android.feature.ASI"/>
    <allow-in-power-save package="$ASI_PACKAGE"/>
    <allow-in-power-save package="$PCS_PACKAGE"/>
    <allow-in-data-usage-save package="$PCS_PACKAGE"/>
    <allow-association target="$ASI_PACKAGE" allowed="$PCS_PACKAGE"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.android.bluetooth"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.android.bluetooth.services"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.android.providers.contacts"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.android.providers.media"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.android.providers.telephony"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.android.systemui"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.google.android.bluetooth"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.google.android.bluetooth.services"/>
    <allow-association target="$ASI_PACKAGE" allowed="com.google.android.providers.media.module"/>
</config>
EOF

    chmod 0755 "$stage/AndroidSystemIntelligence" "$stage/PrivateComputeServices" \
        "$stage/permissions" "$stage/sysconfig" &&
        chmod 0644 "$perm_file" "$sysconfig_file" || { rm -rf "$stage"; return 1; }

    printf '%s\n' "$asi_sig" > "$stage/asi-info" &&
        printf '%s\n' "$pcs_sig" > "$stage/pcs-info" &&
        chmod 0600 "$stage/asi-info" "$stage/pcs-info" &&
        has_apk_set "$stage/AndroidSystemIntelligence" "$stage/asi-info" &&
        has_apk_set "$stage/PrivateComputeServices" "$stage/pcs-info" || { rm -rf "$stage"; return 1; }

    local asi_app="$dest_base/system/priv-app/AndroidSystemIntelligence"
    local pcs_app="$dest_base/system/priv-app/PrivateComputeServices"
    local perm="$dest_base/system/etc/permissions/privapp-permissions-coogle-caption.xml"
    local sys="$dest_base/system/etc/sysconfig/coogle-caption.xml"
    mkdir -p "$dest_base/system/priv-app" "$dest_base/system/etc/permissions" "$dest_base/system/etc/sysconfig" &&
        chmod 0755 "$dest_base/system" "$dest_base/system/priv-app" "$dest_base/system/etc" \
            "$dest_base/system/etc/permissions" "$dest_base/system/etc/sysconfig" || { rm -rf "$stage"; return 1; }
    publish_group "$stage" \
        "$stage/AndroidSystemIntelligence" "$asi_app" \
        "$stage/PrivateComputeServices" "$pcs_app" \
        "$perm_file" "$perm" "$sysconfig_file" "$sys" \
        "$stage/asi-info" "$asi_manifest" "$stage/pcs-info" "$pcs_manifest" \
        "$stage/proof" "$target_root/caption-proof"
}
