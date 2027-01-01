package io.github.zopulus.coogle;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.provider.Settings;
import io.github.libxposed.service.XposedService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.Set;
import java.util.function.Consumer;

/** One pending request, made only when the user turns a feature on. */
final class ScopeRequests {
    record Result(Integer error, Set<String> granted) {}
    private static final List<String> REBOOT_SCOPES = List.of("system", FeatureScopes.PHONE);
    private static final long TIMEOUT_MS = 60_000;
    private final Handler main;
    private final Runnable refreshAfterTimeout;
    private Runnable timeout;
    private long generation;
    private List<String> inFlight = List.of();
    // A grant can arrive after the UI times out. Confirm it on the next scope read.
    private final Set<String> pendingReboot = new LinkedHashSet<>();
    // Reserve only in memory while a save is pending. A fresh process retries unacknowledged grants.
    private final Set<String> reserved = new LinkedHashSet<>();

    private SharedPreferences journal;
    private int boot;

    // Called once, before the first service binding. Never replay across an unknown boot.
    void restore(Context context) {
        try {
            boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (SecurityException unavailable) {
            return;
        }
        if (boot < 0) return;
        journal = context.getSharedPreferences("scope_reboot", Context.MODE_PRIVATE);
        for (String pkg : REBOOT_SCOPES) {
            int saved = journal.getInt(pkg, -1);
            if (saved == boot) pendingReboot.add(pkg);
            else if (saved >= 0) journal.edit().remove(pkg).apply();
        }
    }

    private boolean rememberRequest(long token, List<String> missing) {
        List<String> fresh = new ArrayList<>(REBOOT_SCOPES);
        fresh.retainAll(missing);
        synchronized (this) {
            if (!active(token)) return false;
            fresh.removeAll(pendingReboot);
            if (fresh.isEmpty()) return true;
        }
        // Commit on settingsWorker before requestScope. Never hold the request lock during I/O.
        boolean stored = true;
        if (journal != null) {
            var edit = journal.edit();
            for (String pkg : fresh) edit.putInt(pkg, boot);
            stored = edit.commit();
        }
        synchronized (this) {
            if (stored && active(token)) {
                pendingReboot.addAll(fresh);
                return true;
            }
        }
        // Timeout or disconnection during the write: no request was issued.
        if (journal != null) {
            var edit = journal.edit();
            for (String pkg : fresh) edit.remove(pkg);
            edit.apply();
        }
        if (!stored) throw new IllegalStateException("Cannot record scope request");
        return false;
    }

    ScopeRequests(Handler main, Runnable refreshAfterTimeout) {
        this.main = main;
        this.refreshAfterTimeout = refreshAfterTimeout;
    }

    synchronized Set<String> confirmLateGrants(Set<String> granted) {
        return reserve(granted, false);
    }

    synchronized Set<String> finishDelivery(Set<String> granted) {
        var due = reserve(granted, true);
        inFlight = List.of();
        return due;
    }

    private Set<String> reserve(Set<String> granted, boolean current) {
        if (granted == null || pendingReboot.isEmpty()) return Set.of();
        var due = new LinkedHashSet<>(pendingReboot);
        due.removeIf(pkg -> !granted.contains(pkg) || inFlight.contains(pkg) != current || reserved.contains(pkg));
        reserved.addAll(due);
        return due;
    }

    synchronized void finishReminder(Set<String> due, boolean submitted) {
        reserved.removeAll(due);
        if (!submitted || due.isEmpty()) return;
        pendingReboot.removeAll(due);
        if (journal == null) return;
        var edit = journal.edit();
        for (String pkg : due) edit.remove(pkg);
        edit.apply();
    }

    private synchronized boolean active(long token) { return token == generation && timeout != null; }
    synchronized void cancel() {
        if (timeout != null) main.removeCallbacks(timeout);
        timeout = null;
        inFlight = List.of();
    }

    synchronized void ensure(XposedService service, List<String> required, Executor worker, Consumer<Result> done) {
        if (timeout != null) return;
        inFlight = required;
        long token = ++generation;
        timeout = () -> complete(token, R.string.err_scope_request_incomplete, null, done);
        main.postDelayed(timeout, TIMEOUT_MS);
        worker.execute(() -> {
            if (!active(token)) return;
            try {
                List<String> granted = service.getScope();
                List<String> missing = new ArrayList<>(new LinkedHashSet<>(required));
                missing.removeAll(granted);
                if (missing.isEmpty()) { complete(token, null, granted, done); return; }
                if (!rememberRequest(token, missing)) return;
                service.requestScope(missing, new XposedService.OnScopeEventListener() {
                    @Override public void onScopeRequestApproved(List<String> approved) {
                        worker.execute(() -> {
                            if (!active(token)) {
                                refreshAfterTimeout.run();
                                return;
                            }
                            try {
                                var verified = service.getScope();
                                complete(token, verified.containsAll(required)
                                        ? null : R.string.err_scope_not_all_approved, verified, done);
                            } catch (RuntimeException failure) {
                                complete(token, R.string.err_scope_verify_failed, null, done);
                            }
                        });
                    }
                    @Override public void onScopeRequestFailed(String message) {
                        complete(token, R.string.err_scope_request_incomplete, null, done);
                    }
                });
            } catch (RuntimeException failure) {
                complete(token, R.string.err_scope_request_failed, null, done);
            }
        });
    }

    private synchronized void complete(long token, Integer errorRes, List<String> granted, Consumer<Result> done) {
        if (!active(token)) {
            if (granted != null) refreshAfterTimeout.run();
            return;
        }
        main.removeCallbacks(timeout);
        timeout = null;
        // Keep inFlight reserved until the current service's result reaches a live Activity.
        done.accept(new Result(errorRes, granted == null ? null : Set.copyOf(granted)));
    }
}
