package io.github.zopulus.coogle;

import static io.github.zopulus.coogle.PrivacyReflect.*;

import android.content.Context;
import android.location.Location;
import android.location.LocationRequest;
import android.net.NetworkCapabilities;
import android.os.Binder;
import android.os.CancellationSignal;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * system_server privacy hooks for Google services without adding GMS to LSPosed scope.
 * Covers LocationManagerService, LocationProviderManager, GeofenceManager,
 * GnssManagerService, CountryDetectorService, TelephonyRegistry, and standalone-JAR services
 * (WifiServiceImpl, WifiScanningServiceImpl, RttServiceImpl, ConnectivityService).
 */
final class PrivacySystemHooks {
    private static final AtomicBoolean WIFI_HOOKED = new AtomicBoolean();
    private static final AtomicBoolean WIFI_SCAN_HOOKED = new AtomicBoolean();
    private static final AtomicBoolean WIFI_EVENTS_HOOKED = new AtomicBoolean();
    private static final AtomicBoolean RTT_HOOKED = new AtomicBoolean();
    private static final AtomicBoolean CONNECTIVITY_HOOKED = new AtomicBoolean();

    private static volatile Object cachedEmergencyHelper;
    private static volatile Method emergencyHelperIsInEmergency;
    private static volatile Method callerIdentityGetPackageName;
    private static volatile Method callerIdentityGetUid;
    private static volatile Method createCancellationTransport;
    private static volatile Method locationCallbackOnLocation;

    static void install(HookInstaller hooks, ClassLoader systemLoader) {
        installLocationHooks(hooks, systemLoader);
        installCountryDetectorHooks(hooks, systemLoader);
        installTelephonyRegistryHooks(hooks, systemLoader);
        installStandaloneJarHooks(hooks, systemLoader);
    }

