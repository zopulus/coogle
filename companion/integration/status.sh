#!/system/bin/sh
MODDIR=${0%/*}
. "$MODDIR/features.sh"
load_features "$MODDIR/applied-features.conf"
sys_locale=$(getprop persist.sys.locale 2>/dev/null)
[ -n "$sys_locale" ] || sys_locale=$(getprop ro.product.locale 2>/dev/null)
case "$sys_locale" in
    zh*) is_zh=1; mod_name='Coogle 附属模块' ;;
    *) is_zh=0; mod_name='Coogle Companion' ;;
esac
if [ -f "$MODDIR/component-error" ]; then
    if [ "$is_zh" = 1 ]; then description='[⚠️组件准备失败，挂载已暂停]'
    else description='[⚠️Component setup failed, mount paused]'; fi
else
    if [ "$is_zh" = 1 ]; then
        google_status='⚠️Google未固化'
        enrollment='⚠️注册组件未就绪'
    else
        google_status='⚠️Google not systemized'
        enrollment='⚠️Enrollment not ready'
    fi
    flags=$(dumpsys -t 10 package com.google.android.googlequicksearchbox 2>/dev/null | grep -m 1 '^    flags=\[')
    if printf '%s\n' "$flags" | grep -q '[[:space:]]SYSTEM[[:space:]]'; then
        if [ "$is_zh" = 1 ]; then google_status='✅Google系统应用'
        else google_status='✅Google system app'; fi
    fi
    if [ "$hey" = 0 ]; then
        if [ "$is_zh" = 1 ]; then enrollment='⏸️Hey Google未修补'
        else enrollment='⏸️Hey Google disabled'; fi
    else
        library=$(cmd package list libraries 2>/dev/null)
        if cmd package path com.android.hotwordenrollment.xgoogle 2>/dev/null | grep -q '^package:' &&
           cmd package path com.android.hotwordenrollment.okgoogle 2>/dev/null | grep -q '^package:' &&
           printf '%s\n' "$library" | grep -q 'com.android.hotwordenrollment.common.util'; then
            if [ "$is_zh" = 1 ]; then enrollment='✅注册组件已加载'
            else enrollment='✅Enrollment loaded'; fi
        fi
        case "$(cat "$MODDIR/audio-state" 2>/dev/null)" in
            unsupported|missing|inherited-overlay|io-failed|label-failed)
                if [ "$is_zh" = 1 ]; then enrollment="$enrollment | ⚠️音频配置未应用"
                else enrollment="$enrollment | ⚠️Audio configuration not applied"; fi ;;
        esac
    fi
    provider=$(cmd overlay lookup android android:string/config_defaultContextualSearchPackageName 2>/dev/null)
    capability=$(cmd package has-feature com.google.android.feature.CONTEXTUAL_SEARCH_LIVE_TRANSLATE 0 2>/dev/null)
    if [ "$provider" = com.google.android.googlequicksearchbox ] && [ "$capability" = true ] &&
        [ ! -f "$MODDIR/translation-error" ]; then
        if [ "$is_zh" = 1 ]; then translation='✅实时翻译配置已生效'
        else translation='✅Live Translate active'; fi
    elif grep -qx 'probe-failed' "$MODDIR/translation-error" 2>/dev/null; then
        if [ "$is_zh" = 1 ]; then translation='⏳实时翻译检测失败，下次启动重试'
        else translation='⏳Live Translate check failed, retry on reboot'; fi
    elif [ -f "$MODDIR/translation-error" ]; then
        if [ "$is_zh" = 1 ]; then translation='⚠️实时翻译覆盖配置不兼容'
        else translation='⚠️Live Translate overlay incompatible'; fi
    else
        if [ "$is_zh" = 1 ]; then translation='⚠️实时翻译配置未生效'
        else translation='⚠️Live Translate inactive'; fi
    fi
    auto_status=''
    if [ "$auto" = 1 ]; then
        auto_dump=$(dumpsys -t 10 package com.google.android.projection.gearhead 2>/dev/null) || auto_dump=''
        auto_dump=$(printf '%s\n' "$auto_dump" | sed '/^[[:space:]]*Hidden system packages:/,$d')
        auto_flags=$(printf '%s\n' "$auto_dump" | grep -m 1 '^[[:space:]]*flags=\[')
        auto_pflags=$(printf '%s\n' "$auto_dump" | grep -m 1 '^[[:space:]]*privateFlags=\[')
        auto_ver=$(printf '%s\n' "$auto_dump" | sed -n 's/^[[:space:]]*versionName=//p' | head -n 1)
        case "$auto_ver" in
            '')
                if [ "$is_zh" = 1 ]; then auto_status=' | ⏳Android Auto状态未知'
                else auto_status=' | ⏳Android Auto status unknown'; fi
                ;;
            *-stub*)
                if [ "$is_zh" = 1 ]; then auto_status=' | ⚠️Android Auto仅预装占位版'
                else auto_status=' | ⚠️Android Auto stub only'; fi
                ;;
            *)
                if printf '%s\n' "$auto_flags" | grep -q '[[:space:]]SYSTEM[[:space:]]' &&
                   printf '%s\n' "$auto_pflags" | grep -q '[[:space:]]PRIVILEGED[[:space:]]'; then
                    if [ "$is_zh" = 1 ]; then auto_status=' | ✅Android Auto系统应用'
                    else auto_status=' | ✅Android Auto system app'; fi
                else
                    if [ "$is_zh" = 1 ]; then auto_status=' | ⚠️Android Auto未固化'
                    else auto_status=' | ⚠️Android Auto not systemized'; fi
                fi
                ;;
        esac
    fi
    description="[$google_status$auto_status | $enrollment | $translation]"
    # Only stable facts from this boot belong in the module manager.
    if [ -f "$MODDIR/boot-request.conf" ] &&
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
