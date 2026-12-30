package io.github.zopulus.coogle;

import android.os.Handler;
import io.github.libxposed.service.XposedService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.Set;

/** One pending request, made only when the user turns a feature on. */
final class ScopeRequests {
    record Result(Integer error, Set<String> granted, boolean rebootRequired) {}
    private static final long TIMEOUT_MS = 60_000;
    private final Handler main;
    private final Consumer<XposedService> refreshAfterTimeout;
    private Runnable timeout;
    private long generation;
    private List<String> inFlight = List.of();
    // A grant can arrive after the UI times out. Confirm it on the next scope read.
    private final Set<String> pendingReboot = new LinkedHashSet<>();

    private synchronized boolean rememberRequest(long token, List<String> missing) {
        if (!active(token)) return false;
        if (missing.contains("system")) pendingReboot.add("system");
        if (missing.contains(FeatureScopes.PHONE)) pendingReboot.add(FeatureScopes.PHONE);
        return true;
    }

    ScopeRequests(Handler main, Consumer<XposedService> refreshAfterTimeout) {
        this.main = main;
        this.refreshAfterTimeout = refreshAfterTimeout;
    }

    synchronized boolean confirmLateGrants(Set<String> granted) {
        return pendingReboot.removeIf(pkg -> granted.contains(pkg) && !inFlight.contains(pkg));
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
                if (!rememberRequest(token, missing)) return;
                if (missing.isEmpty()) { complete(token, null, granted, done); return; }
                service.requestScope(missing, new XposedService.OnScopeEventListener() {
                    @Override public void onScopeRequestApproved(List<String> approved) {
                        worker.execute(() -> {
                            if (!active(token)) {
                                refreshAfterTimeout.accept(service);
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
        if (!active(token)) return;
        boolean rebootRequired = granted != null && pendingReboot.removeIf(
                pkg -> inFlight.contains(pkg) && granted.contains(pkg));
        cancel();
        done.accept(new Result(errorRes, granted == null ? null : Set.copyOf(granted), rebootRequired));
    }
}
