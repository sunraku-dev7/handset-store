package app.handset.store

import app.handset.store.data.network.HttpClientProvider
import app.handset.store.data.repo.PatchedIndex
import app.handset.store.data.repo.patchedName
import app.handset.store.data.repo.tagIn
import app.handset.store.data.repo.versionNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewestReleaseTest {

    @Test
    fun theNewVersionIsReadLikeTheListedOne() {
        assertEquals("1.13.12", versionNow("1.13.11", "v1.13.11", "v1.13.12"))
        assertEquals("1.4.0", versionNow("1.3.72", "photos-v1.3.72", "photos-v1.4.0"))
        assertEquals("4.2.0", versionNow("4.1.9", "app-4.1.9-arm64.apk", "app-4.2.0-arm64.apk"))
        assertEquals("V3.0.3", versionNow("V3.0.2", "V3.0.2", "V3.0.3"))
    }

    @Test
    fun anotherAppOfTheSameProjectIsNotAnUpdate() {
        assertNull(versionNow("377.261224.0", "tutanota-android-release-377.261224.0", "tuta-calendar-android-release-378.0.0"))
        assertNull(versionNow("26.1", "THUNDERBIRD_26_1", "K9MAIL_26_2"))
        assertNull(versionNow("1.2", "v1.2", "vnext"))
        assertNull(versionNow("1.2", "v1.2", "v"))
        assertNull(versionNow("", "v1.2", "v1.3"))
    }

    @Test
    fun tagsAreReadFromBothKindsOfAddress() {
        assertEquals("v1.2", tagIn("https://github.com/a/b/releases/tag/v1.2"))
        assertEquals("android/2026.14", tagIn("https://github.com/a/b/releases/tag/android%2F2026.14"))
        assertEquals("release/v1.4.1", tagIn("https://github.com/a/b/releases/download/release/v1.4.1/app.apk"))
        assertEquals("1.0+7", tagIn("https://github.com/a/b/releases/download/1.0%2B7/app.apk"))
        assertEquals("", tagIn("https://github.com/a/b/releases"))
        assertEquals("", tagIn("https://f-droid.org/repo/a_1.apk"))
    }

    @Test
    fun theNewestFinishedPatchedBuildIsTaken() {
        fun build(type: String, day: Int, version: String, name: String = "twitter-piko-v$version-arm64-v8a.apk") =
            """{"releaseType":"$type","publishedAt":"2026-12-$day","version":"$version","assets":[
                {"name":"$name","browser_download_url":"https://x/$name","size":5,"version":"$version"},
                {"name":"twitter-piko-module-v$version.apk","browser_download_url":"https://x/m"}]}"""
        val index = """{"version":2,"apps":[{"appKey":"twitter","brands":[{"builds":[
            ${build("stable", 20, "1.0")},${build("stable", 28, "1.1")},${build("beta", 29, "1.2")},${build("archive", 30, "9.0")},
            ${build("beta", 29, "3.0", "waze-x-v3.0-all.apk")}]}]}]}"""
        val newest = HttpClientProvider.json.decodeFromString<PatchedIndex>(index).newest()
        assertEquals("twitter-piko-v", patchedName("twitter-piko-v1.0-arm64-v8a.apk"))
        assertEquals("1.1", newest["twitter-piko-v"]?.version)
        assertEquals("https://x/twitter-piko-v1.1-arm64-v8a.apk", newest["twitter-piko-v"]?.files?.single()?.url)
        assertEquals("3.0", newest["waze-x-v"]?.version)
        assertEquals(setOf("twitter-piko-v", "waze-x-v"), newest.keys)
    }
}
