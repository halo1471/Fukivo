package com.example.panelceviri.extension.install

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ExtensionPackageInstallerTest {

    @Test
    fun `pending user action launches explicit confirmation with new task flag`() {
        val app = ApplicationProvider.getApplicationContext<Context>().applicationContext as Application
        val confirmationComponent = ComponentName(app.packageName, "android.content.pm.PackageInstallerConfirmation")
        val confirmationIntent = Intent("android.content.pm.action.CONFIRM_INSTALL").apply {
            component = confirmationComponent
            setComponent(confirmationComponent)
        }
        val resultIntent = Intent(ExtensionPackageInstaller.ACTION_RESULT).apply {
            putExtra(ExtensionPackageInstaller.EXTRA_TOKEN, "test-token")
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            putExtra(Intent.EXTRA_INTENT, confirmationIntent)
        }

        ExtensionPackageInstaller.onReceive(app, resultIntent)

        val started = shadowOf(app).nextStartedActivity
        check(started != null)
        assertEquals(confirmationComponent, started.component)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `all terminal package installer statuses are handled without crash`() {
        val app = ApplicationProvider.getApplicationContext<Context>().applicationContext as Application
        val terminalStatuses = listOf(
            PackageInstaller.STATUS_SUCCESS,
            PackageInstaller.STATUS_FAILURE,
            PackageInstaller.STATUS_FAILURE_ABORTED,
            PackageInstaller.STATUS_FAILURE_BLOCKED,
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            PackageInstaller.STATUS_FAILURE_INVALID,
            PackageInstaller.STATUS_FAILURE_STORAGE,
        )

        terminalStatuses.forEach { status ->
            ExtensionPackageInstaller.onReceive(
                app,
                Intent(ExtensionPackageInstaller.ACTION_RESULT).apply {
                    putExtra(ExtensionPackageInstaller.EXTRA_TOKEN, "test-token-$status")
                    putExtra(PackageInstaller.EXTRA_STATUS, status)
                },
            )
        }
    }
}
