package io.github.zopulus.coogle;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import java.lang.reflect.Method;

/** Restores the native Android Auto row in ColorOS 17 Connection & sharing when full Android Auto is installed. */
final class WirelessSettingsHooks {
    private static final String GEARHEAD = "com.google.android.projection.gearhead";
    private static final String IA_SETTINGS = "com.android.settings.action.IA_SETTINGS";
    private static volatile long autoCheckedAt;
    private static volatile boolean autoAvailable;

    static void install(HookInstaller hooks, ClassLoader loader, String apkPath, String dataDir) {
        if (!FeatureConfig.enabled(FeaturePolicy.ANDROID_AUTO)) return;
        hooks.runAtomic("WirelessSettings Android Auto entry gate unavailable", () -> {
            try (AppDexTargets targets = new AppDexTargets(loader, apkPath, dataDir)) {
                var found = targets.resolve(FeaturePolicy.ANDROID_AUTO);
                if (found.isEmpty()) {
                    hooks.info("WirelessSettings Android Auto skip: preference controller not unique");
                    return;
                }
                Method isAvailable = found.get(0);
                Method currentApp = HookInstaller.target(loader, "android.app.ActivityThread")
                        .getDeclaredMethod("currentApplication");
                hooks.install(isAvailable, chain -> {
                    Object original = chain.proceed();
                    if (Boolean.TRUE.equals(original) || !FeatureConfig.enabled(FeaturePolicy.ANDROID_AUTO))
                        return original;
                    return hasFullAndroidAuto(currentApp) ? true : original;
                });
                hooks.info("WirelessSettings Android Auto entry gate installed: " + isAvailable);
            }
        });
    }

    private static boolean hasFullAndroidAuto(Method currentApp) {
        long now = SystemClock.elapsedRealtime();
        if (autoCheckedAt != 0L && now - autoCheckedAt < 30_000L) return autoAvailable;
        Context app;
        try {
            app = (Context) currentApp.invoke(null);
        } catch (ReflectiveOperationException failure) {
            return false;
        }
        if (app == null) return false;
        boolean available = false;
        PackageManager pm = app.getPackageManager();
        try {
            PackageInfo info = pm.getPackageInfo(GEARHEAD, 0);
            String version = info.versionName;
            if (version != null && !version.isEmpty() && !version.contains("-stub")) {
                available = new Intent(IA_SETTINGS).setPackage(GEARHEAD).resolveActivity(pm) != null;
            }
        } catch (PackageManager.NameNotFoundException ignored) {}
        autoAvailable = available;
        autoCheckedAt = now == 0L ? 1L : now;
        return available;
    }

    private WirelessSettingsHooks() {}
}
