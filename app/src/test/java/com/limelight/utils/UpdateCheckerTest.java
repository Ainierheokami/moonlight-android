package com.limelight.utils;

import org.json.JSONException;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class UpdateCheckerTest {
    @Test
    public void comparesHeokamiBuildDatesAndSequences() {
        assertTrue(UpdateChecker.isNewerVersion(
                "12.1-heokami-20260724(9)", "12.1-heokami-20260725.1."));
        assertTrue(UpdateChecker.isNewerVersion(
                "12.1-heokami-20260725(1)", "12.1-heokami-20260725.2."));
        assertFalse(UpdateChecker.isNewerVersion(
                "12.1-heokami-20260725(2)", "12.1-heokami-20260725.2."));
        assertFalse(UpdateChecker.isNewerVersion(
                "12.1-heokami-20260726(1)", "12.1-heokami-20260725.2."));
    }

    @Test
    public void differentCommitCannotMakeAnEqualOrOlderReleaseAnUpdate() {
        UpdateChecker.ReleaseInfo candidate = new UpdateChecker.ReleaseInfo(
                "12.1-heokami-20261213.1930", "https://github.com/release", null, null,
                "fd6e33b3cd0e14e7f3179673e95854b3908e1876");

        assertFalse(UpdateChecker.isNewerRelease("12.1-heokami-20261214.0119", "93d591d0", candidate));
        assertFalse(UpdateChecker.isNewerRelease("12.1-heokami-20261213.1931", "93d591d0", candidate));
        assertFalse(UpdateChecker.isNewerRelease("12.1-heokami-20261213.1930", "93d591d0", candidate));
        assertFalse(UpdateChecker.isNewerRelease("12.1-heokami-20261214.0119", "unknown", candidate));
        assertTrue(UpdateChecker.isNewerRelease("12.1-heokami-20261213.1929", "93d591d0", candidate));
        assertTrue(UpdateChecker.isNewerRelease("12.1-heokami-20261213.1929", "unknown", candidate));
        assertFalse(UpdateChecker.isNewerRelease("12.1-heokami-20261213.1929", "FD6E33B", candidate));
    }

    @Test
    public void extractsVersionFromPublishedApkName() {
        assertEquals("12.1-heokami-20260725.2.", UpdateChecker.extractVersionFromAssetName(
                "Moonlight-12.1-heokami-20260725.2.-release.apk"));
    }

    @Test
    public void selectsAssetMatchingBuildType() throws JSONException {
        String json = "{" +
                "\"html_url\":\"https://github.com/Ainierheokami/moonlight-android/releases/tag/latest\"," +
                "\"body\":\"Automated APK build from commit fd6e33b3cd0e14e7f3179673e95854b3908e1876.\"," +
                "\"assets\":[" +
                "{\"name\":\"Moonlight-12.1-heokami-20260725.1.-debug.apk\"," +
                "\"browser_download_url\":\"https://github.com/debug.apk\"}," +
                "{\"name\":\"Moonlight-12.1-heokami-20260725.2.-release.apk\"," +
                "\"browser_download_url\":\"https://github.com/release.apk\"}]}";

        assertEquals("Moonlight-12.1-heokami-20260725.1.-debug.apk",
                UpdateChecker.parseRelease(json, true).apkFileName);
        assertEquals("Moonlight-12.1-heokami-20260725.2.-release.apk",
                UpdateChecker.parseRelease(json, false).apkFileName);
        assertEquals("fd6e33b3cd0e14e7f3179673e95854b3908e1876",
                UpdateChecker.parseRelease(json, false).commitId);
    }

    private static String release(String tag, String version, boolean prerelease, boolean draft, String... types) {
        StringBuilder assets = new StringBuilder();
        for (String type : types) {
            String name = "Moonlight-" + version + "-" + type + ".apk";
            assets.append(assets.length() == 0 ? "" : ",").append("{\"name\":\"").append(name)
                    .append("\",\"browser_download_url\":\"https://github.com/").append(name).append("\"}");
        }
        return "{\"tag_name\":\"" + tag + "\",\"html_url\":\"https://github.com/r/" + tag + "\",\"prerelease\":"
                + prerelease + ",\"draft\":" + draft + ",\"assets\":[" + assets + "]}";
    }

    @Test
    public void prereleaseChannelOffersTheNewestBuildOfEitherKind() throws JSONException {
        String stable = release("v1216", "12.1-heokami-20261216.1441", false, false, "debug", "release");
        String latest = release("latest", "12.1-heokami-20261216.1441", false, false, "debug", "release");
        String test = release("v1222", "12.1-heokami-20261222.1126", true, false, "debug", "release");
        String newerStable = release("v1230", "12.1-heokami-20261230.1000", false, false, "debug", "release");
        String noApk = release("easytier-native-1", "x", true, false);
        String draft = release("v1231", "12.1-heokami-20261231.1000", true, true, "debug", "release");

        UpdateChecker.ReleaseInfo info = UpdateChecker.parseNewestRelease(
                "[" + String.join(",", draft, noApk, latest, stable, test) + "]", false);
        assertEquals("Moonlight-12.1-heokami-20261222.1126-release.apk", info.apkFileName);
        assertTrue(info.prerelease);
        assertEquals("Moonlight-12.1-heokami-20261222.1126-debug.apk", UpdateChecker.parseNewestRelease(
                "[" + stable + "," + test + "]", true).apkFileName);

        info = UpdateChecker.parseNewestRelease("[" + String.join(",", test, newerStable, stable) + "]", false);
        assertEquals("https://github.com/r/v1230", info.releasePageUrl);
        assertFalse(info.prerelease);

        // Equal versions: link to the versioned page, not the moving tag
        assertEquals("https://github.com/r/v1216", UpdateChecker.parseNewestRelease(
                "[" + latest + "," + stable + "]", false).releasePageUrl);
    }

    @Test
    public void prereleaseChannelSkipsReleasesWithoutThisBuildType() throws JSONException {
        String stable = release("v1216", "12.1-heokami-20261216.1441", false, false, "debug", "release");
        String releaseOnly = release("v1222", "12.1-heokami-20261222.1126", true, false, "release");
        assertEquals("Moonlight-12.1-heokami-20261216.1441-debug.apk", UpdateChecker.parseNewestRelease(
                "[" + releaseOnly + "," + stable + "]", true).apkFileName);
        try {
            UpdateChecker.parseNewestRelease("[" + releaseOnly + "]", true);
            fail("Debug builds must not be offered a release APK");
        }
        catch (JSONException expected) {
            // Expected: nothing to offer.
        }
    }

    @Test
    public void refusesWrongBuildTypeFallback() throws JSONException {
        String json = "{" +
                "\"html_url\":\"https://github.com/Ainierheokami/moonlight-android/releases/tag/latest\"," +
                "\"assets\":[{\"name\":\"Moonlight-12.1-heokami-20260725.2.-release.apk\"," +
                "\"browser_download_url\":\"https://github.com/release.apk\"}]}";

        try {
            UpdateChecker.parseRelease(json, true);
            fail("Debug builds must not fall back to a release APK");
        }
        catch (JSONException expected) {
            // Expected: no APK matching the installed build type.
        }
    }
}
