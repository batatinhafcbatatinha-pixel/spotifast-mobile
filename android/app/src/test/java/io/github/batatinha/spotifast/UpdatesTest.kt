package io.github.batatinha.spotifast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private fun release(tag: String, vararg assets: String, draft: Boolean = false) = """
        {"tag_name": "$tag", "draft": $draft, "html_url": "https://github.com/r/$tag",
         "assets": [${assets.joinToString(",") { """{"name": "$it", "browser_download_url": "https://dl/$tag/$it"}""" }}]}
    """

    private val releases = "[" + listOf(
        release("mobile-v0.3.0", "spotifast-mobile-0.3.0.apk", "spotifast-mobile-0.3.0-x86_64.apk", "spotifast-mobile-ios-0.3.0.ipa", "SHA256SUMS.txt"),
        release("ios-v0.4.0", "spotifast-mobile-ios-0.4.0.ipa"),
        release("android-v0.2.4", "spotifast-mobile-0.2.4.apk", "spotifast-mobile-0.2.4-x86_64.apk"),
        release("mobile-v0.9.0", "spotifast-mobile-0.9.0.apk", draft = true),
    ).joinToString(",") + "]"

    @Test
    fun comparesVersionsByNumberNotText() {
        assertTrue(Updates.isNewer(listOf(0, 10, 0), listOf(0, 9, 9)))
        assertFalse(Updates.isNewer(listOf(0, 3), listOf(0, 3, 0)))
        assertTrue(Updates.isNewer(listOf(1), listOf(0, 99)))
        assertEquals(listOf(0, 3, 0), Updates.versionOf("mobile-v0.3.0"))
        assertEquals(listOf(0, 2, 4), Updates.versionOf("android-v0.2.4"))
        assertNull(Updates.versionOf("ios-v0.4.0"))
        assertNull(Updates.versionOf("v1.0.0"))
    }

    @Test
    fun picksTheNewestAndroidReleaseForThisPhone() {
        val arm = Updates.pick(releases, "0.2.4", "arm64-v8a")!!
        assertEquals("0.3.0", arm.version)
        assertEquals("spotifast-mobile-0.3.0.apk", arm.apkName)
        assertEquals("https://dl/mobile-v0.3.0/SHA256SUMS.txt", arm.sumsUrl)
        assertEquals("spotifast-mobile-0.3.0-x86_64.apk", Updates.pick(releases, "0.2.4", "x86_64")!!.apkName)
    }

    @Test
    fun nothingWhenUpToDateOrOnlyDraftsAndIphoneReleasesAreNewer() {
        assertNull(Updates.pick(releases, "0.3.0", "arm64-v8a"))
        assertNull(Updates.pick(releases, "0.3.1", "arm64-v8a"))
    }

    @Test
    fun readsTheChecksumForOneFile() {
        val sums = "aa11  spotifast-mobile-0.3.0-x86_64.apk\nBB22  spotifast-mobile-0.3.0.apk\n"
        assertEquals("bb22", Updates.checksumFor(sums, "spotifast-mobile-0.3.0.apk"))
        assertEquals("aa11", Updates.checksumFor(sums, "spotifast-mobile-0.3.0-x86_64.apk"))
        assertNull(Updates.checksumFor(sums, "other.apk"))
    }
}
