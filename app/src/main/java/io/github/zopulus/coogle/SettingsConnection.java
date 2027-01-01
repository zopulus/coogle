package io.github.zopulus.coogle;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import android.os.Handler;
import android.os.Looper;

/** One process listener; activities are never retained by the framework service. */
final class SettingsConnection {
    private record PendingScopeResult(XposedService source, String feature, ScopeRequests.Result result) {}

    private static WeakReference<MainActivity> activity = new WeakReference<>(null);
    private static XposedService service;
    private static boolean registered;
    private static boolean scopeInFlight;
    private static PendingScopeResult pendingResult;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ScopeRequests scopes = new ScopeRequests(main, SettingsConnection::lateGrant);

    // An old callback is only a signal to re-read the current service, never proof of a grant.
    private static void lateGrant() {
        main.post(() -> {
            synchronized (SettingsConnection.class) {
                MainActivity target = activity.get();
                if (service != null && target != null && !target.isDestroyed()) target.refreshScopes();
            }
        });
    }

    static void finishReminder(Set<String> due, boolean submitted) {
        scopes.finishReminder(due, submitted);
    }

    static Set<String> confirmLateGrants(Set<String> granted) {
        return scopes.confirmLateGrants(granted);
    }

    static synchronized void connect(MainActivity value) {
        if (!registered) {
            scopes.restore(value);
            registered = true;
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override public void onServiceBind(XposedService value) { update(value); }
                @Override public void onServiceDied(XposedService value) { disconnected(value); }
            });
        }
        // registerListener may synchronously deliver the current service.
        activity = new WeakReference<>(value);
        value.onFrameworkChanged(service);
        value.onScopePending(scopeInFlight);
        if (pendingResult != null && pendingResult.source() == service) {
            PendingScopeResult result = pendingResult;
            pendingResult = null;
            deliver(value, result.feature(), result.result());
        }
    }

    private static synchronized void update(XposedService value) {
        if (service != value) {
            scopes.cancel();
            scopeInFlight = false;
            pendingResult = null;
        }
        service = value;
        MainActivity target = activity.get();
        if (target != null) main.post(() -> {
            synchronized (SettingsConnection.class) {
                if (service != value || activity.get() != target || target.isDestroyed()) return;
                target.onScopePending(scopeInFlight);
                target.onFrameworkChanged(value);
            }
        });
    }

    private static synchronized void disconnected(XposedService value) {
        if (service == value) update(null);
    }

    static synchronized void requestScopes(String feature, List<String> packages, Executor worker) {
        XposedService current = service;
        if (current == null || packages.isEmpty() || scopeInFlight) return;
        pendingResult = null;
        // Remain busy through delivery, including the gap between two Activities.
        scopeInFlight = true;
        scopes.ensure(current, packages, worker, result -> scopeResult(current, feature, result));
        MainActivity target = activity.get();
        if (target != null) target.onScopePending(scopeInFlight);
    }

    static synchronized XposedService currentService() { return service; }

    static Set<String> grantedScopes(XposedService source) {
        try {
            return Set.copyOf(source.getScope());
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private static void scopeResult(XposedService source, String feature, ScopeRequests.Result result) {
        // Never acquire the connection lock from a Binder callback holding the request lock.
        main.post(() -> {
            synchronized (SettingsConnection.class) {
                if (service != source) return;
                scopeInFlight = false;
                MainActivity target = activity.get();
                if (target == null || target.isDestroyed()) {
                    pendingResult = new PendingScopeResult(source, feature, result);
                    return;
                }
                target.onScopePending(false);
                deliver(target, feature, result);
            }
        });
    }

    private static void deliver(MainActivity target, String feature, ScopeRequests.Result result) {
        target.onScopeResult(feature, result.error(), result.granted(), scopes.finishDelivery(result.granted()));
    }

    static synchronized void detach(MainActivity value) {
        if (activity.get() == value) activity.clear();
    }
    static List<String> currentScope() throws java.io.IOException {
        XposedService current = currentService();
        if (current == null) throw new UserException(R.string.err_lsposed_not_connected);
        return current.getScope();
    }
    private SettingsConnection() { }
}
