package io.github.zopulus.coogle;

import io.github.zopulus.coogle.migration.MigrationEntry;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

public final class CoogleModule extends XposedModule {
    private final HookInstaller hooks = new HookInstaller();
    private volatile String processName;

    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        processName = param.getProcessName();
        if (!SystemCompatibility.isColorOs17() || isIgnoredSubprocess(processName)) return;
        MigrationEntry.attach(this);
        try { FeatureConfig.attach(getRemotePreferences(FeatureConfig.GROUP)); }
        catch (Throwable failure) { hooks.error("Configuration unavailable; verified defaults retained",failure); }
        hooks.info("Coogle " + BuildConfig.VERSION_NAME + " loaded in " + processName + "; framework=" + getFrameworkName()
                + " API=" + getApiVersion());
    }

    @Override public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        if (!SystemCompatibility.isColorOs17()) return;
        MigrationEntry.hookSystem(param.getClassLoader());
        SearchBarFeatureHook.install(hooks, param.getClassLoader());
        SignalModelHooks.install(hooks, param.getClassLoader());
        hooks.info("SYSTEM native assistant and hotword initialization complete");
    }

    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        String packageName = param.getPackageName();
        if (!SystemCompatibility.isColorOs17() || isIgnoredSubprocess(processName)) return;
        if ("com.google.android.apps.walletnfcrel".equals(packageName)) {
            if (FeatureConfig.enabled(FeaturePolicy.WALLET)) {
                MigrationEntry.hookWalletPreview(param.getClassLoader(), param.getApplicationInfo().sourceDir,
                        param.getApplicationInfo().dataDir);
            }
            return;
        }
        if ("com.android.launcher".equals(packageName)) {
            try (var targets = new AppDexTargets(param.getClassLoader(), param.getApplicationInfo().sourceDir,
                    param.getApplicationInfo().dataDir)) {
                SearchBarHooks.install(hooks, param.getClassLoader(), targets);
                MigrationEntry.hookPackage(packageName, param.getClassLoader());
                NavigationHooks.install(hooks, param.getClassLoader(), targets);
            }
            return;
        }
        if ("com.oplus.gesture".equals(packageName)) ActionButtonLensHooks.install(hooks, param.getClassLoader(),
                param.getApplicationInfo().sourceDir, param.getApplicationInfo().dataDir);
        if ("com.oplus.camera".equals(packageName)) CameraLensHooks.install(hooks, param.getClassLoader(),
                param.getApplicationInfo().sourceDir, param.getApplicationInfo().dataDir);
        if (GoogleAppFeatureHooks.GALLERY.equals(packageName)) {
            GoogleAppFeatureHooks.installGallery(hooks, param.getClassLoader());
            GalleryPhotoHooks.install(hooks, param.getClassLoader());
        }
        if (FeatureScopes.WIRELESS_SETTINGS.equals(packageName)) {
            WirelessSettingsHooks.install(hooks, param.getClassLoader(),
                    param.getApplicationInfo().sourceDir, param.getApplicationInfo().dataDir);
            return;
        }
        if ("com.android.settings".equals(packageName)) SettingsHooks.installGoogleSettingsEntry(hooks, param.getClassLoader());
        if ("com.android.systemui".equals(packageName) || "com.android.settings".equals(packageName)
                || "com.oplus.wallpapers".equals(packageName)
                || "com.google.android.googlequicksearchbox".equals(packageName)) {
            MigrationEntry.hookPackage(packageName, param.getClassLoader());
            if ("com.google.android.googlequicksearchbox".equals(packageName)) {
                boolean lensProcess = isLensProcess(processName);
                GoogleAppFeatureHooks.install(hooks, param.getClassLoader(), lensProcess);
                if (lensProcess) {
                    LensHooks.installForApp(hooks, param.getClassLoader(), param.getApplicationInfo().sourceDir,
                            param.getApplicationInfo().dataDir);
                }
            }
            if ("com.android.settings".equals(packageName) && FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) SettingsHooks.installSettingsNavigationSupport(hooks, param.getClassLoader());
        }
    }

    private static boolean isIgnoredSubprocess(String processName) {
        if (processName == null) return false;
        int colon = processName.indexOf(':');
        if (colon < 0) return false;
        String pkg = processName.substring(0, colon);
        return switch (pkg) {
            case "com.google.android.googlequicksearchbox" -> !processName.equals(pkg + ":interactor")
                    && !processName.equals(pkg + ":googleapp")
                    && !processName.equals(pkg + ":search");
            case FeatureScopes.WIRELESS_SETTINGS,
                 "com.oplus.camera",
                 GoogleAppFeatureHooks.GALLERY,
                 "com.oplus.gesture",
                 "com.oplus.wallpapers",
                 "com.android.launcher",
                 "com.google.android.apps.walletnfcrel" -> true;
            default -> false;
        };
    }

    private static boolean isLensProcess(String processName) {
        return processName == null
                || "com.google.android.googlequicksearchbox".equals(processName)
                || "com.google.android.googlequicksearchbox:googleapp".equals(processName)
                || "com.google.android.googlequicksearchbox:search".equals(processName);
    }

}
