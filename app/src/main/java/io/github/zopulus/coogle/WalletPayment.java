package io.github.zopulus.coogle;

import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.nfc.cardemulation.HostApduService;
import android.os.Process;
import android.provider.Settings;
import org.xmlpull.v1.XmlPullParser;

/** Selects Google's NFC payment provider using the native role or legacy NFC setting. */
final class WalletPayment {
    private static final String WALLET = "com.google.android.apps.walletnfcrel";
    private static final String GMS = "com.google.android.gms";
    private static final String DEFAULT = "nfc_payment_default_component";
    private final Context context;
    // Android's UserHandle.PER_USER_RANGE.
    private final int user = Process.myUid() / 100000;
    WalletPayment(Context context) { this.context = context; }

    private String current() throws Exception {
        try { return Settings.Secure.getString(context.getContentResolver(), DEFAULT); }
        catch (SecurityException restricted) {
            // Android S+ hides this key from ordinary apps, including an already selected wallet.
            return parseComponent(RootShell.run("settings --user " + user + " get secure " + DEFAULT, 20).trim());
        }
    }

    private static String parseComponent(String value) throws UserException {
        if (value == null || value.isEmpty() || "null".equals(value)) return null;
        if (!value.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+/[A-Za-z0-9_.$]+"))
            throw new UserException(R.string.err_wallet_default_read_failed);
        return value;
    }

    private boolean isValidGoogleService(String component) {
        if (component == null || !component.startsWith(GMS + "/")) return false;
        ComponentName selected = ComponentName.unflattenFromString(component);
        if (selected == null) return false;
        try {
            ServiceInfo service = context.getPackageManager().getServiceInfo(selected,
                    PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);
            return service.enabled && service.exported && service.applicationInfo.enabled
                    && "android.permission.BIND_NFC_SERVICE".equals(service.permission);
        } catch (PackageManager.NameNotFoundException missing) { return false; }
    }

    WalletSettings.Undo ensureGoogleDefault() throws Exception {
        PackageManager pm = context.getPackageManager();
        try {
            if (!pm.getApplicationInfo(WALLET, 0).enabled) throw new UserException(R.string.err_wallet_not_installed);
        } catch (PackageManager.NameNotFoundException missing) {
            throw new UserException(R.string.err_wallet_not_installed, missing);
        }
        if (!pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION))
            throw new UserException(R.string.err_wallet_nfc_unsupported);
        String previous = current();
        if (isValidGoogleService(previous)) return null;
        RoleManager roles = context.getSystemService(RoleManager.class);
        boolean useRole = roles != null && roles.isRoleAvailable(RoleManager.ROLE_WALLET);
        String oldHolder = useRole ? RootShell.run("cmd role get-role-holders --user " + user
                + " " + RoleManager.ROLE_WALLET, 20).trim() : "";
        if (!oldHolder.isEmpty() && !oldHolder.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))
            throw new UserException(R.string.err_wallet_role_read_failed);
        String component = useRole ? null : paymentService();
        WalletSettings.Undo undo = () -> RootShell.run(restoreCommand(user, previous, useRole, oldHolder), 20);
        String applied;
        try { applied = parseComponent(RootShell.run(selectionCommand(user, useRole, component), 20).trim()); }
        catch (Exception failure) {
            if (RootShell.commandNotStarted(failure)) throw failure;
            try { undo.restore(); }
            catch (Exception rollback) { if (rollback != failure) failure.addSuppressed(rollback); }
            throw failure;
        }
        if (!isValidGoogleService(applied)) {
            try { undo.restore(); }
            catch (Exception rollback) {
                UserException notApplied = new UserException(R.string.err_wallet_default_not_applied);
                notApplied.addSuppressed(rollback);
                throw notApplied;
            }
            throw new UserException(R.string.err_wallet_default_not_applied);
        }
        return undo;
    }

    private String paymentService() throws Exception {
        PackageManager pm = context.getPackageManager();
        String candidate = null;
        for (var result : pm.queryIntentServices(new Intent(HostApduService.SERVICE_INTERFACE).setPackage(GMS),
                PackageManager.GET_META_DATA | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE)) {
            ServiceInfo service = result.serviceInfo;
            if (service == null || !service.enabled || !service.exported || !GMS.equals(service.packageName)
                    || !"android.permission.BIND_NFC_SERVICE".equals(service.permission)) continue;
            var parser = service.loadXmlMetaData(pm, HostApduService.SERVICE_META_DATA);
            if (parser == null) continue;
            try {
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.getEventType() != XmlPullParser.START_TAG || !"aid-group".equals(parser.getName())
                            || !"payment".equals(parser.getAttributeValue("http://schemas.android.com/apk/res/android", "category"))) continue;
                    String found = new ComponentName(service.packageName, service.name).flattenToString();
                    if (candidate != null && !candidate.equals(found))
                        throw new UserException(R.string.err_wallet_multiple_services);
                    candidate = found;
                    break;
                }
            } finally { parser.close(); }
        }
        if (candidate == null) throw new UserException(R.string.err_wallet_service_missing);
        return candidate;
    }

    private static String selectionCommand(int user, boolean role, String component) {
        String select = role ? "cmd role add-role-holder --user " + user + " "
                + RoleManager.ROLE_WALLET + " " + GMS + " 0 >/dev/null"
                : "settings --user " + user + " put secure " + DEFAULT + " " + quote(component) + " >/dev/null";
        // The role callback precedes NFC's update; verify and echo the active component.
        return select + " || exit 1; i=0; while [ \"$i\" -lt 10 ]; do "
                + "p=$(settings --user " + user + " get secure " + DEFAULT + "); "
                + "case \"$p\" in com.google.android.gms/*) printf '%s\\n' \"$p\"; exit 0;; esac; "
                + "i=$((i+1)); sleep 0.2; done; exit 1";
    }
    private static String restoreCommand(int user, String component, boolean role, String holder) {
        String restore = role ? (holder.isEmpty() ? "cmd role clear-role-holders" : "cmd role add-role-holder")
                + " --user " + user + " " + RoleManager.ROLE_WALLET
                + (holder.isEmpty() ? " 0" : " " + quote(holder) + " 0") + " && " : "";
        return restore + "settings --user " + user + (component == null || component.isEmpty()
                ? " delete secure " + DEFAULT : " put secure " + DEFAULT + " " + quote(component));
    }
    private static String quote(String value) { return "'" + value.replace("'", "'\\''") + "'"; }
}
