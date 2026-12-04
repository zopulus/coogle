package io.github.zopulus.coogle;

import android.util.Log;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

final class HookInstaller {
    @FunctionalInterface
    interface InstallAction {
        void run() throws Throwable;
    }

    private static final String TAG = "AssistantBridge";
    private final XposedModule module;
    private final ThreadLocal<List<XposedInterface.HookHandle>> rollback = new ThreadLocal<>();

    HookInstaller(XposedModule module) { this.module = module; }

    boolean deoptimize(Executable method) { return module.deoptimize(method); }

    static Class<?> target(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    static Method booleanMethod(Class<?> type, String name) throws NoSuchMethodException {
        Method method = type.getDeclaredMethod(name);
        if (method.getReturnType() != boolean.class || !Modifier.isStatic(method.getModifiers())) {
            throw new NoSuchMethodException(type.getName() + "." + name + " incompatible signature");
        }
        return method;
    }

    void install(Executable method, XposedInterface.Hooker hooker) {
        method.setAccessible(true);
        XposedInterface.HookHandle handle = module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(hooker);
        List<XposedInterface.HookHandle> active = rollback.get();
        if (active != null) active.add(handle);
    }

    void runAtomic(String errorMessage, InstallAction action) {
        List<XposedInterface.HookHandle> parent = rollback.get();
        List<XposedInterface.HookHandle> installed = new ArrayList<>();
        rollback.set(installed);
        try {
            action.run();
            if (parent != null) parent.addAll(installed);
        } catch (Throwable failure) {
            for (int i = installed.size() - 1; i >= 0; i--) {
                try { installed.get(i).unhook(); } catch (Throwable ignored) { }
            }
            error(errorMessage, failure);
        } finally {
            if (parent == null) rollback.remove(); else rollback.set(parent);
        }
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
        module.log(Log.INFO, TAG, message);
    }

    void error(String message, Throwable error) {
        module.log(Log.ERROR, TAG, message, error);
    }
}
