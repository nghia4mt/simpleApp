/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/5db2e57e133aede5297c48b419168cf30fd89953/extensions/extension/src/main/java/app/andrewliang/extension/FacebookSignature.java
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0) for simpleApp (Messenger), 2026.
 */
package app.morphe.extension.messenger.misc;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.os.Process;
import android.util.Base64;

import java.util.Collections;
import java.util.List;

/**
 * Helper for restoring Meta's original signing certificate to Messenger's internal trust checks
 * on re-signed builds.
 *
 * <p>Messenger's security code and FBNS push service compare package signing certificates against
 * Meta's certificates, including for Messenger's own package. On a re-signed build, this returns
 * Meta's original certificate for this app so internal trust checks and push processes keep working.
 */
@SuppressWarnings("unused")
public final class MessengerSignature {

    private MessengerSignature() {
    }

    private static final String PACKAGE = "com.facebook.orca";

    /** The original signing certificate of Meta apps, DER in Base64. Its SHA-1 is 8a3c4b26...fa2b9. */
    private static final String CERTIFICATE =
        "MIICaDCCAdECBEqcRhAwDQYJKoZIhvcNAQEEBQAwejELMAkGA1UEBhMCVVMxCzAJBgNVBAgTAkNBMRIwEAYDVQQH"
        + "EwlQYWxvIEFsdG8xGDAWBgNVBAoTD0ZhY2Vib29rIE1vYmlsZTERMA8GA1UECxMIRmFjZWJvb2sxHTAbBgNVBAMT"
        + "FEZhY2Vib29rIENvcnBvcmF0aW9uMCAXDTA5MDgzMTIxNTIxNloYDzIwNTAwOTI1MjE1MjE2WjB6MQswCQYDVQQG"
        + "EwJVUzELMAkGA1UECBMCQ0ExEjAQBgNVBAcTCVBhbG8gQWx0bzEYMBYGA1UEChMPRmFjZWJvb2sgTW9iaWxlMREw"
        + "DwYDVQQLEwhGYWNlYm9vazEdMBsGA1UEAxMURmFjZWJvb2sgQ29ycG9yYXRpb24wgZ8wDQYJKoZIhvcNAQEBBQAD"
        + "gY0AMIGJAoGBAMIH1R3464yX2TugyMEALJKPqwDcG0L8peZumcwwI+0tIU2CK8WejjXdz19Ex66K3lDX4MQ09QDm"
        + "wTH0ooNPmH/EZAYRXeIBjruw1aPCYb2XWBzP73avxxNabVnohV7NfqzI+HN+eUxgp2HFNrcrEfrI5gP12hotVKoQ"
        + "O4oTwNvBAgMBAAEwDQYJKoZIhvcNAQEEBQADgYEAXum+i8uyUGSNO3QSkKgqHJ3C52oK8vIijx2fnEAHUpxEanAX"
        + "XFqQDVFBgShm20a+ZVniFBYWSDmYIR9KZzFJ+yIyoQ0kdmOyapAx4V+EvBx00UH/mKAtdvhbLIqyVxtkabIy2Odo"
        + "p/fKBPer5Kd1YVkWwHlAZWtYcXRXtCvZKKI=";

    private static volatile List<Signature> original;
    private static volatile String ownPackage;

    /**
     * Returns Meta's original signers if {@code info} is this app, or {@code null} to keep
     * the signers reported by Android.
     */
    public static List<Signature> originalSigners(PackageInfo info) {
        if (isThisApp(info)) {
            return meta();
        }
        return null;
    }

    /**
     * Returns Meta's original signers for FBNS's push service check when {@code info} is this
     * app, or {@code reported} for any other package.
     */
    public static Signature[] fbnsSigners(PackageInfo info, Signature[] reported) {
        if (!isThisApp(info)) {
            return reported;
        }
        return meta().toArray(new Signature[0]);
    }

    private static List<Signature> meta() {
        List<Signature> signers = original;
        if (signers == null) {
            signers = Collections.singletonList(
                new Signature(Base64.decode(CERTIFICATE, Base64.DEFAULT))
            );
            original = signers;
        }
        return signers;
    }

    private static boolean isThisApp(PackageInfo info) {
        if (info == null || info.packageName == null) {
            return false;
        }
        if (!ownPackage().equals(info.packageName)) {
            return false;
        }
        ApplicationInfo app = info.applicationInfo;
        if (app == null || Process.isIsolated()) {
            return true;
        }
        return app.uid == Process.myUid() && info.packageName.equals(app.packageName);
    }

    /**
     * Resolves the base package name for this process via {@link Application#getProcessName()}
     * (stripping any {@code :suffix} such as {@code :notification} or {@code :fdidsync}), so
     * secondary processes resolve accurately before {@code Utils.getContext()} is initialized.
     */
    static String ownPackage() {
        String name = ownPackage;
        if (name != null) {
            return name;
        }
        String process = Application.getProcessName();
        if (process != null && !process.isEmpty()) {
            int colon = process.indexOf(':');
            name = colon < 0 ? process : process.substring(0, colon);
        }
        if (name == null || name.isEmpty()) {
            return PACKAGE;
        }
        ownPackage = name;
        return name;
    }
}
