package com.studynexus.mobile.sync

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.mobile.data.UserFacingException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import javax.crypto.KeyGenerator

@RunWith(AndroidJUnit4::class)
class DriveSignInTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences(GDriveSync.PREFS_NAME, Context.MODE_PRIVATE)
    private val key = newKey()
    private val sent = mutableListOf<String>()
    private var answer: () -> Pair<Int, String> = { 200 to """{"access_token":"access-1","refresh_token":"refresh-1","expires_in":3600}""" }

    @Before
    fun clear() {
        prefs.edit().clear().commit()
    }

    private fun newKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun drive() = GDriveSync(context, "test-client", KeystoreSecretBox { key }) { _, body ->
        sent += body
        answer()
    }

    private fun redirect(state: String?, code: String = "good") =
        Uri.parse("com.studynexus.mobile:/oauth2redirect?code=$code" + state?.let { "&state=$it" }.orEmpty())

    private fun connect(drive: GDriveSync) = runBlocking {
        assertTrue(drive.handleOAuthRedirect(redirect(drive.startSignIn().getQueryParameter("state"))))
    }

    @Test
    fun aSignInStartedHereConnectsOnce(): Unit = runBlocking {
        val drive = drive()
        val state = drive.startSignIn().getQueryParameter("state")
        assertTrue(drive.handleOAuthRedirect(redirect(state)))
        assertTrue(drive.isConnected.value)
        // The same link again, for example after turning the phone, does nothing.
        assertFalse(drive.handleOAuthRedirect(redirect(state)))
        assertEquals(1, sent.size)
    }

    @Test
    fun linksFromElsewhereChangeNothing(): Unit = runBlocking {
        val drive = drive()
        connect(drive)
        val status = drive.lastSyncStatus.value
        answer = { 400 to """{"error":"invalid_grant"}""" }

        assertFalse(drive.handleOAuthRedirect(redirect(null, "bad")))
        val state = drive.startSignIn().getQueryParameter("state")
        listOf(
            redirect(null, "bad"),
            redirect("guess", "bad"),
            Uri.parse("com.studynexus.mobile:/other?code=bad&state=$state"),
            Uri.parse("com.studynexus.mobile:oauth2redirect?code=bad&state=$state"),
            Uri.parse("studynexus://oauth2redirect?code=bad&state=$state"),
            Uri.parse("com.studynexus.mobile:/oauth2redirect?error=access_denied"),
        ).forEach { assertFalse("$it", drive.handleOAuthRedirect(it)) }

        assertTrue(drive.isConnected.value)
        assertEquals(status, drive.lastSyncStatus.value)
        assertEquals(1, sent.size)
        // The sign-in the user started still works.
        answer = { 200 to """{"access_token":"access-2","refresh_token":"refresh-2"}""" }
        assertTrue(drive.handleOAuthRedirect(redirect(state)))
    }

    @Test
    fun aFailedSignInKeepsTheEarlierConnectionAndNeverThrows() {
        val drive = drive()
        connect(drive)
        val failures = listOf<() -> Pair<Int, String>>(
            { 400 to """{"error":"invalid_grant"}""" },
            { 200 to "not json" },
            { throw IOException("technical detail") },
        )
        failures.forEach { failure ->
            answer = failure
            connect(drive)
            assertTrue(drive.isConnected.value)
            assertTrue(drive.lastSyncStatus.value!!.startsWith("Google Drive wasn't connected."))
            assertFalse(drive.lastSyncStatus.value!!.contains("technical"))
        }
        assertTrue(drive().isConnected.value)
    }

    @Test
    fun anOldSignInNoLongerCounts() {
        var now = 1_000_000L
        val pending = PendingSignIn(prefs) { now }
        val first = pending.start()
        now += PendingSignIn.MAX_AGE_MS + 1
        assertNull(pending.finish(first.state))
        val second = pending.start()
        assertNotEquals(first.state, second.state)
        assertEquals(second.verifier, pending.finish(second.state))
    }

    @Test
    fun theSignInIsStoredEncrypted() {
        connect(drive())
        val stored = prefs.all.values.joinToString()
        assertFalse(stored, stored.contains("access-1") || stored.contains("refresh-1"))
        val tokens = DriveTokenStore(prefs, KeystoreSecretBox { key })
        assertEquals("access-1" to "refresh-1", tokens.accessToken() to tokens.refreshToken())
    }

    @Test
    fun aSignInFromAnEarlierVersionIsEncryptedAndStillWorks(): Unit = runBlocking {
        prefs.edit().putString("access_token", "old-access").putString("refresh_token", "old-refresh").commit()
        val drive = drive()
        assertTrue(drive.isConnected.value)
        drive.protectStoredSignIn()
        assertFalse(prefs.all.values.joinToString().contains("old-"))
        assertEquals("old-refresh", DriveTokenStore(prefs, KeystoreSecretBox { key }).refreshToken())
    }

    @Test
    fun aLostKeyAsksToConnectAgain(): Unit = runBlocking {
        connect(drive())
        val other = newKey()
        val drive = GDriveSync(context, "test-client", KeystoreSecretBox { other }) { _, _ -> answer() }
        val error = runCatching { drive.listSnapshots() }.exceptionOrNull()
        assertTrue("$error", error is UserFacingException && error.message!!.contains("connect it again"))
        connect(drive)
        assertTrue(drive.isConnected.value)
    }

    @Test
    fun onlyThisProjectsReleasesAreOpened() {
        val release = "${UpdateChecker.RELEASES_PAGE}/tag/v0.1.0-beta.3"
        assertEquals(release, UpdateChecker.safeReleaseUrl(release))
        assertEquals(UpdateChecker.RELEASES_PAGE, UpdateChecker.safeReleaseUrl("https://example.com/app.apk"))
        assertEquals(UpdateChecker.RELEASES_PAGE, UpdateChecker.safeReleaseUrl(null))
    }
}
