package io.github.zopulus.coogle;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Enables the gallery's native Lens action in the photo recommendations. */
final class GalleryPhotoHooks {
    private static final String CLASSES = "com.oplus.aiunit.vision.";
    private static final String PHOTO_PAGE = "com.oplus.gallery.photo_page.";
    private static final String LENS_FLAG = "feature_is_support_google_lens";
    private static final String GOOGLE = "com.google.android.googlequicksearchbox";

    static void install(HookInstaller hooks, ClassLoader loader) {
        if (!FeatureConfig.enabled(FeaturePolicy.GALLERY_LENS)) return;
        hooks.runAtomic("Gallery photo Lens recommendations unavailable", () -> resolve(hooks, loader).run());
    }

    // Check every dependency before installing anything. A partial match must not claim this layout.
    private static Runnable prepare(HookInstaller hooks, ClassLoader loader, Binding binding)
            throws ReflectiveOperationException {
        Method query = binding.query();

        Class<?> inputs = HookInstaller.target(loader, PHOTO_PAGE + "viewmodel.inputarguments.PhotoInputArgumentsViewModel");
        Class<?> fragmentActivity = HookInstaller.target(loader, "androidx.fragment.app.FragmentActivity");
        Method readInputs = inputs.getDeclaredMethod("m", fragmentActivity, Intent.class, Bundle.class);
        Class<?> wrapper = HookInstaller.target(loader, CLASSES + binding.wrapper());
        Class<?> lifecycle = HookInstaller.target(loader, "androidx.lifecycle.Lifecycle");
        Class<?> callback = HookInstaller.target(loader, CLASSES + binding.callback());
        Method checkLens = wrapper.getDeclaredMethod("Q", lifecycle, callback);
        ThreadLocal<Boolean> readingPhotoInputs = new ThreadLocal<>();
        AtomicBoolean lensAppAvailable = new AtomicBoolean();

        var buildFactories = HookInstaller.target(loader, CLASSES + binding.build()).getDeclaredMethod("invoke");
        var skipGoogleFactories = HookInstaller.target(loader, CLASSES + binding.skip()).getDeclaredMethod("invoke");
        Class<?> skipType = skipGoogleFactories.getReturnType();
        if (!buildFactories.getReturnType().isAssignableFrom(ArrayList.class)
                || (skipType != boolean.class && !skipType.isAssignableFrom(Boolean.class))) {
            throw new NoSuchMethodException("Incompatible Gallery factory return types");
        }
        Class<?> passScan = HookInstaller.target(loader, binding.pass());
        ThreadLocal<boolean[]> buildingFactories = new ThreadLocal<>();

        Class<?> observer = HookInstaller.target(loader, binding.observer());
        Class<?> result = HookInstaller.target(loader, CLASSES + binding.result());
        var render = observer.getDeclaredMethod("invoke", result);
        Field status = result.getField("a");
        Field imageKey = result.getField("b");
        Field items = result.getField("c");
        var copy = result.getConstructor(status.getType(), String.class, List.class);
        String itemClass = PHOTO_PAGE + "viewmodel.funcRecommend.FuncItem";
        Class<?> translate = HookInstaller.target(loader, itemClass + "$o");
        Class<?> lens = HookInstaller.target(loader, itemClass + "$g");
        Field itemState = lens.getField("a");
        Object supported = itemState.getType().getField("DETECTED_SUPPORTED").get(null);
        Object end = status.getType().getField("END").get(null);

        return () -> {
            hooks.deoptimize(checkLens);
            hooks.install(query, chain -> {
                Object key = chain.getArg(1);
                if (LENS_FLAG.equals(key) && FeatureConfig.enabled(FeaturePolicy.GALLERY_LENS)) return true;
                if ("is_region_cn".equals(key) && Boolean.TRUE.equals(readingPhotoInputs.get())
                        && FeatureConfig.enabled(FeaturePolicy.GALLERY_LENS)) {
                    return false;
                }
                return chain.proceed();
            });
            // This method reads is_region_cn to set the photo page's Lens eligibility.
            hooks.deoptimize(readInputs);
            hooks.install(readInputs, chain -> {
                if (!FeatureConfig.enabled(FeaturePolicy.GALLERY_LENS) || Boolean.TRUE.equals(readingPhotoInputs.get())
                        || !(chain.getArg(0) instanceof Context context)) return chain.proceed();
                boolean available = hasLens(context);
                lensAppAvailable.set(available);
                if (!available) return chain.proceed();
                readingPhotoInputs.set(true);
                try {
                    return chain.proceed();
                } finally {
                    readingPhotoInputs.remove();
                }
            });
            hooks.install(skipGoogleFactories, chain -> {
                Object original = chain.proceed();
                boolean[] added = buildingFactories.get();
                if (added == null || !Boolean.TRUE.equals(original)) return original;
                added[0] = true;
                return false;
            });
            hooks.install(buildFactories, chain -> {
                if (!FeatureConfig.enabled(FeaturePolicy.GALLERY_LENS) || buildingFactories.get() != null) return chain.proceed();
                boolean[] added = {false};
                buildingFactories.set(added);
                try {
                    Object original = chain.proceed();
                    // The native branch builds both Lens and pass scanning. Keep only the added Lens factory.
                    if (added[0] && original instanceof List<?> factories) {
                        var filtered = new ArrayList<>(factories);
                        if (filtered.removeIf(passScan::isInstance)) return filtered;
                    }
                    return original;
                } finally {
                    buildingFactories.remove();
                }
            });
            hooks.install(render, chain -> {
                Object original = chain.getArg(0);
                if (!FeatureConfig.enabled(FeaturePolicy.GALLERY_LENS) || original == null
                        || !(items.get(original) instanceof List<?> actions)) return chain.proceed();

                // Only suppress the first batch provisionally. The final decision belongs to
                // this image, even if another photo has since changed app availability.
                Object phase = status.get(original);
                boolean hideTranslate = phase != end && lensAppAvailable.get();
                boolean hasTranslate = false;
                for (Object action : actions) {
                    if (translate.isInstance(action)) hasTranslate = true;
                    if (lens.isInstance(action) && itemState.get(action) == supported) hideTranslate = true;
                }
                if (!hideTranslate || !hasTranslate) return chain.proceed();
                List<Object> updated = new ArrayList<>(actions.size() - 1);
                for (Object action : actions) if (!translate.isInstance(action)) updated.add(action);
                return chain.proceed(new Object[] {copy.newInstance(phase, imageKey.get(original), updated)});
            });
            hooks.info("Gallery photo Lens recommendations installed");
        };
    }

