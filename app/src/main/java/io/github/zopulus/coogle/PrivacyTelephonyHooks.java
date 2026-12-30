package io.github.zopulus.coogle;

import static io.github.zopulus.coogle.PrivacyReflect.*;

import android.content.Context;
import android.os.Binder;
import android.telephony.SubscriptionInfo;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * com.android.phone privacy hooks for Google services without adding GMS to LSPosed scope.
 * Restricts cell/radio-region leaks (PRIVACY_NETWORK) and device phone numbers (PRIVACY_PHONE_NUMBER)
 * while preserving active emergency calls.
 */
final class PrivacyTelephonyHooks {
    private static volatile Constructor<?> subBuilderCtor;
    private static volatile Method subBuilderSetNumber;
    private static volatile Method subBuilderBuild;

    private record EmergencyChecks(Field instance, Method anyPhone) {}
    private static volatile EmergencyChecks checks;

    static void install(HookInstaller hooks, ClassLoader loader) {
        hooks.runAtomic("Privacy telephony hooks inactive: emergency state unavailable", () -> {
            // This firmware may never construct EmergencyStateTracker. The phone service's own
            // check covers Telecom calls, emergency SMS and callback mode across all slots.
            Class<?> manager = HookInstaller.target(loader, "com.android.phone.PhoneInterfaceManager");
            Field singleton = findField(manager, "sInstance");
            Method check = findMethod(manager, "isAnyPhoneInEmergencyState");
            if (!Modifier.isStatic(singleton.getModifiers()) || singleton.getType() != manager
                    || check.getReturnType() != boolean.class)
                throw new NoSuchMethodException("Unsupported phone emergency check");
            checks = new EmergencyChecks(singleton, check);
        });
        if (checks == null) return;
        initSubscriptionBuilder(hooks);
        installPhoneInterfaceHooks(hooks, loader);
        installPhoneSubInfoHooks(hooks, loader);
        installSubscriptionManagerHooks(hooks, loader);
    }

    private static void installPhoneInterfaceHooks(HookInstaller hooks, ClassLoader loader) {
        hooks.runAtomic("Privacy PhoneInterfaceManager hooks unavailable", () -> {
            Class<?> pimClass = HookInstaller.target(loader, "com.android.phone.PhoneInterfaceManager");
            Field appField = findField(pimClass, "mApp");
            Method sanitize = findOptionalMethod(loader, "android.telephony.ServiceState",
                    "createLocationInfoSanitizedCopy", boolean.class);
            for (Method m : pimClass.getDeclaredMethods()) {
                if (m.isSynthetic() || Modifier.isAbstract(m.getModifiers())) continue;
                String name = m.getName();
                int params = m.getParameterCount();
                if (("getAllCellInfo".equals(name) || "getNeighboringCellInfo".equals(name))
                        && params == 2 && m.getReturnType() == List.class) {
                    filter(hooks, m, appField, 0, FeaturePolicy.PRIVACY_NETWORK, Collections.emptyList());
                } else if (("getCellLocation".equals(name) && params == 2)
                        || ("getLastKnownCellIdentity".equals(name) && params == 3)) {
                    filter(hooks, m, appField, params - 2, FeaturePolicy.PRIVACY_NETWORK, null);
                } else if (("requestCellInfoUpdate".equals(name) && params == 4)
                        || ("requestCellInfoUpdateWithWorkSource".equals(name) && params == 5)) {
                    Class<?> callback = m.getParameterTypes()[1];
                    if (!callback.getName().equals("android.telephony.ICellInfoCallback")) continue;
                    hooks.install(m, chain -> {
                        if (chain.getArg(1) == null) return chain.proceed();
                        String pkg = asString(chain.getArg(2));
                        if (pkg != null && !PrivacyTargets.isTargetPackage(pkg)) return chain.proceed();
                        Context ctx = readContext(chain.getThisObject(), appField);
                        if (!PrivacyTargets.isTargetCaller(ctx, pkg, Binder.getCallingUid()))
                            return chain.proceed();
                        // Keep the service's permission checks, WorkSource checks and onError delivery.
                        Object[] args = chain.getArgs().toArray();
                        args[1] = PrivacyTargets.wrap(callback, args[1], (method, values) -> {
                            if ("onCellInfo".equals(method) && FeatureConfig.enabled(FeaturePolicy.PRIVACY_NETWORK)
                                    && values[0] instanceof List<?> cells && !cells.isEmpty()
                                    && !isEmergency()) values[0] = Collections.emptyList();
                            return true;
                        });
                        return chain.proceed(args);
                    });
                } else if ("getServiceStateForSlot".equals(name) && params == 5 && sanitize != null) {
                    hooks.install(m, chain -> {
                        Object state = chain.proceed();
                        if (state == null || !shouldBlock(FeaturePolicy.PRIVACY_NETWORK,
                                chain.getThisObject(), appField, chain.getArg(3))) return state;
                        try {
                            return sanitize.invoke(state, true);
                        } catch (ReflectiveOperationException | RuntimeException ignored) {
                            return null;
                        }
                    });
                } else if ("getNetworkCountryIsoForPhone".equals(name) && params == 1) {
                    filter(hooks, m, appField, -1, FeaturePolicy.PRIVACY_NETWORK, "");
                } else if ("getLine1NumberForDisplay".equals(name) && params == 3) {
                    filter(hooks, m, appField, 1, FeaturePolicy.PRIVACY_PHONE_NUMBER, "");
                }
            }
        });
    }

