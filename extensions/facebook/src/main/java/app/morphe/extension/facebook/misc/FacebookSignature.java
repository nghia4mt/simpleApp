/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/5db2e57e133aede5297c48b419168cf30fd89953/extensions/extension/src/main/java/app/andrewliang/extension/FacebookSignature.java
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for simpleApp (Facebook), 2026.
 */
package app.morphe.extension.facebook.misc;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.os.Process;
import android.util.Base64;

import java.util.Collections;
import java.util.List;

import app.morphe.extension.facebook.settings.FamilyNames;
import app.morphe.extension.shared.diagnostics.HookStatus;

/**
 * Helper for restoring Facebook's own signing certificate to internal trust checks on re-signed builds.
 *
 * <p>Facebook's security code compares the signing certificate of a package with a table of Meta
 * certificates, and it does this for its own package too. A re-signed build has a different
 * certificate, so Facebook does not trust itself and drops taps on some screens without a message
 * (such as opening profiles from groups/search or Marketplace listings from the feed). Every build
 * answers Facebook's original certificate when the checked package is this app.
 */
@SuppressWarnings("unused")
public final class FacebookSignature {

    private FacebookSignature() {
    }

    private static final String PACKAGE = "com.facebook.katana";

    /** The original signing certificate of Facebook, DER in Base64. Its SHA-1 is 8a3c4b26...fa2b9. */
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

    /**
     * Returns Facebook's original signers if {@code info} is this app, or {@code null} to keep
     * the signers reported by Android.
     */
    public static List<Signature> originalSigners(PackageInfo info) {
        if (isThisApp(info)) {
            HookStatus.invoked(FamilyNames.RESTORE_TRUST);
            return meta();
        }
        return null;
    }

    /**
     * Returns Facebook's original signers for FBNS's push service check when {@code info} is this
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
        ApplicationInfo app = info.applicationInfo;
        if (app == null || Process.isIsolated()) {
            return PACKAGE.equals(info.packageName);
        }
        return app.uid == Process.myUid() && info.packageName.equals(app.packageName);
    }
}
