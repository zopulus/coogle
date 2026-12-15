"""Build the Coogle KernelSU companion module."""
from pathlib import Path
import stat
import zipfile

ROOT = Path(__file__).resolve().parent
VERSION = dict(
    line.strip().split('=', 1)
    for line in (ROOT.parent / 'version.properties').read_text(encoding='utf-8').splitlines()
    if '=' in line and not line.lstrip().startswith('#')
)
OUT = ROOT.parent / 'build' / f"Coogle-Companion-{VERSION['versionName']}.zip"
PAYLOAD_REVISION = int(VERSION['companionRevision'])
EXECUTABLE_SCRIPTS = ('boot-completed.sh', 'setup.sh', 'uninstall.sh', 'prepare-audio.sh', 'status.sh', 'post-fs-data.sh', 'late-load.sh')

def payload():
    files = {}
    # Only ship required payloads; fail immediately if any is missing.
    for name in (
        'system/etc/permissions/coogle-live-translate.xml',
        'system/etc/sysconfig/coogle-hotword-library.xml',
        'system/framework/com.android.hotwordenrollment.common.util.jar',
        'system/product/overlay/CoogleContextualSearch/CoogleContextualSearch.apk',
        'system/product/priv-app/CoogleEnrollmentXGoogle/HotwordEnrollmentXGoogleHEXAGON_WIDEBAND.apk',
        'system/product/priv-app/CoogleEnrollmentYGoogle/HotwordEnrollmentYGoogleHEXAGON_WIDEBAND.apk',
    ):
        files[name] = (ROOT/'module'/name).read_bytes()
    for name in ('patch-audio.awk', 'prepare-audio.sh', 'status.sh', 'hotword-status.awk'):
        path = ROOT/'integration'/name
        files[name] = path.read_bytes().replace(b'\r\n', b'\n')
    for name in ('boot-completed.sh', 'setup.sh', 'uninstall.sh', 'features.sh', 'post-fs-data.sh', 'late-load.sh', 'native-translate.sh', 'copy-google.sh', 'copy-auto.sh', 'mount-google.sh'):
        files[name] = (ROOT/'module'/name).read_bytes().replace(b'\r\n', b'\n')
    installer = '''#!/system/bin/sh
. "$MODPATH/copy-google.sh"
. "$MODPATH/copy-auto.sh"
set_perm_recursive "$MODPATH/system" 0 0 0755 0644
for script in boot-completed.sh setup.sh uninstall.sh prepare-audio.sh status.sh post-fs-data.sh late-load.sh; do
    set_perm "$MODPATH/$script" 0 0 0755
done
for script in features.sh native-translate.sh copy-google.sh copy-auto.sh mount-google.sh patch-audio.awk hotword-status.awk; do
    set_perm "$MODPATH/$script" 0 0 0644
done
/system/bin/sh "$MODPATH/prepare-audio.sh"
. "$MODPATH/features.sh"
load_features /dev/null
if grep -q '^controlVersion=1$' /data/adb/modules/coogle_companion/module.prop 2>/dev/null; then
    load_features /data/adb/modules/coogle_companion/features.conf
fi
if [ "$auto" = 1 ]; then
    prepare_android_auto "$MODPATH" 0 || abort "Cannot stage Android Auto components"
fi
MODDIR=$MODPATH
save_features "$MODPATH/features.conf" || abort "Cannot save component choices"
apply_features || abort "Cannot prepare selected components"
. "$MODPATH/mount-google.sh"
prepare_google_mount "$MODPATH" || abort "Cannot prepare systemized app mount mode"
. "$MODPATH/native-translate.sh"
prepare_native_translation || abort "Cannot prepare native translation configuration"
sys_locale=$(getprop persist.sys.locale 2>/dev/null)
[ -n "$sys_locale" ] || sys_locale=$(getprop ro.product.locale 2>/dev/null)
case "$sys_locale" in
    zh*)
        sed -e '/^name=/d' -e '/^description=/d' "$MODPATH/module.prop" > "$MODPATH/module.prop.tmp" &&
            printf 'name=Coogle 附属模块\ndescription=[⏳待重启检测]\n' >> "$MODPATH/module.prop.tmp" &&
            chmod 0644 "$MODPATH/module.prop.tmp" &&
            mv -f "$MODPATH/module.prop.tmp" "$MODPATH/module.prop"
        ;;
esac
ui_print "Google system app, enrollment and DSP support combined. Reboot required."
ui_print "Hey Google follows the Coogle switch; live translation enables automatically after reboot."
'''
    files['customize.sh'] = installer.encode()
    files['module.prop'] = ('id=coogle_companion\nname=Coogle Companion\n'
                            f"version={VERSION['versionName']}\nversionCode={VERSION['versionCode']}\n"
                            'controlVersion=1\n'
                            f'payloadRevision={PAYLOAD_REVISION}\nauthor=zopulus\ndescription=[⏳Pending reboot]\n').encode()
    return files

def build():
    from build_contextual_overlay import build as build_overlay
    build_overlay()
    files = payload()
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(OUT, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name,data in sorted(files.items()):
            info = zipfile.ZipInfo(name)
            info.create_system = 3
            info.external_attr = (stat.S_IFREG | (0o755 if name in EXECUTABLE_SCRIPTS or name == 'customize.sh' else 0o644)) << 16
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info,data)
    print(f'{OUT} ({OUT.stat().st_size} bytes)')

def verify_apk(apk):
    with zipfile.ZipFile(apk) as archive:
        if archive.read('assets/coogle-companion.zip') != OUT.read_bytes():
            raise SystemExit('Embedded companion differs from ' + str(OUT))

if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser()
    actions = parser.add_mutually_exclusive_group()
    actions.add_argument('--embed', action='store_true')
    actions.add_argument('--verify-apk', type=Path)
    args = parser.parse_args()
    if args.verify_apk:
        verify_apk(args.verify_apk)
    else:
        build()
        if args.embed:
            from shutil import copyfile
            copyfile(OUT, ROOT.parent / 'app/src/main/assets/coogle-companion.zip')
