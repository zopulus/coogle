package io.github.zopulus.coogle;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;

/** Names may change; retain the inspected eligibility signatures and controller layouts. */
final class LensBinding {
    static boolean isPair(Method create, Method talk) {
        for (Constructor<?> constructor : create.getDeclaringClass().getDeclaredConstructors()) {
            Class<?>[] p = constructor.getParameterTypes();
            if (!isCreateConstructor(p)) continue;
            Method[] pair = select(java.util.List.of(create, talk), p[1]);
            if (pair != null && pair[0].equals(create) && pair[1].equals(talk)) return true;
        }
        return false;
    }
    static Method[] select(Collection<Method> candidates, Class<?> gate) {
        Method create = null, talk = null;
        for (Method method : candidates) {
            if (!isPredicate(method)) continue;
            Class<?> owner = method.getDeclaringClass();
            for (Constructor<?> constructor : owner.getDeclaredConstructors()) {
                Class<?>[] p = constructor.getParameterTypes();
                if (isCreateConstructor(p) && p[1] == gate) {
                    if (create != null && !create.equals(method)) return null;
                    create = method;
                }
                if (isTalkConstructor(p) && hasModeGetter(owner)) {
                    if (talk != null && !talk.equals(method)) return null;
                    talk = method;
                }
            }
        }
        return create == null || talk == null || create.equals(talk) ? null : new Method[]{create, talk};
    }

    private static boolean isPredicate(Method method) {
        int flags = method.getModifiers();
        return method.getParameterCount() == 0 && method.getReturnType() == boolean.class
                && !Modifier.isStatic(flags) && !Modifier.isAbstract(flags) && !Modifier.isNative(flags)
                && !method.isSynthetic();
    }

    private static boolean isCreateConstructor(Class<?>[] p) {
        // Google 17.84.12 dropped the trailing long. Keep both verified layouts.
        return (p.length == 3 || (p.length == 4 && p[3] == long.class))
                && p[0].getName().equals("com.google.apps.tiktok.account.AccountId")
                && !p[1].isPrimitive() && p[2] == boolean.class;
    }

    private static boolean isTalkConstructor(Class<?>[] p) {
        // Structural invariant across Google 17.68+: 3..6 leading reference dependencies,
        // >= 2 contiguous boolean feature flags, and 1 trailing non-primitive state parameter.
        if (p.length < 6 || p.length > 32 || p[p.length - 1].isPrimitive() || p[p.length - 1] == Boolean.class)
            return false;
        int flagsStart = -1;
        for (int i = 0; i < p.length - 1; i++) {
            if (p[i] == boolean.class) {
                flagsStart = i;
                break;
            }
            if (p[i].isPrimitive()) return false;
        }
        if (flagsStart < 3 || flagsStart > 6 || (p.length - 1 - flagsStart) < 2) return false;
        for (int i = flagsStart; i < p.length - 1; i++) if (p[i] != boolean.class) return false;
        return true;
    }

    private static boolean hasModeGetter(Class<?> owner) {
        int count = 0;
        for (Method method : owner.getDeclaredMethods())
            if (method.getReturnType() == long.class && method.getParameterCount() == 0
                    && !Modifier.isStatic(method.getModifiers())) count++;
        return count == 1;
    }
    private LensBinding() {}
}
