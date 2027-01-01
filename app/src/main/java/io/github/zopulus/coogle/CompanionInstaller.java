package io.github.zopulus.coogle;

import android.content.Context;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import static io.github.zopulus.coogle.RootShell.run;

/** Privileged operations for companion state, installation and configuration. */
final class CompanionInstaller {
    private static final String DIR="/data/adb/modules/coogle_companion";
    static final int REQUIRED_PAYLOAD_REVISION = 5;
    private static final int CAPTION_PAYLOAD_REVISION = 13;
    record CheckResult(String state, boolean hey, boolean auto, boolean caption) {}
    static CheckResult checkResult() throws Exception {
        String raw = run("recheck=1; " + statusCommand() + """
                printf 'CONFIG\\n'
                sed -e "s/^auto=1$/auto=$auto_ok/" -e "s/^caption=1$/caption=$caption_ok/" "$d/$config" 2>/dev/null || true
                """, 25).trim();
        int split = raw.lastIndexOf("\nCONFIG");
        if (split < 0) throw new UserException(R.string.err_companion_status);
        String state = state(raw.substring(0, split));
        String config = raw.substring(split + "\nCONFIG".length()).trim();
        if (CompanionSettings.installed(state) && !config.matches("hey=[01]\\nauto=[01](\\ncaption=[01])?"))
            throw new UserException(R.string.err_companion_status);
        boolean hey = false, auto = false, caption = false;
        for (String line : config.split("\n")) {
            switch (line) {
                case "hey=1" -> hey = true;
                case "auto=1" -> auto = true;
                case "caption=1" -> caption = true;
            }
        }
        return new CheckResult(state, hey, auto, caption);
    }
    // Only queried on demand. Never persist the live detector state in module.prop.
    static String detectorState() throws Exception {
        return run("d=" + DIR + "; [ -s \"$d/hotword-status.awk\" ] || exit 1; "
                + "set -o pipefail; dumpsys -t 4 voiceinteraction 2>/dev/null | "
                + "if [ -x /data/adb/ksu/bin/busybox ]; then /data/adb/ksu/bin/busybox awk -f \"$d/hotword-status.awk\"; "
                + "else awk -f \"$d/hotword-status.awk\"; fi", 7).trim();
    }

