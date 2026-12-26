package com.studynexus.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.studynexus.mobile.sync.KeystoreSecretBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Android's secure storage only exists on a device. */
@RunWith(AndroidJUnit4::class)
class SecretBoxTest {
    @Test
    fun theKeyIsKeptByAndroid() {
        val locked = KeystoreSecretBox("test_key").lock("sign-in")
        assertFalse(locked.contains("sign-in"))
        assertNotEquals(locked, KeystoreSecretBox("test_key").lock("sign-in"))
        assertEquals("sign-in", KeystoreSecretBox("test_key").unlock(locked))
    }
}
