package io.github.zopulus.coogle;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;

/** Pins from PLK110 (Android Auto) and CPH2653 (ASI and PCS). */
public final class PrivilegedPackages {
    public static final String ASI = "com.google.android.as";
    public static final String PCS = "com.google.android.as.oss";
    private static final String AUTO = "com.google.android.projection.gearhead";
    private static final byte[] AUTO_CERT = HexFormat.of().parseHex(
            "fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf");
    private static final byte[] AUTO_CURRENT_CERT = HexFormat.of().parseHex(
            "1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295");
    private static final byte[] ASI_CERT = HexFormat.of().parseHex(
            "3af39ab967aaa5d279e49b5f769cb66e40799838bc8799343ee57ae435d2455b");
    private static final byte[] PCS_CERT = HexFormat.of().parseHex(
            "071f09456bf1a8e8ad2e808ffe6a0ebc13582a7e6f9aba13e47280ad9a85d833");

    // PackageManager verifies the signing lineage, including authorized key rotation.
    public static boolean trusted(PackageManager pm, String name) {
        if (name == null) return false;
        byte[] cert = switch (name) {
            case AUTO -> AUTO_CERT;
            case ASI -> ASI_CERT;
            case PCS -> PCS_CERT;
            default -> null;
        };
        if (cert == null) return false;
        return pm.hasSigningCertificate(name, cert, PackageManager.CERT_INPUT_SHA256)
                || (AUTO.equals(name) && pm.hasSigningCertificate(name, AUTO_CURRENT_CERT, PackageManager.CERT_INPUT_SHA256));
    }

    static String autoProof(Context context) throws UserException {
        return digestSet(context.getPackageManager(), AUTO);
    }

    static String captionProof(Context context) throws UserException {
        PackageManager pm = context.getPackageManager();
        return digestSet(pm, ASI) + ":" + digestSet(pm, PCS);
    }

    private static String digestSet(PackageManager pm, String name) throws UserException {
        boolean auto = AUTO.equals(name);
        int queryError = auto ? R.string.err_android_auto_query : R.string.err_live_caption_query;
        try {
            PackageInfo info = pm.getPackageInfo(name, 0);
            ApplicationInfo app = info.applicationInfo;
            if (app == null || info.versionName == null || info.versionName.contains("-stub"))
                throw new PackageManager.NameNotFoundException(name);
            if (!trusted(pm, name)) throw new UserException(auto
                    ? R.string.err_android_auto_signature : R.string.err_live_caption_signature);
            if (app.sourceDir == null) throw new UserException(queryError);
            var paths = new ArrayList<String>();
            paths.add(app.sourceDir);
            if (app.splitSourceDirs != null) java.util.Collections.addAll(paths, app.splitSourceDirs);
            var hashes = new ArrayList<String>();
            byte[] buffer = new byte[65536];
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String path : paths) {
                try (var input = new FileInputStream(path)) {
                    int n;
                    while ((n = input.read(buffer)) != -1) digest.update(buffer, 0, n);
                }
                hashes.add(HexFormat.of().formatHex(digest.digest()));
            }
            PackageInfo current = pm.getPackageInfo(name, 0);
            if (current.lastUpdateTime != info.lastUpdateTime || current.applicationInfo == null
                    || !app.sourceDir.equals(current.applicationInfo.sourceDir)
                    || !java.util.Arrays.equals(app.splitSourceDirs, current.applicationInfo.splitSourceDirs)
                    || !trusted(pm, name))
                throw new UserException(queryError);
            hashes.sort(null);
            return String.join(",", hashes);
        } catch (PackageManager.NameNotFoundException e) {
            if (auto) throw new UserException(R.string.err_android_auto_not_installed, e);
            throw new UserException(ASI.equals(name) ? R.string.err_live_caption_asi_not_installed
                    : R.string.err_live_caption_pcs_not_installed, e);
        } catch (UserException e) {
            throw e;
        } catch (IOException | NoSuchAlgorithmException | SecurityException e) {
            throw new UserException(queryError, e);
        }
    }

    private PrivilegedPackages() {}
}
