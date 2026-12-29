package work.velox.launcher

import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

// AndroidX uses the app's signature permission for RECEIVER_NOT_EXPORTED before API 33.
// Robolectric does not grant it on startup. Simulate that install step only if packaged.
internal class GrantReceiver : ExternalResource() {
    override fun before() {
        if (Build.VERSION.SDK_INT >= 33) return
        val app = RuntimeEnvironment.getApplication()
        val permission = app.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        val pm = app.packageManager
        val pkg = pm.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        check(pkg.permissions.orEmpty().any { it.name == permission && it.protection == PermissionInfo.PROTECTION_SIGNATURE })
        check(permission in pkg.requestedPermissions.orEmpty())
        shadowOf(app).grantPermissions(permission)
    }
}
