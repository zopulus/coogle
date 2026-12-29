package io.github.zopulus.coogle;

import android.content.pm.ApplicationInfo;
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
        PrivacySystemHooks.install(hooks, param.getClassLoader());
        hooks.info("SYSTEM native assistant and hotword initialization complete");
    }

    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        String packageName = param.getPackageName();
        if (!SystemCompatibility.isColorOs17() || isIgnoredSubprocess(processName)) return;
        ApplicationInfo appInfo = param.getApplicationInfo();
        ClassLoader loader = param.getClassLoader();
        switch (packageName) {
            case "com.google.android.apps.walletnfcrel" -> {
                if (FeatureConfig.enabled(FeaturePolicy.WALLET))
                    MigrationEntry.hookWalletPreview(loader, appInfo.sourceDir, appInfo.dataDir);
            }
            case "com.android.launcher" -> {
                try (var targets = new AppDexTargets(loader, appInfo.sourceDir, cacheDataDir(appInfo))) {
                    SearchBarHooks.install(hooks, loader, targets);
                    MigrationEntry.hookPackage(packageName, loader);
                    NavigationHooks.install(hooks, loader, targets);
                }
            }
            case "com.oplus.gesture" -> ActionButtonLensHooks.install(hooks, loader, appInfo.sourceDir, cacheDataDir(appInfo));
            case "com.oplus.camera" -> CameraLensHooks.install(hooks, loader, appInfo.sourceDir, cacheDataDir(appInfo));
            case GoogleAppFeatureHooks.GALLERY -> {
                GoogleAppFeatureHooks.installGallery(hooks, loader);
                GalleryPhotoHooks.install(hooks, loader);
            }
            case FeatureScopes.WIRELESS_SETTINGS -> WirelessSettingsHooks.install(hooks, loader, appInfo.sourceDir, cacheDataDir(appInfo));
            case FeatureScopes.PHONE -> {
                if (FeatureScopes.PHONE.equals(processName)) PrivacyTelephonyHooks.install(hooks, loader);
            }
            case "com.android.settings" -> {
                SettingsHooks.installGoogleSettingsEntry(hooks, loader);
                MigrationEntry.hookPackage(packageName, loader);
                if (FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) SettingsHooks.installSettingsNavigationSupport(hooks, loader);
            }
            case "com.android.systemui", "com.oplus.wallpapers" -> MigrationEntry.hookPackage(packageName, loader);
            case "com.google.android.googlequicksearchbox" -> {
                MigrationEntry.hookPackage(packageName, loader);
                boolean lensProcess = isLensProcess(processName);
                GoogleAppFeatureHooks.install(hooks, loader, lensProcess);
                if (lensProcess) LensHooks.installForApp(hooks, loader, appInfo.sourceDir, cacheDataDir(appInfo));
            }
        }
    }

    private static String cacheDataDir(ApplicationInfo info) {
        return info.deviceProtectedDataDir != null && !info.deviceProtectedDataDir.isEmpty()
                ? info.deviceProtectedDataDir : info.dataDir;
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
                 "com.google.android.apps.walletnfcrel",
                 FeatureScopes.PHONE -> true;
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
