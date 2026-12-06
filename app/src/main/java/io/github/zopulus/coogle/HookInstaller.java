package io.github.zopulus.coogle;

import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import io.github.zopulus.coogle.migration.compat.ModernHookBridge;
import io.github.zopulus.coogle.migration.compat.ModernReflect;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

final class HookInstaller {
    private static final String TAG = "AssistantBridge";

    boolean deoptimize(Executable method) {
        return ModernHookBridge.requireModule().deoptimize(method);
    }

    static Class<?> target(ClassLoader loader, String name) throws ClassNotFoundException {
        return ModernReflect.findClass(name, loader);
    }

    static Method booleanMethod(Class<?> type, String name) throws NoSuchMethodException {
        Method method = type.getDeclaredMethod(name);
        if (method.getReturnType() != boolean.class || !Modifier.isStatic(method.getModifiers())) {
            throw new NoSuchMethodException(type.getName() + "." + name + " incompatible signature");
        }
        return method;
    }

    void install(Executable method, XposedInterface.Hooker hooker) {
        ModernHookBridge.hookInterceptor(method, hooker);
    }

    void runAtomic(String errorMessage, ModernHookBridge.ThrowingRunnable action) {
        ModernHookBridge.runAtomic(TAG, errorMessage, action);
    }

    int deoptimizeCallers(Class<?> type, String... names) {
        int count = 0;
        List<String> callers = List.of(names);
        for (Method method : type.getDeclaredMethods()) {
            if (callers.contains(method.getName()) && !Modifier.isNative(method.getModifiers())
                    && !Modifier.isAbstract(method.getModifiers()) && deoptimize(method)) count++;
        }
        return count;
    }

    void info(String message) {
        ModernHookBridge.requireModule().log(Log.INFO, TAG, message);
    }

    void error(String message, Throwable error) {
        ModernHookBridge.requireModule().log(Log.ERROR, TAG, message, error);
    }
}
