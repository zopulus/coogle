package io.github.zopulus.coogle;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import java.io.IOException;

/** Configures the platform's existing gesture; never dispatches Wallet or authenticates a user. */
final class WalletNativeGesture {
    private static final String ENABLED = "double_tap_power_button_gesture_enabled";
    private static final String ACTION = "double_tap_power_button_gesture";
    // Keep only the two gesture values in this user's Secure settings across APK reinstalls.
    private static final String BACKUP = "coogle_wallet_gesture_backup";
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
    private final SharedPreferences legacy;
    private State saved;
    private boolean hasBackup;

    WalletNativeGesture(Context context) {
        legacy = context.getSharedPreferences("wallet_native_gesture", Context.MODE_PRIVATE);
    }

    WalletSettings.Undo apply(boolean enabled) throws Exception {
        State before = readGesture(enabled);
        if (!enabled && saved == null) return () -> {};
        // If the user selected a different action since our last enable, remember that choice.
        State next = enabled ? WALLET : WALLET.equals(before) ? saved : before;
        State previousBackup = hasBackup ? saved : null;
        State restore = WALLET.equals(before) && saved != null ? saved : before;
        boolean backupChanged = enabled && !restore.equals(previousBackup);
        boolean changedNative = !before.equals(next);
        boolean writeStarted = false;
        try {
            if (backupChanged) store(restore);
            if (changedNative) { writeStarted = true; write(next); }
        } catch (Exception failure) {
            boolean restored = !writeStarted || RootShell.commandNotStarted(failure);
            if (!restored) {
                try { write(before); restored = true; }
                catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            }
            if (backupChanged && restored) {
                try { store(previousBackup); }
                catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            }
            throw failure;
        }
        return () -> {
            if (changedNative) write(before);
            if (backupChanged) store(previousBackup);
        };
    }

    // Called only after both the native gesture and the remote switch have committed.
    void finishDisable() throws Exception {
        if (saved == null) return;
        try {
            if (hasBackup) store(null);
            if (legacy.getBoolean("managed", false) && !legacy.edit().clear().commit())
                throw new UserException(R.string.err_wallet_backup_failed);
        } catch (Exception failure) {
            try { store(saved); }
            catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            throw failure;
        }
    }

    private State readGesture(boolean requireSupport) throws Exception {
        String output = RootShell.run((requireSupport ? supportCommand(user) : "") + readCommand(user)
                + "; settings --user " + user + " get secure " + BACKUP, 20).trim();
        int split = output.lastIndexOf('\n');
        if (split < 0) return parse(output); // Capability error from supportCommand.
        State current = parse(output.substring(0, split));
        String value = output.substring(split + 1);
        hasBackup = !"null".equals(value);
        saved = hasBackup ? parse(value.replace(',', '\n')) : null;
        if (!hasBackup && legacy.getBoolean("managed", false)) {
            saved = new State(legacy.getString("enabled", null), legacy.getString("action", null));
        }
        return current;
    }

    private void store(State value) throws Exception {
        String expected = value == null ? "null" : value.enabled() + "," + value.action();
        String settings = "settings --user " + user;
        String change = value == null ? " delete secure " + BACKUP : " put secure " + BACKUP + " " + expected;
        String actual = RootShell.run(settings + change + " >/dev/null && " + settings + " get secure " + BACKUP, 20);
        if (!expected.equals(actual.trim())) throw new UserException(R.string.err_wallet_backup_failed);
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
