package com.example.monthlyexpense.screenshot

import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScreenshotManifestTest {
    @Test fun imageShareResolvesWithoutGalleryPermission_andCloudPermissionDoesNotEnableOcrTelemetry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val matches = context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_SEND).setType("image/png").setPackage(context.packageName),
            PackageManager.MATCH_DEFAULT_ONLY)
        assertEquals(1, matches.size)
        assertEquals("com.example.monthlyexpense.screenshot.ScreenshotEntryActivity", matches.single().activityInfo.name)
        assertTrue(matches.single().activityInfo.exported)
        val permissions = context.packageManager.getPackageInfo(context.packageName,
            PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertTrue(permissions.contains("android.permission.INTERNET"))
        val app = context.packageManager.getApplicationInfo(context.packageName, 0)
        assertEquals(0, app.flags and android.content.pm.ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)
        val services = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SERVICES).services.orEmpty()
        assertFalse(services.any { it.name == "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery" })
        assertFalse(permissions.contains("android.permission.READ_MEDIA_IMAGES"))
        assertFalse(permissions.contains("android.permission.READ_EXTERNAL_STORAGE"))
    }
}
