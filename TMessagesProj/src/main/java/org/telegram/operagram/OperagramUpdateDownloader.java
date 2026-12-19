package org.telegram.operagram;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Downloads the APK of a newer OperaGram release inside the app and hands it to
 * the system package installer, so an offered update never has to go through a
 * browser.
 *
 * The release itself is still discovered by {@link OperagramUpdater}. This class
 * only remembers what was offered, what the person accepted, how far the
 * download got and where the finished APK lives. Everything needed to resume
 * after a restart (offered release, accepted release, state, file path and size)
 * is kept in SharedPreferences and re-validated against the disk when loaded.
 *
 * State is guarded by {@link #LOCK}. Listener callbacks always arrive on the UI
 * thread. A download attempt carries a generation number: cancelling, or
 * accepting another release, bumps the number so a still-running older attempt
 * can no longer publish its result or delete a newer attempt's file.
 */
public final class OperagramUpdateDownloader {

    public static final int STATE_IDLE = 0;
    public static final int STATE_DOWNLOADING = 1;
    public static final int STATE_DOWNLOADED = 2;

    public interface Listener {
        /** Runs on the UI thread whenever state, progress or the last error changed. */
        void onUpdateDownloadStateChanged();
    }

    private static final String PREFS = "operagram_update_download";
    private static final String KEY_OFFERED_BUILD = "offered_build";
    private static final String KEY_OFFERED_VERSION = "offered_version";
    private static final String KEY_OFFERED_URL = "offered_url";
    private static final String KEY_ACCEPTED_BUILD = "accepted_build";
    private static final String KEY_STATE = "state";
    private static final String KEY_PATH = "path";
    private static final String KEY_SIZE = "size";

    private static final String APK_MIME = "application/vnd.android.package-archive";
    private static final String UPDATES_DIR = "updates";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final long PROGRESS_REPORT_INTERVAL_MS = 100;

    private static final Object LOCK = new Object();
    private static final ArrayList<Listener> listeners = new ArrayList<>();

    private static boolean loaded;
    private static int state = STATE_IDLE;
    private static int offeredBuild;
    private static String offeredVersion = "";
    private static String offeredUrl = "";
    private static int acceptedBuild;
    private static String downloadedPath;
    private static long downloadedSize;

    private static float progress;
    private static int generation;
    private static HttpURLConnection activeConnection;
    private static String lastError;
    private static boolean awaitingInstallPermission;

    private OperagramUpdateDownloader() {
    }

    public static void addListener(Listener listener) {
        if (listener == null) return;
        synchronized (LOCK) {
            if (!listeners.contains(listener)) {
                listeners.add(listener);
            }
        }
    }

    public static void removeListener(Listener listener) {
        if (listener == null) return;
        synchronized (LOCK) {
            listeners.remove(listener);
        }
    }

    /**
     * Records the release the update dialog is showing for. Called for every
     * offer, whether or not the person accepts it, so a later restart still
     * knows which version the accepted download belongs to.
     */
    public static void rememberOffer(int build, String version, String url) {
        synchronized (LOCK) {
            ensureLoadedLocked();
            rememberOfferLocked(build, version, url);
        }
    }

    private static void rememberOfferLocked(int build, String version, String url) {
        if (build == 0 || build <= BuildVars.OPERAGRAM_BUILD || !isApkUrl(url)) {
            return;
        }
        final SharedPreferences prefs = prefs();
        final String cleanVersion = version == null ? "" : version;
        if (build != offeredBuild) {
            if (acceptedBuild != 0) {
                // the accepted download belongs to an older release: drop its file and stop its attempt
                clearAcceptedLocked(prefs, true);
                cancelActiveDownloadLocked(prefs);
            }
            offeredBuild = build;
            offeredVersion = cleanVersion;
            offeredUrl = url;
            prefs.edit()
                    .putInt(KEY_OFFERED_BUILD, offeredBuild)
                    .putString(KEY_OFFERED_VERSION, offeredVersion)
                    .putString(KEY_OFFERED_URL, offeredUrl)
                    .apply();
        } else if (!cleanVersion.equals(offeredVersion) || !url.equals(offeredUrl)) {
            offeredVersion = cleanVersion;
            offeredUrl = url;
            prefs.edit()
                    .putString(KEY_OFFERED_VERSION, offeredVersion)
                    .putString(KEY_OFFERED_URL, offeredUrl)
                    .apply();
        }
    }

    /** The person tapped "Download now": remember the offer, accept it and start downloading. */
    public static void startUpdate(TLRPC.TL_help_appUpdate update) {
        if (update == null) return;
        boolean started = false;
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (update.id == 0 || update.id <= BuildVars.OPERAGRAM_BUILD || !isApkUrl(update.url)) {
                return;
            }
            rememberOfferLocked(update.id, update.version, update.url);
            if (state == STATE_DOWNLOADING) {
                return;
            }
            if (state == STATE_DOWNLOADED && acceptedBuild == offeredBuild && hasValidDownloadLocked()) {
                return;
            }
            startAcceptedLocked();
            started = true;
        }
        if (started) {
            notifyListeners();
        }
    }

    /**
     * Starts downloading the accepted release again, e.g. after a cancel or a
     * restart cleared the partial file. Does nothing when a download is running
     * or the finished APK is still in place.
     */
    public static void startAccepted() {
        boolean started = false;
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (!isAcceptedLocked()) {
                return;
            }
            if (state == STATE_DOWNLOADING || hasValidDownloadLocked()) {
                return;
            }
            startAcceptedLocked();
            started = true;
        }
        if (started) {
            notifyListeners();
        }
    }

    private static boolean isAcceptedLocked() {
        return acceptedBuild > 0
                && acceptedBuild == offeredBuild
                && acceptedBuild > BuildVars.OPERAGRAM_BUILD
                && isApkUrl(offeredUrl);
    }

    private static void startAcceptedLocked() {
        final SharedPreferences prefs = prefs();
        final int attempt = ++generation;
        final String url = offeredUrl;
        final String version = offeredVersion;
        acceptedBuild = offeredBuild;
        state = STATE_DOWNLOADING;
        progress = 0f;
        lastError = null;
        if (downloadedPath != null) {
            new File(downloadedPath).delete();
        }
        downloadedPath = null;
        downloadedSize = 0;
        deletePartialFilesLocked();
        prefs.edit()
                .putInt(KEY_ACCEPTED_BUILD, acceptedBuild)
                .putInt(KEY_STATE, state)
                .remove(KEY_PATH)
                .remove(KEY_SIZE)
                .apply();
        Utilities.globalQueue.postRunnable(() -> download(url, version, attempt));
    }

    /** The person tapped the cancel button on the progress bar. */
    public static void cancel() {
        boolean changed = false;
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (state == STATE_DOWNLOADING) {
                cancelActiveDownloadLocked(prefs());
                changed = true;
            }
        }
        if (changed) {
            notifyListeners();
        }
    }

    /**
     * Makes sure the download is running and then opens the package installer.
     * If the file is missing (cancel, restart, storage cleared) a fresh download
     * is started instead of doing nothing. On Android 8+ without the "install
     * unknown apps" permission the matching settings screen is opened; the
     * install is retried from {@link #onActivityResumed(Activity)}.
     */
    public static void install(Activity activity) {
        if (activity == null) return;
        final File file;
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (!isAcceptedLocked()) {
                return;
            }
            if (state == STATE_DOWNLOADED && hasValidDownloadLocked()) {
                file = new File(downloadedPath);
            } else {
                file = null;
            }
        }
        if (file == null) {
            startAccepted();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !ApplicationLoader.applicationContext.getPackageManager().canRequestPackageInstalls()) {
            synchronized (LOCK) {
                awaitingInstallPermission = true;
            }
            try {
                activity.startActivity(new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ApplicationLoader.applicationContext.getPackageName())));
            } catch (Exception e) {
                synchronized (LOCK) {
                    awaitingInstallPermission = false;
                }
                FileLog.e(e);
            }
            return;
        }
        openInstaller(activity, file);
    }

    /** Called from the activity's onResume: finishes an install that waited for the settings toggle. */
    public static void onActivityResumed(Activity activity) {
        if (activity == null) return;
        final boolean retry;
        synchronized (LOCK) {
            retry = awaitingInstallPermission;
        }
        if (!retry) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !ApplicationLoader.applicationContext.getPackageManager().canRequestPackageInstalls()) {
            return;
        }
        synchronized (LOCK) {
            awaitingInstallPermission = false;
        }
        install(activity);
    }

    private static void openInstaller(Activity activity, File file) {
        try {
            final Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            final Uri uri;
            if (Build.VERSION.SDK_INT >= 24) {
                uri = FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file);
            } else {
                uri = Uri.fromFile(file);
            }
            intent.setDataAndType(uri, APK_MIME);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            final List<ResolveInfo> targets = activity.getPackageManager()
                    .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
            for (int i = 0; i < targets.size(); i++) {
                activity.grantUriPermission(targets.get(i).activityInfo.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            activity.startActivity(intent);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** True once the person accepted an offer that is newer than the running build and has an APK to download. */
    public static boolean hasAcceptedUpdate() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            return isAcceptedLocked();
        }
    }

    public static int getState() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            return state;
        }
    }

    /** 0..1 while downloading, 1 once the APK is complete. */
    public static float getProgress() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            return progress;
        }
    }

    public static int getPercent() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            return (int) (progress * 100);
        }
    }

    /** Version of the accepted (and offered) release, e.g. "O8". */
    public static String getOfferedVersion() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            return offeredVersion;
        }
    }

    /** The file of the finished download when it is still complete on disk, else null. */
    public static File getDownloadedFile() {
        synchronized (LOCK) {
            ensureLoadedLocked();
            return hasValidDownloadLocked() ? new File(downloadedPath) : null;
        }
    }

    /** Returns the failure of the last attempt once and clears it; null when nothing failed. */
    public static String takeLastError() {
        synchronized (LOCK) {
            final String error = lastError;
            lastError = null;
            return error;
        }
    }

    public static boolean isApkUrl(String url) {
        if (url == null || !url.startsWith("https://")) {
            return false;
        }
        String path = url;
        final int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        final int fragment = path.indexOf('#');
        if (fragment >= 0) path = path.substring(0, fragment);
        return path.toLowerCase(Locale.US).endsWith(".apk");
    }

    private static void cancelActiveDownloadLocked(SharedPreferences prefs) {
        generation++;
        final HttpURLConnection connection = activeConnection;
        activeConnection = null;
        if (connection != null) {
            try {
                connection.disconnect();
            } catch (Exception ignore) {
            }
        }
        state = STATE_IDLE;
        progress = 0f;
        lastError = null;
        downloadedPath = null;
        downloadedSize = 0;
        deletePartialFilesLocked();
        prefs.edit()
                .putInt(KEY_STATE, state)
                .remove(KEY_PATH)
                .remove(KEY_SIZE)
                .apply();
    }

    private static void clearAcceptedLocked(SharedPreferences prefs, boolean deleteFile) {
        acceptedBuild = 0;
        state = STATE_IDLE;
        progress = 0f;
        if (deleteFile) {
            if (downloadedPath != null) {
                new File(downloadedPath).delete();
            }
            deletePartialFilesLocked();
            downloadedPath = null;
            downloadedSize = 0;
        }
        prefs.edit()
                .remove(KEY_ACCEPTED_BUILD)
                .remove(KEY_STATE)
                .remove(KEY_PATH)
                .remove(KEY_SIZE)
                .apply();
    }

    private static boolean hasValidDownloadLocked() {
        if (state != STATE_DOWNLOADED || downloadedPath == null) {
            return false;
        }
        final File file = new File(downloadedPath);
        if (!file.isFile()) {
            return false;
        }
        final long length = file.length();
        return length > 0 && (downloadedSize <= 0 || length == downloadedSize);
    }

    private static void ensureLoadedLocked() {
        if (loaded) {
            return;
        }
        final Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return;
        }
        loaded = true;
        final SharedPreferences prefs = prefs(context);
        offeredBuild = prefs.getInt(KEY_OFFERED_BUILD, 0);
        offeredVersion = prefs.getString(KEY_OFFERED_VERSION, "");
        offeredUrl = prefs.getString(KEY_OFFERED_URL, "");
        acceptedBuild = prefs.getInt(KEY_ACCEPTED_BUILD, 0);
        state = prefs.getInt(KEY_STATE, STATE_IDLE);
        downloadedPath = prefs.getString(KEY_PATH, null);
        downloadedSize = prefs.getLong(KEY_SIZE, 0);

        if (acceptedBuild != 0 && acceptedBuild != offeredBuild) {
            // an acceptance is only meaningful for the release that was offered with it
            acceptedBuild = 0;
            prefs.edit().remove(KEY_ACCEPTED_BUILD).apply();
        }
        if (acceptedBuild != 0 && (acceptedBuild <= BuildVars.OPERAGRAM_BUILD || !isApkUrl(offeredUrl))) {
            // the running build already contains the accepted release, or there is no APK to fetch
            clearAcceptedLocked(prefs, true);
        }
        if (state == STATE_DOWNLOADING) {
            // a download does not survive the process that ran it
            state = STATE_IDLE;
            progress = 0f;
            deletePartialFilesLocked();
            prefs.edit().putInt(KEY_STATE, state).apply();
        }
        if (state == STATE_DOWNLOADED && (acceptedBuild == 0 || !hasValidDownloadLocked())) {
            // file deleted by the system, truncated, or left over from an unaccepted release
            if (downloadedPath != null) {
                new File(downloadedPath).delete();
            }
            state = STATE_IDLE;
            progress = 0f;
            downloadedPath = null;
            downloadedSize = 0;
            prefs.edit()
                    .putInt(KEY_STATE, state)
                    .remove(KEY_PATH)
                    .remove(KEY_SIZE)
                    .apply();
        }
        if (state == STATE_DOWNLOADED) {
            progress = 1f;
        }
    }

    private static void download(String url, String version, int attempt) {
        final Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return;
        }
        final File dir = updatesDir();
        final File target = new File(dir, "OperaGram-" + sanitizeVersion(version) + ".apk");
        final File temp = new File(dir, target.getName() + "." + attempt + ".part");
        HttpURLConnection connection = null;
        boolean published = false;
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("cannot create " + dir);
            }
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/octet-stream");
            // keep Content-Length meaningful: no transparent decompression in the way of the size check
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "OperaGram-Android/" + BuildVars.operagramBuildLabel(BuildVars.OPERAGRAM_BUILD));
            synchronized (LOCK) {
                if (attempt != generation) {
                    return;
                }
                activeConnection = connection;
            }
            final int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("server answered " + code);
            }
            final long expected = parseContentLength(connection.getHeaderField("Content-Length"));
            long written = 0;
            long lastReport = 0;
            final byte[] buffer = new byte[64 * 1024];
            try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(temp)) {
                int read;
                while ((read = in.read(buffer)) > 0) {
                    if (attempt != generation) {
                        return;
                    }
                    out.write(buffer, 0, read);
                    written += read;
                    final long now = SystemClock.elapsedRealtime();
                    if (now - lastReport >= PROGRESS_REPORT_INTERVAL_MS) {
                        lastReport = now;
                        reportProgress(attempt, written, expected);
                    }
                }
                out.flush();
            }
            if (attempt != generation) {
                return;
            }
            if (written <= 0) {
                throw new IOException("empty response");
            }
            if (expected > 0 && written != expected) {
                throw new IOException("incomplete download " + written + "/" + expected);
            }
            if (target.exists() && !target.delete()) {
                throw new IOException("cannot replace " + target);
            }
            if (!temp.renameTo(target)) {
                throw new IOException("cannot move the download into place");
            }
            synchronized (LOCK) {
                if (attempt != generation) {
                    target.delete();
                    return;
                }
                activeConnection = null;
                state = STATE_DOWNLOADED;
                progress = 1f;
                downloadedPath = target.getAbsolutePath();
                downloadedSize = written;
                lastError = null;
                prefs(context).edit()
                        .putInt(KEY_STATE, state)
                        .putString(KEY_PATH, downloadedPath)
                        .putLong(KEY_SIZE, downloadedSize)
                        .apply();
            }
            published = true;
            notifyListeners();
        } catch (Exception e) {
            boolean current = false;
            synchronized (LOCK) {
                if (attempt == generation) {
                    current = true;
                    activeConnection = null;
                    state = STATE_IDLE;
                    progress = 0f;
                    lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    prefs(context).edit()
                            .putInt(KEY_STATE, state)
                            .remove(KEY_PATH)
                            .remove(KEY_SIZE)
                            .apply();
                }
            }
            if (current) {
                FileLog.e("OperaGram update download failed", e);
                notifyListeners();
            }
        } finally {
            if (connection != null) {
                try {
                    connection.disconnect();
                } catch (Exception ignore) {
                }
            }
            synchronized (LOCK) {
                if (activeConnection == connection) {
                    activeConnection = null;
                }
                if (!published && attempt == generation) {
                    // no-op on a finished file; removes the partial file of this attempt only
                    temp.delete();
                }
            }
        }
    }

    private static void reportProgress(int attempt, long written, long expected) {
        synchronized (LOCK) {
            if (attempt != generation) {
                return;
            }
            progress = expected > 0 ? Math.min(0.999f, written / (float) expected) : 0f;
        }
        notifyListeners();
    }

    private static long parseContentLength(String header) {
        if (header == null) {
            return -1;
        }
        try {
            final long value = Long.parseLong(header.trim());
            return value > 0 ? value : -1;
        } catch (Exception ignore) {
            return -1;
        }
    }

    private static File updatesDir() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), UPDATES_DIR);
    }

    private static void deletePartialFilesLocked() {
        final Context context = ApplicationLoader.applicationContext;
        if (context == null) {
            return;
        }
        final File[] files = updatesDir().listFiles();
        if (files == null) {
            return;
        }
        for (int i = 0; i < files.length; i++) {
            if (files[i].getName().endsWith(".part")) {
                files[i].delete();
            }
        }
    }

    private static String sanitizeVersion(String version) {
        if (version == null || version.isEmpty()) {
            return "update";
        }
        return version.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static SharedPreferences prefs() {
        return prefs(ApplicationLoader.applicationContext);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void notifyListeners() {
        final Listener[] copy;
        synchronized (LOCK) {
            if (listeners.isEmpty()) {
                return;
            }
            copy = listeners.toArray(new Listener[0]);
        }
        AndroidUtilities.runOnUIThread(() -> {
            for (int i = 0; i < copy.length; i++) {
                try {
                    copy[i].onUpdateDownloadStateChanged();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        });
    }
}
