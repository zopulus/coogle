package io.github.zopulus.coogle;

import android.content.Context;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import static io.github.zopulus.coogle.HookInstaller.target;
import static io.github.zopulus.coogle.HookInstaller.booleanMethod;

final class SearchBarHooks {
    static void install(HookInstaller hooks, ClassLoader loader, AppDexTargets targets) {
        if (!FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR)) return;
        hooks.runAtomic("Google search bar unavailable; partial hooks removed", () -> {
            Class<?> feature;
            Method query, breeno, search, init;
            Field export;
            try {
                feature = target(loader, "com.android.common.config.FeatureOption");
                query = booleanMethod(feature, "getHasQsbAtBottomFeature");
                breeno = booleanMethod(feature, "getSIsSupportBreenoEntry");
                search = booleanMethod(feature, "getSIsSupportSearchEntry");
                init = feature.getDeclaredMethod("initFeature", Context.class);
                export = feature.getDeclaredField("isExp");
                export.setAccessible(true);
                if (export.getType() != boolean.class || !Modifier.isStatic(export.getModifiers())) {
                    throw new NoSuchFieldException("Launcher export feature signature changed");
                }
            } catch (ReflectiveOperationException renamed) {
                SearchBarBinding binding = targets.resolveSearchBar();
                if (binding == null) {
                    hooks.info("SEARCH_BAR skip: launcher features not uniquely found");
                    return;
                }
                installRenamed(hooks, binding);
                return;
            }
            hooks.install(query, chain -> FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR) ? true : chain.proceed());
            // QSB needs the export bottom-search implementation, but the independent
            // page-indicator button must retain its native Breeno action and settings.
            hooks.install(breeno,chain ->
                    FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR) ? true : chain.proceed());
            hooks.install(search,chain ->
                    FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR) ? false : chain.proceed());
            hooks.install(init,chain -> {
                Object result=chain.proceed();
                if (FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR)) export.setBoolean(null,true);
                return result;
            });
        });
    }

    private static void installRenamed(HookInstaller hooks, SearchBarBinding binding) {
        for (Method caller : binding.callers) hooks.deoptimize(caller);
        hooks.install(binding.query, chain -> FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR) ? true : chain.proceed());
        // These getters are now inlined field reads. Keep the native initializers and
        // adjust only their inspected output flags, including later package refreshes.
        hooks.install(binding.breeno, chain -> {
            Object result = chain.proceed();
            if (FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR)) binding.breenoFlag.setBoolean(null, true);
            return result;
        });
        hooks.install(binding.search, chain -> {
            Object result = chain.proceed();
            if (FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR)) binding.searchFlag.setBoolean(null, false);
            return result;
        });
        hooks.install(binding.init, chain -> {
            Object result = chain.proceed();
            if (FeatureConfig.enabled(FeaturePolicy.SEARCH_BAR)) {
                binding.exportFlag.setBoolean(null, true);
                binding.breenoFlag.setBoolean(null, true);
                binding.searchFlag.setBoolean(null, false);
            }
            return result;
        });
        hooks.info("SEARCH_BAR installed: " + binding.init.getDeclaringClass().getName()
                + "; QSB callers=" + binding.callers.size());
    }
}
