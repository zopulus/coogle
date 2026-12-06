package io.github.zopulus.coogle;

import android.content.Context;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import static io.github.zopulus.coogle.RootShell.run;

/** Root is used only after the user asks to check/install the companion. */
final class CompanionInstaller {
    private static final String DIR="/data/adb/modules/coogle_companion";
    static final int REQUIRED_PAYLOAD_REVISION = 5;
    record CheckResult(String state, boolean autoConfigured) {}
    static CheckResult checkResult() throws Exception {
        String raw = run(statusCommand() + "; if [ -f \"$d/features.conf\" ] && grep -q '^auto=1$' \"$d/features.conf\" 2>/dev/null; then echo AUTO_ON; else echo AUTO_OFF; fi", 20).trim();
        int split = raw.lastIndexOf('\n');
        if (split < 0) throw new UserException(R.string.err_companion_status);
        String autoLine = raw.substring(split + 1).trim();
        String statePart = raw.substring(0, split);
        return new CheckResult(state(statePart), "AUTO_ON".equals(autoLine));
    }
    static String setFeatures(boolean heyGoogle, boolean androidAuto) throws Exception {
        return state(run(controlCommand(heyGoogle, androidAuto), 30));
    }
    static String controlCommand(boolean heyGoogle, boolean androidAuto) {
        String conf = "hey=" + (heyGoogle ? "1" : "0") + "\\nauto=" + (androidAuto ? "1" : "0") + "\\n";
        return "for d in " + DIR + " /data/adb/modules_update/coogle_companion; do "
                + "if [ -f \"$d/features.sh\" ] && grep -q '^controlVersion=1$' \"$d/module.prop\" 2>/dev/null; then "
                + (androidAuto ? "if [ -f \"$d/copy-auto.sh\" ]; then ( . \"$d/copy-auto.sh\"; prepare_android_auto \"$d\" 1 ); rc=$?; "
                        + "if [ \"$rc\" = 2 ]; then echo AUTO_NOT_INSTALLED; exit 0; elif [ \"$rc\" != 0 ]; then exit 1; fi; fi; " : "")
                + "if ! printf '" + conf + "' | cmp -s - \"$d/features.conf\"; then "
                + "printf '" + conf + "' > \"$d/features.conf.tmp\" && "
                + "chmod 0600 \"$d/features.conf.tmp\" && mv -f \"$d/features.conf.tmp\" \"$d/features.conf\" || exit 1; "
                + "[ \"$d\" = " + DIR + " ] && [ -f \"$d/status.sh\" ] && /system/bin/sh \"$d/status.sh\" >/dev/null 2>&1 || true; fi; fi; done; "
                + statusCommand();
    }
    private static String statusCommand() {
        return "d="+DIR+"; pending=0; if [ -f /data/adb/modules_update/coogle_companion/module.prop ]; then "
                + "d=/data/adb/modules_update/coogle_companion; pending=1; fi; "
                + "r=$(sed -n 's/^payloadRevision=//p' \"$d/module.prop\" 2>/dev/null); "
                + "case \"$r\" in ''|*[!0-9]*) r=0;; esac; "
                + "if [ ! -f \"$d/module.prop\" ]; then echo MISSING; "
                + "elif [ -f " + DIR + "/disable ] || [ -f " + DIR + "/remove ] || "
                + "[ -f \"$d/disable\" ] || [ -f \"$d/remove\" ] || [ -f \"$d/component-error\" ] || [ -f \"$d/skip_mount\" ]; then echo DISABLED; "
                + "elif ! grep -q '^controlVersion=1$' \"$d/module.prop\" || [ ! -f \"$d/features.sh\" ] "
                + "|| [ ! -f \"$d/copy-auto.sh\" ] || [ ! -f \"$d/mount-google.sh\" ] || ! [ \"$r\" -ge " + REQUIRED_PAYLOAD_REVISION + " ] 2>/dev/null; then echo UPDATE_REQUIRED; "
                + "elif [ \"$pending\" = 1 ]; then echo PENDING; "
                + "else b=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null); [ -n \"$b\" ] || exit 1; "
                + "a=$(cat \"$d/applied-boot-id\" 2>/dev/null); "
                + "if [ \"$a\" = \"$b\" ]; then echo READY; else echo PENDING; fi; fi";
    }
    private static String state(String output) throws java.io.IOException {
        output = output.trim();
        String state = output.substring(output.lastIndexOf('\n') + 1).trim();
        if ("AUTO_NOT_INSTALLED".equals(state))
            throw new UserException(R.string.err_android_auto_not_installed);
        if (!java.util.Set.of("MISSING", "DISABLED", "PENDING", "READY", "UPDATE_REQUIRED").contains(state))
            throw new UserException(R.string.err_companion_status);
        return state;
    }
    static String installAndSetFeatures(Context context, boolean heyGoogle, boolean androidAuto) throws Exception {
        Path zip = context.getCacheDir().toPath().resolve("coogle-companion.zip");
        try {
            try (InputStream source = context.getAssets().open("coogle-companion.zip")) {
                Files.copy(source, zip, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return state(run("ksud=/data/adb/ksu/bin/ksud; [ -x \"$ksud\" ] || ksud=/data/adb/ksud; "
                    + "\"$ksud\" module install '" + zip.toString().replace("'", "'\\''") + "' && "
                    + "rm -f " + DIR + "/applied-boot-id /data/adb/modules_update/coogle_companion/applied-boot-id && { "
                    + controlCommand(heyGoogle, androidAuto) + "; }", 120));
        } finally {
            try { Files.deleteIfExists(zip); } catch (Exception ignored) {}
        }
    }
    private CompanionInstaller() {}
}
