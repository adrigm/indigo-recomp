// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.update;

import io.github.adrigm.indigo.display.Lang;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** GitHub is the sole source of releases and released APK URLs. */
final class ReleaseCatalog {
    static final String RELEASES = "https://github.com/adrigm/indigo-recomp/releases";
    static final String ABI = "arm64-v8a";
    private static final String API = "https://api.github.com/repos/adrigm/indigo-recomp/releases";
    private static final String MANIFEST = "indigo-update.json";
    private static final int PAGE_SIZE = 20;
    private static final int MAX_PAGES = 20;
    private static final int MAX_PAGE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_MANIFEST_BYTES = 16 * 1024;
    private static final long MAX_APK_BYTES = 160L * 1024 * 1024;
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,119}");
    private static final Pattern SHA256 = Pattern.compile("[A-Fa-f0-9]{64}");

    static final class Installed {
        final String applicationId;
        final String versionName;
        final long versionCode;
        final String certificate;
        final int sdk;
        final String[] abis;

        Installed(String applicationId, String versionName, long versionCode,
                  String certificate, int sdk, String[] abis) {
            this.applicationId = applicationId;
            this.versionName = versionName;
            this.versionCode = versionCode;
            this.certificate = certificate;
            this.sdk = sdk;
            this.abis = abis;
        }
    }

    static final class Candidate {
        final String versionName;
        final long versionCode;
        final long size;
        final String sha256;
        final String certificate;
        final int minSdk;
        final String releaseUrl;
        final String apkUrl;
        final String notes;

        Candidate(String versionName, long versionCode, long size, String sha256,
                  String certificate, int minSdk, String releaseUrl, String apkUrl, String notes) {
            this.versionName = versionName;
            this.versionCode = versionCode;
            this.size = size;
            this.sha256 = sha256;
            this.certificate = certificate;
            this.minSdk = minSdk;
            this.releaseUrl = releaseUrl;
            this.apkUrl = apkUrl;
            this.notes = notes;
        }
    }

    static Candidate check(Installed installed, boolean includePreview) throws IOException, JSONException {
        long deadline = deadline(60);
        Candidate best = null;
        boolean invalidRelease = false;
        for (int page = 1; page <= MAX_PAGES; page++) {
            String pageUrl = API + "?per_page=" + PAGE_SIZE + "&page=" + page;
            JSONArray releases = new JSONArray(readText(pageUrl, false, MAX_PAGE_BYTES, deadline));
            for (int i = 0; i < releases.length(); i++) {
                JSONObject release = releases.getJSONObject(i);
                if (release.getBoolean("draft") || (release.getBoolean("prerelease") && !includePreview)) {
                    continue;
                }
                try {
                    Candidate candidate = readCandidate(release, installed, deadline);
                    if (candidate != null && (best == null || candidate.versionCode > best.versionCode)) {
                        best = candidate;
                    }
                } catch (JSONException | IllegalArgumentException malformed) {
                    invalidRelease = true;
                }
            }
            if (releases.length() < PAGE_SIZE) {
                if (best == null && invalidRelease) {
                    throw new IOException(Lang.t("Hay publicaciones con metadatos de actualización no válidos.",
                            "Some releases have update metadata that is not valid."));
                }
                return best;
            }
        }
        throw new IOException(Lang.t("Hay demasiadas publicaciones para completar la comprobación.",
                "There are too many releases to finish the check."));
    }

    private static Candidate readCandidate(JSONObject release, Installed installed, long deadline)
            throws IOException, JSONException {
        JSONArray assets = release.getJSONArray("assets");
        JSONObject manifestAsset = findAsset(assets, MANIFEST);
        if (manifestAsset == null) return null;
        String tag = release.getString("tag_name");
        String manifestUrl = assetUrl(manifestAsset, tag);
        long manifestBytes = integer(manifestAsset, "size");
        if (manifestBytes <= 0 || manifestBytes > MAX_MANIFEST_BYTES) {
            throw new IllegalArgumentException("Invalid manifest size");
        }
        JSONObject manifest = new JSONObject(readText(manifestUrl, true, MAX_MANIFEST_BYTES, deadline));
        return validate(manifest, release, installed);
    }

    static Candidate validate(JSONObject manifest, JSONObject release, Installed installed) throws JSONException {
        String tag = release.getString("tag_name");
        boolean preview = release.getBoolean("prerelease");
        String expectedRelease = RELEASES + "/tag/" + tag;
        String expectedChannel = preview ? "prerelease" : "stable";
        if (!isSafeName(tag)
                || integer(manifest, "schemaVersion") != 1
                || !manifest.getString("releaseTag").equals(tag)
                || !manifest.getString("channel").equals(expectedChannel)
                || !manifest.getString("releaseNotesUrl").equals(expectedRelease)
                || !release.getString("html_url").equals(expectedRelease)) {
            throw new IllegalArgumentException("Invalid manifest or release identity");
        }

        String versionName = manifest.getString("versionName");
        long versionCode = integer(manifest, "versionCode");
        long minSdk = integer(manifest, "minSdk");
        long size = integer(manifest, "sizeBytes");
        String hash = fingerprint(manifest.getString("sha256"));
        String signer = fingerprint(manifest.getString("signingCertificateSha256"));
        if (!isSafeName(versionName) || versionCode < 1 || versionCode > Integer.MAX_VALUE
                || minSdk < 1 || minSdk > Integer.MAX_VALUE || size <= 0 || size > MAX_APK_BYTES) {
            throw new IllegalArgumentException("Invalid release metadata");
        }
        if (versionCode <= installed.versionCode || minSdk > installed.sdk
                || !manifest.getString("applicationId").equals(installed.applicationId)
                || !manifest.getString("abi").equals(ABI)
                || !Arrays.asList(installed.abis).contains(ABI)
                || !signer.equals(installed.certificate)) {
            return null;
        }
        String apkName = manifest.getString("apkAssetName");
        JSONObject apk = findAsset(release.getJSONArray("assets"), apkName);
        if (!apkName.endsWith(".apk") || apk == null || integer(apk, "size") != size) {
            throw new IllegalArgumentException("Invalid APK asset");
        }
        String digest = apk.optString("digest");
        if (!digest.isEmpty() && !digest.equals("null") && !digest.equalsIgnoreCase("sha256:" + hash)) {
            throw new IllegalArgumentException("Asset digest mismatch");
        }
        String notes = release.optString("body", "").trim();
        if (notes.length() > 900) notes = notes.substring(0, 900) + "…";
        return new Candidate(versionName, versionCode, size, hash, signer, (int) minSdk,
                expectedRelease, assetUrl(apk, tag), notes);
    }

    private static JSONObject findAsset(JSONArray assets, String name) throws JSONException {
        JSONObject match = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject item = assets.getJSONObject(i);
            if (!name.equals(item.getString("name")) || !"uploaded".equals(item.getString("state"))) continue;
            if (match != null) throw new IllegalArgumentException("Duplicate release asset");
            match = item;
        }
        return match;
    }

    private static String assetUrl(JSONObject asset, String tag) throws JSONException {
        String name = asset.getString("name");
        if (!isSafeName(tag) || !isSafeName(name)) {
            throw new IllegalArgumentException("Invalid release asset name");
        }
        String expected = RELEASES + "/download/" + tag + "/" + name;
        if (!asset.getString("browser_download_url").equals(expected)) {
            throw new IllegalArgumentException("Invalid release asset URL");
        }
        return expected;
    }

    private static boolean isSafeName(String value) {
        return SAFE_NAME.matcher(value).matches();
    }

    private static long integer(JSONObject object, String name) throws JSONException {
        Object value = object.get(name);
        if (value instanceof Integer || value instanceof Long) return ((Number) value).longValue();
        throw new IllegalArgumentException("Invalid integer field: " + name);
    }

    private static String fingerprint(String value) {
        if (!SHA256.matcher(value).matches()) throw new IllegalArgumentException("Invalid SHA-256");
        return value.toLowerCase(Locale.ROOT);
    }

    private static String readText(String url, boolean asset, int maxBytes, long deadline) throws IOException {
        try (Response response = open(url, asset, deadline)) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = response.input.read(buffer)) != -1) {
                checkTime(deadline);
                if (count > maxBytes - body.size()) throw new IOException(Lang.t("La respuesta supera el tamaño admitido.", "The response is over the supported size."));
                body.write(buffer, 0, count);
            }
            return new String(body.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static long deadline(int seconds) {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
    }

    static void checkTime(long deadline) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException(Lang.t("Operación cancelada.", "Cancelled."));
        if (deadline - System.nanoTime() <= 0) throw new IOException(Lang.t("Se agotó el tiempo de conexión.",
                "The connection timed out."));
    }

    static Response open(String address, boolean asset, long deadline) throws IOException {
        URL url = new URL(address);
        String assetPath = url.getPath();
        for (int hop = 0; hop <= 4; hop++) {
            checkTime(deadline);
            if (!allowedUrl(url, asset, assetPath)) throw new IOException(Lang.t("GitHub devolvió una URL inesperada.",
                    "GitHub returned an unexpected URL."));
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            boolean retained = false;
            try {
                int timeout = (int) Math.max(1, Math.min(12000,
                        TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())));
                connection.setConnectTimeout(timeout);
                connection.setReadTimeout(timeout);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestProperty("User-Agent", "Indigo-Android");
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (!asset) {
                    connection.setRequestProperty("Accept", "application/vnd.github+json");
                    connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                }
                int code = connection.getResponseCode();
                if (code == 200) {
                    Response response = new Response(connection, connection.getInputStream());
                    retained = true;
                    return response;
                }
                boolean redirect = code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
                String location = connection.getHeaderField("Location");
                if (asset && redirect && location != null) {
                    url = new URL(url, location);
                    continue;
                }
                if (code == 403 || code == 429) {
                    throw new IOException(Lang.t("GitHub ha limitado temporalmente las consultas.",
                            "GitHub has limited requests for a while."));
                }
                throw new IOException(Lang.t("GitHub no pudo servir la publicación (HTTP ",
                        "GitHub could not serve the release (HTTP ") + code + ").");
            } finally {
                if (!retained) connection.disconnect();
            }
        }
        throw new IOException(Lang.t("GitHub devolvió demasiadas redirecciones.",
                "GitHub returned too many redirects."));
    }

    private static boolean allowedUrl(URL url, boolean asset, String originalPath) {
        if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null || url.getRef() != null
                || (url.getPort() != -1 && url.getPort() != 443)) return false;
        String host = url.getHost();
        String path = url.getPath();
        if (!asset) {
            return "api.github.com".equals(host) && "/repos/adrigm/indigo-recomp/releases".equals(path);
        }
        return ("github.com".equals(host) && path.equals(originalPath) && url.getQuery() == null
                && path.startsWith("/adrigm/indigo-recomp/releases/download/"))
                || "release-assets.githubusercontent.com".equals(host)
                || "objects.githubusercontent.com".equals(host);
    }

    static final class Response implements Closeable {
        private final HttpURLConnection connection;
        final InputStream input;

        Response(HttpURLConnection connection, InputStream input) {
            this.connection = connection;
            this.input = input;
        }

        @Override public void close() throws IOException {
            try {
                input.close();
            } finally {
                connection.disconnect();
            }
        }
    }

    private ReleaseCatalog() {}
}