    private record Binding(Method query, String wrapper, String callback, String build,
                           String skip, String pass, String observer, String result) {}

    private static Runnable resolve(HookInstaller hooks, ClassLoader loader) throws ReflectiveOperationException {
        for (String owner : new String[]{"g8e", "r7e", "exb"}) {
            try {
                Method query = HookInstaller.target(loader, CLASSES + owner)
                        .getDeclaredMethod("c", int.class, String.class, boolean.class);
                if (query.getReturnType() != boolean.class) continue;
                Binding candidate = switch (owner) {
                    case "g8e" -> new Binding(query, "z5u", "dc60$a", "xu40", "ku40",
                            CLASSES + "rvp", CLASSES + "k250", "qsn");
                    case "r7e" -> new Binding(query, "v3u", "e960$a", "as40", "nr40",
                            CLASSES + "ptp", CLASSES + "lz40", "oqn");
                    default -> new Binding(query, "spp", "me00$a", "t9z", "g9z",
                            PHOTO_PAGE + "viewmodel.funcRecommend.factory.GooglePassScanFuncFactory",
                            PHOTO_PAGE + "ui.section.intelliRecommend.PhotoIntelliFuncSection$subscribeLiveDataFromViewModel$1",
                            "j3k");
                };
                return prepare(hooks, loader, candidate);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Try the next known gallery layout.
            }
        }
        throw new NoSuchMethodException("Unsupported Gallery Lens layout");
    }

    private static final Intent LENS_INTENT = new Intent(Intent.ACTION_VIEW, Uri.parse("google://lens")).setPackage(GOOGLE);
    private static volatile long lensCheckedAt;
    private static volatile boolean lensResolved;

    private static boolean hasLens(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (lensCheckedAt != 0L && now - lensCheckedAt < 30_000L) return lensResolved;
        boolean resolved = LENS_INTENT.resolveActivity(context.getPackageManager()) != null;
        lensResolved = resolved;
        lensCheckedAt = now == 0L ? 1L : now;
        return resolved;
    }

    private GalleryPhotoHooks() {}
}
