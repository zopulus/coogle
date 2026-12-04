package io.github.zopulus.coogle;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import java.io.IOException;
import java.util.Objects;

/** Configures the platform's existing gesture; never dispatches Wallet or authenticates a user. */
final class WalletNativeGesture {
    private static final String ENABLED = "double_tap_power_button_gesture_enabled";
    private static final String ACTION = "double_tap_power_button_gesture";
    private static final State WALLET = new State("1", "1");
    private record State(String enabled, String action) {
        State {
            if (!("null".equals(enabled) || "0".equals(enabled) || "1".equals(enabled)) || !validAction(action))
                throw new IllegalArgumentException("Invalid native Wallet gesture state");
        }
        private static boolean validAction(String value) {
            if ("null".equals(value)) return true;
            if (value == null || !value.matches("[0-9]{1,10}")) return false;
            try { return Integer.parseInt(value) >= 0; }
            catch (NumberFormatException invalid) { return false; }
        }
    }
    private final int user = Process.myUid() / 100000;
    private final SharedPreferences settings;

    WalletNativeGesture(Context context) {
        this.settings = context.getSharedPreferences("wallet_native_gesture", Context.MODE_PRIVATE);
    }

    WalletSettings.Undo apply(boolean enabled) throws Exception {
        State saved = readBackup();
        if (!enabled && saved == null) return () -> {};
        State before = read(enabled);
        // Restore only if our choice is still selected; preserve a newer choice made in system settings.
        State next = before;
        State nextBackup = null;
        if (enabled) { next = WALLET; nextBackup = saved == null ? before : saved; }
        else if (WALLET.equals(before)) next = saved;
        boolean changedBackup = !Objects.equals(saved, nextBackup);
        boolean changedNative = !before.equals(next);
        boolean writeStarted = false;
        try {
            // Persist a recovery copy before selection; remove it only after restoration succeeds.
            if (changedBackup && nextBackup != null) saveBackup(nextBackup);
            if (changedNative) { writeStarted = true; write(next); }
            if (changedBackup && nextBackup == null) saveBackup(null);
        } catch (Exception failure) {
            boolean restored = !writeStarted || RootShell.commandNotStarted(failure);
            if (!restored) {
                try { write(before); restored = true; }
                catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            }
            // Retain the recovery backup if restoring the platform setting failed.
            if (changedBackup && (restored || saved != null)) {
                try { saveBackup(saved); }
                catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            }
            throw failure;
        }
        return () -> {
            if (changedBackup && saved != null) saveBackup(saved);
            if (changedNative) write(before);
            if (changedBackup && saved == null) saveBackup(null);
        };
    }

    private State readBackup() {
        return settings.getBoolean("managed", false)
                ? new State(settings.getString("enabled", null), settings.getString("action", null))
                : null;
    }

    private void saveBackup(State value) throws IOException {
        var edit = settings.edit().clear();
        if (value != null) edit.putBoolean("managed", true).putString("enabled", value.enabled()).putString("action", value.action());
        if (!edit.commit()) throw new UserException(R.string.err_wallet_backup_failed);
    }

    private State read(boolean requireSupport) throws Exception {
        return parse(RootShell.run((requireSupport ? supportCommand(user) : "") + readCommand(user), 20));
    }
    private void write(State value) throws Exception {
        if (!value.equals(parse(RootShell.run(writeCommand(user, value), 20))))
            throw new UserException(R.string.err_wallet_gesture_not_applied);
    }
    private static State parse(String output) throws IOException {
        switch (output.trim()) {
            case "COOGLE_WALLET_MODE_UNAVAILABLE": throw new UserException(R.string.err_wallet_mode_unavailable);
            case "COOGLE_WALLET_MODE_UNSUPPORTED": throw new UserException(R.string.err_wallet_mode_unsupported);
            case "COOGLE_WALLET_FLAGS_UNAVAILABLE": throw new UserException(R.string.err_wallet_flags_unavailable);
            case "COOGLE_WALLET_FLAGS_DISABLED": throw new UserException(R.string.err_wallet_flags_disabled);
        }
        String[] values = output.trim().split("\\R", -1);
        if (values.length != 2) throw new UserException(R.string.err_wallet_read_failed);
        try { return new State(values[0], values[1]); }
        catch (IllegalArgumentException invalid) { throw new UserException(R.string.err_wallet_gesture_invalid, invalid); }
    }
    private static String supportCommand(int user) {
        return "m=$(cmd overlay lookup --user " + user + " android android:integer/config_doubleTapPowerGestureMode) || " + unsupported("MODE_UNAVAILABLE")
                + "[ \"$m\" = 2 ] || " + unsupported("MODE_UNSUPPORTED")
                // Android's printf is external: never pass the full aflags list as one argument.
                + "f=$(set -o pipefail; aflags list | grep -E '^android\\.service\\.quickaccesswallet\\.launch_wallet_(option_on_power_double_tap|via_sysui_callbacks)[[:space:]]') || " + unsupported("FLAGS_UNAVAILABLE")
                + "printf '%s\\n' \"$f\" | grep -Eq '^android\\.service\\.quickaccesswallet\\.launch_wallet_option_on_power_double_tap[[:space:]]+enabled[[:space:]]' || " + unsupported("FLAGS_DISABLED")
                + "printf '%s\\n' \"$f\" | grep -Eq '^android\\.service\\.quickaccesswallet\\.launch_wallet_via_sysui_callbacks[[:space:]]+enabled[[:space:]]' || " + unsupported("FLAGS_DISABLED");
    }
    private static String unsupported(String reason) {
        // A capability failure is not a Root denial; report it through the native parser.
        return "{ printf 'COOGLE_WALLET_" + reason + "\\n'; exit 0; }; ";
    }
    private static String readCommand(int user) {
        return "settings --user " + user + " get secure " + ENABLED + " || exit 1; settings --user " + user + " get secure " + ACTION + " || exit 1";
    }
    private static String writeCommand(int user, State value) {
        // Select Wallet before enabling; disable before restoring a former target.
        String enabled = settingCommand(user, ENABLED, value.enabled());
        String action = settingCommand(user, ACTION, value.action());
        return ("1".equals(value.enabled()) ? action + " || exit 1; " + enabled : enabled + " || exit 1; " + action)
                + " || exit 1; " + readCommand(user);
    }
    private static String settingCommand(int user, String key, String value) {
        // settings delete prints a row count; the parser must receive only the final two get results.
        // Keep stderr and the exit status so failed writes still trigger rollback.
        return "settings --user " + user + ("null".equals(value) ? " delete secure " + key : " put secure " + key + " " + value)
                + " >/dev/null";
    }
}
