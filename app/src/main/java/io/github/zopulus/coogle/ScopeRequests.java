package io.github.zopulus.coogle;

import io.github.libxposed.service.XposedService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;

/** One pending request, made only when the user turns a feature on. */
final class ScopeRequests {
    private boolean pending;
    private long generation;
    synchronized boolean pending() { return pending; }
    synchronized void cancel() { generation++; pending = false; }

    synchronized void ensure(XposedService service, List<String> required, Consumer<Integer> done) {
        if (pending) return;
        try {
            List<String> granted = service.getScope();
            List<String> missing = new ArrayList<>();
            for (String pkg : new LinkedHashSet<>(required)) {
                if (!granted.contains(pkg)) missing.add(pkg);
            }
            if (missing.isEmpty()) { done.accept(null); return; }
            pending = true;
            long token = ++generation;
            service.requestScope(missing, new XposedService.OnScopeEventListener() {
                @Override public void onScopeRequestApproved(List<String> approved) {
                    complete(token, service, required, null, done);
                }
                @Override public void onScopeRequestFailed(String message) {
                    complete(token, service, required, R.string.err_scope_request_incomplete, done);
                }
            });
        } catch (RuntimeException failure) {
            pending = false;
            done.accept(R.string.err_scope_request_failed);
        }
    }

    private synchronized void complete(long token, XposedService service, List<String> required,
                                       Integer errorRes, Consumer<Integer> done) {
        if (token != generation || !pending) return;
        pending = false;
        if (errorRes == null) {
            try {
                if (!service.getScope().containsAll(required))
                    errorRes = R.string.err_scope_not_all_approved;
            } catch (RuntimeException failure) {
                errorRes = R.string.err_scope_verify_failed;
            }
        }
        done.accept(errorRes);
    }
}
