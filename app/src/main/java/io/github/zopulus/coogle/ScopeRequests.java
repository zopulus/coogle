package io.github.zopulus.coogle;

import android.os.Handler;
import io.github.libxposed.service.XposedService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** One pending request, made only when the user turns a feature on. */
final class ScopeRequests {
    private static final long TIMEOUT_MS = 60_000;
    private final Handler main;
    private Runnable timeout;
    private long generation;

    ScopeRequests(Handler main) { this.main = main; }
    private synchronized boolean active(long token) { return token == generation && timeout != null; }
    synchronized void cancel() {
        if (timeout != null) main.removeCallbacks(timeout);
        timeout = null;
    }

    synchronized void ensure(XposedService service, List<String> required, Executor worker, Consumer<Integer> done) {
        if (timeout != null) return;
        long token = ++generation;
        timeout = () -> complete(token, R.string.err_scope_request_incomplete, done);
        main.postDelayed(timeout, TIMEOUT_MS);
        worker.execute(() -> {
            if (!active(token)) return;
            try {
                List<String> granted = service.getScope();
                List<String> missing = new ArrayList<>(new LinkedHashSet<>(required));
                missing.removeAll(granted);
                if (!active(token)) return;
                if (missing.isEmpty()) { complete(token, null, done); return; }
                service.requestScope(missing, new XposedService.OnScopeEventListener() {
                    @Override public void onScopeRequestApproved(List<String> approved) {
                        worker.execute(() -> {
                            if (!active(token)) return;
                            try {
                                complete(token, service.getScope().containsAll(required)
                                        ? null : R.string.err_scope_not_all_approved, done);
                            } catch (RuntimeException failure) {
                                complete(token, R.string.err_scope_verify_failed, done);
                            }
                        });
                    }
                    @Override public void onScopeRequestFailed(String message) {
                        complete(token, R.string.err_scope_request_incomplete, done);
                    }
                });
            } catch (RuntimeException failure) {
                complete(token, R.string.err_scope_request_failed, done);
            }
        });
    }

    private synchronized void complete(long token, Integer errorRes, Consumer<Integer> done) {
        if (!active(token)) return;
        cancel();
        done.accept(errorRes);
    }
}