    private static void installPhoneSubInfoHooks(HookInstaller hooks, ClassLoader loader) {
        hooks.runAtomic("Privacy PhoneSubInfoController hooks unavailable", () -> {
            Class<?> cls = HookInstaller.target(loader, "com.android.internal.telephony.PhoneSubInfoController");
            Field contextField = findField(cls, "mContext");
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isSynthetic() || Modifier.isAbstract(m.getModifiers())) continue;
                String name = m.getName();
                int params = m.getParameterCount();
                if (("getLine1Number".equals(name) || "getMsisdn".equals(name)) && params == 2) {
                    filter(hooks, m, contextField, 0, FeaturePolicy.PRIVACY_PHONE_NUMBER, "");
                } else if (("getLine1NumberForSubscriber".equals(name)
                        || "getMsisdnForSubscriber".equals(name)) && params == 3) {
                    filter(hooks, m, contextField, 1, FeaturePolicy.PRIVACY_PHONE_NUMBER, "");
                } else if ("getIsimImpu".equals(name) && params == 1) {
                    filter(hooks, m, contextField, -1, FeaturePolicy.PRIVACY_PHONE_NUMBER, new String[0]);
                } else if ("getImsPublicUserIdentities".equals(name) && params == 2) {
                    filter(hooks, m, contextField, 1, FeaturePolicy.PRIVACY_PHONE_NUMBER, Collections.emptyList());
                }
            }
        });
    }

    private static void installSubscriptionManagerHooks(HookInstaller hooks, ClassLoader loader) {
        hooks.runAtomic("Privacy SubscriptionManagerService hooks unavailable", () -> {
            Class<?> cls = HookInstaller.target(loader,
                    "com.android.internal.telephony.subscription.SubscriptionManagerService");
            Field contextField = findField(cls, "mContext");
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isSynthetic() || Modifier.isAbstract(m.getModifiers())) continue;
                String name = m.getName();
                int params = m.getParameterCount();
                if ("getPhoneNumber".equals(name) && params == 4) {
                    filter(hooks, m, contextField, 2, FeaturePolicy.PRIVACY_PHONE_NUMBER, "");
                } else if (("getPhoneNumberFromFirstAvailableSource".equals(name)
                        || "getLastKnownPhoneNumberFromFirstAvailableSource".equals(name)) && params == 3) {
                    filter(hooks, m, contextField, 1, FeaturePolicy.PRIVACY_PHONE_NUMBER, "");
                } else if (("getActiveSubscriptionInfo".equals(name)
                        || "getActiveSubscriptionInfoForSimSlotIndex".equals(name)
                        || "getActiveSubscriptionInfoForIccId".equals(name)) && params == 3) {
                    hooks.install(m, chain -> {
                        Object result = chain.proceed();
                        if (result instanceof SubscriptionInfo info
                                && shouldBlock(FeaturePolicy.PRIVACY_PHONE_NUMBER, chain.getThisObject(), contextField, chain.getArg(1))) {
                            return stripNumber(info);
                        }
                        return result;
                    });
                } else if (("getActiveSubscriptionInfoList".equals(name) && params == 3)
                        || ("getAvailableSubscriptionInfoList".equals(name) && params == 2)
                        || ("getAccessibleSubscriptionInfoList".equals(name) && params == 1)
                        || ("getAllSubInfoList".equals(name) && params == 2)
                        || ("getOpportunisticSubscriptions".equals(name) && params == 2)
                        || ("getSubscriptionsInGroup".equals(name) && params == 3)) {
                    int packageIndex = "getSubscriptionsInGroup".equals(name) ? 1 : 0;
                    if (m.getParameterTypes()[packageIndex] != String.class) continue;
                    hooks.install(m, chain -> {
                        Object result = chain.proceed();
                        if (result instanceof List<?> list && !list.isEmpty()
                                && shouldBlock(FeaturePolicy.PRIVACY_PHONE_NUMBER, chain.getThisObject(), contextField, chain.getArg(packageIndex))) {
                            return stripNumberList(list);
                        }
                        return result;
                    });
                }
            }
        });
    }

    private static void filter(HookInstaller hooks, Method method, Field field, int index,
                               String feature, Object redacted) {
        if (method.getReturnType().isPrimitive() ||
                (redacted != null && !method.getReturnType().isInstance(redacted))) return;
        hooks.install(method, chain -> {
            // Preserve permission denials and skip identity and emergency queries for empty replies.
            Object result = chain.proceed();
            if (result == null || result instanceof List<?> list && list.isEmpty()
                    || result instanceof String text && text.isEmpty()
                    || result instanceof String[] items && items.length == 0) return result;
            return shouldBlock(feature, chain.getThisObject(), field,
                    index < 0 ? null : chain.getArg(index)) ? redacted : result;
        });
    }

    private static boolean shouldBlock(String feature, Object self, Field contextField, Object pkgArg) {
        if (!FeatureConfig.enabled(feature)) return false;
        String pkg = asString(pkgArg);
        if (pkg != null && !PrivacyTargets.isTargetPackage(pkg)) return false;
        Context ctx = readContext(self, contextField);
        return PrivacyTargets.isTargetCaller(ctx, pkg, Binder.getCallingUid()) && !isEmergency();
    }

    private static boolean isEmergency() {
        EmergencyChecks methods = checks;
        if (methods == null) return true;
        long token = Binder.clearCallingIdentity();
        try {
            Object service = methods.instance().get(null);
            return service == null || !Boolean.FALSE.equals(methods.anyPhone().invoke(service));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return true;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static void initSubscriptionBuilder(HookInstaller hooks) {
        try {
            Class<?> builder = Class.forName("android.telephony.SubscriptionInfo$Builder");
            Constructor<?> ctor = builder.getDeclaredConstructor(SubscriptionInfo.class);
            Method setNumber = builder.getDeclaredMethod("setNumber", String.class);
            Method build = builder.getDeclaredMethod("build");
            ctor.setAccessible(true);
            setNumber.setAccessible(true);
            build.setAccessible(true);
            subBuilderCtor = ctor;
            subBuilderSetNumber = setNumber;
            subBuilderBuild = build;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            hooks.error("Privacy subscription copying unavailable", failure);
        }
    }

    private static SubscriptionInfo stripNumber(SubscriptionInfo info) {
        Constructor<?> ctor = subBuilderCtor;
        Method setNumber = subBuilderSetNumber;
        Method build = subBuilderBuild;
        if (ctor == null || setNumber == null || build == null) return null;
        try {
            Object b = ctor.newInstance(info);
            setNumber.invoke(b, "");
            Object stripped = build.invoke(b);
            return stripped instanceof SubscriptionInfo s ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object stripNumberList(List<?> original) {
        ArrayList<Object> copy = new ArrayList<>(original.size());
        for (Object item : original) {
            if (item instanceof SubscriptionInfo info) {
                SubscriptionInfo stripped = stripNumber(info);
                if (stripped == null) return Collections.emptyList();
                copy.add(stripped);
            } else {
                copy.add(item);
            }
        }
        return copy;
    }

    private PrivacyTelephonyHooks() {}
}
