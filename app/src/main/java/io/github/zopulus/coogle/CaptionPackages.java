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

/** Signing roots of the ASI and PCS builds shipped on CPH2653. */
public final class CaptionPackages {
    public static final String ASI = "com.google.android.as";
    public static final String PCS = "com.google.android.as.oss";
    private static final byte[] ASI_CERT = HexFormat.of().parseHex(
            "3af39ab967aaa5d279e49b5f769cb66e40799838bc8799343ee57ae435d2455b");
    private static final byte[] PCS_CERT = HexFormat.of().parseHex(
            "071f09456bf1a8e8ad2e808ffe6a0ebc13582a7e6f9aba13e47280ad9a85d833");

    // PackageManager verifies the signing lineage, including authorized key rotation.
    public static boolean trusted(PackageManager pm, String name) {
        byte[] cert = ASI.equals(name) ? ASI_CERT : PCS.equals(name) ? PCS_CERT : null;
        return cert != null && pm.hasSigningCertificate(name, cert, PackageManager.CERT_INPUT_SHA256);
    }

    static String proof(Context context) throws UserException {
        PackageManager pm = context.getPackageManager();
        return digestSet(pm, ASI) + ":" + digestSet(pm, PCS);
    }

    private static String digestSet(PackageManager pm, String name) throws UserException {
        try {
            PackageInfo info = pm.getPackageInfo(name, 0);
            ApplicationInfo app = info.applicationInfo;
            if (app == null || info.versionName == null || info.versionName.contains("-stub"))
                throw new PackageManager.NameNotFoundException(name);
            if (!trusted(pm, name)) throw new UserException(R.string.err_live_caption_signature);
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
                    || !app.sourceDir.equals(current.applicationInfo.sourceDir) || !trusted(pm, name))
                throw new UserException(R.string.err_live_caption_query);
            hashes.sort(null);
            return String.join(",", hashes);
        } catch (PackageManager.NameNotFoundException e) {
            throw new UserException(ASI.equals(name) ? R.string.err_live_caption_asi_not_installed
                    : R.string.err_live_caption_pcs_not_installed, e);
        } catch (UserException e) {
            throw e;
        } catch (IOException | NoSuchAlgorithmException | SecurityException e) {
            throw new UserException(R.string.err_live_caption_query, e);
        }
    }

    private CaptionPackages() {}
}
