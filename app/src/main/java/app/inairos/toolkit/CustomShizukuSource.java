package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One optional, device-local repository with an independently supplied signing fingerprint. */
final class CustomShizukuSource {
    private static final Pattern GITHUB = Pattern.compile("(?i:https://github\\.com)/"
            + "([A-Za-z0-9][A-Za-z0-9-]{0,38})/([A-Za-z0-9_.-]{1,100})(?:/releases)?/?");
    private static final Pattern FINGERPRINT = Pattern.compile("(?i)(?:[0-9a-f]{64}|[0-9a-f]{2}(?::[0-9a-f]{2}){31})");

    private CustomShizukuSource() {}

    static ShizukuBuildCatalog.Build parse(String address, String fingerprint) {
        Matcher match = GITHUB.matcher(address.trim());
        if (!match.matches()) throw new IllegalArgumentException("Enter a public GitHub repository or its Releases page.");
        String owner = match.group(1).toLowerCase(Locale.ROOT);
        String repo = match.group(2).toLowerCase(Locale.ROOT);
        if (repo.equals(".") || repo.equals(".."))
            throw new IllegalArgumentException("Enter a public GitHub repository or its Releases page.");
        String signer = fingerprint.trim();
        if (!signer.isEmpty() && !FINGERPRINT.matcher(signer).matches())
            throw new IllegalArgumentException("Enter the SHA-256 signing certificate fingerprint, or leave it blank.");
        signer = signer.replace(":", "").toLowerCase(Locale.ROOT);
        String name = owner + "/" + repo;
        String identity = ShizukuSigners.sha256((name + "\n" + signer).getBytes(StandardCharsets.UTF_8));
        return new ShizukuBuildCatalog.Build("custom-" + identity, name, owner, repo, signer);
    }

    static ShizukuBuildCatalog.Build load(Context context) {
        SharedPreferences store = prefs(context);
        String address = store.getString("repository", "");
        if (address.isEmpty()) return null;
        try {
            return parse(address, store.getString("signer", ""));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    static void save(Context context, ShizukuBuildCatalog.Build build) {
        SharedPreferences.Editor editor = prefs(context).edit();
        if (build == null) editor.clear().apply();
        else editor.putString("repository", build.pageUrl()).putString("signer", build.signerSha256()).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("shizuku_custom_source", Context.MODE_PRIVATE);
    }
}
