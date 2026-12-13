package dev.aurelio.resonare.setup

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process

/**
 * Estado de cada item da configuração inicial. Recalculado sempre que o app
 * volta para a frente (o usuário pode ter mudado algo nas configurações ou
 * rodado um comando no ADB).
 */
data class SetupStatus(
    val notifications: Boolean = false,
    val recordAudio: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val dump: Boolean = false,
    val projectMedia: Boolean = false,
) {
    val pending: Int get() = listOf(notifications, recordAudio, batteryUnrestricted, dump, projectMedia).count { !it }

    companion object {
        fun read(context: Context): SetupStatus {
            fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
            val pm = context.getSystemService(PowerManager::class.java)
            return SetupStatus(
                notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    granted(Manifest.permission.POST_NOTIFICATIONS),
                recordAudio = granted(Manifest.permission.RECORD_AUDIO),
                batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(context.packageName) == true,
                dump = granted(Manifest.permission.DUMP),
                projectMedia = projectMediaAllowed(context),
            )
        }

        // "adb shell appops set <pacote> PROJECT_MEDIA allow" faz o Android
        // pular a pergunta de captura. Não há constante pública para essa
        // operação, então lemos pelo nome; se o aparelho não reconhecer, conta
        // como não liberado.
        private fun projectMediaAllowed(context: Context): Boolean = runCatching {
            val ops = context.getSystemService(AppOpsManager::class.java)
            ops.unsafeCheckOpNoThrow("android:project_media", Process.myUid(), context.packageName) ==
                AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)

        const val PREFS = "resonare_setup"
        const val KEY_SEEN = "setup_seen"
    }
}
