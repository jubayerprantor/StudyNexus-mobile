package com.studynexus.mobile

import android.Manifest
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Configuration
import androidx.work.WorkManager
import com.studynexus.mobile.data.StudyNexusAppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel

/** Call before opening the app in a test. */
internal fun prepareDevice() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    if (Build.FINGERPRINT == "robolectric") {
        // On the build machine all tests share one process, but each gets a new, empty device.
        val instance = StudyNexusAppContainer::class.java.getDeclaredField("instance").apply { isAccessible = true }
        instance.get(null)?.let { old ->
            // Otherwise it goes on using the earlier test's database.
            val scope = StudyNexusAppContainer::class.java.getDeclaredField("appScope").apply { isAccessible = true }.get(old)
            (scope as CoroutineScope).cancel()
        }
        instance.set(null, null)
        // Not on the class path of the phone's tests, so it is looked up by name.
        val granter = Class.forName("org.robolectric.android.internal.LocalPermissionGranter").getDeclaredConstructor().newInstance()
        granter.javaClass.getMethod("addPermissions", Array<String>::class.java)
            .invoke(granter, arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        granter.javaClass.getMethod("requestPermissions").invoke(granter)
        if (!WorkManager.isInitialized()) WorkManager.initialize(context, Configuration.Builder().build())
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        // Android asks the user first. The question would cover the app, so answer it up front.
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }
}
