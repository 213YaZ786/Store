package com.yaz.store.feature.app

// JUnit 4 (https://github.com/junit-team/junit4/wiki/Assertions) on Robolectric's package manager, an installed package given by
// ShadowPackageManager.installPackage as UpdatedNoticesTest gives one. The difference of newPermissions and the names of permissionLabel:
// a new permission, one removed, the same, an app not installed, a manifest not read, a permission Android does not know.
import android.content.Context
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class NewPermissionsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun installed(vararg permissions: String) {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.yaz.calculator"
            requestedPermissions = if (permissions.isEmpty()) null else arrayOf(*permissions)
        })
    }

    @Test
    fun `a permission the update asks and the installed app does not is new`() {
        installed("android.permission.INTERNET")
        assertEquals(
            listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO"),
            newPermissions(context, "com.yaz.calculator", listOf("android.permission.INTERNET", "android.permission.CAMERA", "android.permission.RECORD_AUDIO"))
        )
    }

    @Test
    fun `a permission removed or kept is not new`() {
        installed("android.permission.INTERNET", "android.permission.CAMERA")
        assertEquals(emptyList<String>(), newPermissions(context, "com.yaz.calculator", listOf("android.permission.INTERNET")))
        assertEquals(emptyList<String>(), newPermissions(context, "com.yaz.calculator", listOf("android.permission.CAMERA", "android.permission.INTERNET")))
    }

    @Test
    fun `an installed app that requests nothing makes every permission new`() {
        installed()
        assertEquals(listOf("android.permission.CAMERA"), newPermissions(context, "com.yaz.calculator", listOf("android.permission.CAMERA")))
    }

    @Test
    fun `an app not installed or a manifest not read gives nothing`() {
        assertNull(newPermissions(context, "com.yaz.calculator", listOf("android.permission.CAMERA")))
        installed("android.permission.INTERNET")
        assertNull(newPermissions(context, "com.yaz.calculator", null))
    }

    @Test
    fun `a permission is named by Android's label, else by its last part`() {
        assertEquals("take pictures and videos", permissionLabel("android.permission.CAMERA") { "take pictures and videos" })
        assertEquals("SECRET_THING", permissionLabel("com.example.permission.SECRET_THING") { throw android.content.pm.PackageManager.NameNotFoundException() })
        assertEquals("SECRET_THING", permissionLabel("com.example.permission.SECRET_THING") { " " })
        assertEquals("SECRET_THING", permissionLabel("com.example.permission.SECRET_THING") { null })
    }
}
