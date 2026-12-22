package inc.`fun`.joyride

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/** Connection diagnostics only. No generic privileged command or binder dispatch. */
internal object JarvisIntegrations {
    fun shizukuStatus(): String = runCatching {
        when {
            !Shizuku.pingBinder() -> "Shizuku: not running"
            Shizuku.isPreV11() -> "Shizuku: unsupported version"
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> "Shizuku: not authorized"
            else -> "Shizuku: authorized (API ${Shizuku.getVersion()}, " +
                when (Shizuku.getUid()) { 0 -> "root"; 2000 -> "ADB"; else -> "other" } + ")"
        }
    }.getOrDefault("Shizuku: unavailable")

    fun requestShizukuPermission(): String = runCatching {
        when {
            !Shizuku.pingBinder() -> "Start Shizuku first."
            Shizuku.isPreV11() -> "Update Shizuku first."
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> "Shizuku is already authorized."
            Shizuku.shouldShowRequestPermissionRationale() -> "Check authorization in Shizuku."
            else -> { Shizuku.requestPermission(81); "Review the Shizuku permission dialog." }
        }
    }.getOrDefault("Shizuku permission request unavailable.")

    fun installed(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0)
    }.isSuccess
}
