// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import io.github.adrigm.indigo.display.Lang;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

final class UpdateApk {
    private static final long TEMP_LIFETIME = TimeUnit.DAYS.toMillis(2);
    private static final long MIN_FREE_AFTER_DOWNLOAD = 8L * 1024 * 1024;
    private static final String APK_PATTERN = "[1-9][0-9]{0,9}-[a-f0-9]{64}\\.apk";

    static ReleaseCatalog.Installed installed(Context context) throws PackageManager.NameNotFoundException, IOException {
        PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), signingFlag());
        return new ReleaseCatalog.Installed(info.packageName, info.versionName, versionCode(info),
                certificate(info), Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS);
    }

    static File cache(Context context) {
        return new File(context.getCacheDir(), "indigo-updates");
    }

    static boolean isUpdateFile(String name) {
        return name != null && name.matches(APK_PATTERN);
    }

    static void prune(Context context, long installedCode) {
        File[] files = cache(context).listFiles();
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - TEMP_LIFETIME;
        for (File file : files) {
            String name = file.getName();
            boolean verified = isUpdateFile(name);
            boolean obsolete = verified && Long.parseLong(name.substring(0, name.indexOf('-'))) <= installedCode;
            boolean expired = (verified || name.startsWith("partial-")) && file.lastModified() < cutoff;
            if (obsolete || expired) file.delete();
        }
    }

    static File download(Context context, ReleaseCatalog.Installed installed, ReleaseCatalog.Candidate candidate)
            throws IOException {
        File parent = cache(context);
        if (!parent.mkdirs() && !parent.isDirectory()) throw new IOException(Lang.t("No se pudo abrir la caché.",
                "Could not open the cache."));
        File finalFile = new File(parent, candidate.versionCode + "-" + candidate.sha256 + ".apk");
        long deadline = ReleaseCatalog.deadline(480);
        if (finalFile.isFile()) {
            if (matchesChecksum(finalFile, candidate, deadline)) {
                verifyPackage(context, finalFile, installed, candidate);
                return finalFile;
            }
            if (!finalFile.delete()) throw new IOException(Lang.t("No se pudo reemplazar la descarga anterior.",
                    "Could not replace the earlier download."));
        }
        if (parent.getUsableSpace() < candidate.size + MIN_FREE_AFTER_DOWNLOAD) {
            throw new IOException(Lang.t("No hay espacio suficiente para descargar la actualización.",
                    "There is not enough space to download the update."));
        }

        File partial = File.createTempFile("partial-", ".apk", parent);
        try {
            MessageDigest hash = sha256();
            try (ReleaseCatalog.Response response = ReleaseCatalog.open(candidate.apkUrl, true, deadline);
                 FileOutputStream output = new FileOutputStream(partial)) {
                byte[] buffer = new byte[32768];
                long remaining = candidate.size;
                int count;
                while ((count = response.input.read(buffer)) != -1) {
                    ReleaseCatalog.checkTime(deadline);
                    remaining -= count;
                    if (remaining < 0) throw new IOException(Lang.t("La descarga supera el tamaño anunciado.",
                            "The download is larger than announced."));
                    hash.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                }
                if (remaining != 0 || !candidate.sha256.equals(hex(hash.digest()))) {
                    throw new IOException(Lang.t("La descarga no coincide con la suma SHA-256 publicada.",
                            "The download does not match the published SHA-256 sum."));
                }
            }
            verifyPackage(context, partial, installed, candidate);
            if (!partial.renameTo(finalFile)) throw new IOException(Lang.t("No se pudo conservar la APK verificada.",
                    "Could not keep the checked APK."));
            return finalFile;
        } finally {
            partial.delete();
        }
    }

    private static boolean matchesChecksum(File file, ReleaseCatalog.Candidate candidate, long deadline)
            throws IOException {
        if (file.length() != candidate.size) return false;
        MessageDigest hash = sha256();
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) {
                ReleaseCatalog.checkTime(deadline);
                hash.update(buffer, 0, count);
            }
        }
        return candidate.sha256.equals(hex(hash.digest()));
    }

    @SuppressWarnings("deprecation")
    private static void verifyPackage(Context context, File apk, ReleaseCatalog.Installed installed,
                                      ReleaseCatalog.Candidate candidate) throws IOException {
        PackageInfo archive = context.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), signingFlag());
        if (archive == null || archive.applicationInfo == null || !installed.applicationId.equals(archive.packageName)
                || versionCode(archive) != candidate.versionCode || versionCode(archive) <= installed.versionCode
                || !candidate.versionName.equals(archive.versionName)
                || !installed.certificate.equals(certificate(archive))
                || !candidate.certificate.equals(installed.certificate)) {
            throw new IOException(Lang.t("El paquete o el certificado de la APK no coincide con la instalación.",
                    "The APK's package or certificate does not match the installed app."));
        }
        if (Build.VERSION.SDK_INT >= 24
                && (archive.applicationInfo.minSdkVersion != candidate.minSdk || candidate.minSdk > installed.sdk)) {
            throw new IOException(Lang.t("La versión de Android requerida por la APK no coincide.",
                    "The Android version the APK needs does not match."));
        }
        try (ZipFile zip = new ZipFile(apk)) {
            if (zip.getEntry("lib/" + ReleaseCatalog.ABI + "/libmkxp-z.so") == null) {
                throw new IOException(Lang.t("La APK carece del runtime ARM64.", "The APK lacks the ARM64 runtime."));
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static int signingFlag() {
        return Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    @SuppressWarnings("deprecation")
    private static String certificate(PackageInfo info) throws IOException {
        Signature[] signatures = Build.VERSION.SDK_INT >= 28
                ? (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners()) : info.signatures;
        if (signatures == null || signatures.length != 1) {
            throw new IOException(Lang.t("No se pudo comprobar el certificado de firma.",
                    "Could not check the signing certificate."));
        }
        return hex(sha256().digest(signatures[0].toByteArray()));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static String hex(byte[] value) {
        char[] result = new char[value.length * 2];
        String digits = "0123456789abcdef";
        for (int i = 0; i < value.length; i++) {
            result[2 * i] = digits.charAt((value[i] & 0xF0) >>> 4);
            result[2 * i + 1] = digits.charAt(value[i] & 0x0F);
        }
        return new String(result);
    }

    private UpdateApk() {}
}
