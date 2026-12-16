package io.github.zopulus.coogle;

import android.content.Context;
import android.content.SharedPreferences;

import static io.github.zopulus.coogle.FeatureConfig.requested;

/** Coordinates root configuration and LSPosed preferences across Activity instances. */
final class CompanionSettings {
    static final CompanionSettings INSTANCE = new CompanionSettings();
    private CompanionSettings() {}

    synchronized String save(SharedPreferences settings, String key, boolean enabled) throws Exception {
        if (!FeaturePolicy.requiresCompanion(key)) throw new IllegalArgumentException(key);
        boolean previousHey = requested(settings, FeaturePolicy.HEY_GOOGLE);
        boolean previousAuto = requested(settings, FeaturePolicy.ANDROID_AUTO);
        boolean hey = FeaturePolicy.HEY_GOOGLE.equals(key) ? enabled : previousHey;
        boolean auto = FeaturePolicy.ANDROID_AUTO.equals(key) ? enabled : previousAuto;
        var change = new CompanionInstaller.Change();
        try {
            String state = change.apply(hey, auto, enabled && FeaturePolicy.ANDROID_AUTO.equals(key));
            if (enabled && !installed(state)) throw new UserException(R.string.err_companion_required);
            syncPreferences(settings, hey, auto, state,
                    hey && !FeaturePolicy.HEY_GOOGLE.equals(key) && settings.getBoolean("hey_blocked", false),
                    auto && !FeaturePolicy.ANDROID_AUTO.equals(key) && settings.getBoolean("auto_blocked", false));
            return state;
        } catch (Exception failure) {
            // No privileged command ran when the root handshake could not complete.
            if (RootShell.commandNotStarted(failure)) throw failure;
            try { change.rollback(); }
            catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            if (failure.getSuppressed().length != 0)
                throw new UserException(R.string.err_companion_recovery, failure);
            throw failure;
        }
    }

    synchronized String refresh(SharedPreferences settings) throws Exception {
        CompanionInstaller.CheckResult result = CompanionInstaller.checkResult();
        String state = result.state();
        boolean hey = requested(settings, FeaturePolicy.HEY_GOOGLE);
        boolean auto = requested(settings, FeaturePolicy.ANDROID_AUTO);
        boolean mismatch = installed(state) && (hey != result.hey() || auto != result.auto());
        // Refresh never rewrites a requested switch. A missing component only
        // suppresses its own runtime path until the two sides are reconciled.
        syncPreferences(settings, hey, auto, state, hey && !result.hey(), auto && !result.auto());
        return mismatch ? "MISMATCH" : state;
    }

    synchronized String install(Context context, SharedPreferences settings) throws Exception {
        boolean hey = requested(settings, FeaturePolicy.HEY_GOOGLE);
        boolean auto = requested(settings, FeaturePolicy.ANDROID_AUTO);
        String state;
        try {
            state = CompanionInstaller.installAndSetFeatures(context, hey, auto);
        } catch (UserException missingAuto) {
            if (auto && missingAuto.messageRes == R.string.err_android_auto_not_installed) {
                // Preserve the request if the package disappeared during installation.
                state = CompanionInstaller.preserveMissingAutoRequest(hey);
            } else {
                throw missingAuto;
            }
        }
        if (!installed(state) && !"DISABLED".equals(state))
            throw new UserException(R.string.err_companion_required);
        try {
            syncPreferences(settings, hey, auto, state, false, false);
        } catch (UserException | RuntimeException failure) {
            // The module is already installed. Reconcile on the next foreground check.
            throw new UserException(R.string.err_companion_sync, failure);
        }
        return state;
    }

    private static void syncPreferences(SharedPreferences settings, boolean hey, boolean auto, String state,
                                        boolean heyBlocked, boolean autoBlocked) throws UserException {
        boolean ready = installed(state), known = !"MISSING".equals(state);
        if (hey == requested(settings, FeaturePolicy.HEY_GOOGLE)
                && auto == requested(settings, FeaturePolicy.ANDROID_AUTO)
                && heyBlocked == settings.getBoolean("hey_blocked", false)
                && autoBlocked == settings.getBoolean("auto_blocked", false)
                && ready == settings.getBoolean("companion_ready", false)
                && known == settings.getBoolean("companion_known", false)) return;
        FeatureConfig.commit(settings, settings.edit()
                .putBoolean(FeaturePolicy.HEY_GOOGLE, hey)
                .putBoolean(FeaturePolicy.ANDROID_AUTO, auto)
                .putBoolean("hey_blocked", heyBlocked)
                .putBoolean("auto_blocked", autoBlocked)
                .putBoolean("companion_ready", ready)
                .putBoolean("companion_known", known),
                FeaturePolicy.HEY_GOOGLE, FeaturePolicy.ANDROID_AUTO, "companion_ready", "companion_known", "hey_blocked", "auto_blocked");
    }

    static boolean shouldCheck(SharedPreferences settings) {
        return requested(settings, FeaturePolicy.HEY_GOOGLE)
                || requested(settings, FeaturePolicy.ANDROID_AUTO)
                || settings.getBoolean("companion_ready", false)
                || settings.getBoolean("companion_known", false);
    }
    static boolean installed(String state) { return "MISMATCH".equals(state) || "READY".equals(state) || "PENDING".equals(state) || "UPDATE_AVAILABLE".equals(state); }
}
