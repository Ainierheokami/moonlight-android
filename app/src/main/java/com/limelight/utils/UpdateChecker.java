package com.limelight.utils;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.preference.PreferenceManager;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import com.limelight.utils.AppToast;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;
import com.limelight.R;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class UpdateChecker {
    public static final String AUTO_CHECK_PREF = "checkbox_auto_update_check";

    private static final String CHANNEL_PREF = "list_update_channel";
    private static final String CHANNEL_PRERELEASE = "prerelease";
    private static final String LAST_CHECK_PREF = "update_last_successful_check_ms";
    // The release workflow keeps the newest stable build under this moving tag.
    private static final String LATEST_TAG = "latest";
    private static final String RELEASES_API_URL =
            "https://api.github.com/repos/Ainierheokami/moonlight-android/releases";
    private static final String STABLE_API_URL = RELEASES_API_URL + "/tags/" + LATEST_TAG;
    private static final String ALL_API_URL = RELEASES_API_URL + "?per_page=30";
    private static final String RELEASES_PAGE_URL =
            "https://github.com/Ainierheokami/moonlight-android/releases";
    private static final long AUTO_CHECK_INTERVAL_MS = TimeUnit.DAYS.toMillis(1);
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d+");
    private static final Pattern COMMIT_PATTERN = Pattern.compile(
            "\\bcommit\\s+([0-9a-f]{7,40})\\b", Pattern.CASE_INSENSITIVE);
    // Written by the release workflow; preferred over the free-text pattern above because the
    // notes may legitimately contain commit subjects that mention "commit <hex>".
    private static final Pattern BUILD_COMMIT_MARKER = Pattern.compile(
            "<!--\\s*build-commit:\\s*([0-9a-f]{7,40})\\s*-->", Pattern.CASE_INSENSITIVE);
    private static final Pattern APK_NAME_PATTERN = Pattern.compile(
            "^Moonlight-(.+)-(debug|release)\\.apk$", Pattern.CASE_INSENSITIVE);
    private static final AtomicBoolean CHECK_IN_PROGRESS = new AtomicBoolean(false);
    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build();

    private UpdateChecker() {
    }

    public static void checkForUpdates(Activity activity, boolean userInitiated) {
        fetchLatestRelease(activity, userInitiated, false);
    }

    /** Shows the latest release notes, even when this build is already up to date. */
    public static void showChangelog(Activity activity) {
        fetchLatestRelease(activity, true, true);
    }

    /** Opens the list of all releases, stable and pre-release, in the browser. */
    public static void openReleasesPage(Activity activity) {
        openUrl(activity, RELEASES_PAGE_URL);
    }

    private static void fetchLatestRelease(Activity activity, boolean userInitiated,
                                           boolean changelogRequested) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        final boolean includePrereleases = CHANNEL_PRERELEASE.equals(prefs.getString(CHANNEL_PREF, null));
        // Per channel, so the automatic check runs again soon after switching
        final String lastCheckPref = includePrereleases
                ? LAST_CHECK_PREF + "_" + CHANNEL_PRERELEASE : LAST_CHECK_PREF;
        if (!userInitiated) {
            if (!prefs.getBoolean(AUTO_CHECK_PREF, true)) {
                return;
            }

            long lastCheck = prefs.getLong(lastCheckPref, 0);
            if (System.currentTimeMillis() - lastCheck < AUTO_CHECK_INTERVAL_MS) {
                return;
            }
        }

        if (!CHECK_IN_PROGRESS.compareAndSet(false, true)) {
            if (userInitiated) {
                AppToast.makeText(activity, R.string.update_check_in_progress, AppToast.LENGTH_SHORT).show();
            }
            return;
        }

        if (userInitiated) {
            AppToast.makeText(activity, R.string.update_check_in_progress, AppToast.LENGTH_SHORT).show();
        }

        requestReleases(activity, prefs, userInitiated, changelogRequested, includePrereleases,
                lastCheckPref, "");
    }

    /** Asks GitHub, or with {@code mirror} the chosen accelerator, which is only asked when GitHub fails. */
    private static void requestReleases(Activity activity, SharedPreferences prefs, boolean userInitiated,
                                        boolean changelogRequested, boolean includePrereleases,
                                        String lastCheckPref, String mirror) {
        final Runnable onError = () -> {
            String fallback = UpdateMirror.prefix(prefs);
            if (mirror.isEmpty() && !fallback.isEmpty()) {
                requestReleases(activity, prefs, userInitiated, changelogRequested, includePrereleases,
                        lastCheckPref, fallback);
            }
            else {
                finishWithError(activity, userInitiated);
            }
        };
        Request request = new Request.Builder()
                .url(mirror + (includePrereleases ? ALL_API_URL : STABLE_API_URL))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Moonlight-Android-Update-Checker")
                .build();

        HTTP_CLIENT.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                LimeLog.warning("Update check failed: " + e.getMessage());
                onError.run();
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response closeableResponse = response) {
                    if (!response.isSuccessful() || response.body() == null) {
                        LimeLog.warning("Update check returned HTTP " + response.code());
                        onError.run();
                        return;
                    }

                    String body = response.body().string();
                    ReleaseInfo parsedRelease = includePrereleases
                            ? parseNewestRelease(body, BuildConfig.DEBUG)
                            : parseRelease(body, BuildConfig.DEBUG);
                    if (!mirror.isEmpty()) {
                        parsedRelease = fromMirror(parsedRelease);
                    }
                    final ReleaseInfo release;
                    if (BuildConfig.ROOT_BUILD) {
                        // The repository's release workflow currently publishes NonRoot APKs only.
                        release = new ReleaseInfo(parsedRelease.versionName, parsedRelease.releasePageUrl,
                                null, null, parsedRelease.commitId, parsedRelease.releaseBody,
                                parsedRelease.prerelease, null);
                    }
                    else {
                        release = parsedRelease;
                    }
                    prefs.edit().putLong(lastCheckPref, System.currentTimeMillis()).apply();
                    CHECK_IN_PROGRESS.set(false);
                    activity.runOnUiThread(() -> {
                        if (!isActivityUsable(activity)) {
                            return;
                        }

                        if (isNewerRelease(BuildConfig.VERSION_NAME, BuildConfig.BUILD_COMMIT, release)) {
                            showUpdateDialog(activity, release);
                        }
                        else if (changelogRequested) {
                            showReleaseNotesDialog(activity, release, false);
                        }
                        else if (userInitiated) {
                            OverlayDialog.show(
                                    activity,
                                    activity.getString(R.string.update_no_update_title),
                                    activity.getString(R.string.update_no_update_message,
                                            BuildConfig.VERSION_NAME),
                                    null,
                                    null,
                                    activity.getString(R.string.update_view_release),
                                    () -> openReleasesPage(activity),
                                    activity.getString(android.R.string.ok),
                                    null,
                                    true);
                        }
                    });
                }
                catch (IOException | JSONException | IllegalArgumentException e) {
                    LimeLog.warning("Unable to parse update response: " + e.getMessage());
                    onError.run();
                }
            }
        });
    }

    private static void finishWithError(Activity activity, boolean userInitiated) {
        CHECK_IN_PROGRESS.set(false);
        if (!userInitiated) {
            return;
        }

        activity.runOnUiThread(() -> {
            if (isActivityUsable(activity)) {
                OverlayDialog.show(
                        activity,
                        activity.getString(R.string.update_check_failed_title),
                        activity.getString(R.string.update_check_failed_message),
                        null,
                        null,
                        activity.getString(R.string.update_view_release),
                        () -> openReleasesPage(activity),
                        activity.getString(android.R.string.ok),
                        null,
                        true);
            }
        });
    }

    private static void showUpdateDialog(Activity activity, ReleaseInfo release) {
        if (ReleaseNotes.select(release.releaseBody, currentLanguage(), currentCountry()) != null) {
            showReleaseNotesDialog(activity, release, true);
            return;
        }
        OverlayDialog.show(
                activity,
                activity.getString(R.string.update_available_title),
                activity.getString(R.string.update_available_message,
                        BuildConfig.VERSION_NAME, displayVersion(activity, release))
                        + "\n"
                        + activity.getString(R.string.update_available_commit_message,
                        shortCommit(BuildConfig.BUILD_COMMIT), shortCommit(release.commitId)),
                activity.getString(R.string.update_later),
                null,
                activity.getString(R.string.update_view_release),
                () -> openUrl(activity, release.releasePageUrl),
                release.apkDownloadUrl == null
                        ? null : activity.getString(R.string.update_download),
                release.apkDownloadUrl == null
                        ? null : () -> downloadApk(activity, release),
                true);
    }

    private static String displayVersion(Activity activity, ReleaseInfo release) {
        return release.prerelease
                ? activity.getString(R.string.update_prerelease_version, release.versionName)
                : release.versionName;
    }

    private static String currentLanguage() {
        return Locale.getDefault().getLanguage();
    }

    private static String currentCountry() {
        return Locale.getDefault().getCountry();
    }

    /**
     * Release notes in a scrollable dialog. With {@code updateAvailable} it offers the download;
     * otherwise it is a plain "what's new" view of the latest release.
     */
    private static void showReleaseNotesDialog(Activity activity, ReleaseInfo release,
                                               boolean updateAvailable) {
        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_release_notes, null, false);
        ((TextView) content.findViewById(R.id.dialogTitleText)).setText(updateAvailable
                ? R.string.update_available_title : R.string.update_changelog_title);

        String subtitle = updateAvailable
                ? activity.getString(R.string.update_available_message,
                        BuildConfig.VERSION_NAME, displayVersion(activity, release))
                : activity.getString(R.string.update_changelog_current_message,
                        BuildConfig.VERSION_NAME, displayVersion(activity, release));
        ((TextView) content.findViewById(R.id.dialogSubtitleText)).setText(subtitle);

        String notes = ReleaseNotes.select(release.releaseBody, currentLanguage(), currentCountry());
        ((TextView) content.findViewById(R.id.dialogNotesText)).setText(
                notes != null ? notes : activity.getString(R.string.update_notes_unavailable));
        ((MaxHeightScrollView) content.findViewById(R.id.dialogNotesScroll)).setMaxHeightPx(
                (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.5f));

        final OverlayContainer.DialogHandle[] handle = new OverlayContainer.DialogHandle[1];
        bindDialogButton(content.findViewById(R.id.dialogHelpButton),
                activity.getString(updateAvailable ? R.string.update_later : android.R.string.ok),
                null, handle);
        bindDialogButton(content.findViewById(R.id.dialogNeutralButton),
                activity.getString(R.string.update_view_release),
                () -> openUrl(activity, release.releasePageUrl), handle);
        bindDialogButton(content.findViewById(R.id.dialogOkButton),
                updateAvailable && release.apkDownloadUrl != null
                        ? activity.getString(R.string.update_download) : null,
                () -> downloadApk(activity, release), handle);

        handle[0] = OverlayDialog.showCustom(activity, content, 560, 0, true, true, null);
    }

    private static void bindDialogButton(View view, String text, Runnable action,
                                         OverlayContainer.DialogHandle[] handle) {
        Button button = (Button) view;
        if (text == null) {
            button.setVisibility(View.GONE);
            return;
        }
        button.setVisibility(View.VISIBLE);
        button.setText(text);
        button.setOnClickListener(v -> {
            if (handle[0] != null) {
                handle[0].remove();
            }
            if (action != null) {
                action.run();
            }
        });
    }

    private static void downloadApk(Activity activity, ReleaseInfo release) {
        try {
            UpdateDownloads.start(activity.getApplicationContext(), new UpdateDownloads.Item(
                    release.apkDownloadUrl,
                    UpdateMirror.prefix(PreferenceManager.getDefaultSharedPreferences(activity)),
                    release.apkFileName, release.versionName, release.apkSha256));
            AppToast.makeText(activity, R.string.update_download_started, AppToast.LENGTH_LONG).show();
        }
        catch (RuntimeException e) {
            LimeLog.warning("Unable to enqueue update download: " + e.getMessage());
            openUrl(activity, release.apkDownloadUrl);
        }
    }

    private static void openUrl(Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        }
        catch (RuntimeException e) {
            AppToast.makeText(activity, R.string.update_open_link_failed, AppToast.LENGTH_LONG).show();
        }
    }

    private static boolean isActivityUsable(Activity activity) {
        return !activity.isFinishing() && !activity.isDestroyed();
    }

    static ReleaseInfo parseRelease(String json, boolean debugBuild) throws JSONException {
        return parseRelease(new JSONObject(json), debugBuild);
    }

    /** The newest app build in a list of releases, whether it is a pre-release or not. */
    static ReleaseInfo parseNewestRelease(String json, boolean debugBuild) throws JSONException {
        JSONArray releases = new JSONArray(json);
        ReleaseInfo newest = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            // The moving tag repeats a versioned release, which has the better page to link to.
            if (release.optBoolean("draft") || LATEST_TAG.equals(release.optString("tag_name"))
                    || selectApkAsset(release.getJSONArray("assets"), debugBuild) == null) {
                continue;
            }
            ReleaseInfo candidate;
            try {
                candidate = parseRelease(release, debugBuild);
            }
            catch (IllegalArgumentException e) {
                // One oddly named release must not hide the others
                continue;
            }
            if (newest == null || isNewerVersion(newest.versionName, candidate.versionName)) {
                newest = candidate;
            }
        }
        if (newest == null) {
            throw new JSONException("No release has a compatible APK asset");
        }
        return newest;
    }

    private static ReleaseInfo parseRelease(JSONObject root, boolean debugBuild) throws JSONException {
        String releasePageUrl = requireHttpsUrl(root.getString("html_url"));
        JSONArray assets = root.getJSONArray("assets");
        JSONObject selectedAsset = selectApkAsset(assets, debugBuild);
        if (selectedAsset == null) {
            throw new JSONException("Release has no compatible APK asset");
        }

        String fileName = selectedAsset.getString("name");
        String downloadUrl = requireHttpsUrl(selectedAsset.getString("browser_download_url"));
        String versionName = extractVersionFromAssetName(fileName);
        String body = root.optString("body", "");
        String commitId = extractCommitId(body);
        return new ReleaseInfo(versionName, releasePageUrl, downloadUrl, fileName, commitId, body,
                root.optBoolean("prerelease"), parseSha256(selectedAsset.optString("digest")));
    }

    /** GitHub's checksum of a release file, "sha256:..."; null when it gives none. */
    private static String parseSha256(String digest) {
        return digest.matches("(?i)sha256:[0-9a-f]{64}") ? digest.substring("sha256:".length()) : null;
    }

    /** A mirror's word is not GitHub's: its links must lead to this project, its checksum counts for nothing. */
    static ReleaseInfo fromMirror(ReleaseInfo release) {
        String project = "https://github.com/Ainierheokami/moonlight-android/";
        if (!release.releasePageUrl.startsWith(project) || !release.apkDownloadUrl.startsWith(project)) {
            throw new IllegalArgumentException("Unexpected update URL from the mirror");
        }
        return new ReleaseInfo(release.versionName, release.releasePageUrl, release.apkDownloadUrl,
                release.apkFileName, release.commitId, release.releaseBody, release.prerelease, null);
    }

    private static JSONObject selectApkAsset(JSONArray assets, boolean debugBuild) throws JSONException {
        String preferredSuffix = debugBuild ? "-debug.apk" : "-release.apk";
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.optString("name").toLowerCase(Locale.ROOT);
            if (name.endsWith(preferredSuffix)) {
                return asset;
            }
        }
        return null;
    }

    static String extractVersionFromAssetName(String fileName) {
        Matcher matcher = APK_NAME_PATTERN.matcher(fileName);
        if (!matcher.matches() || matcher.group(1).isEmpty()) {
            throw new IllegalArgumentException("Unexpected APK file name: " + fileName);
        }
        return matcher.group(1);
    }

    static boolean isNewerVersion(String currentVersion, String candidateVersion) {
        List<Long> currentParts = numericParts(currentVersion);
        List<Long> candidateParts = numericParts(candidateVersion);
        int count = Math.max(currentParts.size(), candidateParts.size());
        for (int i = 0; i < count; i++) {
            long current = i < currentParts.size() ? currentParts.get(i) : 0;
            long candidate = i < candidateParts.size() ? candidateParts.get(i) : 0;
            if (candidate != current) {
                return candidate > current;
            }
        }
        return false;
    }

    static boolean isNewerRelease(String currentVersion, String currentCommit, ReleaseInfo candidate) {
        // A different SHA says nothing about build order. Only use it to skip a rebuild of the same code.
        return isNewerVersion(currentVersion, candidate.versionName)
                && !(isKnownCommit(currentCommit) && isKnownCommit(candidate.commitId)
                && commitsMatch(currentCommit, candidate.commitId));
    }

    static String extractCommitId(String releaseBody) {
        String body = releaseBody == null ? "" : releaseBody;
        Matcher marker = BUILD_COMMIT_MARKER.matcher(body);
        if (marker.find()) {
            return marker.group(1);
        }
        Matcher matcher = COMMIT_PATTERN.matcher(body);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static boolean isKnownCommit(String commitId) {
        return commitId != null && commitId.matches("(?i)[0-9a-f]{7,40}");
    }

    private static boolean commitsMatch(String currentCommit, String candidateCommit) {
        String current = currentCommit.toLowerCase(Locale.ROOT);
        String candidate = candidateCommit.toLowerCase(Locale.ROOT);
        return current.equals(candidate) || current.startsWith(candidate) || candidate.startsWith(current);
    }

    private static String shortCommit(String commitId) {
        if (!isKnownCommit(commitId)) {
            return "unknown";
        }
        return commitId.length() <= 12 ? commitId : commitId.substring(0, 12);
    }

    private static List<Long> numericParts(String version) {
        List<Long> parts = new ArrayList<>();
        Matcher matcher = NUMBER_PATTERN.matcher(version);
        while (matcher.find()) {
            try {
                parts.add(Long.parseLong(matcher.group()));
            }
            catch (NumberFormatException e) {
                parts.add(Long.MAX_VALUE);
            }
        }
        return parts;
    }

    private static String requireHttpsUrl(String url) {
        final URI uri;
        try {
            uri = new URI(url);
        }
        catch (URISyntaxException e) {
            throw new IllegalArgumentException("Malformed update URL", e);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null ||
                !("github.com".equalsIgnoreCase(uri.getHost()) ||
                        "api.github.com".equalsIgnoreCase(uri.getHost()))) {
            throw new IllegalArgumentException("Unexpected update URL");
        }
        return url;
    }

    static final class ReleaseInfo {
        final String versionName;
        final String releasePageUrl;
        final String apkDownloadUrl;
        final String apkFileName;
        final String commitId;
        final String releaseBody;
        final boolean prerelease;
        final String apkSha256;

        ReleaseInfo(String versionName, String releasePageUrl, String apkDownloadUrl,
                    String apkFileName, String commitId) {
            this(versionName, releasePageUrl, apkDownloadUrl, apkFileName, commitId, null, false, null);
        }

        ReleaseInfo(String versionName, String releasePageUrl, String apkDownloadUrl,
                    String apkFileName, String commitId, String releaseBody, boolean prerelease,
                    String apkSha256) {
            this.apkSha256 = apkSha256;
            this.releaseBody = releaseBody;
            this.prerelease = prerelease;
            this.versionName = versionName;
            this.releasePageUrl = releasePageUrl;
            this.apkDownloadUrl = apkDownloadUrl;
            this.apkFileName = apkFileName;
            this.commitId = commitId;
        }
    }
}
