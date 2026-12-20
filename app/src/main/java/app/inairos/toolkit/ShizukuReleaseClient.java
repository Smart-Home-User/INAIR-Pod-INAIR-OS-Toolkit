package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The latest GitHub release of a Shizuku build (same unauthenticated API as Toolkit's own update
 * page). Results are cached for 30 minutes and revalidated with the release's ETag, because GitHub
 * allows 60 unauthenticated requests an hour per network. The cache holds release facts only and is
 * not part of settings backups. Blocking: call off the main thread.
 */
final class ShizukuReleaseClient {
    static final long CACHE_MS = 30 * 60 * 1000L;
    private static final String PREFERENCES = "shizuku_release_cache";
    private static final int MAX_RESPONSE = 1024 * 1024;

    /** One release; asset fields are empty when the release has no installable APK. */
    record Release(String buildId, String tag, String name, String publishedAt, String pageUrl, String notesHtml,
            String notesText, String assetName, String assetUrl, long assetSize, long assetId, String assetDigest,
            long checkedAt) {
        String version() { return ShizukuBuildCatalog.versionText(tag); }
        boolean installable() { return !assetUrl.isEmpty(); }
    }

    /** A check that failed for a reason worth showing as is. */
    static final class CheckFailed extends IOException {
        CheckFailed(String message) { super(message); }
    }

    private ShizukuReleaseClient() {}

    /** The cached release, or null; never contacts GitHub. */
    static Release cached(Context context, ShizukuBuildCatalog.Build build) {
        if (build.custom()) return null; // One custom source; keep its release metadata in the current app session.
        String json = prefs(context).getString(build.id(), null);
        if (json == null) return null;
        try { return fromJson(build, new JSONObject(json)); } catch (Exception damaged) { return null; }
    }

    /** The latest release: the cache when it is recent (unless forced), else GitHub, revalidated by ETag. */
    static Release latest(Context context, ShizukuBuildCatalog.Build build, boolean force) throws IOException {
        SharedPreferences prefs = prefs(context);
        Release cached = cached(context, build);
        long now = System.currentTimeMillis();
        if (!force && cached != null && now - cached.checkedAt() >= 0 && now - cached.checkedAt() < CACHE_MS)
            return cached;
        HttpURLConnection connection = (HttpURLConnection) new URL(build.latestApiUrl()).openConnection();
        try {
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(12_000);
            connection.setInstanceFollowRedirects(false);
            // "full" adds GitHub's own rendering of the notes (body_html) to the Markdown.
            connection.setRequestProperty("Accept", "application/vnd.github.full+json");
            connection.setRequestProperty("User-Agent", "INAIR-OS-Toolkit/" + BuildConfig.VERSION_NAME);
            String etag = prefs.getString(build.id() + ".etag", "");
            if (cached != null && (!cached.installable() || cached.assetId() > 0) && !etag.isEmpty())
                connection.setRequestProperty("If-None-Match", etag);
            int response = connection.getResponseCode();
            if (response == HttpURLConnection.HTTP_NOT_MODIFIED && cached != null) {
                Release refreshed = withCheckedAt(cached, now);
                prefs.edit().putString(build.id(), toJson(refreshed).toString()).apply();
                return refreshed;
            }
            if ((response == 403 || response == 429) && "0".equals(connection.getHeaderField("X-RateLimit-Remaining")))
                throw new CheckFailed(rateLimited(connection.getHeaderField("X-RateLimit-Reset")));
            if (response == 404) throw new CheckFailed("No published release was found on GitHub.");
            if (response < 200 || response >= 300) throw new CheckFailed("GitHub returned HTTP " + response + ".");
            String payload = readAll(connection.getInputStream());
            Release release = parse(build, new JSONObject(payload), now);
            String newTag = connection.getHeaderField("ETag");
            if (!build.custom()) prefs.edit().putString(build.id(), toJson(release).toString())
                    .putString(build.id() + ".etag", newTag == null ? "" : newTag).apply();
            return release;
        } catch (CheckFailed shown) {
            throw shown;
        } catch (IOException offline) {
            throw new CheckFailed("Couldn't reach GitHub. Check the Pod's internet connection.");
        } catch (Exception malformed) {
            throw new CheckFailed("GitHub's answer could not be read.");
        } finally {
            connection.disconnect();
        }
    }

