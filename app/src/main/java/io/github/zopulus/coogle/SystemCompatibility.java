package io.github.zopulus.coogle;

/** The only platform eligibility requirement is ColorOS major version 16 or 17. */
final class SystemCompatibility {
    private static final boolean COLOR_OS_17 = checkColorOs17();

    private SystemCompatibility() { }

    static boolean isColorOs17() {
        return COLOR_OS_17;
    }

    private static boolean checkColorOs17() {
        try {
            var get = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
            String version = (String) get.invoke(null, "ro.build.version.oplusrom");
            if (version == null || version.isEmpty()) {
                version = (String) get.invoke(null, "ro.build.version.oplusrom.display");
            }
            return version != null && version.trim().matches("(?i)V?(?:16|17)(?:\\.[0-9]+)*");
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }
}
