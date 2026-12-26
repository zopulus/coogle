package io.github.zopulus.coogle;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

final class SignalModelHooks {
    private static final UUID MODEL_VENDOR = UUID.fromString("7038ddc8-30f2-11e6-b0ac-40a8f03d3f15");
    private static final Path HOTWORD_LIBRARY_CONFIG =
            Path.of("/system/etc/sysconfig/coogle-hotword-library.xml");
    private static final String PASSTHROUGH_MARKER = "coogle-signal-model: passthrough";
    private static volatile Boolean passthroughFirmware;

    static void install(HookInstaller hooks, ClassLoader loader) {
        if (!FeatureConfig.enabled(FeaturePolicy.HEY_GOOGLE)) return;
        try {
            Class<?> helper = Class.forName("com.android.server.soundtrigger.SoundTriggerHelper", false, loader);
            Class<?> model = Class.forName("android.hardware.soundtrigger.SoundTrigger$KeyphraseSoundModel", false, loader);
            Class<?> phrases = Class.forName("[Landroid.hardware.soundtrigger.SoundTrigger$Keyphrase;", false, loader);
            Method data = model.getMethod("getData");
            Method uuid = model.getMethod("getUuid");
            Method vendor = model.getMethod("getVendorUuid");
            Method version = model.getMethod("getVersion");
            Method keyphrases = model.getMethod("getKeyphrases");
            var constructor = model.getConstructor(UUID.class, UUID.class,
                    byte[].class, phrases, int.class);
            Method start = helper.getDeclaredMethod("startKeyphraseRecognition", int.class, model,
                    Class.forName("android.hardware.soundtrigger.IRecognitionStatusCallback", false, loader),
                    Class.forName("android.hardware.soundtrigger.SoundTrigger$RecognitionConfig", false, loader), boolean.class);
            hooks.install(start, chain -> {
                if (!FeatureConfig.enabled(FeaturePolicy.HEY_GOOGLE)
                        || !Integer.valueOf(101).equals(chain.getArg(0))) return chain.proceed();
                Object source = chain.getArg(1);
                Object replacement = null;
                try {
                    if (source != null && MODEL_VENDOR.equals(vendor.invoke(source)) && !usePassthroughModel(hooks)) {
                        byte[] original = (byte[]) data.invoke(source);
                        byte[] adapted = SignalModelAdapter.adapt(original);
                        replacement = constructor.newInstance(uuid.invoke(source), MODEL_VENDOR,
                                adapted, keyphrases.invoke(source), version.invoke(source));
                    }
                } catch (Exception failure) {
                    hooks.error("SIGNAL_MODEL unchanged: adaptation rejected", failure);
                }
                if (replacement == null) return chain.proceed();
                Object[] arguments = chain.getArgs().toArray();
                arguments[1] = replacement;
                return chain.proceed(arguments);
            });
            hooks.info("SIGNAL_MODEL READY constructor and startKeyphraseRecognition verified; known model only");
        } catch (Throwable failure) {
            hooks.error("SIGNAL_MODEL SKIP incompatible framework", failure);
        }
    }

    private static boolean usePassthroughModel(HookInstaller hooks) {
        Boolean cached = passthroughFirmware;
        if (cached != null) return cached;
        try {
            // The companion leaves this file unmounted when the ROM owns enrollment.
            if (!Files.isReadable(HOTWORD_LIBRARY_CONFIG)) return true;
            boolean passthrough = new String(Files.readAllBytes(HOTWORD_LIBRARY_CONFIG), StandardCharsets.UTF_8)
                    .contains(PASSTHROUGH_MARKER);
            passthroughFirmware = passthrough;
            if (passthrough) {
                hooks.info("SIGNAL_MODEL passthrough: ADSP firmware uses short operator names");
            }
            return passthrough;
        } catch (Exception failure) {
            hooks.error("SIGNAL_MODEL config unavailable; keeping original model", failure);
            return true;
        }
    }
}
