package com.studynexus.mobile.ui.theme

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class FirstThemeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        File(context.filesDir, "themes.json").delete()
    }

    private fun themeOnStart(isNewInstall: Boolean = true) = ThemePackRepository(context, isNewInstall).activeIdFlow.value

    @Test
    @Config(qualifiers = "notnight")
    fun `a new installation follows a light phone, then keeps its theme`() {
        assertEquals("light", themeOnStart())
        RuntimeEnvironment.setQualifiers("+night")
        assertEquals("light", themeOnStart())
    }

    @Test
    @Config(qualifiers = "night")
    fun `a new installation follows a dark phone, then keeps its theme`() {
        assertEquals("dark", themeOnStart())
        RuntimeEnvironment.setQualifiers("+notnight")
        assertEquals("dark", themeOnStart())
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `an update from an earlier version stays dark`() {
        assertEquals("dark", themeOnStart(isNewInstall = false))
    }
}
