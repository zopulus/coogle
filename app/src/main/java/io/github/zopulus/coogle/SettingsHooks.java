package io.github.zopulus.coogle;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import static io.github.zopulus.coogle.HookInstaller.target;
import static io.github.zopulus.coogle.HookInstaller.booleanMethod;

final class SettingsHooks {
    static void installGoogleSettingsEntry(HookInstaller hooks, ClassLoader loader) {
        int hooked = 0;
        for (String className : new String[] {
                "com.oplus.settings.feature.homepage.controller.GooglePreferenceController",
                "com.oplus.settings.feature.homepage.TopLevelGoogleAccountPreferenceController" }) {
            try {
                Class<?> controller = target(loader, className);
                for (Method method : controller.getDeclaredMethods()) {
                    if (method.getName().equals("getAvailabilityStatus") && method.getReturnType() == int.class
                            && method.getParameterCount() == 0 && !Modifier.isAbstract(method.getModifiers())) {
                        hooks.install(method, chain -> FeatureConfig.enabled(FeaturePolicy.GOOGLE_ENTRY) ? 0 : chain.proceed());
                        hooked++;
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (hooked > 0) hooks.info("Settings Google entry controller hook installed; controllers=" + hooked);
        else hooks.error("Google Settings entry hook unavailable", new NoSuchMethodException());
    }

    static void installSettingsNavigationSupport(HookInstaller hooks, ClassLoader loader) {
        Class<?> feature;
        try {
            feature = target(loader, "com.oplus.settings.utils.CustomizeFeatureUtils");
        } catch (ClassNotFoundException error) {
            hooks.error("Settings CustomizeFeatureUtils unavailable", error);
            return;
        }
        boolean anyHooked = false;
        try {
            int count = 0;
            for (Method method : feature.getDeclaredMethods()) {
                if (method.getName().equals("isSupportCircleToSearch") && method.getReturnType() == boolean.class
                        && !Modifier.isAbstract(method.getModifiers())) {
                    hooks.install(method, chain -> FeatureConfig.enabled(FeaturePolicy.NAVIGATION) ? true : chain.proceed());
                    count++;
                }
            }
            if (count == 0) throw new NoSuchMethodException(feature.getName() + ".isSupportCircleToSearch");
            anyHooked = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hooks.error("Settings Circle to Search category unavailable", error);
        }
        try {
            Method hidden = booleanMethod(feature, "isSupportCircleToSearchNavbarHidden");
            hooks.install(hidden, chain -> FeatureConfig.enabled(FeaturePolicy.NAVIGATION) ? true : chain.proceed());
            anyHooked = true;
            hooks.info("SETTINGS Circle to Search and hidden circle supported");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hooks.error("Settings hidden support unavailable", error);
        }
        if (anyHooked) {
            try {
                Class<?> fragment = target(loader, "com.oplus.settings.feature.navbar.NavigationBarSettingsFragment");
                for (Method method : fragment.getDeclaredMethods()) {
                    String name = method.getName();
                    if ((name.startsWith("needShow") || name.startsWith("lambda$"))
                            && !Modifier.isAbstract(method.getModifiers()) && !Modifier.isNative(method.getModifiers())) {
                        hooks.deoptimize(method);
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        }
    }
}
