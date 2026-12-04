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
    private static final int DEFAULT_BITS = BIT_NAVIGATION | BIT_LENS | BIT_GALLERY_LENS;

    private static volatile SharedPreferences preferences;
    private static volatile int cachedBits = DEFAULT_BITS;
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
        refresh(value);
        if (value != null) {
            try { value.registerOnSharedPreferenceChangeListener(LISTENER); }
            catch (Throwable ignored) {}
        }
    }

    private static void refresh(SharedPreferences settings) {
        if (settings == null) {
            cachedBits = DEFAULT_BITS;
            return;
        }
        boolean companionReady = settings.getBoolean("companion_ready", false);
        int bits = 0;
        if (effective(settings, FeaturePolicy.NAVIGATION, companionReady)) bits |= BIT_NAVIGATION;
        if (effective(settings, FeaturePolicy.GMS, companionReady)) bits |= BIT_GMS;
        if (effective(settings, FeaturePolicy.GOOGLE_ENTRY, companionReady)) bits |= BIT_GOOGLE_ENTRY;
        if (effective(settings, FeaturePolicy.SEARCH_BAR, companionReady)) bits |= BIT_SEARCH_BAR;
        if (effective(settings, FeaturePolicy.HEY_GOOGLE, companionReady)) bits |= BIT_HEY_GOOGLE;
        if (effective(settings, FeaturePolicy.LENS, companionReady)) bits |= BIT_LENS;
        if (effective(settings, FeaturePolicy.WALLET, companionReady)) bits |= BIT_WALLET;
        if (effective(settings, FeaturePolicy.QUICK_ENTRIES, companionReady)) bits |= BIT_QUICK_ENTRIES;
        if (effective(settings, FeaturePolicy.ACTION_BUTTON_LENS, companionReady)) bits |= BIT_ACTION_BUTTON_LENS;
        if (effective(settings, FeaturePolicy.GALLERY_LENS, companionReady)) bits |= BIT_GALLERY_LENS;
        if (effective(settings, FeaturePolicy.ANDROID_AUTO, companionReady)) bits |= BIT_ANDROID_AUTO;
        cachedBits = bits;
    }

    private static boolean effective(SharedPreferences settings, String key, boolean companionReady) {
        boolean req = requested(settings, key);
        return FeaturePolicy.effective(key, req, req && companionReady);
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
            default -> 0;
        };
        return bit != 0 && (cachedBits & bit) != 0;
    }

    public static boolean requested(SharedPreferences settings, String key) {
        if (settings == null) return FeaturePolicy.defaultValue(key);
        if (FeaturePolicy.GALLERY_LENS.equals(key) && !settings.contains(key)) key = FeaturePolicy.LENS;
        return settings.getBoolean(key, FeaturePolicy.defaultValue(key));
    }

    public static boolean save(SharedPreferences settings, String key, boolean enabled) {
        SharedPreferences.Editor editor = settings.edit();
        if (FeaturePolicy.LENS.equals(key) && !settings.contains(FeaturePolicy.GALLERY_LENS)) {
            // Preserve the legacy value for Gallery and Camera when Talk and Create changes first.
            editor.putBoolean(FeaturePolicy.GALLERY_LENS, requested(settings, FeaturePolicy.LENS));
        }
        return editor.putBoolean(key, enabled).commit();
    }

    private FeatureConfig() {}
}
