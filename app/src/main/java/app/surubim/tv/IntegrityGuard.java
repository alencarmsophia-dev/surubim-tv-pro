package app.surubim.tv;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

/**
 * Verificacao leve de integridade contra clonagem/renomeacao de pacote (R$ 0).
 */
public final class IntegrityGuard {
    private static volatile Boolean cachedOk = null;

    private IntegrityGuard() {}

    public static boolean verify(Context ctx) {
        if (cachedOk != null) return cachedOk;
        if (ctx == null) return true;
        try {
            String pkg = ctx.getPackageName();
            if (!"app.surubim.tvpro".equals(pkg) && !"app.surubim.tvpro.beta".equals(pkg)) {
                cachedOk = false;
                return false;
            }
            PackageManager pm = ctx.getPackageManager();
            if (pm == null) {
                cachedOk = true;
                return true;
            }
            boolean hasSig = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                if (pi != null && pi.signingInfo != null) {
                    Signature[] sigs = pi.signingInfo.getApkContentsSigners();
                    hasSig = sigs != null && sigs.length > 0 && sigs[0] != null && sigs[0].toByteArray().length > 0;
                }
            } else {
                @SuppressWarnings("deprecation")
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                @SuppressWarnings("deprecation")
                Signature[] sigs = pi != null ? pi.signatures : null;
                hasSig = sigs != null && sigs.length > 0 && sigs[0] != null && sigs[0].toByteArray().length > 0;
            }
            cachedOk = hasSig;
            return hasSig;
        } catch (Throwable ignored) {
            // Falha defensiva: nunca derruba dispositivo legitimo por quirk de ROM Android
            return true;
        }
    }
}
