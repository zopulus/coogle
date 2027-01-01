#!/system/bin/sh
# Stages user-installed Android Auto as a privileged app with matching allowlist XML.
auto_proof_version=1
AUTO_PACKAGE=com.google.android.projection.gearhead

# The app pins the signing lineage and sends hashes of all APKs. A standalone
# installation can use PackageManager's signer or a previously verified set.
verify_auto_copy() {
    local dir="$1"
    if [ -z "$proof" ]; then
        verify_privapp_copy "$AUTO_PACKAGE" "$apks" "$dir" || return 1
    fi
    verified_auto=$(hash_apks "$dir"/*.apk) && [ -n "$verified_auto" ] || return 1
    [ -z "$proof" ] || { [ "$verified_auto" = "$proof" ] && package_paths_match "$AUTO_PACKAGE" "$apks"; }
}

# A standalone upgrade must not leave an older, unverified group eligible for mounting.
clear_staged_auto() {
    [ "$require_installed" = 0 ] && [ "$live_root" = 0 ] || return 1
    rm -rf "$target_root/system/priv-app/AndroidAuto" \
        "$target_root/optional/system/priv-app/AndroidAuto" \
        "$target_root/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
        "$target_root/optional/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
        "$target_root/system/etc/sysconfig/coogle-auto.xml" \
        "$target_root/optional/system/etc/sysconfig/coogle-auto.xml" \
        "$target_root/auto-staged-info" "$target_root/auto-proof"
}

prepare_android_auto() {
    [ -n "$1" ] && [ "$1" != / ] || return 1
    . "$1/features.sh" || return 1
    stage_component auto stage_auto "$@"
}

stage_auto() {
    local verified_auto="" previous=0 rc
    read_optional_package "$AUTO_PACKAGE" || return 3
    if [ -z "$pkg_apks" ]; then
        [ "$require_installed" != 1 ] || return 2
        clear_staged_auto
        return $?
    fi
    apks=$pkg_apks
    auto_ver=$pkg_ver
    auto_info=$pkg_info

    if [ -z "$proof" ]; then
        trusted_privapp "$AUTO_PACKAGE" || {
            rc=$?
            # Android may omit the signer when there are no verified web domains.
            # Never use this fallback for an explicit signature mismatch.
            [ "$rc" = 3 ] && [ "$require_installed" = 0 ] || return "$rc"
            read_previous_proof auto || return 1
            if [ -z "$proof" ]; then clear_staged_auto; return $?; fi
            previous=1
        }
    fi
    manifest="$target_root/auto-staged-info"
    # Never replace a live mount. A damaged active copy needs a reinstall.
    if [ "$live_root" = 1 ] &&
       [ -d "$target_root/system/priv-app/AndroidAuto" ]; then
        has_auto_payload "$target_root" "$manifest" && auto_matches "$target_root" || return 1
        # Play can update the data APKs while the verified system base stays mounted.
        # Check the current set against the app's fresh proof without overwriting the base.
        if [ -z "$proof" ]; then
            verify_privapp_copy "$AUTO_PACKAGE" "$apks" "$target_root/system/priv-app/AndroidAuto"
            return $?
        fi
        [ "$require_installed" = 1 ] || return 1
        installed_apks_match "$apks" "$proof" && package_paths_match "$AUTO_PACKAGE" "$apks"
        return $?
    fi
    staged_sig=$(printf 'version:%s\n' "$auto_ver"; apk_manifest <<EOF
$apks
EOF
    ) || return 3
    dest_base="$target_root/optional"
    # An update waiting for reboot can already have an active tree. Keep one copy.
    if [ -d "$target_root/system/priv-app/AndroidAuto" ]; then dest_base="$target_root"; fi
    if [ "$(cat "$manifest" 2>/dev/null)" = "$staged_sig" ] &&
       has_auto_payload "$dest_base" "$manifest" &&
       { [ -z "$proof" ] || installed_apks_match "$apks" "$proof"; } &&
       verify_auto_copy "$dest_base/system/priv-app/AndroidAuto" &&
       auto_matches "$target_root" "$verified_auto"; then
        return 0
    fi

    stage="$target_root/.auto-stage"
    reset_stage "$stage" || return 1
    mkdir -p "$stage/AndroidAuto" "$stage/permissions" "$stage/sysconfig" || { rm -rf "$stage"; return 1; }

    copy_apk_list "$stage/AndroidAuto" "$apks" &&
        verify_auto_copy "$stage/AndroidAuto" || {
        rm -rf "$stage"
        # An updated optional package needs a fresh app check after a standalone upgrade.
        if [ "$previous" = 1 ] && [ -n "$verified_auto" ] && [ "$verified_auto" != "$proof" ]; then
            clear_staged_auto
            return $?
        fi
        return 1
    }

    perm_file="$stage/permissions/privapp-permissions-coogle-auto.xml"
    {
        printf '<?xml version="1.0" encoding="utf-8"?>\n<permissions>\n'
        printf '    <privapp-permissions package="%s">\n' "$AUTO_PACKAGE"
        {
            cat <<'BASELINE'
android.permission.ACCESS_NETWORK_STATE
android.permission.ASSOCIATE_COMPANION_DEVICES
android.permission.BLUETOOTH_PRIVILEGED
android.permission.CALL_PRIVILEGED
android.permission.CAPTURE_AUDIO_HOTWORD
android.permission.CAPTURE_AUDIO_OUTPUT
android.permission.CHANGE_COMPONENT_ENABLED_STATE
android.permission.COMPANION_APPROVE_WIFI_CONNECTIONS
android.permission.CONNECTIVITY_USE_RESTRICTED_NETWORKS
android.permission.CONTROL_INCALL_EXPERIENCE
android.permission.DUMP
android.permission.ENTER_CAR_MODE_PRIORITIZED
android.permission.INTERACT_ACROSS_USERS
android.permission.INTERACT_ACROSS_USERS_FULL
android.permission.LOCAL_MAC_ADDRESS
android.permission.LOCATION_HARDWARE
android.permission.MANAGE_ROLLBACKS
android.permission.MANAGE_USB
android.permission.MODIFY_AUDIO_ROUTING
android.permission.MODIFY_DAY_NIGHT_MODE
android.permission.MODIFY_PHONE_STATE
android.permission.OBSERVE_GRANT_REVOKE_PERMISSIONS
android.permission.OVERRIDE_WIFI_CONFIG
android.permission.READ_PRIVILEGED_PHONE_STATE
android.permission.REAL_GET_TASKS
android.permission.REGISTER_CALL_PROVIDER
android.permission.REMOTE_DISPLAY_PROVIDER
android.permission.REQUEST_COMPANION_SELF_MANAGED
android.permission.SEND_SMS_NO_CONFIRMATION
android.permission.START_ACTIVITIES_FROM_BACKGROUND
android.permission.START_TASKS_FROM_RECENTS
android.permission.SUBSTITUTE_NOTIFICATION_APP_NAME
android.permission.SYSTEM_APPLICATION_OVERLAY
android.permission.TOGGLE_AUTOMOTIVE_PROJECTION
android.permission.UPDATE_APP_OPS_STATS
android.permission.UPDATE_DEVICE_STATS
android.permission.UWB_PRIVILEGED
android.permission.WIFI_UPDATE_USABILITY_STATS_SCORE
android.permission.WRITE_SECURE_SETTINGS
BASELINE
            emit_requested_permissions <<EOF
$auto_info
EOF
        } | sort -u | while IFS= read -r perm; do
            [ -n "$perm" ] && printf '        <permission name="%s"/>\n' "$perm"
        done
        printf '    </privapp-permissions>\n</permissions>\n'
    } > "$perm_file" || { rm -rf "$stage"; return 1; }
    [ -s "$perm_file" ] || { rm -rf "$stage"; return 1; }

    sysconfig_file="$stage/sysconfig/coogle-auto.xml"
    cat > "$sysconfig_file" <<EOF || { rm -rf "$stage"; return 1; }
<?xml version="1.0" encoding="utf-8"?>
<config>
    <allow-in-power-save package="$AUTO_PACKAGE"/>
    <allow-in-data-usage-save package="$AUTO_PACKAGE"/>
    <app-link package="$AUTO_PACKAGE"/>
</config>
EOF

    chmod 0755 "$stage/AndroidAuto" "$stage/permissions" "$stage/sysconfig" &&
        chmod 0644 "$perm_file" "$sysconfig_file" || { rm -rf "$stage"; return 1; }

    printf '%s\n' "$staged_sig" > "$stage/info" &&
        printf '%s\n' "$verified_auto" > "$stage/proof" &&
        chmod 0600 "$stage/info" "$stage/proof" &&
        has_apk_set "$stage/AndroidAuto" "$stage/info" || { rm -rf "$stage"; return 1; }

    # Publish the manifest last. Retain parked files until all moves succeed.
    local app="$dest_base/system/priv-app/AndroidAuto"
    local perm="$dest_base/system/etc/permissions/privapp-permissions-coogle-auto.xml"
    local sys="$dest_base/system/etc/sysconfig/coogle-auto.xml"
    mkdir -p "$dest_base/system/priv-app" "$dest_base/system/etc/permissions" "$dest_base/system/etc/sysconfig" &&
        chmod 0755 "$dest_base/system" "$dest_base/system/priv-app" "$dest_base/system/etc" \
            "$dest_base/system/etc/permissions" "$dest_base/system/etc/sysconfig" || { rm -rf "$stage"; return 1; }
    publish_group "$stage" "$stage/AndroidAuto" "$app" \
        "$perm_file" "$perm" "$sysconfig_file" "$sys" "$stage/proof" "$target_root/auto-proof" "$stage/info" "$manifest"
}
