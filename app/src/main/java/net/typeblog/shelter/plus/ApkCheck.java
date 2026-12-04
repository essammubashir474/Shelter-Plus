package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;

import net.typeblog.shelter.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Who signed an APK file, and does that match the copy already on the phone?
public final class ApkCheck {
    private ApkCheck() {
    }

    public static final class Result {
        public String packageName, label, version;
        public long versionCode;
        public List<String> signers = new ArrayList<>();
        public Boolean matchesInstalled = null; // null: not installed here
        public long installedVersionCode = -1;
        public String error;
    }

    public static String sha256(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < digest.length; i++) {
                if (i > 0) b.append(':');
                b.append(String.format("%02X", digest[i]));
            }
            return b.toString();
        } catch (Exception e) {
            return "?";
        }
    }

    @SuppressWarnings("deprecation")
    public static List<String> signersOf(PackageInfo info) {
        List<String> result = new ArrayList<>();
        Signature[] sigs;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.signingInfo != null) {
            sigs = info.signingInfo.hasMultipleSigners() ? info.signingInfo.getApkContentsSigners()
                    : info.signingInfo.getSigningCertificateHistory();
        } else {
            sigs = info.signatures;
        }
        if (sigs != null) for (Signature s : sigs) result.add(sha256(s.toByteArray()));
        return result;
    }

    // What to ask the package manager for to learn the signers. Android 9 only reads the
    // certificates of an APK file (getPackageArchiveInfo) when asked for the old "signatures"
    // too; without them signingInfo stays empty and nothing would ever match.
    @SuppressWarnings("deprecation")
    static int signerFlags() {
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P) {
            return PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES;
        }
        return Build.VERSION.SDK_INT > Build.VERSION_CODES.P ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
    }

    public static Result checkFile(Context context, File file) {
        Result r = new Result();
        PackageManager pm = context.getPackageManager();
        PackageInfo info = pm.getPackageArchiveInfo(file.getAbsolutePath(), signerFlags());
        if (info == null) {
            r.error = context.getString(R.string.apk_check_not_apk);
            return r;
        }
        info.applicationInfo.sourceDir = file.getAbsolutePath();
        info.applicationInfo.publicSourceDir = file.getAbsolutePath();
        r.packageName = info.packageName;
        r.label = pm.getApplicationLabel(info.applicationInfo).toString();
        r.version = info.versionName;
        r.versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
        r.signers = signersOf(info);
        try {
            PackageInfo installed = pm.getPackageInfo(info.packageName, signerFlags() | PackageManager.MATCH_UNINSTALLED_PACKAGES);
            // Any certificate in common counts (signing key rotation keeps the old one in history)
            Set<String> common = new HashSet<>(r.signers);
            common.retainAll(signersOf(installed));
            r.matchesInstalled = !common.isEmpty();
            r.installedVersionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? installed.getLongVersionCode() : installed.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            r.matchesInstalled = null;
        }
        return r;
    }

    public static Result checkUri(Context context, Uri uri) {
        File tmp = new File(context.getCacheDir(), "apk-check.apk");
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) throw new java.io.IOException("Cannot open the file");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception e) {
            Result r = new Result();
            r.error = e.toString();
            return r;
        }
        try {
            return checkFile(context, tmp);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    public static String describe(Context context, Result r) {
        if (r.error != null) return r.error;
        StringBuilder b = new StringBuilder();
        b.append(context.getString(R.string.apk_check_app, r.label, r.packageName, r.version == null ? "?" : r.version));
        b.append("\n\n").append(context.getString(R.string.apk_check_signer));
        for (String s : r.signers) b.append("\n").append(s);
        b.append("\n\n");
        if (r.matchesInstalled == null) {
            b.append(context.getString(R.string.apk_check_not_installed));
        } else if (r.matchesInstalled) {
            b.append(context.getString(R.string.apk_check_same_signer));
            if (r.versionCode < r.installedVersionCode) b.append("\n").append(context.getString(R.string.apk_check_older));
        } else {
            b.append(context.getString(R.string.apk_check_different_signer));
        }
        return b.toString();
    }
}
