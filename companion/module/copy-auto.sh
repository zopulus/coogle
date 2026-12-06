#!/system/bin/sh
# Stages user-installed Android Auto as a privileged app with matching allowlist XML.
AUTO_PACKAGE=com.google.android.projection.gearhead

prepare_android_auto() {
    target_root=$1
    require_installed=${2:-0}
    [ -n "$target_root" ] || return 1

    apks=$(cmd package path "$AUTO_PACKAGE" 2>/dev/null) || {
        [ "$require_installed" = 1 ] && return 1 || return 0
    }
    pkg_dump=''
    ver_name=''
    if [ -n "$apks" ]; then
        pkg_dump=$(dumpsys -t 10 package "$AUTO_PACKAGE" 2>/dev/null)
        ver_name=$(printf '%s\n' "$pkg_dump" | sed -n 's/^[[:space:]]*versionName=//p' | head -n 1)
    fi
    is_full_auto=1
    case "$ver_name" in
        ''|*-stub*) is_full_auto=0 ;;
    esac
    if [ -z "$apks" ] || [ "$is_full_auto" = 0 ]; then
        if [ "$require_installed" = 1 ]; then
            echo AUTO_NOT_INSTALLED
            return 2
        fi
        rm -rf "$target_root/system/priv-app/AndroidAuto" \
            "$target_root/optional/system/priv-app/AndroidAuto" \
            "$target_root/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
            "$target_root/optional/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
            "$target_root/system/etc/sysconfig/coogle-auto.xml" \
            "$target_root/optional/system/etc/sysconfig/coogle-auto.xml"
        return 0
    fi

    if { [ "$target_root" = "/data/adb/modules/coogle_companion" ] ||
         [ "$target_root" = "/data/adb/modules_update/coogle_companion" ]; } &&
       [ -d "$target_root/system/priv-app/AndroidAuto" ] &&
       [ -s "$target_root/system/etc/permissions/privapp-permissions-coogle-auto.xml" ]; then
        return 0
    fi
    dest_base="$target_root/optional"
    other_base="$target_root"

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
        [ "$base_name" = "base.apk" ] && has_base=1
        cp -f "$apk" "$stage/AndroidAuto/$base_name" && chmod 0644 "$stage/AndroidAuto/$base_name" || {
            rm -rf "$stage"
            return 1
        }
    done <<EOF
$apks
EOF
    if [ "$has_base" != 1 ]; then
        first_apk=$(find "$stage/AndroidAuto" -maxdepth 1 -type f -name '*.apk' | head -n 1)
        [ -n "$first_apk" ] || { rm -rf "$stage"; return 1; }
    fi

    requested_perms=$(printf '%s\n' "$pkg_dump" | sed -n '/^[[:space:]]*requested permissions:/,/^[[:space:]]*[a-zA-Z0-9_ -]*permissions:/p' |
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

    rm -rf "$other_base/system/priv-app/AndroidAuto" \
        "$other_base/system/etc/permissions/privapp-permissions-coogle-auto.xml" \
        "$other_base/system/etc/sysconfig/coogle-auto.xml"

    mkdir -p "$dest_base/system/priv-app" "$dest_base/system/etc/permissions" "$dest_base/system/etc/sysconfig" &&
        chmod 0755 "$dest_base/system" "$dest_base/system/priv-app" "$dest_base/system/etc" \
            "$dest_base/system/etc/permissions" "$dest_base/system/etc/sysconfig" &&
        rm -rf "$dest_base/system/priv-app/AndroidAuto" &&
        mv -f "$stage/AndroidAuto" "$dest_base/system/priv-app/AndroidAuto" &&
        mv -f "$perm_file" "$dest_base/system/etc/permissions/privapp-permissions-coogle-auto.xml" &&
        mv -f "$sysconfig_file" "$dest_base/system/etc/sysconfig/coogle-auto.xml" || {
        rm -rf "$stage"
        return 1
    }
    rm -rf "$stage"
    return 0
}
