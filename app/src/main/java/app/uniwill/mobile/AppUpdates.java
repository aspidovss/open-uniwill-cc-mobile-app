package app.uniwill.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import org.json.JSONObject;

final class AppUpdates {
    private static final String REPOSITORY = "aspidovss/open-uniwill-cc-mobile-app";
    private static final String ENABLED = "enabled", LAST_CHECK = "last_check", LATEST_TAG = "latest_tag";
    private static final long DAILY_INTERVAL = TimeUnit.HOURS.toMillis(24);
    private static final Pattern VERSION = Pattern.compile("v?(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})"
            + "(?:\\+[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*)?");
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final SharedPreferences preferences;
    private final String installedVersion;

    AppUpdates(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences("app_updates", Context.MODE_PRIVATE);
        String version = "";
        try {
            version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) { }
        installedVersion = version == null ? "" : version;
    }

    boolean enabled() {
        return preferences.getBoolean(ENABLED, true);
    }

    void setEnabled(boolean enabled) {
        preferences.edit().putBoolean(ENABLED, enabled).apply();
    }

    void addListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    void removeListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }

    String installedVersion() {
        return installedVersion;
    }

    String availableTag() {
        String tag = preferences.getString(LATEST_TAG, "");
        return enabled() && newerThan(tag, installedVersion) ? tag : "";
    }

    String releaseUrl(String tag) {
        return "https://github.com/" + REPOSITORY + "/releases/tag/" + tag;
    }

    void checkIfDue() {
        long now = System.currentTimeMillis();
        if (!enabled() || !due(preferences.getLong(LAST_CHECK, 0), now)) return;
        // Record the attempt before starting the request, including when GitHub is unreachable.
        preferences.edit().putLong(LAST_CHECK, now).apply();
        WORKER.execute(() -> {
            if (!enabled()) return;
            try {
                String latest = fetchLatestTag();
                if (enabled()) preferences.edit().putString(LATEST_TAG, latest).apply();
            } catch (IOException | JSONException ignored) {
                // Keep the last known release until a successful GitHub response replaces it.
            }
        });
    }

    static boolean due(long lastCheck, long now) {
        return lastCheck <= 0 || now < lastCheck || now - lastCheck >= DAILY_INTERVAL;
    }

    static boolean newerThan(String tag, String current) {
        Matcher release = VERSION.matcher(tag);
        Matcher installed = VERSION.matcher(current);
        if (!release.matches() || !installed.matches()) return false;
        for (int i = 1; i <= 3; i++) {
            int comparison = Integer.compare(Integer.parseInt(release.group(i)), Integer.parseInt(installed.group(i)));
            if (comparison != 0) return comparison > 0;
        }
        return false;
    }

    static String fetchLatestTag() throws IOException, JSONException {
        URL url = new URL("https://api.github.com/repos/" + REPOSITORY + "/releases/latest");
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(6000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
        connection.setRequestProperty("User-Agent", "Open-Uniwill-CC-Mobile");
        try {
            int status = connection.getResponseCode();
            if (status == 404) return "";
            if (status != 200) throw new IOException("GitHub release request returned HTTP " + status);
            StringBuilder body = new StringBuilder();
            try (Reader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                char[] buffer = new char[4096];
                int length;
                while ((length = reader.read(buffer)) != -1) {
                    if (body.length() + length > 1024 * 1024) throw new IOException("GitHub release response is too large");
                    body.append(buffer, 0, length);
                }
            }
            JSONObject release = new JSONObject(body.toString());
            return release.optBoolean("draft") || release.optBoolean("prerelease") ? "" : release.getString("tag_name");
        } finally {
            connection.disconnect();
        }
    }
}
