package io.github.zopulus.coogle;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;

/** Coordinates root configuration and LSPosed preferences across Activity instances. */
final class CompanionSettings {
    static final CompanionSettings INSTANCE = new CompanionSettings();
    private CompanionSettings() {}

    synchronized String save(SharedPreferences settings, String key, boolean enabled) throws Exception {
        if (!FeaturePolicy.requiresCompanion(key)) throw new IllegalArgumentException(key);
        boolean hey = FeaturePolicy.HEY_GOOGLE.equals(key) ? enabled : requested(settings, FeaturePolicy.HEY_GOOGLE);
        boolean auto = FeaturePolicy.ANDROID_AUTO.equals(key) ? enabled : requested(settings, FeaturePolicy.ANDROID_AUTO);
        boolean previousHey = requested(settings, FeaturePolicy.HEY_GOOGLE);
        boolean previousAuto = requested(settings, FeaturePolicy.ANDROID_AUTO);
        boolean previousReady = settings.getBoolean("companion_ready", false);
        boolean previousKnown = settings.getBoolean("companion_known", false);
        try {
            String state = CompanionInstaller.setFeatures(hey, auto);
            boolean ready = installed(state);
            boolean known = !"MISSING".equals(state);
            if ((hey || auto) && !ready) throw new UserException(R.string.err_companion_required);
            syncPreferences(settings, hey, auto, ready, known, previousHey, previousAuto, previousReady, previousKnown);
            return state;
        } catch (Exception failure) {
            // No privileged command ran when the root handshake could not complete.
            if (RootShell.commandNotStarted(failure)) throw failure;
            rollbackPreferences(settings, failure, previousHey, previousAuto, previousReady, previousKnown);
            try { CompanionInstaller.setFeatures(previousHey, previousAuto); }
            catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            throw failure;
        }
    }

    synchronized String refresh(SharedPreferences settings) throws Exception {
        CompanionInstaller.CheckResult result = CompanionInstaller.checkResult();
        String state = result.state();
        boolean ready = installed(state), known = !"MISSING".equals(state);
        boolean clearStaleAuto = ready && requested(settings, FeaturePolicy.ANDROID_AUTO) && !result.autoConfigured();
        if (settings.getBoolean("companion_ready", false) != ready
                || settings.getBoolean("companion_known", false) != known
                || clearStaleAuto) {
            SharedPreferences.Editor editor = settings.edit()
                    .putBoolean("companion_ready", ready)
                    .putBoolean("companion_known", known);
            if (clearStaleAuto) editor.putBoolean(FeaturePolicy.ANDROID_AUTO, false);
            commit(editor);
        }
        return state;
    }

    synchronized String install(Context context, SharedPreferences settings) throws Exception {
        boolean previousHey = requested(settings, FeaturePolicy.HEY_GOOGLE);
        boolean previousAuto = requested(settings, FeaturePolicy.ANDROID_AUTO);
        boolean previousReady = settings.getBoolean("companion_ready", false);
        boolean previousKnown = settings.getBoolean("companion_known", false);
        boolean hey = previousHey;
        boolean auto = previousAuto;
        String state;
        try {
            state = CompanionInstaller.installAndSetFeatures(context, hey, auto);
        } catch (UserException missingAuto) {
            if (auto && missingAuto.messageRes == R.string.err_android_auto_not_installed) {
                auto = false;
                state = CompanionInstaller.setFeatures(hey, false);
            } else {
                throw missingAuto;
            }
        }
        boolean ready = installed(state);
        boolean known = !"MISSING".equals(state);
        if ((hey || auto) && !ready && !"DISABLED".equals(state))
            throw new UserException(R.string.err_companion_required);
        try {
            syncPreferences(settings, hey, auto, ready, known, previousHey, previousAuto, previousReady, previousKnown);
        } catch (Exception failure) {
            rollbackPreferences(settings, failure, previousHey, previousAuto, previousReady, previousKnown);
            throw failure;
        }
        return state;
    }

    private static void syncPreferences(
            SharedPreferences settings,
            boolean hey,
            boolean auto,
            boolean ready,
            boolean known,
            boolean previousHey,
            boolean previousAuto,
            boolean previousReady,
            boolean previousKnown) throws IOException {
        if (hey != previousHey || auto != previousAuto || ready != previousReady || known != previousKnown) {
            commit(settings.edit()
                    .putBoolean(FeaturePolicy.HEY_GOOGLE, hey)
                    .putBoolean(FeaturePolicy.ANDROID_AUTO, auto)
                    .putBoolean("companion_ready", ready)
                    .putBoolean("companion_known", known));
        }
    }

    private static void rollbackPreferences(
            SharedPreferences settings,
            Exception failure,
            boolean previousHey,
            boolean previousAuto,
            boolean previousReady,
            boolean previousKnown) {
        try {
            // A failed commit may already have changed the preferences' memory view.
            if (requested(settings, FeaturePolicy.HEY_GOOGLE) != previousHey
                    || requested(settings, FeaturePolicy.ANDROID_AUTO) != previousAuto
                    || settings.getBoolean("companion_ready", false) != previousReady
                    || settings.getBoolean("companion_known", false) != previousKnown) {
                commit(settings.edit()
                        .putBoolean(FeaturePolicy.HEY_GOOGLE, previousHey)
                        .putBoolean(FeaturePolicy.ANDROID_AUTO, previousAuto)
                        .putBoolean("companion_ready", previousReady)
                        .putBoolean("companion_known", previousKnown));
            }
        } catch (Exception rollback) {
            if (rollback != failure) failure.addSuppressed(rollback);
        }
    }
    static boolean shouldCheck(SharedPreferences settings) {
        return requested(settings, FeaturePolicy.HEY_GOOGLE)
                || requested(settings, FeaturePolicy.ANDROID_AUTO)
                || settings.getBoolean("companion_ready", false)
                || settings.getBoolean("companion_known", false);
    }
    private static boolean requested(SharedPreferences settings, String key) {
        return settings.getBoolean(key, FeaturePolicy.defaultValue(key));
    }
    private static boolean installed(String state) { return "READY".equals(state) || "PENDING".equals(state); }
    private static void commit(SharedPreferences.Editor editor) throws IOException {
        if (!editor.commit()) throw new UserException(R.string.err_save_uncommitted);
    }
}