    /** "16 Nov 2026" in the Pod's locale, or "" when unknown. */
    static String date(String publishedAt) {
        if (publishedAt == null || publishedAt.length() < 10) return "";
        try {
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date parsed = iso.parse(publishedAt);
            return parsed == null ? "" : DateFormat.getDateInstance(DateFormat.MEDIUM).format(parsed);
        } catch (Exception unreadable) {
            return "";
        }
    }

    static Release parse(ShizukuBuildCatalog.Build build, JSONObject json, long now) {
        String tag = json.optString("tag_name");
        String page = json.optString("html_url");
        if (!build.ownsReleasePage(page)) page = build.releasesUrl();
        JSONArray assets = json.optJSONArray("assets");
        int count = assets == null ? 0 : assets.length();
        String[] names = new String[count];
        long[] sizes = new long[count];
        for (int i = 0; i < count; i++) {
            JSONObject asset = assets.optJSONObject(i);
            names[i] = asset == null ? "" : asset.optString("name");
            sizes[i] = asset == null ? 0 : asset.optLong("size");
        }
        int chosen = ShizukuBuildCatalog.chooseAsset(tag, names, sizes);
        String name = "", url = "", digest = "";
        long size = 0, assetId = 0;
        if (chosen >= 0) {
            JSONObject asset = assets.optJSONObject(chosen);
            String candidate = asset.optString("browser_download_url");
            // Only this repository's own release downloads.
            if (build.ownsDownload(candidate)) {
                name = names[chosen];
                url = candidate;
                size = sizes[chosen];
                assetId = asset.optLong("id");
                digest = ShizukuBuildCatalog.digestHex(asset.optString("digest", ""));
            }
        }
        return new Release(build.id(), tag, json.optString("name"), json.optString("published_at"), page,
                json.optString("body_html"), json.optString("body"), name, url, size, assetId, digest, now);
    }

    private static String rateLimited(String resetEpochSeconds) {
        try {
            long reset = Long.parseLong(resetEpochSeconds) * 1000L;
            String time = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(reset));
            return "GitHub's hourly check limit for this network is used up. Try again after " + time + ".";
        } catch (Exception unknown) {
            return "GitHub's hourly check limit for this network is used up. Try again later.";
        }
    }

    /** The same release for another build id (a custom source keeps its release once its fingerprint is saved). */
    static Release forBuild(Release r, String buildId) {
        return new Release(buildId, r.tag(), r.name(), r.publishedAt(), r.pageUrl(), r.notesHtml(), r.notesText(),
                r.assetName(), r.assetUrl(), r.assetSize(), r.assetId(), r.assetDigest(), r.checkedAt());
    }

    private static Release withCheckedAt(Release r, long checkedAt) {
        return new Release(r.buildId(), r.tag(), r.name(), r.publishedAt(), r.pageUrl(), r.notesHtml(), r.notesText(),
                r.assetName(), r.assetUrl(), r.assetSize(), r.assetId(), r.assetDigest(), checkedAt);
    }

    private static JSONObject toJson(Release r) {
        try {
            return new JSONObject().put("tag", r.tag()).put("name", r.name()).put("published", r.publishedAt())
                    .put("page", r.pageUrl()).put("html", r.notesHtml()).put("text", r.notesText())
                    .put("asset", r.assetName()).put("url", r.assetUrl()).put("size", r.assetSize())
                    .put("assetId", r.assetId())
                    .put("digest", r.assetDigest()).put("checked", r.checkedAt());
        } catch (Exception impossible) {
            return new JSONObject();
        }
    }

    private static Release fromJson(ShizukuBuildCatalog.Build build, JSONObject j) {
        String url = j.optString("url");
        if (!build.ownsDownload(url)) url = "";
        String page = j.optString("page");
        if (!build.ownsReleasePage(page)) page = build.releasesUrl();
        return new Release(build.id(), j.optString("tag"), j.optString("name"), j.optString("published"), page,
                j.optString("html"), j.optString("text"), j.optString("asset"), url, j.optLong("size"), j.optLong("assetId"),
                ShizukuBuildCatalog.digestHex("sha256:" + j.optString("digest")), j.optLong("checked"));
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static String readAll(InputStream stream) throws IOException {
        try (InputStream in = stream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > MAX_RESPONSE) throw new CheckFailed("GitHub's answer was too large.");
                out.write(buffer, 0, count);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}
