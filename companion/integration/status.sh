#!/system/bin/sh
MODDIR=${0%/*}
. "$MODDIR/features.sh" || exit 1
# A timeout is not evidence of a failed mount. Allow one fresh check on app request.
check_privapps() {
    local feature=$1 package result=ready
    shift
    for package in "$@"; do
        if ! read_pkg_dump "$package" 4; then
            result=unknown
            continue
        fi
        case "$pkg_ver" in *-stub*) result=failed; break ;; esac
        case "$pkg_flags" in *' SYSTEM '*) ;; *) result=failed; break ;; esac
        case "$pkg_pflags" in *' PRIVILEGED '*) ;; *) result=failed; break ;; esac
        case " $pkg_user " in
            *' installed=false '*|*' hidden=true '*|*' suspended=true '*|*' enabled='[234]' '*)
                result=failed; break ;;
            *' installed=true '*) ;;
            *) result=unknown; continue ;;
        esac
        case " $pkg_user " in
            *' enabled='[01]' '*) ;;
            *) result=unknown ;;
        esac
    done
    if [ "$result" = ready ] &&
       { [ ! -s "/system/etc/permissions/privapp-permissions-coogle-$feature.xml" ] ||
         [ ! -s "/system/etc/sysconfig/coogle-$feature.xml" ]; }; then
        result=failed
    fi
    printf '%s\n' "$result" > "$MODDIR/$feature-status.tmp.$$" &&
        mv -f "$MODDIR/$feature-status.tmp.$$" "$MODDIR/$feature-status" || exit 1
    component_status=$result
}
enrollment_packages_installed() {
    cmd package path com.android.hotwordenrollment.xgoogle 2>/dev/null | grep -q '^package:' &&
        cmd package path com.android.hotwordenrollment.okgoogle 2>/dev/null | grep -q '^package:'
}
sys_locale=$(getprop persist.sys.locale 2>/dev/null)
[ -n "$sys_locale" ] || sys_locale=$(getprop ro.product.locale 2>/dev/null)
case "$sys_locale" in
    zh*) is_zh=1; mod_name='Coogle 附属模块' ;;
    *) is_zh=0; mod_name='Coogle Companion' ;;
esac
if [ -f "$MODDIR/component-error" ]; then
    if [ "$is_zh" = 1 ]; then description='[⚠️组件准备失败，挂载已暂停]'
    else description='[⚠️Component setup failed, mount paused]'; fi
elif [ -f "$MODDIR/skip_mount" ]; then
    if [ "$is_zh" = 1 ]; then description='[⏸️挂载已暂停]'
    else description='[⏸️Mount paused]'; fi
else
    load_features "$MODDIR/applied-features.conf" || exit 1
    if [ "$is_zh" = 1 ]; then
        google_status='⚠️Google未固化'
        enrollment='⚠️注册组件未就绪'
    else
        google_status='⚠️Google not systemized'
        enrollment='⚠️Enrollment not ready'
    fi
    flags=$(dumpsys -t 4 package com.google.android.googlequicksearchbox 2>/dev/null | grep -m 1 '^    flags=\[')
    if printf '%s\n' "$flags" | grep -q '[[:space:]]SYSTEM[[:space:]]'; then
        if [ "$is_zh" = 1 ]; then google_status='✅Google系统应用'
        else google_status='✅Google system app'; fi
    fi
    if [ "$hey" = 0 ]; then
        if [ "$is_zh" = 1 ]; then enrollment='⏸️Hey Google未修补'
        else enrollment='⏸️Hey Google disabled'; fi
    elif is_mediatek; then
        if enrollment_packages_installed; then
            if [ "$is_zh" = 1 ]; then enrollment='检测到系统注册组件'
            else enrollment='System enrollment detected'; fi
        else
            if [ "$is_zh" = 1 ]; then enrollment='⚠️未检测到完整的系统注册组件'
            else enrollment='⚠️System enrollment missing or incomplete'; fi
        fi
    else
        if enrollment_packages_installed &&
           cmd package list libraries 2>/dev/null | grep -Fq 'com.android.hotwordenrollment.common.util'; then
            if [ "$is_zh" = 1 ]; then enrollment='✅注册组件已加载'
            else enrollment='✅Enrollment loaded'; fi
        fi
        case "$(cat "$MODDIR/audio-state" 2>/dev/null)" in
            unsupported|missing|inherited-overlay|io-failed|label-failed)
                if [ "$is_zh" = 1 ]; then enrollment="$enrollment | ⚠️音频配置未应用"
                else enrollment="$enrollment | ⚠️Audio configuration not applied"; fi ;;
        esac
    fi
    if [ "$auto" = 1 ] || [ "$caption" = 1 ]; then
        check_user=$(am get-current-user 2>/dev/null)
        case "$check_user" in ''|*[!0-9]*) check_user='' ;; esac
    fi
    auto_status=''
    if [ "$auto" = 1 ]; then
        check_privapps auto com.google.android.projection.gearhead
        case "$component_status" in
            ready) if [ "$is_zh" = 1 ]; then auto_status=' | ✅Android Auto系统应用'
                   else auto_status=' | ✅Android Auto system app'; fi ;;
            unknown) if [ "$is_zh" = 1 ]; then auto_status=' | ⏳Android Auto状态未知'
                     else auto_status=' | ⏳Android Auto status unknown'; fi ;;
            failed)
                case "$pkg_ver" in
                    *-stub*) if [ "$is_zh" = 1 ]; then auto_status=' | ⚠️Android Auto仅预装占位版'
                             else auto_status=' | ⚠️Android Auto stub only'; fi ;;
                    *) if [ "$is_zh" = 1 ]; then auto_status=' | ⚠️Android Auto不可用'
                       else auto_status=' | ⚠️Android Auto unavailable'; fi ;;
                esac ;;
        esac
    fi
    caption_status=''
    if [ "$caption" = 1 ]; then
        check_privapps caption com.google.android.as com.google.android.as.oss
        case "$component_status" in
            ready) if [ "$is_zh" = 1 ]; then caption_status=' | ✅实时字幕系统应用'
                   else caption_status=' | ✅Live Caption system apps'; fi ;;
            unknown) if [ "$is_zh" = 1 ]; then caption_status=' | ⏳实时字幕状态未知'
                     else caption_status=' | ⏳Live Caption status unknown'; fi ;;
            failed) if [ "$is_zh" = 1 ]; then caption_status=' | ⚠️实时字幕不可用'
                    else caption_status=' | ⚠️Live Caption unavailable'; fi ;;
        esac
    fi
    description="[$google_status$auto_status$caption_status | $enrollment]"
    # Only stable facts from this boot belong in the module manager.
    if { [ -f "$MODDIR/auto-pending" ] && grep -qx auto=1 "$MODDIR/features.conf"; } ||
       { [ -f "$MODDIR/caption-pending" ] && grep -qx caption=1 "$MODDIR/features.conf"; }; then
        if [ "$is_zh" = 1 ]; then description="$description [组件已恢复，重启后生效]"
        else description="$description [Components restored, restart required]"; fi
    elif [ -f "$MODDIR/boot-request.conf" ] &&
       ! cmp -s "$MODDIR/boot-request.conf" "$MODDIR/applied-features.conf"; then
        if [ "$is_zh" = 1 ]; then description="$description [⚠️部分组件不完整，请重新安装]"
        else description="$description [⚠️Missing components, reinstall required]"; fi
    fi
fi
if ! grep -Fqx "description=$description" "$MODDIR/module.prop" || ! grep -Fqx "name=$mod_name" "$MODDIR/module.prop"; then
    tmp="$MODDIR/module.prop.tmp.$$"
    sed -e '/^description=/d' -e '/^name=/d' "$MODDIR/module.prop" > "$tmp" &&
        printf 'name=%s\ndescription=%s\n' "$mod_name" "$description" >> "$tmp" &&
        chmod 0644 "$tmp" &&
        mv -f "$tmp" "$MODDIR/module.prop" || { rm -f "$tmp"; exit 1; }
fi
printf '%s\n' "$description"
