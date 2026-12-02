package com.techgenius.tvoslauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Read-only upstream release checks. No APK URL or installer is used by this class. */
final class UpstreamUpdates {
    private static final String API = "https://api.github.com/repos/techgenius1/tvOS-Launcher/releases/latest";
    private static final String RELEASE_PAGE = "https://github.com/techgenius1/tvOS-Launcher/releases/latest";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean CHECKING = new AtomicBoolean();
    private static final java.util.List<Result> WAITERS = new java.util.ArrayList<>();

    interface Result { void complete(boolean success); }
    private UpstreamUpdates() { }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("upstream_updates", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) { return prefs(context).getBoolean("enabled", true); }
    static void setEnabled(Context context, boolean enabled) { prefs(context).edit().putBoolean("enabled", enabled).apply(); }
    static boolean isChecking() { return CHECKING.get(); }
    static String latest(Context context) { return prefs(context).getString("latest", ""); }
    static boolean failed(Context context) { return prefs(context).getBoolean("failed", false); }

    /** Shows cached results immediately and checks daily (hourly retry after a network error). */
    static void automatic(Activity activity) {
        if (!enabled(activity)) return;
        notifyIfNeeded(activity);
        checkIfDue(activity, null);
    }

    static void checkIfDue(Context context, Result result) {
        if (isChecking()) {
            if (result != null) WAITERS.add(result);
            return;
        }
        SharedPreferences sp = prefs(context);
        if (UpstreamVersion.shouldCheck(System.currentTimeMillis(), sp.getLong("last_attempt", 0), failed(context))) {
            check(context, result);
        } else if (result != null) {
            result.complete(!failed(context));
        }
    }

    /** Persists only upstream metadata in its own preferences, never the fork's update cache. */
    private static void check(Context context, Result result) {
        if (!CHECKING.compareAndSet(false, true)) {
            if (result != null) WAITERS.add(result);
            return;
        }
        if (result != null) WAITERS.add(result);
        Context app = context.getApplicationContext();
        prefs(app).edit().putLong("last_attempt", System.currentTimeMillis()).apply();
        new Thread(() -> {
            HttpURLConnection connection = null;
            boolean success = false;
            try {
                connection = (HttpURLConnection) new URL(API).openConnection();
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("Accept", "application/vnd.github+json");
                connection.setRequestProperty("User-Agent", "tvOS-Launcher-Demens-Upstream");
                if (connection.getResponseCode() != 200) throw new java.io.IOException("Release check failed");
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        body.append(line).append('\n');
                        if (body.length() > 1_000_000) throw new java.io.IOException("Release response too large");
                    }
                }
                JSONObject release = new JSONObject(body.toString());
                String version = UpstreamVersion.clean(release.optString("tag_name", ""));
                if (version.isEmpty() || release.optBoolean("draft") || release.optBoolean("prerelease")) {
                    throw new java.io.IOException("Invalid stable release");
                }
                prefs(app).edit().putString("latest", version).putBoolean("failed", false)
                        .putLong("last_success", System.currentTimeMillis()).apply();
                success = true;
            } catch (Exception ignored) {
                // Keep the last known release on failure; never report stale data as fresh.
                prefs(app).edit().putBoolean("failed", true).apply();
            } finally {
                if (connection != null) connection.disconnect();
                final boolean ok = success;
                MAIN.post(() -> {
                    CHECKING.set(false);
                    java.util.List<Result> callbacks = new java.util.ArrayList<>(WAITERS);
                    WAITERS.clear();
                    for (Result callback : callbacks) callback.complete(ok);
                    MainActivity home = MainActivity.activeInstance;
                    if (ok && home != null && home.resumed) notifyIfNeeded(home);
                });
            }
        }, "upstream-release-check").start();
    }

    /** Called on Home resume so a result received in the background is not lost. */
    static void notifyIfNeeded(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed() || !activity.hasWindowFocus() || !enabled(activity)) return;
        SharedPreferences sp = prefs(activity);
        String version = latest(activity);
        if (!UpstreamVersion.shouldNotify(version, sp.getString("notified", ""))) return;
        Toast.makeText(activity, I18n.resourceString(activity, R.string.upstream_notification, version), Toast.LENGTH_LONG).show();
        sp.edit().putString("notified", version).apply();
    }

    static String summary(Context context) {
        if (isChecking()) return I18n.resourceString(context, R.string.text_checking);
        if (failed(context)) return I18n.resourceString(context, R.string.upstream_check_failed);
        String version = latest(context);
        if (version.isEmpty()) return I18n.resourceString(context, R.string.text_check_now);
        return I18n.resourceString(context, UpstreamVersion.isNewer(UpstreamVersion.BASE_VERSION, version)
                ? R.string.upstream_pending_version : R.string.upstream_current_version, version);
    }

    static void manual(Activity activity, Runnable refresh) {
        if (isChecking()) return;
        WeakReference<Activity> owner = new WeakReference<>(activity);
        check(activity, success -> {
            Activity live = owner.get();
            if (live == null || live.isFinishing() || live.isDestroyed()) return;
            if (refresh != null) refresh.run();
            if (!live.hasWindowFocus()) return;
            if (!success) {
                Toast.makeText(live, I18n.resourceString(live, R.string.upstream_check_failed), Toast.LENGTH_LONG).show();
                return;
            }
            String version = latest(live);
            boolean pending = UpstreamVersion.isNewer(UpstreamVersion.BASE_VERSION, version);
            new AlertDialog.Builder(live, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(I18n.resourceString(live, pending ? R.string.upstream_available_title : R.string.upstream_current_title))
                    .setMessage(I18n.resourceString(live, pending ? R.string.upstream_pending_detail : R.string.upstream_current_detail,
                            version, UpstreamVersion.BASE_VERSION))
                    .setPositiveButton(I18n.resourceString(live, R.string.upstream_release_notes), (dialog, which) -> {
                        try { live.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASE_PAGE))); }
                        catch (RuntimeException e) {
                            Toast.makeText(live, I18n.resourceString(live, R.string.upstream_no_browser), Toast.LENGTH_LONG).show();
                        }
                    })
                    .setNegativeButton(I18n.resourceString(live, R.string.text_ok), null).show();
            if (pending) prefs(live).edit().putString("notified", version).apply();
        });
        if (refresh != null) refresh.run();
    }
}
