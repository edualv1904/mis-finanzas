package com.misfinanzas

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Vigila que el lector de notificaciones siga vivo.
 *
 * A veces Android deja de pasarle notificaciones a [WalletListener] (por ejemplo, si el teléfono anda corto
 * de memoria) pero lo sigue dando por conectado: no entra nada aunque el permiso siga activado. El lector recibe las notificaciones de TODAS las apps, así que horas sin
 * ninguna significan que está desconectado; entonces se reconecta solo.
 */
object Escucha {
    private const val PREFS = "escucha"
    private const val ULTIMA = "ultima"

    /** Sin ninguna notificación de ninguna app durante este tiempo, el lector se da por muerto. */
    const val CALLADA_MS = 2 * 60 * 60_000L

    /** A partir de aquí la pantalla principal avisa (por si reconectar no bastó). */
    const val AVISO_MS = 12 * 60 * 60_000L

    /** Para no escribir en disco con cada notificación. */
    private const val CADA_MS = 5 * 60_000L
    private var ultimaGuardada = 0L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Lo llama el lector con cada notificación que le llega y al conectarse. */
    fun latido(ctx: Context, ahora: Long = System.currentTimeMillis()) {
        if (ahora - ultimaGuardada < CADA_MS) return
        ultimaGuardada = ahora
        prefs(ctx).edit().putLong(ULTIMA, ahora).apply()
    }

    /** Última vez que el lector supo de alguna notificación (0 si nunca). */
    fun ultima(ctx: Context) = prefs(ctx).getLong(ULTIMA, 0L)

    fun tieneAcceso(ctx: Context) = ctx.packageName in NotificationManagerCompat.getEnabledListenerPackages(ctx)

    /** Cuánto lleva callado el lector, o null si no hay permiso o nunca ha escuchado nada. */
    fun calladoDesde(ctx: Context, ahora: Long = System.currentTimeMillis()): Long? {
        if (!tieneAcceso(ctx)) return null
        val u = ultima(ctx)
        return if (u == 0L) null else ahora - u
    }

    /** Si el lector lleva demasiado callado, lo reconecta. Al abrir la app y cada hora. */
    fun asegurar(ctx: Context) {
        val callado = calladoDesde(ctx) ?: return
        if (callado > CALLADA_MS) {
            Log.w(TAG, "Sin notificaciones desde hace ${callado / 60_000} min: reconectando el lector")
            Bitacora.anotar(ctx, Bitacora.Area.LECTOR, "Llevaba más de ${callado / 3_600_000} h sin escuchar nada: lo reconecté", falla = true)
            reconectar(ctx)
        }
    }

    /**
     * Pedir la reconexión no basta cuando Android cree que el lector sigue conectado ("already bound"):
     * apagar y prender el servicio lo obliga a soltarlo y volver a conectarlo. El permiso no se pierde.
     */
    fun reconectar(ctx: Context) {
        val c = ComponentName(ctx, WalletListener::class.java)
        val pm = ctx.packageManager
        pm.setComponentEnabledSetting(c, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(c, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        NotificationListenerService.requestRebind(c)
    }

    fun programar(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "escucha",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<EscuchaWorker>(1, TimeUnit.HOURS).build(),
        )
    }

    private const val TAG = "Escucha"
}

class EscuchaWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Escucha.asegurar(applicationContext)
        // Aquí y no en RespaldoWorker: ese solo corre con WiFi, y sin WiFi es justo cuando no hay respaldo.
        Respaldo.vigilar(applicationContext)
        return Result.success()
    }
}