    // Persist one private undo record per module. A stale record cannot match another save.
    static final class Change {
        private final String id = java.util.UUID.randomUUID().toString();
        private boolean started;
        String apply(Context context, boolean hey, boolean auto, boolean stageAuto, boolean caption, boolean stageCaption) throws Exception {
            String captionProof = stageCaption ? PrivilegedPackages.captionProof(context) : "";
            String autoProof = stageAuto ? PrivilegedPackages.autoProof(context) : "";
            started = true;
            String result = run("tx=" + id + "; " + controlCommand(hey, auto, autoProof, caption, captionProof), 60);
            String trimmed = result.trim();
            // Preparation errors are returned before either configuration is touched.
            if (trimmed.startsWith("AUTO_") || trimmed.startsWith("CAPTION_")) started = false;
            return state(result);
        }
        void rollback() throws Exception {
            if (!started) return;
            run("for d in " + DIR + " /data/adb/modules_update/coogle_companion; do "
                    + "old=$d/features.previous; [ -f \"$old\" ] || continue; "
                    + "[ \"$(head -n 1 \"$old\")\" = " + id + " ] || continue; "
                    + "if [ \"$(sed -n '2p' \"$old\")\" = absent ]; then rm -f \"$d/features.conf\" || exit 1; "
                    + "else tail -n +2 \"$old\" > \"$d/features.conf.tmp\" && chmod 0600 \"$d/features.conf.tmp\" "
                    + "&& mv -f \"$d/features.conf.tmp\" \"$d/features.conf\" || exit 1; fi; "
                    + "rm -f \"$old\" || exit 1; done; exit 0", 20);
        }
    }
    private static String controlCommand(boolean heyGoogle, boolean androidAuto, String autoProof,
                                         boolean liveCaption, String captionProof) {
        String legacyConf = "hey=" + (heyGoogle ? "1" : "0") + "\\nauto=" + (androidAuto ? "1" : "0") + "\\n";
        String fullConf = legacyConf + "caption=" + (liveCaption ? "1" : "0") + "\\n";
        // Only the pending module will be mounted on the next boot. Stage there first
        // so an older live script cannot block the upgrade. Keep both configs in sync.
        String selectTarget = "t=" + DIR + "; if [ -f /data/adb/modules_update/coogle_companion/module.prop ]; then "
                + "t=/data/adb/modules_update/coogle_companion; fi; ";
        StringBuilder stage = new StringBuilder();
        if (!autoProof.isEmpty() || !captionProof.isEmpty()) {
            stage.append(selectTarget);
        }
        if (!captionProof.isEmpty()) {
            stage.append("if [ -f \"$t/module.prop\" ] && { ! grep -q '^caption_proof_version=1$' \"$t/copy-caption.sh\" 2>/dev/null || ")
                    .append("[ \"$(sed -n 's/^payloadRevision=//p' \"$t/module.prop\")\" -lt ")
                    .append(CAPTION_PAYLOAD_REVISION).append(" ] 2>/dev/null; }; then ")
                    .append("echo CAPTION_UPDATE_REQUIRED; exit 0; fi; ");
        }
        if (!autoProof.isEmpty()) {
            stage.append("if [ -f \"$t/module.prop\" ]; then ")
                    .append("r=$(sed -n 's/^payloadRevision=//p' \"$t/module.prop\"); ")
                    .append("if ! [ \"$r\" -ge 18 ] 2>/dev/null || ! grep -qx controlVersion=1 \"$t/module.prop\" || ")
                    .append("! [ -f \"$t/copy-auto.sh\" ] || ! grep -qx 'auto_proof_version=1' \"$t/copy-auto.sh\"; ")
                    .append("then echo AUTO_UPDATE_REQUIRED; exit 0; fi; ")
                    .append("( . \"$t/copy-auto.sh\" && prepare_android_auto \"$t\" 1 '" + autoProof + "' ); case $? in ")
                    .append("0) ;; 2) echo AUTO_NOT_INSTALLED; exit 0;; 3) echo AUTO_QUERY_FAILED; exit 0;; ")
                    .append("*) echo AUTO_STAGE_FAILED; exit 0;; esac; fi; ");
        }
        if (!captionProof.isEmpty()) {
            stage.append("if [ -f \"$t/copy-caption.sh\" ] && grep -q '^controlVersion=1$' \"$t/module.prop\"; then ")
                    .append("( . \"$t/copy-caption.sh\" && prepare_live_caption \"$t\" 1 '" + captionProof + "' ); case $? in ")
                    .append("0) ;; 2) echo CAPTION_ASI_MISSING; exit 0;; 3) echo CAPTION_QUERY_FAILED; exit 0;; ")
                    .append("4) echo CAPTION_PCS_MISSING; exit 0;; *) echo CAPTION_STAGE_FAILED; exit 0;; esac; fi; ");
        }
        return stage + "for d in " + DIR + " /data/adb/modules_update/coogle_companion; do "
                + "if [ -f \"$d/features.sh\" ] && grep -q '^controlVersion=1$' \"$d/module.prop\" 2>/dev/null; then "
                + "if [ -f \"$d/copy-caption.sh\" ]; then conf='" + fullConf + "'; else conf='" + legacyConf + "'; fi; "
                + "if ! printf \"$conf\" | cmp -s - \"$d/features.conf\"; then "
                + "if [ -n \"$tx\" ]; then umask 077; "
                + "{ echo \"$tx\" && if [ -f \"$d/features.conf\" ]; then cat \"$d/features.conf\"; else echo absent; fi; } "
                + "> \"$d/features.previous.tmp\" && mv -f \"$d/features.previous.tmp\" \"$d/features.previous\" "
                + "|| { echo CONFIG_WRITE_FAILED; exit 0; }; fi; "
                + "printf \"$conf\" > \"$d/features.conf.tmp\" && "
                + "chmod 0600 \"$d/features.conf.tmp\" && mv -f \"$d/features.conf.tmp\" \"$d/features.conf\" || { echo CONFIG_WRITE_FAILED; exit 0; }; "
                + "fi; fi; done; "
                + statusCommand();
    }
    // Only a successful recheck can confirm stale component failures. Saves never wait for dumpsys.
    private static String statusCommand() {
        return """
                d=%s
                config=features.conf
                pending=0
                if [ -f /data/adb/modules_update/coogle_companion/module.prop ]; then
                    d=/data/adb/modules_update/coogle_companion
                    pending=1
                fi
                r=$(sed -n 's/^payloadRevision=//p' "$d/module.prop" 2>/dev/null)
                case "$r" in ''|*[!0-9]*) r=0 ;; esac
                auto_ok=1
                caption_ok=1
                [ "$r" -lt 15 ] || [ -s "$d/auto-staged-info" ] || auto_ok=0
                [ "$r" -lt 18 ] || [ -s "$d/auto-proof" ] || auto_ok=0
                [ -s "$d/caption-proof" ] || caption_ok=0
                if [ ! -f "$d/module.prop" ]; then echo MISSING
                elif [ -f %s/disable ] || [ -f %s/remove ] || [ -f "$d/disable" ] ||
                     [ -f "$d/remove" ] || [ -f "$d/component-error" ] || [ -f "$d/skip_mount" ]; then echo DISABLED
                elif ! grep -qx controlVersion=1 "$d/module.prop" || [ ! -f "$d/features.sh" ] ||
                     [ ! -f "$d/copy-auto.sh" ] || [ ! -f "$d/mount-google.sh" ] ||
                     ! [ "$r" -ge %d ] 2>/dev/null; then echo UPDATE_REQUIRED
                elif [ "$pending" = 1 ]; then echo PENDING
                else
                    b=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
                    [ -n "$b" ] || exit 1
                    requested=$(cat "$d/features.conf" 2>/dev/null)
                    applied=$(cat "$d/applied-features.conf" 2>/dev/null)
                    if [ "$(cat "$d/applied-boot-id" 2>/dev/null)" != "$b" ]; then echo PENDING
                    elif [ "$requested" != "$applied" ] &&
                         { [ "$requested" != "$(cat "$d/boot-request.conf" 2>/dev/null)" ] ||
                           { [ -f "$d/auto-pending" ] && grep -qx auto=1 "$d/features.conf"; } ||
                           { [ -f "$d/caption-pending" ] && grep -qx caption=1 "$d/features.conf"; }; }; then echo PENDING
                    else
                        config=applied-features.conf
                        health=READY
                        check_auto=0
                        check_caption=0
                        if [ "$r" -ge 15 ] && grep -qx auto=1 "$d/$config"; then check_auto=1; fi
                        if grep -qx caption=1 "$d/$config"; then check_caption=1; fi
                        if [ "$recheck" = 1 ] && [ "$r" -ge 15 ] &&
                           { [ "$check_auto" = 1 ] || [ "$check_caption" = 1 ]; } &&
                           ! /system/bin/sh "$d/status.sh" >/dev/null 2>&1; then
                            health=UNVERIFIED
                        else
                            if [ "$check_auto" = 1 ]; then
                                case "$(cat "$d/auto-status" 2>/dev/null)" in
                                    ready) ;; failed) auto_ok=0 ;; *) health=UNVERIFIED ;;
                                esac
                            fi
                            if [ "$check_caption" = 1 ]; then
                                case "$(cat "$d/caption-status" 2>/dev/null)" in
                                    ready) ;; failed) caption_ok=0 ;; *) health=UNVERIFIED ;;
                                esac
                            fi
                        fi
                        if [ "$requested" != "$applied" ] ||
                           { [ "$check_auto" = 1 ] && [ "$auto_ok" = 0 ]; } ||
                           { [ "$check_caption" = 1 ] && [ "$caption_ok" = 0 ]; }; then echo MISMATCH
                        elif [ "$health" != READY ]; then echo "$health"
                        elif grep -qx hey=1 "$d/$config" &&
                             grep -Eq '^(label-failed|io-failed|unsupported|missing|inherited-overlay)$' "$d/audio-state" 2>/dev/null; then echo AUDIO_WARNING
                        elif [ "$r" -lt %d ]; then echo UPDATE_AVAILABLE
                        else echo READY; fi
                    fi
                fi
                """.formatted(DIR, DIR, DIR, REQUIRED_PAYLOAD_REVISION, BuildConfig.COMPANION_REVISION);
    }
    private static String state(String output) throws java.io.IOException {
        output = output.trim();
        String state = output.substring(output.lastIndexOf('\n') + 1).trim();
        return switch (state) {
            case "MISSING", "DISABLED", "PENDING", "READY", "MISMATCH", "UNVERIFIED", "AUDIO_WARNING", "UPDATE_REQUIRED", "UPDATE_AVAILABLE" -> state;
            case "AUTO_NOT_INSTALLED" -> throw new UserException(R.string.err_android_auto_not_installed);
            case "AUTO_QUERY_FAILED" -> throw new UserException(R.string.err_android_auto_query);
            case "AUTO_STAGE_FAILED" -> throw new UserException(R.string.err_android_auto_stage);
            case "AUTO_UPDATE_REQUIRED" -> throw new UserException(R.string.err_android_auto_update);
            case "CAPTION_ASI_MISSING" -> throw new UserException(R.string.err_live_caption_asi_not_installed);
            case "CAPTION_PCS_MISSING" -> throw new UserException(R.string.err_live_caption_pcs_not_installed);
            case "CAPTION_QUERY_FAILED" -> throw new UserException(R.string.err_live_caption_query);
            case "CAPTION_STAGE_FAILED" -> throw new UserException(R.string.err_live_caption_stage);
            case "CAPTION_UPDATE_REQUIRED" -> throw new UserException(R.string.err_live_caption_update);
            case "CONFIG_WRITE_FAILED" -> throw new UserException(R.string.err_companion_write);
            default -> throw new UserException(R.string.err_companion_status);
        };
    }
    static String installAndSetFeatures(Context context, boolean heyGoogle, boolean androidAuto, String autoProof,
                                        boolean liveCaption, String captionProof, boolean install) throws Exception {
        String command = controlCommand(heyGoogle, androidAuto, autoProof, liveCaption, captionProof);
        if (!install) return state(run(command, 60));
        Path zip = context.getCacheDir().toPath().resolve("coogle-companion.zip");
        try {
            try (InputStream source = context.getAssets().open("coogle-companion.zip")) {
                Files.copy(source, zip, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return state(run("ksud=/data/adb/ksu/bin/ksud; [ -x \"$ksud\" ] || ksud=/data/adb/ksud; "
                    + "\"$ksud\" module install '" + zip.toString().replace("'", "'\\''") + "' >/dev/null 2>&1 && "
                    + "rm -f " + DIR + "/applied-boot-id /data/adb/modules_update/coogle_companion/applied-boot-id && { "
                    + command + "}", 120));
        } finally {
            try { Files.deleteIfExists(zip); } catch (Exception ignored) {}
        }
    }
    private CompanionInstaller() {}
}