    private static void installLocationHooks(HookInstaller hooks, ClassLoader loader) {
        hooks.runAtomic("Privacy emergency helper unavailable", () -> {
            Class<?> lpmClass = HookInstaller.target(loader,
                    "com.android.server.location.provider.LocationProviderManager");
            Field emergencyField = findField(lpmClass, "mEmergencyHelper");
            Class<?> ehClass = HookInstaller.target(loader,
                    "com.android.server.location.injector.EmergencyHelper");
            emergencyHelperIsInEmergency = findMethod(ehClass, "isInEmergency", long.class);
            // Network-only protection also needs emergency state before the first location request.
            for (Constructor<?> ctor : lpmClass.getDeclaredConstructors()) {
                hooks.install(ctor, chain -> {
                    Object result = chain.proceed();
                    Object helper = readField(chain.getThisObject(), emergencyField);
                    if (helper != null) cachedEmergencyHelper = helper;
                    return result;
                });
            }
        });
        hooks.runAtomic("Privacy location identity unavailable", () -> {
            Class<?> idClass = HookInstaller.target(loader, "android.location.util.identity.CallerIdentity");
            callerIdentityGetPackageName = findMethod(idClass, "getPackageName");
            callerIdentityGetUid = findMethod(idClass, "getUid");
        });
        hooks.runAtomic("Privacy last location hook unavailable", () -> {
            Class<?> service = HookInstaller.target(loader, "com.android.server.location.LocationManagerService");
            Method last = findMethod(service, "getLastLocation", String.class,
                    HookInstaller.target(loader, "android.location.LastLocationRequest"), String.class, String.class);
            hooks.install(last, chain -> {
                // ColorOS can replace a provider's null with its own cached network location.
                // Let the service verify the caller and permissions, then filter the final result.
                Object result = chain.proceed();
                if (result != null && FeatureConfig.enabled(FeaturePolicy.PRIVACY_LOCATION)
                        && PrivacyTargets.verifiedTarget(asString(chain.getArg(2)), Binder.getCallingUid())
                        && !isEmergencyHelperActive()) return null;
                return result;
            });
        });
        hooks.runAtomic("Privacy location hooks unavailable", () -> {
            Class<?> lpmClass = HookInstaller.target(loader,
                    "com.android.server.location.provider.LocationProviderManager");
            Class<?> idClass = HookInstaller.target(loader, "android.location.util.identity.CallerIdentity");
            try {
                createCancellationTransport = findMethod(CancellationSignal.class, "createTransport");
            } catch (Throwable ignored) {}
            try {
                Class<?> cbClass = HookInstaller.target(loader, "android.location.ILocationCallback");
                locationCallbackOnLocation = findMethod(cbClass, "onLocation", Location.class);
            } catch (Throwable ignored) {}

            Class<?> baseRegClass = HookInstaller.target(loader,
                    "com.android.server.location.provider.LocationProviderManager$Registration");
            Method getIdentity = findMethod(baseRegClass, "getIdentity");

            for (Method m : lpmClass.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers())) continue;
                Class<?>[] p = m.getParameterTypes();
                if ("getCurrentLocation".equals(m.getName()) && p.length == 4 && p[1] == idClass
                        && p[3].getName().equals("android.location.ILocationCallback")
                        && m.getReturnType().getName().equals("android.os.ICancellationSignal")) {
                    hooks.install(m, chain -> {
                        if (FeatureConfig.enabled(FeaturePolicy.PRIVACY_LOCATION)
                                && isTargetIdentity(chain.getArg(1)) && !isEmergencyHelperActive()) {
                            Object transport = createTransport();
                            if (transport != null && invokeLocationNull(chain.getArg(3))) return transport;
                        }
                        return chain.proceed();
                    });
                }
            }

            // Never change mergeRegistrations: toggling a preference does not re-merge existing requests.
            // Registration delivery paths (covers active, passive, fused, network, and GPS listeners).
            for (String suffix : new String[]{"LocationRegistration", "GetCurrentLocationListenerRegistration"}) {
                Class<?> sub = HookInstaller.target(loader, lpmClass.getName() + "$" + suffix);
                boolean once = suffix.startsWith("GetCurrent");
                Method delivery = findMethod(sub, "acceptLocationChange",
                        HookInstaller.target(loader, "android.location.LocationResult"));
                Method request = once ? null : findOptionalMethod(loader, sub.getName(), "getRequest");
                Method finish = once ? null : findOptionalMethod(loader, delivery.getReturnType().getName(),
                        "onPostExecute", boolean.class);
                hooks.install(delivery, chain -> {
                    if (!FeatureConfig.enabled(FeaturePolicy.PRIVACY_LOCATION)) return chain.proceed();
                    // The framework checks expiry before returning a pending delivery operation.
                    Object operation = once ? null : chain.proceed();
                    if (!once && operation == null) return null;
                    if (chain.getArg(0) != null && isTargetIdentity(invokeNoArg(chain.getThisObject(), getIdentity))
                            && !isEmergencyHelperActive()) {
                        if (once) return chain.proceed(new Object[]{null});
                        finishBlockedUpdate(chain.getThisObject(), request, operation, finish);
                        return null;
                    }
                    return once ? chain.proceed() : operation;
                });
            }
        });

        // Keep registration, permissions and cancellation native, including across preference changes.
        hooks.runAtomic("Privacy geofence hooks unavailable", () -> {
            Class<?> reg = HookInstaller.target(loader,
                    "com.android.server.location.geofence.GeofenceManager$GeofenceRegistration");
            Method getId = findMethod(reg, "getIdentity");
            hooks.install(findMethod(reg, "onLocationChanged", Location.class), chain -> {
                Object operation = chain.proceed();
                if (operation != null && FeatureConfig.enabled(FeaturePolicy.PRIVACY_LOCATION)
                        && isTargetIdentity(invokeNoArg(chain.getThisObject(), getId))
                        && !isEmergencyHelperActive()) return null;
                return operation;
            });
        });
        hooks.runAtomic("Privacy GNSS hooks unavailable", () -> {
            Class<?> reg = HookInstaller.target(loader,
                    "com.android.server.location.gnss.GnssListenerMultiplexer$GnssListenerRegistration");
            Method getId = findMethod(reg, "getIdentity");
            Class<?> listener = HookInstaller.target(loader, "com.android.server.location.listeners.ListenerRegistration");
            Method execute = findMethod(listener, "executeOperation",
                    HookInstaller.target(loader, "com.android.internal.listeners.ListenerExecutor$ListenerOperation"));
            hooks.install(execute, chain -> {
                if (reg.isInstance(chain.getThisObject()) && FeatureConfig.enabled(FeaturePolicy.PRIVACY_LOCATION)
                        && isTargetIdentity(invokeNoArg(chain.getThisObject(), getId))
                        && !isEmergencyHelperActive()) return null;
                return chain.proceed();
            });
        });
    }

    // LocationRegistration counts accepted batches and removes bounded listeners in the
    // success branch of onPostExecute. Skip onPreExecute (wake lock) and operate (delivery).
    private static void finishBlockedUpdate(Object registration, Method request, Object operation, Method finish) {
        if (finish == null || !(invokeNoArg(registration, request) instanceof LocationRequest value)
                || value.getMaxUpdates() == Integer.MAX_VALUE) return;
        try {
            finish.invoke(operation, true);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Unknown OEM lifecycle. Keep the result private and leave cancellation to the framework.
        }
    }

    private static void installCountryDetectorHooks(HookInstaller hooks, ClassLoader loader) {
        hooks.runAtomic("Privacy country detector hooks unavailable", () -> {
            Class<?> cls = HookInstaller.target(loader, "com.android.server.CountryDetectorService");
            Field contextField = findField(cls, "mContext");
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isSynthetic()) continue;
                String name = m.getName();
                if ("detectCountry".equals(name) && m.getParameterCount() == 0) {
                    hooks.install(m, chain -> {
                        Object value = chain.proceed();
                        if (value != null && FeatureConfig.enabled(FeaturePolicy.PRIVACY_LOCATION)
                                && PrivacyTargets.isTargetUid(readContext(chain.getThisObject(), contextField),
                                        Binder.getCallingUid()) && !isEmergencyHelperActive()) return null;
                        return value;
                    });
                } else if ("addCountryListener".equals(name) && m.getParameterCount() == 1) {
                    filterCountryListener(hooks, m, contextField, -1, FeaturePolicy.PRIVACY_LOCATION);
                }
            }
        });
    }

    private static void installTelephonyRegistryHooks(HookInstaller hooks, ClassLoader loader) {
        hooks.runAtomic("Privacy telephony registry hooks unavailable", () -> {
            Class<?> cls = HookInstaller.target(loader, "com.android.server.TelephonyRegistry");
            Class<?> recordClass = HookInstaller.target(loader, "com.android.server.TelephonyRegistry$Record");
            Field pkgField = findField(recordClass, "callingPackage");
            Field uidField = findField(recordClass, "callerUid");
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isSynthetic()) continue;
                String name = m.getName();
                int params = m.getParameterCount();
                if (("checkFineLocationAccess".equals(name) || "checkCoarseLocationAccess".equals(name))
                        && (params == 1 || params == 2) && m.getParameterTypes()[0] == recordClass
                        && m.getReturnType() == boolean.class) {
                    hooks.install(m, chain -> {
                        if (FeatureConfig.enabled(FeaturePolicy.PRIVACY_NETWORK)) {
                            Object record = chain.getArg(0);
                            if (record != null) {
                                String pkg = asString(readField(record, pkgField));
                                int uid = readInt(record, uidField, -1);
                                if (PrivacyTargets.verifiedTarget(pkg, uid)
                                        && !isEmergencyHelperActive()) {
                                    return Boolean.FALSE;
                                }
                            }
                        }
                        return chain.proceed();
                    });
                }
            }
        });
    }

    private static void installStandaloneJarHooks(HookInstaller hooks, ClassLoader loader) {
        hooks.runAtomic("Privacy standalone JAR hooks unavailable", () -> {
            Class<?> ssmClass = HookInstaller.target(loader, "com.android.server.SystemServiceManager");
            Method start = findMethod(ssmClass, "startServiceFromJar", String.class, String.class);
            hooks.install(start, chain -> {
                Object service = chain.proceed();
                String className = asString(chain.getArg(0));
                if (service != null && className != null) {
                    if (className.startsWith("com.android.server.wifi.")) {
                        ClassLoader wifiLoader = service.getClass().getClassLoader();
                        if (wifiLoader != null) {
                            installWifiHooks(hooks, wifiLoader);
                        }
                    } else if (className.equals("com.android.server.ConnectivityServiceInitializer")) {
                        ClassLoader connLoader = service.getClass().getClassLoader();
                        if (connLoader != null) {
                            installConnectivityHooks(hooks, connLoader);
                        }
                    }
                }
                return service;
            });
        });
    }

    private static void installClaimed(HookInstaller hooks, AtomicBoolean claimed, String message,
                                       io.github.zopulus.coogle.migration.compat.ModernHookBridge.ThrowingRunnable install) {
        // runAtomic rolls back the group's handles on failure. A later APEX service may retry.
        boolean[] installed = {false};
        hooks.runAtomic(message, () -> {
            install.run();
            installed[0] = true;
        });
        if (!installed[0]) claimed.set(false);
    }

    private static void installWifiHooks(HookInstaller hooks, ClassLoader wifiLoader) {
        if (WIFI_HOOKED.compareAndSet(false, true)) {
            installClaimed(hooks, WIFI_HOOKED, "Privacy Wi-Fi hooks unavailable", () -> {
                Class<?> wifiClass = HookInstaller.target(wifiLoader, "com.android.server.wifi.WifiServiceImpl");
                Field contextField = findField(wifiClass, "mContext");
                EmptyWifiResult emptySlice = wifiSliceFactory(wifiLoader);
                Method wifiInfoMakeCopy = findOptionalMethod(wifiLoader,
                        "android.net.wifi.WifiInfo", "makeCopy", long.class);
                for (Method m : wifiClass.getDeclaredMethods()) {
                    if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers())) continue;
                    String name = m.getName();
                    int params = m.getParameterCount();
                    if (("getScanResults".equals(name) && params == 2)
                            || ("getConfiguredNetworks".equals(name) && params == 3)
                            || ("getPrivilegedConfiguredNetworks".equals(name) && params == 3)) {
                        boolean list = m.getReturnType() == List.class;
                        if (!list && (emptySlice == null || m.getReturnType() != emptySlice.type())) continue;
                        hooks.install(m, chain -> {
                            Object result = chain.proceed();
                            if (result != null && shouldBlockWifiNetwork(chain.getThisObject(), contextField, chain.getArg(0))) {
                                return list ? Collections.emptyList() : emptySlice.create();
                            }
                            return result;
                        });
                    } else if ("queryPrivilegedConfiguredNetworks".equals(name) && params == 2
                            && emptySlice != null && m.getParameterTypes()[0].getName()
                            .equals("android.net.wifi.IPrivilegedConfiguredNetworksListener")) {
                        filterWifiResult(hooks, m, contextField, 0, emptySlice);
                    } else if ("startScan".equals(name) && params == 2) {
                        hooks.install(m, chain -> {
                            if (shouldBlockWifiNetwork(chain.getThisObject(), contextField, chain.getArg(0))) {
                                return Boolean.FALSE;
                            }
                            return chain.proceed();
                        });
                    } else if ("getMatchingScanResults".equals(name) && params == 4) {
                        hooks.install(m, chain -> {
                            Object result = chain.proceed();
                            if (result != null && shouldBlockWifiNetwork(chain.getThisObject(), contextField, chain.getArg(2))) {
                                return Collections.emptyMap();
                            }
                            return result;
                        });
                    } else if ("getConnectionInfo".equals(name) && params == 2 && wifiInfoMakeCopy != null) {
                        hooks.install(m, chain -> {
                            Object result = chain.proceed();
                            if (result != null
                                    && shouldBlockWifiNetwork(chain.getThisObject(), contextField, chain.getArg(0))) {
                                try {
                                    // REDACT_FOR_ACCESS_FINE_LOCATION (1L) | REDACT_FOR_NETWORK_SETTINGS (4L)
                                    Object copy = wifiInfoMakeCopy.invoke(result, 5L);
                                    if (copy != null) return copy;
                                } catch (ReflectiveOperationException | RuntimeException ignored) {}
                                return null;
                            }
                            return result;
                        });
                    } else if (("getPrivilegedConnectedNetwork".equals(name) && params == 3)
                            || ("getCountryCode".equals(name) && params == 2)) {
                        hooks.install(m, chain -> {
                            Object result = chain.proceed();
                            if (result != null && shouldBlockWifiNetwork(chain.getThisObject(), contextField, chain.getArg(0))) {
                                return null;
                            }
                            return result;
                        });
                    } else if ("registerDriverCountryCodeChangedListener".equals(name) && params == 3) {
                        filterCountryListener(hooks, m, contextField, 1, FeaturePolicy.PRIVACY_NETWORK);
                    }
                }
            });
        }

        if (WIFI_SCAN_HOOKED.compareAndSet(false, true)) {
            installClaimed(hooks, WIFI_SCAN_HOOKED, "Privacy Wi-Fi scanner hooks unavailable", () -> {
                Class<?> scanClass = HookInstaller.target(wifiLoader,
                        "com.android.server.wifi.scanner.WifiScanningServiceImpl");
                Field contextField = findField(scanClass, "mContext");
                Class<?> scanDataClass = HookInstaller.target(wifiLoader,
                        "android.net.wifi.WifiScanner$ScanData");
                Constructor<?> scanData = scanDataClass.getDeclaredConstructor(
                        int.class, int.class, int.class, int.class, List.class);
                scanData.setAccessible(true);
                Method onFailure = findMethod(HookInstaller.target(wifiLoader,
                        "android.net.wifi.IWifiScannerListener"), "onFailure", int.class, String.class);
                for (Method m : scanClass.getDeclaredMethods()) {
                    if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers())) continue;
                    String name = m.getName();
                    int params = m.getParameterCount();
                    if ("getSingleScanResults".equals(name) && params == 2 && m.getReturnType() == List.class) {
                        hooks.install(m, chain -> {
                            Object result = chain.proceed();
                            if (result != null && shouldBlockWifiNetwork(chain.getThisObject(), contextField, chain.getArg(0))) {
                                return Collections.emptyList();
                            }
                            return result;
                        });
                    } else if ("getScanResults".equals(name) && params == 2 && m.getReturnType() == boolean.class) {
                        hooks.install(m, chain -> {
                            if (shouldBlockWifiNetwork(chain.getThisObject(), contextField, chain.getArg(0))) {
                                return Boolean.FALSE;
                            }
                            return chain.proceed();
                        });
                    } else if ("getCachedScanData".equals(name) && params == 3) {
                        Class<?> callback = m.getParameterTypes()[2];
                        if (!callback.getName().equals("android.net.wifi.IScanDataListener")) continue;
                        var empty = new EmptyWifiResult(scanData, 0, 0, 0, 0, Collections.emptyList());
                        filterWifiResult(hooks, m, contextField, 2, empty);
                    } else if (("startScan".equals(name) || "startBackgroundScan".equals(name)
                            || "startPnoScan".equals(name)) && params == 5) {
                        hooks.install(m, chain -> {
                            if (chain.getArg(0) != null && shouldBlockWifiNetwork(
                                    chain.getThisObject(), contextField, chain.getArg(3))) {
                                onFailure.invoke(chain.getArg(0), -1, "Scan unavailable");
                                return null;
                            }
                            return chain.proceed();
                        });
                    }
                }
            });
        }

        if (WIFI_EVENTS_HOOKED.compareAndSet(false, true)) {
            installClaimed(hooks, WIFI_EVENTS_HOOKED, "Privacy Wi-Fi event hooks unavailable",
                    () -> installScanDelivery(hooks, wifiLoader));
        }

        if (RTT_HOOKED.compareAndSet(false, true)) {
            installClaimed(hooks, RTT_HOOKED, "Privacy Wi-Fi RTT hooks unavailable", () -> {
                Class<?> rttClass = HookInstaller.target(wifiLoader, "com.android.server.wifi.rtt.RttServiceImpl");
                Field contextField = findField(rttClass, "mContext");
                Method onRangingFailure = findMethod(HookInstaller.target(wifiLoader,
                        "android.net.wifi.rtt.IRttCallback"), "onRangingFailure", int.class);
                for (Method m : rttClass.getDeclaredMethods()) {
                    if ("startRanging".equals(m.getName()) && m.getParameterCount() == 7 && !m.isSynthetic()) {
                        hooks.install(m, chain -> {
                            if (chain.getArg(5) != null &&
                                    shouldBlockWifiNetwork(chain.getThisObject(), contextField, chain.getArg(1))) {
                                onRangingFailure.invoke(chain.getArg(5), 1);
                                return null;
                            }
                            return chain.proceed();
                        });
                    }
                }
            });
        }
    }

    // Clients are keyed by their original IWifiScannerListener, including for stop/unregister.
    // Redact only during delivery. Keep the framework's terminal and failure callbacks.
    private static void installScanDelivery(HookInstaller hooks, ClassLoader loader)
            throws ReflectiveOperationException {
        String prefix = "com.android.server.wifi.scanner.WifiScanningServiceImpl$";
        Class<?> client = HookInstaller.target(loader, prefix + "ExternalClientInfo");
        Class<?> event = HookInstaller.target(loader, prefix + "ListenerCallback");
        Class<?> listener = HookInstaller.target(loader, "android.net.wifi.IWifiScannerListener");
        Method deliver = findMethod(client, "reportEvent", event);
        Method send = findMethod(event, "callListener", listener);
        Field disconnected = findField(client, "mDisconnected");
        Field callback = findField(client, "mListener");
        Field pkg = findField(client, "mPackageName");
        Field uid = findField(client, "mUid");
        hooks.install(deliver, chain -> {
            if (!FeatureConfig.enabled(FeaturePolicy.PRIVACY_NETWORK)) return chain.proceed();
            Object self = chain.getThisObject();
            if (!PrivacyTargets.verifiedTarget(asString(readField(self, pkg)), readInt(self, uid, -1))
                    || disconnected.getBoolean(self) || isEmergencyHelperActive()) return chain.proceed();
            Object original = callback.get(self);
            if (original == null || chain.getArg(0) == null) return chain.proceed();
            Object filtered = PrivacyTargets.wrap(listener, original, (name, args) -> switch (name) {
                case "onResults", "onFullResult", "onFullResults", "onPnoNetworkFound" -> false;
                default -> true;
            });
            send.invoke(chain.getArg(0), filtered);
            return null;
        });
    }

    private static void filterWifiResult(HookInstaller hooks, Method method, Field field,
                                         int callbackIndex, EmptyWifiResult empty) {
        Class<?> callback = method.getParameterTypes()[callbackIndex];
        if (!callback.isInterface()) return;
        hooks.install(method, chain -> {
            if (chain.getArg(callbackIndex) == null) return chain.proceed();
            String pkg = callbackIndex == 0 ? null : asString(chain.getArg(0));
            if (pkg != null && !PrivacyTargets.isTargetPackage(pkg)) return chain.proceed();
            Context ctx = readContext(chain.getThisObject(), field);
            if (!PrivacyTargets.isTargetCaller(ctx, pkg, Binder.getCallingUid())) return chain.proceed();
            // The framework validates permissions and attribution before invoking the one-shot listener.
            Object[] args = chain.getArgs().toArray();
            args[callbackIndex] = PrivacyTargets.wrap(callback, args[callbackIndex], (name, values) -> {
                if ("onResult".equals(name) && values != null && values.length > 0
                        && empty.type().isInstance(values[0])
                        && FeatureConfig.enabled(FeaturePolicy.PRIVACY_NETWORK)
                        && !isEmergencyHelperActive()) values[0] = empty.create();
                return true;
            });
            return chain.proceed(args);
        });
    }

    private static void installConnectivityHooks(HookInstaller hooks, ClassLoader connLoader) {
        if (!CONNECTIVITY_HOOKED.compareAndSet(false, true)) return;
        installClaimed(hooks, CONNECTIVITY_HOOKED, "Privacy connectivity hooks unavailable", () -> {
            Class<?> csClass = HookInstaller.target(connLoader,
                    "android.net.connectivity.com.android.server.ConnectivityService");
            Class<?> capabilities = HookInstaller.target(connLoader, "android.net.NetworkCapabilities");
            Method setSsid = findMethod(capabilities, "setSSID", String.class);
            for (Method m : csClass.getDeclaredMethods()) {
                if ("createWithSensitiveInfoSanitizedIfNecessaryWhenParceled".equals(m.getName())
                        && m.getReturnType() == capabilities && !m.isSynthetic()
                        && java.util.Arrays.equals(m.getParameterTypes(), new Class<?>[]{
                            capabilities, boolean.class, int.class, int.class, String.class, String.class})) {
                    hooks.install(m, chain -> {
                        if (!FeatureConfig.enabled(FeaturePolicy.PRIVACY_NETWORK)
                                || !(chain.getArg(0) instanceof NetworkCapabilities caps)
                                || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                                || !(chain.getArg(3) instanceof Integer uid)
                                || !PrivacyTargets.verifiedTarget(asString(chain.getArg(4)), uid)
                                || isEmergencyHelperActive()) return chain.proceed();
                        Object[] args = chain.getArgs().toArray();
                        args[1] = Boolean.FALSE;
                        Object copy = chain.proceed(args);
                        // On PLK110, the service keeps this field for NETWORK_SETTINGS even when
                        // includeLocationInfo is false. Never mutate the service's source instance.
                        if (copy == caps) copy = new NetworkCapabilities(caps);
                        if (copy != null) setSsid.invoke(copy, (Object) null);
                        return copy;
                    });
                }
            }
        });
    }

    // Long-lived subscriptions may predate a toggle. Keep failure, completion and Binder callbacks intact.
    private static void filterCountryListener(HookInstaller hooks, Method method, Field field, int packageIndex,
                                       String feature) {
        Class<?> type = method.getParameterTypes()[0];
        if (!type.isInterface() || !android.os.IInterface.class.isAssignableFrom(type)) return;
        hooks.install(method, chain -> {
            String pkg = packageIndex < 0 ? null : asString(chain.getArg(packageIndex));
            if (chain.getArg(0) == null || (pkg != null && !PrivacyTargets.isTargetPackage(pkg)))
                return chain.proceed();
            Context ctx = readContext(chain.getThisObject(), field);
            if (!PrivacyTargets.isTargetCaller(ctx, pkg, Binder.getCallingUid())) return chain.proceed();
            Object[] args = chain.getArgs().toArray();
            args[0] = PrivacyTargets.wrap(type, args[0], (name, values) -> switch (name) {
                case "onCountryDetected", "onDriverCountryCodeChanged" ->
                        !FeatureConfig.enabled(feature) || isEmergencyHelperActive();
                default -> true;
            });
            return chain.proceed(args);
        });
    }

    private static boolean shouldBlockWifiNetwork(Object self, Field contextField, Object pkgArg) {
        if (!FeatureConfig.enabled(FeaturePolicy.PRIVACY_NETWORK)) return false;
        String pkg = asString(pkgArg);
        if (pkg != null && !PrivacyTargets.isTargetPackage(pkg)) return false;
        Context ctx = readContext(self, contextField);
        return PrivacyTargets.isTargetCaller(ctx, pkg, Binder.getCallingUid())
                && !isEmergencyHelperActive();
    }

    // A parcelable may be single-use. Share constructor metadata, never the result across calls.
    private record EmptyWifiResult(Constructor<?> constructor, Object... args) {
        Class<?> type() { return constructor.getDeclaringClass(); }

        Object create() {
            try {
                return constructor.newInstance(args);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }
    }

    private static EmptyWifiResult wifiSliceFactory(ClassLoader wifiLoader) {
        try {
            Class<?> cls = HookInstaller.target(wifiLoader,
                    "com.android.wifi.x.com.android.modules.utils.ParceledListSlice");
            Constructor<?> ctor = cls.getDeclaredConstructor(List.class);
            ctor.setAccessible(true);
            return new EmptyWifiResult(ctor, Collections.emptyList());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isTargetIdentity(Object identity) {
        if (identity == null) return false;
        Method getPkg = callerIdentityGetPackageName;
        Method getUid = callerIdentityGetUid;
        if (getPkg == null || getUid == null) return false;
        try {
            String pkg = asString(getPkg.invoke(identity));
            if (!PrivacyTargets.isTargetPackage(pkg)) return false;
            Object uidObj = getUid.invoke(identity);
            int uid = uidObj instanceof Integer ? (Integer) uidObj : -1;
            return PrivacyTargets.isAppUid(uid);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isEmergencyHelperActive() {
        Object helper = cachedEmergencyHelper;
        Method check = emergencyHelperIsInEmergency;
        if (helper == null || check == null) return true;
        long token = Binder.clearCallingIdentity();
        try {
            return !Boolean.FALSE.equals(check.invoke(helper, 0L));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return true;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static Object createTransport() {
        Method m = createCancellationTransport;
        if (m == null) return null;
        try {
            return m.invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean invokeLocationNull(Object callback) {
        Method m = locationCallbackOnLocation;
        if (callback == null || m == null) return false;
        try {
            m.invoke(callback, (Object) null);
            return true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private static Object invokeNoArg(Object target, Method m) {
        if (target == null || m == null) return null;
        try {
            return m.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private PrivacySystemHooks() {}
}
