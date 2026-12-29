package io.github.zopulus.coogle;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Required injection targets, all drawn from META-INF/xposed/scope.list. */
public final class FeatureScopes {
    private static final String GOOGLE = "com.google.android.googlequicksearchbox";
    static final String WIRELESS_SETTINGS = "com.oplus.wirelesssettings";
    public static final String PHONE = "com.android.phone";

    public static List<String> required(String feature) {
        return switch (feature) {
            case FeaturePolicy.HEY_GOOGLE -> List.of("system", GOOGLE);
            case FeaturePolicy.ANDROID_AUTO -> List.of(WIRELESS_SETTINGS);
            case FeaturePolicy.LIVE_CAPTION -> List.of("system", "com.android.systemui");
            case FeaturePolicy.NAVIGATION -> List.of("system", "com.android.systemui", "com.android.settings", "com.android.launcher", GOOGLE);
            case FeaturePolicy.SEARCH_BAR -> List.of("system", "com.android.launcher");
            case FeaturePolicy.GOOGLE_ENTRY -> List.of("com.android.settings");
            case FeaturePolicy.GMS -> List.of("system");
            case FeaturePolicy.LENS -> List.of(GOOGLE);
            case FeaturePolicy.ACTION_BUTTON_LENS -> List.of(GOOGLE, "com.oplus.gesture");
            case FeaturePolicy.GALLERY_LENS -> List.of(GOOGLE, GoogleAppFeatureHooks.GALLERY, "com.oplus.camera");
            case FeaturePolicy.WALLET -> List.of("system", "com.android.systemui", "com.google.android.apps.walletnfcrel");
            case FeaturePolicy.QUICK_ENTRIES -> List.of("com.android.systemui", "com.oplus.wallpapers");
            case FeaturePolicy.PRIVACY_LOCATION -> List.of("system");
            case FeaturePolicy.PRIVACY_NETWORK -> List.of("system", PHONE);
            case FeaturePolicy.PRIVACY_PHONE_NUMBER -> List.of(PHONE);
            default -> List.of();
        };
    }

    /** Reload the affected packages only. Quick entries are installed at System UI startup. */
    public static List<String> reloadTargets(String feature) {
        if (FeaturePolicy.requiresReboot(feature) || FeaturePolicy.requiresCompanion(feature)) return List.of();
        if (FeaturePolicy.PRIVACY_LOCATION.equals(feature)
                || FeaturePolicy.PRIVACY_NETWORK.equals(feature)
                || FeaturePolicy.PRIVACY_PHONE_NUMBER.equals(feature)) return List.of();
        if (FeaturePolicy.WALLET.equals(feature)) return List.of("com.google.android.apps.walletnfcrel");
        return required(feature);
    }

    public static List<String> missing(String feature, Collection<String> granted) {
        if (granted == null) return List.of();
        List<String> req = required(feature);
        List<String> result = null;
        for (String pkg : req) {
            if (!granted.contains(pkg)) {
                if (result == null) result = new ArrayList<>(req.size());
                result.add(pkg);
            }
        }
        return result != null ? result : List.of();
    }

    private FeatureScopes() { }
}
