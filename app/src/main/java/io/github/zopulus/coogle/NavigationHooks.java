package io.github.zopulus.coogle;

import android.content.Context;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import static io.github.zopulus.coogle.HookInstaller.target;
import static io.github.zopulus.coogle.HookInstaller.booleanMethod;

final class NavigationHooks {
    private static final AtomicBoolean installed = new AtomicBoolean();
    private static final AtomicBoolean gateFailureLogged = new AtomicBoolean();

    static void install(HookInstaller hooks, ClassLoader loader, AppDexTargets targets) {
        if (!FeatureConfig.enabled(FeaturePolicy.NAVIGATION) || !installed.compareAndSet(false, true)) return;
        hooks.runAtomic("SKIP incompatible navigation path; navigation hooks removed", () -> {
            Class<?> features;
            try { features = target(loader, "com.android.common.config.FeatureOption"); }
            catch (ClassNotFoundException renamed) {
                NavigationBinding binding = targets.resolveNavigation();
                if (binding == null) throw new NoSuchMethodException("Native navigation path not uniquely found");
                installRenamed(hooks, binding);
                return;
            }
            Class<?> controller = target(loader, "com.android.launcher3.circlesearch.OplusHideNavHandleController");
            Class<?> instance = target(loader, controller.getName() + "$INSTANCE");
            Class<?> consumer = target(loader, "com.android.quickstep.inputconsumers.OplusCuiInputConsumer");
            Class<?> companion = target(loader, consumer.getName() + "$Companion");
            Class<?> listener = target(loader, "com.android.quickstep.inputconsumers.a");
            Class<?> service = target(loader, "com.android.quickstep.OplusBaseTouchInteractionService");
            GateBinding navigation = GateBinding.bind(target(loader, "com.oplus.quickstep.navigation.a"));
            // Preflight the entire inspected path before installing any behavioral hooks.
            Method circle = booleanMethod(features, "isSupportCircleToSearch");
            Method hidden = booleanMethod(features, "isSupportCircleToSearchNavbarHidden");
            Method supported = booleanMethod(instance, "isSupportCircleToSearchHandle");
            controller.getDeclaredMethod("init");
            companion.getDeclaredMethod("e", int.class, Context.class);
            // Only these methods change behavior. Native event handlers and dispatch remain original.
            hooks.install(circle, chain -> FeatureConfig.enabled(FeaturePolicy.NAVIGATION) ? true : chain.proceed());
            hooks.install(hidden, chain -> FeatureConfig.enabled(FeaturePolicy.NAVIGATION) ? true : chain.proceed());
            try {
                Method gemini = booleanMethod(features, "isSupportGemini");
                hooks.install(gemini, chain -> FeatureConfig.enabled(FeaturePolicy.NAVIGATION) ? true : chain.proceed());
            } catch (NoSuchMethodException ignored) {}
            installSupportGate(hooks, supported, navigation);
            // Only inspected callers of the three gates need ART inlining invalidated.
            int deoptimized = hooks.deoptimizeCallers(controller, "init", "onChange", "isEducationNeeded", "isEducationShowing",
                            "isHandleShowing", "cancelEducation", "showEducation", "c")
                    + hooks.deoptimizeCallers(consumer, "n", "onMotionEvent")
                    + hooks.deoptimizeCallers(companion, "a", "e")
                    + hooks.deoptimizeCallers(listener, "onShowPress", "onLongPress")
                    + hooks.deoptimizeCallers(service, "onCreate");
            hooks.info("READY three navigation gates installed; deoptimized callers=" + deoptimized);
        });
    }

    private static void installRenamed(HookInstaller hooks, NavigationBinding binding) {
        for (var caller : binding.callers) hooks.deoptimize(caller);
        for (Method gate : List.of(binding.circle, binding.hidden, binding.gemini))
            hooks.install(gate, chain -> FeatureConfig.enabled(FeaturePolicy.NAVIGATION) ? true : chain.proceed());
        installSupportGate(hooks, binding.supported, binding.navigation);
        hooks.info("READY native navigation and Gemini gates installed; callers=" + binding.callers.size());
    }

    private static void installSupportGate(HookInstaller hooks, Method supported, GateBinding navigation) {
        hooks.install(supported, chain -> {
            if (!FeatureConfig.enabled(FeaturePolicy.NAVIGATION)) return chain.proceed();
            try { return navigation.eligible(); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                if (gateFailureLogged.compareAndSet(false, true)) hooks.error("Native observers unavailable; gate closed", error);
                return false;
            }
        });
    }

    private NavigationHooks() {}
}
