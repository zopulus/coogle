package io.github.zopulus.coogle;

/** A wallet enable is committed only after the system payment default is verified. */
final class WalletSettings {
    interface Undo { void restore() throws Exception; }
    interface Save { boolean commit(boolean enabled); }
    static void save(boolean enabled, boolean previous, WalletPayment payment, WalletNativeGesture gesture, Save save) throws Exception {
        Undo undo = null;
        Undo gestureUndo = null;
        boolean committing = false;
        try {
            if (enabled) undo = payment.ensureGoogleDefault();
            gestureUndo = gesture.apply(enabled);
            committing = true;
            if (!save.commit(enabled)) throw new UserException(R.string.err_save_uncommitted);
            if (!enabled) gesture.finishDisable();
        } catch (Exception failure) {
            if (committing) {
                try { if (!save.commit(previous)) throw new UserException(R.string.err_wallet_restore_toggle_failed); }
                catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            }
            if (gestureUndo != null) {
                try { gestureUndo.restore(); }
                catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            }
            if (undo != null) {
                try { undo.restore(); }
                catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            }
            if (failure.getSuppressed().length > 0)
                throw new UserException(R.string.err_wallet_recovery, failure);
            throw failure;
        }
    }
    private WalletSettings() { }
}
