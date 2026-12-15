#!/system/bin/sh
# Stages user-installed Android Auto as a privileged app with matching allowlist XML.
AUTO_PACKAGE=com.google.android.projection.gearhead

prepare_android_auto() {
    target_root=$1
    require_installed=${2:-0}
    [ -n "$target_root" ] || return 1

    apks=$(cmd package path "$AUTO_PACKAGE" 2>/dev/null) || apks=''
    if [ -z "$apks" ]; then
        # Confirm absence separately before treating a failed query as an uninstall.
        packages=$(cmd package list packages "$AUTO_PACKAGE" 2>/dev/null) || return 1
        [ -z "$packages" ] || return 1
    fi
    ver_name=''
    if [ -n "$apks" ]; then
        active_dump=$(dumpsys -t 10 package "$AUTO_PACKAGE" 2>/dev/null) || return 1
        active_dump=$(printf '%s\n' "$active_dump" | sed '/^[[:space:]]*Hidden system packages:/,$d')
        ver_name=$(printf '%s\n' "$active_dump" | sed -n 's/^[[:space:]]*versionName=//p' | head -n 1)
        [ -n "$ver_name" ] || return 1
    fi
    case "$ver_name" in ''|*-stub*)
        if [ "$require_installed" = 1 ]; then
            echo AUTO_NOT_INSTALLED
            return 2
        fi
        rm -rf "$target_root/system/priv-app/AndroidAuto" \
            "$target_root/optional/system/priv-app/AndroidAuto" \
            "$target_root/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
            "$target_root/optional/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
            "$target_root/system/etc/sysconfig/coogle-auto.xml" \
            "$target_root/optional/system/etc/sysconfig/coogle-auto.xml" \
            "$target_root/auto-staged-info"
        return 0 ;;
    esac

    . "$target_root/features.sh" || return 1
    manifest="$target_root/auto-staged-info"
    # Never replace a live mount. A damaged active copy needs a reinstall.
    if [ "$target_root" = "/data/adb/modules/coogle_companion" ] &&
       [ -d "$target_root/system/priv-app/AndroidAuto" ]; then
        has_auto_payload "$target_root" "$manifest"
        return $?
    fi
    staged_sig=$(printf 'version:%s\n%s\nend' "$ver_name" "$apks")
    if [ "$(cat "$manifest" 2>/dev/null)" = "$staged_sig" ] &&
       { has_auto_payload "$target_root" "$manifest" ||
         has_auto_payload "$target_root/optional" "$manifest"; }; then
        return 0
    fi
    dest_base="$target_root/optional"
    # An update waiting for reboot can already have an active tree. Keep one copy.
    if [ -d "$target_root/system/priv-app/AndroidAuto" ]; then dest_base="$target_root"; fi

    stage="$target_root/.auto-stage"
    rm -rf "$stage" && mkdir -p "$stage/AndroidAuto" "$stage/permissions" "$stage/sysconfig" || return 1

    has_base=0
    while IFS= read -r line; do
        [ -n "$line" ] || continue
        case "$line" in
            package:*) apk=${line#package:} ;;
            *) rm -rf "$stage"; return 1 ;;
        esac
        [ -s "$apk" ] || { rm -rf "$stage"; return 1; }
        base_name=${apk##*/}
        case "$base_name" in
            split_*.apk) ;;
            *.apk) has_base=1 ;;
            *) rm -rf "$stage"; return 1 ;;
        esac
        cp -f "$apk" "$stage/AndroidAuto/$base_name" && chmod 0644 "$stage/AndroidAuto/$base_name" || {
            rm -rf "$stage"
            return 1
        }
    done <<EOF
$apks
EOF
    [ "$has_base" = 1 ] || { rm -rf "$stage"; return 1; }

    requested_perms=$(printf '%s\n' "$active_dump" | sed -n '/^[[:space:]]*requested permissions:/,/^[[:space:]]*[a-zA-Z0-9_ -]*permissions:/p' |
        sed -e '1d' -e '$d' -e 's/:.*$//' -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' |
        grep -E '^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$' || true)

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
            [ -n "$requested_perms" ] && printf '%s\n' "$requested_perms"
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
        chmod 0600 "$stage/info" &&
        has_apk_set "$stage/AndroidAuto" "$stage/info" || { rm -rf "$stage"; return 1; }

    # Publish the manifest last. Retain parked files until all moves succeed.
    local app="$dest_base/system/priv-app/AndroidAuto"
    local perm="$dest_base/system/etc/permissions/privapp-permissions-coogle-auto.xml"
    local sys="$dest_base/system/etc/sysconfig/coogle-auto.xml"
    mkdir -p "$dest_base/system/priv-app" "$dest_base/system/etc/permissions" "$dest_base/system/etc/sysconfig" &&
        chmod 0755 "$dest_base/system" "$dest_base/system/priv-app" "$dest_base/system/etc" \
            "$dest_base/system/etc/permissions" "$dest_base/system/etc/sysconfig" || return 1
    if { [ ! -e "$app" ] || mv "$app" "$stage/old-app"; } &&
       { [ ! -e "$perm" ] || mv "$perm" "$stage/old-perm"; } &&
       { [ ! -e "$sys" ] || mv "$sys" "$stage/old-sys"; } &&
       mv "$stage/AndroidAuto" "$app" && mv "$perm_file" "$perm" && mv "$sysconfig_file" "$sys" &&
       [ ! -d "$manifest" ] && mv -f "$stage/info" "$manifest"; then
        rm -rf "$stage"
        return 0
    fi
    [ -e "$stage/AndroidAuto" ] || mv "$app" "$stage/AndroidAuto"
    [ -e "$perm_file" ] || mv "$perm" "$perm_file"
    [ -e "$sysconfig_file" ] || mv "$sys" "$sysconfig_file"
    [ ! -e "$stage/old-app" ] || mv "$stage/old-app" "$app"
    [ ! -e "$stage/old-perm" ] || mv "$stage/old-perm" "$perm"
    [ ! -e "$stage/old-sys" ] || mv "$stage/old-sys" "$sys"
    return 1
}
