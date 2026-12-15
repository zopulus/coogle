package io.github.zopulus.coogle;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import java.nio.charset.StandardCharsets;

/** Native partner Lens launch: expose the real caller while preserving OEM options. */
final class ActionButtonLensLaunch {
    static final String PACKAGE = "com.google.android.googlequicksearchbox";
    private static final String ENTRY = "com.google.android.apps.lens.MainActivity";

    static ComponentName availableEntry(Context context) {
        ComponentName direct = new ComponentName(PACKAGE, ENTRY);
        try {
            var info = context.getPackageManager().getActivityInfo(direct, 0);
            return info.enabled && info.exported && info.applicationInfo.enabled && PACKAGE.equals(info.packageName) ? direct : null;
        } catch (PackageManager.NameNotFoundException missing) {
            return null;
        }
    }

    static Intent destination(Intent original, Context context) {
        // Google's exported direct-intent alias avoids a separate gateway-window transition.
        ComponentName direct = availableEntry(context);
        if (direct == null) return null;
        Bundle params = new Bundle();
        params.putBinder("lens_activity_binder", new CallerBinder(context.getPackageName()));
        params.putLong("start_activity_time_nanos", SystemClock.elapsedRealtimeNanos());
        return new Intent(original).setComponent(direct).setPackage(PACKAGE)
                .setAction(Intent.ACTION_VIEW).setData(Uri.parse("google://lens"))
                .putExtra("lens_activity_params", params);
    }

    private static final class CallerBinder extends Binder {
        private final String caller;

        CallerBinder(String caller) { this.caller = caller; }

        @Override protected boolean onTransact(int code, Parcel request, Parcel reply, int flags) throws RemoteException {
            // The native shortcut does not consume the SDK's activity result.
            if (code == 2) return true;
            if (code != 1 || reply == null) return super.onTransact(code, request, reply, flags);
            Bundle input = request.readBundle(Bundle.class.getClassLoader());
            byte[] challenge = input == null ? null : input.getByteArray("challenge");
            if (challenge == null) return false;
            byte[] response = challenge;
            if (challenge.length != 0) {
                int hash = 0x84222325;
                for (byte value : challenge) hash = (hash ^ value) * 435;
                response = Long.toHexString(Integer.toUnsignedLong(hash)).getBytes(StandardCharsets.UTF_8);
            }
            Bundle result = new Bundle();
            result.putInt("version", 1);
            result.putByteArray("challenge_reply", response);
            result.putString("caller_package", caller);
            reply.writeNoException();
            reply.writeBundle(result);
            return true;
        }
    }

    private ActionButtonLensLaunch() { }
}
