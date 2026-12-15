package io.github.zopulus.coogle;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import java.util.Locale;

/** Replace the scanner's resources and Intent while preserving native key handling and animation. */
final class ActionButtonLensHooks {
    private Context hostContext, moduleContext;
    private Resources moduleResources;
    private Resources localizedResources;
    private Locale cachedLocale;
    private int colorId, tabId;
    private volatile boolean ready;

    static void install(HookInstaller hooks, ClassLoader loader, String apk, String dataDir) {
        if (!FeatureConfig.enabled(FeaturePolicy.ACTION_BUTTON_LENS)) return;
        hooks.runAtomic("ACTION LENS incompatible; original scanner retained", () -> {
            try (AppDexTargets targets = new AppDexTargets(loader, apk, dataDir)) {
                var found = targets.resolve(ActionButtonLensBinding.CACHE_FEATURE);
                if (found.isEmpty()) { hooks.info("ACTION LENS skip: native binding not unique"); return; }
                var binding = new ActionButtonLensBinding(found);
                var state = new ActionButtonLensHooks();
                hooks.install(binding.shortPress, chain -> {
                    if (!ActionButtonLensBinding.matchesShortPress((Intent) chain.getArg(0), (String) chain.getArg(1))
                            || !state.enabled()) return chain.proceed();
                    try {
                        Context host = binding.context(chain.getThisObject());
                        if (ActionButtonLensLaunch.availableEntry(host) == null) return chain.proceed();
                        binding.showHint(host, R.drawable.action_lens_tab, state.string(host, R.string.action_lens_hint));
                        return null;
                    } catch (ReflectiveOperationException failure) {
                        hooks.error("ACTION LENS native hint unavailable; original service retained", failure);
                        return chain.proceed();
                    }
                });
                int ownerIndex = binding.remoteLaunch ? 2 : 0;
                hooks.install(binding.availability, chain -> {
                    String owner = (String) chain.getArg(ownerIndex);
                    if (!ActionButtonLensBinding.SCANNER.equals(owner) || !state.enabled()) return chain.proceed();
                    Context host = (Context) chain.getArg(binding.remoteLaunch ? 0 : 2);
                    if (ActionButtonLensLaunch.availableEntry(host) == null) return chain.proceed();
                    Object[] args = chain.getArgs().toArray();
                    args[ownerIndex] = ActionButtonLensLaunch.PACKAGE;
                    // Native code still checks the selected user's installation and hidden-app state.
                    return chain.proceed(args);
                });
                hooks.install(HookInstaller.target(loader, "com.oplus.gesture.GestureApplication").getDeclaredMethod("onCreate"), chain -> {
                    Object result = chain.proceed();
                    try { state.prepare((Application) chain.getThisObject()); }
                    catch (Exception failure) { hooks.error("ACTION LENS resources unavailable; scanner retained", failure); }
                    return result;
                });
                hooks.install(binding.label, chain -> state.enabled() && chain.getThisObject() instanceof Context host
                        && ActionButtonLensLaunch.availableEntry(host) != null
                        ? state.string(host, R.string.action_lens_label) : chain.proceed());
                hooks.install(Resources.class.getDeclaredMethod("getDrawableForDensity", int.class, int.class, Resources.Theme.class), chain -> {
                    if (!state.ready) return chain.proceed();
                    int id = (int) chain.getArg(0);
                    if (id != state.colorId && id != state.tabId) return chain.proceed();
                    Resources resources = (Resources) chain.getThisObject();
                    if (resources == state.moduleResources || !state.enabled()
                            || !ActionButtonLensBinding.PACKAGE.equals(resources.getResourcePackageName(id))) {
                        return chain.proceed();
                    }
                    if (ActionButtonLensLaunch.availableEntry(state.hostContext) == null) return chain.proceed();
                    int replacement = id == state.colorId ? R.drawable.action_lens_color : R.drawable.action_lens_tab;
                    return state.moduleResources.getDrawableForDensity(replacement, (int) chain.getArg(1), null);
                });
                int intentIndex = binding.remoteLaunch ? 1 : 0;
                hooks.install(binding.launch, chain -> {
                    Intent intent = (Intent) chain.getArg(intentIndex);
                    if (intent == null || !state.enabled()) return chain.proceed();
                    Context context;
                    if (binding.remoteLaunch) {
                        if (!ActionButtonLensBinding.matchesRemote(intent)) return chain.proceed();
                        context = (Context) chain.getArg(0);
                    } else {
                        if (!ActionButtonLensBinding.SCENE.equals(chain.getArg(1))
                                || !ActionButtonLensBinding.SCANNER.equals(chain.getArg(2))
                                || !ActionButtonLensBinding.ACTION.equals(intent.getAction())) return chain.proceed();
                        context = binding.context(chain.getThisObject());
                    }
                    Intent lens = ActionButtonLensLaunch.destination(intent, context);
                    if (lens == null) return chain.proceed();
                    Object[] args = chain.getArgs().toArray();
                    args[intentIndex] = lens;
                    if (!binding.remoteLaunch) args[2] = ActionButtonLensLaunch.PACKAGE;
                    return chain.proceed(args);
                });
                for (int i = 6; i < found.size(); i++) hooks.deoptimize(found.get(i));
                hooks.info("ACTION LENS native scanner destination and resources installed");
            }
        });
    }

    private void prepare(Context context) throws Exception {
        // Lens may be hidden before first unlock; only resources determine readiness here.
        Resources resources = context.getResources();
        colorId = resources.getIdentifier("ac_ocrscanner_middle_icon", "drawable", ActionButtonLensBinding.PACKAGE);
        tabId = resources.getIdentifier("ac_tab_icon_ocrscanner", "drawable", ActionButtonLensBinding.PACKAGE);
        if (colorId == 0 || tabId == 0) return;
        hostContext = context;
        moduleContext = context.createPackageContext(BuildConfig.APPLICATION_ID, 0);
        moduleResources = moduleContext.getResources();
        moduleResources.getDrawable(R.drawable.action_lens_color, null);
        moduleResources.getDrawable(R.drawable.action_lens_tab, null);
        ready = true;
    }

    private synchronized String string(Context host, int resId) {
        Locale locale = host.getResources().getConfiguration().getLocales().get(0);
        if (localizedResources == null || !locale.equals(cachedLocale)) {
            Configuration cfg = new Configuration(moduleResources.getConfiguration());
            cfg.setLocale(locale);
            localizedResources = moduleContext.createConfigurationContext(cfg).getResources();
            cachedLocale = locale;
        }
        return localizedResources.getString(resId);
    }

    private boolean enabled() { return ready && FeatureConfig.enabled(FeaturePolicy.ACTION_BUTTON_LENS); }
    private ActionButtonLensHooks() { }
}
