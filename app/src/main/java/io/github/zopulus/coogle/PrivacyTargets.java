package io.github.zopulus.coogle;

import android.content.Context;
import android.os.Binder;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.function.BiPredicate;

/**
 * Caller allowlist for privacy restrictions.
 * Restricts only Google services and clients that can leak device location or phone identity;
 * this list is independent of LSPosed scope.
 */
final class PrivacyTargets {
    private static final int USER_ID_RANGE = 100_000;
    private static final int FIRST_APP_UID = 10_000;
    static boolean isTargetPackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        return switch (packageName) {
            case "com.google.android.gms",
                 "com.google.android.gsf",
                 "com.android.vending",
                 "com.google.android.googlequicksearchbox",
                 "com.android.chrome",
                 "com.chrome.beta",
                 "com.chrome.dev",
                 "com.chrome.canary",
                 "com.google.android.apps.maps",
                 "com.google.android.apps.mapslite",
                 "com.google.android.apps.earth",
                 "com.google.android.youtube",
                 "com.google.android.apps.youtube.music",
                 "com.google.android.apps.bard",
                 "com.google.android.apps.photos" -> true;
            default -> false;
        };
    }

    // Only trust package names already verified by the framework, e.g. CallerIdentity.
    static boolean verifiedTarget(String pkg, int uid) {
        return isAppUid(uid) && isTargetPackage(pkg);
    }

    static boolean isAppUid(int uid) {
        int appId = uid % USER_ID_RANGE;
        return appId >= FIRST_APP_UID && appId < 20_000;
    }

    static boolean isTargetCaller(Context context, String pkg, int uid) {
        if (context == null || !isAppUid(uid)) return false;
        if (pkg != null && !isTargetPackage(pkg)) return false;
        // Keep the original UID, but do not inherit the caller's package visibility.
        // Let PackageManager manage invalidation on uninstall, UID reuse and user removal.
        long token = Binder.clearCallingIdentity();
        try {
            String[] owners = context.getPackageManager().getPackagesForUid(uid);
            if (owners == null || owners.length == 0) return false;
            boolean found = pkg == null;
            for (String owner : owners) {
                if (owner == null) return false;
                if (pkg == null && !isTargetPackage(owner)) return false;
                if (owner.equals(pkg)) found = true;
            }
            return found;
        } catch (RuntimeException ignored) {
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    static boolean isTargetUid(Context context, int uid) {
        return isTargetCaller(context, null, uid);
    }

    // Keep the original Binder for death recipients, cancellation and unregister.
    static Object wrap(Class<?> type, Object listener, BiPredicate<String, Object[]> forward) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                if ("equals".equals(method.getName())) return proxy == args[0];
                if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
            }
            if (method.getReturnType() == void.class && !forward.test(method.getName(), args)) return null;
            try {
                return method.invoke(listener, args);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        });
    }

    private PrivacyTargets() {}
}
