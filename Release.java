package unbajaj;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.util.JsonReader;
import android.util.JsonToken;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

final class Release {
    private static final String LATEST = "https://api.github.com/repos/A7GoD/unbajaj/releases/latest";
    private static final String DOWNLOAD = "https://github.com/A7GoD/unbajaj/releases/download/v";
    private static final String APK = "unbajaj-v2.apk";
    private static final int MAX_METADATA = 1024 * 1024;
    private static final int MAX_APK = 32 * 1024 * 1024;
    private static final int MAX_REDIRECTS = 3;
    private static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]*)(\\.(0|[1-9][0-9]*)){2}");
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-fA-F]{64}");
    private static final Object DOWNLOAD_LOCK = new Object();

    final String version;
    private final int size;
    private final byte[] digest;

    private Release(String version, int size, byte[] digest) {
        this.version = version;
        this.size = size;
        this.digest = digest;
    }

    static String installed(Context c) {
        try {
            String name = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
            return name == null ? "" : name;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    static Release check(Context c) throws IOException {
        String current = installed(c);
        if (!VERSION.matcher(current).matches()) throw new IOException("Invalid installed version");

        HttpsURLConnection connection = open(new URL(LATEST), "application/vnd.github+json");
        try {
            requireOk(connection.getResponseCode());
            if (connection.getContentLengthLong() > MAX_METADATA) throw new IOException("Release metadata too large");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                copyBounded(in, bytes, MAX_METADATA);
            }
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
            return parseRelease(json, current);
        } finally {
            connection.disconnect();
        }
    }

    private static Release parseRelease(String json, String current) throws IOException {
        // Android's JSONObject accepts extensions such as comments and unquoted names.
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) throw new IOException("Invalid release metadata");
            validateJson(reader, 0);
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Invalid release metadata");
        } catch (NumberFormatException e) {
            throw new IOException("Invalid release metadata");
        }
        try {
            JSONObject metadata = new JSONObject(json);
            Object tagValue = metadata.get("tag_name");
            if (!(tagValue instanceof String)) throw new IOException("Invalid release tag");
            String tag = (String) tagValue;
            if (!tag.startsWith("v") || !VERSION.matcher(tag.substring(1)).matches()) {
                throw new IOException("Invalid release tag");
            }
            String version = tag.substring(1);
            if (compareVersions(version, current) <= 0) return null;
            if (!Boolean.FALSE.equals(metadata.get("draft")) || !Boolean.FALSE.equals(metadata.get("prerelease"))) {
                throw new IOException("Release is not stable");
            }

            JSONArray assets = metadata.getJSONArray("assets");
            JSONObject apk = null;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                Object name = asset.get("name");
                if (!(name instanceof String)) throw new IOException("Invalid release asset name");
                if (!APK.equals(name)) continue;
                if (apk != null) throw new IOException("Duplicate release APK");
                apk = asset;
            }
            if (apk == null) throw new IOException("Release APK is missing");
            Object size = apk.get("size");
            if (!(size instanceof Integer) || (int) size <= 0 || (int) size > MAX_APK) {
                throw new IOException("Invalid release APK size");
            }
            Object hash = apk.get("digest");
            if (!(hash instanceof String) || !DIGEST.matcher((String) hash).matches()) {
                throw new IOException("Invalid release APK digest");
            }
            byte[] digest = new byte[32];
            for (int i = 0; i < digest.length; i++) {
                int start = 7 + 2 * i;
                digest[i] = (byte) Integer.parseInt(((String) hash).substring(start, start + 2), 16);
            }
            return new Release(version, (int) size, digest);
        } catch (JSONException e) {
            throw new IOException("Invalid release metadata");
        }
    }

    private static void validateJson(JsonReader reader, int depth) throws IOException {
        if (depth > 32) throw new IOException("Release metadata is too deeply nested");
        switch (reader.peek()) {
            case BEGIN_OBJECT:
                reader.beginObject();
                Set<String> names = new HashSet<>();
                while (reader.hasNext()) {
                    if (!names.add(reader.nextName())) throw new IOException("Duplicate release metadata key");
                    validateJson(reader, depth + 1);
                }
                reader.endObject();
                break;
            case BEGIN_ARRAY:
                reader.beginArray();
                while (reader.hasNext()) validateJson(reader, depth + 1);
                reader.endArray();
                break;
            default:
                reader.skipValue();
        }
    }

    private static int compareVersions(String first, String second) {
        String[] a = first.split("\\.");
        String[] b = second.split("\\.");
        for (int i = 0; i < a.length; i++) {
            int order = Integer.compare(a[i].length(), b[i].length());
            if (order == 0) order = a[i].compareTo(b[i]);
            if (order != 0) return order;
        }
        return 0;
    }

    File download(Context c) throws IOException {
        synchronized (DOWNLOAD_LOCK) {
            File cache = c.getCacheDir();
            if (cache == null) throw new IOException("Cache directory is unavailable");
            File cached = new File(cache, "update.apk");
            File temp = File.createTempFile("update-", ".apk", cache);
            try {
                downloadTo(temp);
                verifyArchive(c, temp);
                Files.move(temp.toPath(), cached.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return cached;
            } finally {
                Files.deleteIfExists(temp.toPath());
            }
        }
    }

    private void downloadTo(File temp) throws IOException {
        URL url = new URL(DOWNLOAD + version + "/" + APK);
        for (int redirects = 0; ; redirects++) {
            HttpsURLConnection connection = open(url, "application/octet-stream");
            try {
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    if (redirects == MAX_REDIRECTS) throw new IOException("Too many release APK redirects");
                    url = assetRedirect(connection.getHeaderField("Location"));
                    continue;
                }
                requireOk(status);
                long length = connection.getContentLengthLong();
                if (length >= 0 && length != size) throw new IOException("Release APK size mismatch");
                MessageDigest sha256 = sha256();
                try (InputStream in = connection.getInputStream();
                     DigestOutputStream out = new DigestOutputStream(new FileOutputStream(temp), sha256)) {
                    if (copyBounded(in, out, size) != size) throw new IOException("Release APK size mismatch");
                }
                if (!MessageDigest.isEqual(digest, sha256.digest())) throw new IOException("Release APK digest mismatch");
                return;
            } finally {
                connection.disconnect();
            }
        }
    }

    private void verifyArchive(Context c, File apk) throws IOException {
        PackageManager pm = c.getPackageManager();
        int flags = PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo current;
        try {
            current = pm.getPackageInfo(c.getPackageName(), flags);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException("Installed package is unavailable");
        }
        PackageInfo candidate = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (candidate == null || !c.getPackageName().equals(candidate.packageName)
                || !version.equals(candidate.versionName)
                || candidate.getLongVersionCode() <= current.getLongVersionCode()) {
            throw new IOException("Release APK package or version mismatch");
        }
        Set<Signature> installedSigners = currentSigners(current);
        if (installedSigners.isEmpty() || !installedSigners.equals(currentSigners(candidate))) {
            throw new IOException("Release APK signer mismatch");
        }
    }

    private static Set<Signature> currentSigners(PackageInfo info) throws IOException {
        Set<Signature> signers = new HashSet<>();
        Signature[] signatures = info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        if (signatures != null) {
            for (Signature signer : signatures) {
                if (signer == null || signer.toByteArray().length == 0) throw new IOException("Invalid APK signer");
                signers.add(signer);
            }
        }
        return signers;
    }

    private static URL assetRedirect(String location) throws IOException {
        if (location == null || location.length() > 8192) throw new IOException("Invalid release APK redirect");
        try {
            URI uri = new URI(location);
            String host = uri.getHost();
            if ("https".equalsIgnoreCase(uri.getScheme())
                    && ("release-assets.githubusercontent.com".equalsIgnoreCase(host)
                        || "objects.githubusercontent.com".equalsIgnoreCase(host))
                    && uri.getRawUserInfo() == null && uri.getRawFragment() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443)) {
                return uri.toURL();
            }
        } catch (URISyntaxException e) {
            throw new IOException("Invalid release APK redirect");
        }
        throw new IOException("Unexpected release APK redirect");
    }

    private static HttpsURLConnection open(URL url, String accept) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("Accept", accept);
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setRequestProperty("User-Agent", "unbajaj-v2");
        return connection;
    }

    private static void requireOk(int status) throws IOException {
        if (status != 200) throw new IOException("GitHub returned HTTP " + status);
    }

    private static int copyBounded(InputStream in, OutputStream out, int limit) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        byte[] buffer = new byte[8192];
        int total = 0;
        while (true) {
            int count = in.read(buffer, 0, Math.min(buffer.length, limit - total + 1));
            if (System.nanoTime() - deadline >= 0) throw new IOException("Release transfer timed out");
            if (count == -1) return total;
            if (count > limit - total) throw new IOException("Release response exceeds size limit");
            out.write(buffer, 0, count);
            total += count;
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
