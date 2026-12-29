package io.github.zopulus.coogle;

import android.content.Context;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Lookup only. Host classes and their loaders are never cached across processes. */
final class PrivacyReflect {
    static Context readContext(Object target, Field field) {
        Object value = readField(target, field);
        return value instanceof Context ? (Context) value : null;
    }

    static Object readField(Object target, Field field) {
        if (target == null || field == null) return null;
        try {
            return field.get(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    static int readInt(Object target, Field field, int fallback) {
        if (target == null || field == null) return fallback;
        try {
            return field.getInt(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return fallback;
        }
    }

    static String asString(Object value) {
        return value instanceof String ? (String) value : null;
    }

    static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    static Method findMethod(Class<?> type, String name, Class<?>... params)
            throws NoSuchMethodException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    static Method findOptionalMethod(ClassLoader loader, String className,
                                               String methodName, Class<?>... params) {
        try {
            return findMethod(HookInstaller.target(loader, className), methodName, params);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private PrivacyReflect() {}
}
