package io.github.zopulus.coogle;

import android.content.Context;
import android.content.SharedPreferences;

import static io.github.zopulus.coogle.FeatureConfig.requested;

/** Coordinates root configuration and LSPosed preferences across Activity instances. */
public final class CompanionSettings {
    static final CompanionSettings INSTANCE = new CompanionSettings();
    private CompanionSettings() {}

    synchronized String save(Context context, SharedPreferences settings, String key, boolean enabled) throws Exception {
        if (!FeaturePolicy.requiresCompanion(key)) throw new IllegalArgumentException(key);
        boolean previousHey = requested(settings, FeaturePolicy.HEY_GOOGLE);
        boolean previousAuto = requested(settings, FeaturePolicy.ANDROID_AUTO);
        boolean previousCaption = requested(settings, FeaturePolicy.LIVE_CAPTION);
        boolean hey = FeaturePolicy.HEY_GOOGLE.equals(key) ? enabled : previousHey;
        boolean auto = FeaturePolicy.ANDROID_AUTO.equals(key) ? enabled : previousAuto;
        boolean caption = FeaturePolicy.LIVE_CAPTION.equals(key) ? enabled : previousCaption;
        var change = new CompanionInstaller.Change();
        try {
            String state = change.apply(context,
                    hey,
                    auto,
                    enabled && FeaturePolicy.ANDROID_AUTO.equals(key),
                    caption,
                    enabled && FeaturePolicy.LIVE_CAPTION.equals(key));
            if (enabled && !installed(state)) throw new UserException(R.string.err_companion_required);
            syncPreferences(settings, hey, auto, caption, state,
                    hey && !FeaturePolicy.HEY_GOOGLE.equals(key) && settings.getBoolean("hey_blocked", false),
                    auto && !FeaturePolicy.ANDROID_AUTO.equals(key) && settings.getBoolean("auto_blocked", false),
                    caption && !FeaturePolicy.LIVE_CAPTION.equals(key) && settings.getBoolean("caption_blocked", false));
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
        boolean caption = requested(settings, FeaturePolicy.LIVE_CAPTION);
        boolean mismatch = installed(state)
                && (hey != result.hey() || auto != result.auto() || caption != result.caption());
        // Refresh never rewrites a requested switch. A missing component only
        // suppresses its own runtime path until the two sides are reconciled.
        boolean unresolved = "PENDING".equals(state) || "UNVERIFIED".equals(state);
        syncPreferences(settings, hey, auto, caption, state,
                hey && !result.hey(),
                auto && (!result.auto() || unresolved && settings.getBoolean("auto_blocked", false)),
                caption && (!result.caption() || unresolved && settings.getBoolean("caption_blocked", false)));
        return mismatch ? "MISMATCH" : state;
    }

    synchronized String install(Context context, SharedPreferences settings) throws Exception {
        boolean hey = requested(settings, FeaturePolicy.HEY_GOOGLE);
        boolean auto = requested(settings, FeaturePolicy.ANDROID_AUTO);
        boolean caption = requested(settings, FeaturePolicy.LIVE_CAPTION);
        String captionProof = "";
        String autoProof = "";
        if (auto) {
            try {
                autoProof = PrivilegedPackages.autoProof(context);
            } catch (UserException failure) {
                if (failure.messageRes != R.string.err_android_auto_not_installed) throw failure;
            }
        }
        if (caption) {
            try {
                captionProof = PrivilegedPackages.captionProof(context);
            } catch (UserException failure) {
                if (failure.messageRes != R.string.err_live_caption_asi_not_installed
                        && failure.messageRes != R.string.err_live_caption_pcs_not_installed) throw failure;
            }
        }
        String state;
        boolean install = true;
        while (true) {
            try {
                state = CompanionInstaller.installAndSetFeatures(context, hey, auto, autoProof,
                        caption, captionProof, install);
                break;
            } catch (UserException failure) {
                if (!autoProof.isEmpty() && failure.messageRes == R.string.err_android_auto_not_installed) {
                    autoProof = "";
                } else if (!captionProof.isEmpty() && (failure.messageRes == R.string.err_live_caption_asi_not_installed
                        || failure.messageRes == R.string.err_live_caption_pcs_not_installed)) {
                    captionProof = "";
                } else throw failure;
                // The installer has already succeeded. Retry only the remaining staging work.
                install = false;
            }
        }
        if (!installed(state) && !"DISABLED".equals(state))
            throw new UserException(R.string.err_companion_required);
        try {
            syncPreferences(settings, hey, auto, caption, state, false, auto && autoProof.isEmpty(), caption && captionProof.isEmpty());
        } catch (UserException | RuntimeException failure) {
            // The module is already installed. Reconcile on the next foreground check.
            throw new UserException(R.string.err_companion_sync, failure);
        }
        return state;
    }

    private static void syncPreferences(SharedPreferences settings, boolean hey, boolean auto, boolean caption,
                                        String state, boolean heyBlocked, boolean autoBlocked, boolean captionBlocked)
            throws UserException {
        boolean ready = installed(state), known = !"MISSING".equals(state);
        if (hey == requested(settings, FeaturePolicy.HEY_GOOGLE)
                && auto == requested(settings, FeaturePolicy.ANDROID_AUTO)
                && caption == requested(settings, FeaturePolicy.LIVE_CAPTION)
                && heyBlocked == settings.getBoolean("hey_blocked", false)
                && autoBlocked == settings.getBoolean("auto_blocked", false)
                && captionBlocked == settings.getBoolean("caption_blocked", false)
                && ready == settings.getBoolean("companion_ready", false)
                && known == settings.getBoolean("companion_known", false)) return;
        FeatureConfig.commit(settings, settings.edit()
                .putBoolean(FeaturePolicy.HEY_GOOGLE, hey)
                .putBoolean(FeaturePolicy.ANDROID_AUTO, auto)
                .putBoolean(FeaturePolicy.LIVE_CAPTION, caption)
                .putBoolean("hey_blocked", heyBlocked)
                .putBoolean("auto_blocked", autoBlocked)
                .putBoolean("caption_blocked", captionBlocked)
                .putBoolean("companion_ready", ready)
                .putBoolean("companion_known", known),
                FeaturePolicy.HEY_GOOGLE, FeaturePolicy.ANDROID_AUTO, FeaturePolicy.LIVE_CAPTION,
                "companion_ready", "companion_known", "hey_blocked", "auto_blocked", "caption_blocked");
    }

    static boolean shouldCheck(SharedPreferences settings) {
        return requested(settings, FeaturePolicy.HEY_GOOGLE)
                || requested(settings, FeaturePolicy.ANDROID_AUTO)
                || requested(settings, FeaturePolicy.LIVE_CAPTION)
                || settings.getBoolean("companion_ready", false)
                || settings.getBoolean("companion_known", false);
    }
    public static boolean installed(String state) {
        return switch (state) {
            case "MISMATCH", "READY", "PENDING", "UNVERIFIED", "AUDIO_WARNING", "UPDATE_AVAILABLE" -> true;
            default -> false;
        };
    }
}
