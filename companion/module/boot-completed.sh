#!/system/bin/sh
MODDIR=${0%/*}
boot_id=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
if [ ! -f "$MODDIR/component-error" ] && [ ! -f "$MODDIR/skip_mount" ] &&
   [ -n "$boot_id" ] && [ "$(cat "$MODDIR/applied-boot-id" 2>/dev/null)" = "$boot_id" ]; then
    # Binder shell commands require pipe FDs rather than module-directory FDs.
    /system/bin/sh "$MODDIR/setup.sh" 2>&1 | cat > /dev/null
fi
/system/bin/sh "$MODDIR/status.sh" > /dev/null 2>&1
