package io.github.zopulus.coogle;

import android.content.SharedPreferences;

public final class FeatureConfig {
    public static final String GROUP = "coogle";
    private static final int BIT_NAVIGATION = 1;
    private static final int BIT_GMS = 1 << 1;
    private static final int BIT_GOOGLE_ENTRY = 1 << 2;
    private static final int BIT_SEARCH_BAR = 1 << 3;
    private static final int BIT_HEY_GOOGLE = 1 << 4;
    private static final int BIT_LENS = 1 << 5;
    private static final int BIT_WALLET = 1 << 6;
    private static final int BIT_QUICK_ENTRIES = 1 << 7;
    private static final int BIT_ACTION_BUTTON_LENS = 1 << 8;
    private static final int BIT_GALLERY_LENS = 1 << 9;
    private static final int BIT_ANDROID_AUTO = 1 << 10;
    private static final int BIT_LIVE_CAPTION = 1 << 11;
    private static final int BIT_PRIVACY_LOCATION = 1 << 12;
    private static final int BIT_PRIVACY_NETWORK = 1 << 13;
    private static final int BIT_PRIVACY_PHONE_NUMBER = 1 << 14;

    private static volatile SharedPreferences preferences;
    private static volatile int cachedBits = readBits(null);
    // Keep a strong reference because SharedPreferences stores listeners weakly.
    private static final SharedPreferences.OnSharedPreferenceChangeListener LISTENER =
            (settings, key) -> refresh(settings);

    public static synchronized void attach(SharedPreferences value) {
        SharedPreferences previous = preferences;
        if (previous != null && previous != value) {
            try { previous.unregisterOnSharedPreferenceChangeListener(LISTENER); }
            catch (Throwable ignored) {}
        }
        preferences = value;
        if (value != null) {
            try { value.registerOnSharedPreferenceChangeListener(LISTENER); }
            catch (Throwable ignored) {}
        }
        refresh(value);
    }

    private static synchronized void refresh(SharedPreferences settings) {
        if (settings == preferences) cachedBits = readBits(settings);
    }

    private static int readBits(SharedPreferences settings) {
        int bits = 0;
        if (requested(settings, FeaturePolicy.NAVIGATION)) bits |= BIT_NAVIGATION;
        if (requested(settings, FeaturePolicy.GMS)) bits |= BIT_GMS;
        if (requested(settings, FeaturePolicy.GOOGLE_ENTRY)) bits |= BIT_GOOGLE_ENTRY;
        if (requested(settings, FeaturePolicy.SEARCH_BAR)) bits |= BIT_SEARCH_BAR;
        if (requested(settings, FeaturePolicy.LENS)) bits |= BIT_LENS;
        if (requested(settings, FeaturePolicy.WALLET)) bits |= BIT_WALLET;
        if (requested(settings, FeaturePolicy.QUICK_ENTRIES)) bits |= BIT_QUICK_ENTRIES;
        if (requested(settings, FeaturePolicy.ACTION_BUTTON_LENS)) bits |= BIT_ACTION_BUTTON_LENS;
        if (requested(settings, FeaturePolicy.GALLERY_LENS)) bits |= BIT_GALLERY_LENS;
        if (requested(settings, FeaturePolicy.PRIVACY_LOCATION)) bits |= BIT_PRIVACY_LOCATION;
        if (requested(settings, FeaturePolicy.PRIVACY_NETWORK)) bits |= BIT_PRIVACY_NETWORK;
        if (requested(settings, FeaturePolicy.PRIVACY_PHONE_NUMBER)) bits |= BIT_PRIVACY_PHONE_NUMBER;
        if (settings != null && settings.getBoolean("companion_ready", false)) {
            if (requested(settings, FeaturePolicy.HEY_GOOGLE) && !settings.getBoolean("hey_blocked", false))
                bits |= BIT_HEY_GOOGLE;
            if (requested(settings, FeaturePolicy.ANDROID_AUTO) && !settings.getBoolean("auto_blocked", false))
                bits |= BIT_ANDROID_AUTO;
            if (requested(settings, FeaturePolicy.LIVE_CAPTION) && !settings.getBoolean("caption_blocked", false))
                bits |= BIT_LIVE_CAPTION;
        }
        return bits;
    }

    public static boolean enabled(String key) {
        int bit = switch (key) {
            case FeaturePolicy.NAVIGATION -> BIT_NAVIGATION;
            case FeaturePolicy.GMS -> BIT_GMS;
            case FeaturePolicy.GOOGLE_ENTRY -> BIT_GOOGLE_ENTRY;
            case FeaturePolicy.SEARCH_BAR -> BIT_SEARCH_BAR;
            case FeaturePolicy.HEY_GOOGLE -> BIT_HEY_GOOGLE;
            case FeaturePolicy.LENS -> BIT_LENS;
            case FeaturePolicy.WALLET -> BIT_WALLET;
            case FeaturePolicy.QUICK_ENTRIES -> BIT_QUICK_ENTRIES;
            case FeaturePolicy.ACTION_BUTTON_LENS -> BIT_ACTION_BUTTON_LENS;
            case FeaturePolicy.GALLERY_LENS -> BIT_GALLERY_LENS;
            case FeaturePolicy.ANDROID_AUTO -> BIT_ANDROID_AUTO;
            case FeaturePolicy.LIVE_CAPTION -> BIT_LIVE_CAPTION;
            case FeaturePolicy.PRIVACY_LOCATION -> BIT_PRIVACY_LOCATION;
            case FeaturePolicy.PRIVACY_NETWORK -> BIT_PRIVACY_NETWORK;
            case FeaturePolicy.PRIVACY_PHONE_NUMBER -> BIT_PRIVACY_PHONE_NUMBER;
            default -> 0;
        };
        return (cachedBits & bit) != 0;
    }

    public static boolean requested(SharedPreferences settings, String key) {
        if (settings == null) return FeaturePolicy.defaultValue(key);
        if (FeaturePolicy.GALLERY_LENS.equals(key) && !settings.contains(key)) key = FeaturePolicy.LENS;
        return settings.getBoolean(key, FeaturePolicy.defaultValue(key));
    }

    static void save(SharedPreferences settings, String key, boolean enabled) throws UserException {
        SharedPreferences.Editor editor = settings.edit().putBoolean(key, enabled);
        if (FeaturePolicy.LENS.equals(key) && !settings.contains(FeaturePolicy.GALLERY_LENS)) {
            // Preserve the legacy Gallery/Camera value when Talk and Create changes first.
            editor.putBoolean(FeaturePolicy.GALLERY_LENS, requested(settings, FeaturePolicy.LENS));
            commit(settings, editor, key, FeaturePolicy.GALLERY_LENS);
        } else {
            commit(settings, editor, key);
        }
    }

    // libxposed updates its local map before attempting the remote write.
    static void commit(SharedPreferences settings, SharedPreferences.Editor editor, String... keys) throws UserException {
        SharedPreferences.Editor restore = settings.edit();
        for (String key : keys) {
            if (settings.contains(key)) restore.putBoolean(key, settings.getBoolean(key, false));
            else restore.remove(key);
        }
        try {
            if (!editor.commit()) throw new UserException(R.string.err_save_uncommitted);
        } catch (RuntimeException | UserException failure) {
            try {
                if (!restore.commit()) failure.addSuppressed(new UserException(R.string.err_save_uncommitted));
            } catch (RuntimeException rollback) {
                if (rollback != failure) failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    private FeatureConfig() {}
}
