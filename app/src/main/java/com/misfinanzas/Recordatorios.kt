package com.misfinanzas

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.ui.dinero
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Qué dice el aviso de pago de una tarjeta. Sin Android, para poder probarlo. */
object AvisoPago {
    /** Días después de la fecha límite en que todavía se avisa de una tarjeta sin pagar. */
    const val DIAS_VENCIDA = 3

    /** 0 = todavía no (o ya pasó demasiado), 1 = dentro del plazo elegido, 2 = vence hoy, 3 = vencida. */
    fun etapa(dias: Long, avisarDiasAntes: Int): Int = when {
        dias < -DIAS_VENCIDA -> 0
        dias < 0 -> 3
        dias == 0L -> 2
        dias <= avisarDiasAntes -> 1
        else -> 0
    }

    /** En rojo en Tarjetas: cerca de la fecha o ya vencida, si de verdad falta algo. */
    fun urge(dias: Long, avisarDiasAntes: Int, falta: Double) =
        if (dias < 0) falta > 0.005 else dias <= maxOf(avisarDiasAntes, 0)

    /** Se avisa una vez por etapa, corra el día que corra la revisión (Android la puede atrasar). */
    fun toca(dias: Long, avisarDiasAntes: Int, etapaAvisada: Int) = etapa(dias, avisarDiasAntes) > etapaAvisada

    /** "Vence hoy", "Vence en 3 días (4)", "Venció ayer (4)". */
    fun cuando(dias: Long, diaDelMes: Int): String = when {
        dias == 0L -> "Vence hoy"
        dias == 1L -> "Vence mañana ($diaDelMes)"
        dias > 1 -> "Vence en $dias días ($diaDelMes)"
        dias == -1L -> "Venció ayer ($diaDelMes)"
        else -> "Venció hace ${-dias} días ($diaDelMes)"
    }

    /**
     * Manda el monto del banco menos lo abonado; sin él, lo [registrado] por la app, aclarando que
     * puede faltar algo (mensualidades, intereses, saldo anterior). Null = ya no falta nada: no avisar.
     */
    fun texto(cuando: String, estado: EstadosTarjeta.Estado?, registrado: Double): String? = when {
        estado == null ->
            "$cuando · registrado ~${dinero(registrado, mostrar = true)} (solo lo que vio la app, revisa tu banco)"
        // Menos de medio centavo es redondeo, no deuda.
        estado.falta < 0.005 -> null
        estado.abonado > 0 ->
            "$cuando · faltan ${dinero(estado.falta, mostrar = true)} de ${dinero(estado.monto, mostrar = true)}"
        else -> "$cuando · ${dinero(estado.monto, mostrar = true)} según tu banco"
    }
}

/** Revisa dos veces al día si alguna tarjeta está por llegar a su fecha límite de pago. */
class RecordatorioPagoWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val dao = FinanzasDb.get(applicationContext).dao()
        // El worker puede correr sin que se haya abierto Tarjetas, que es quien normalmente los carga.
        EstadosTarjeta.cargar(applicationContext)
        // De madrugada no: la otra revisión del día cae a buena hora.
        if (LocalTime.now().hour < 8) return Result.success()
        // Última etapa avisada de cada corte.
        val avisadas = applicationContext.getSharedPreferences("avisos_pago", Context.MODE_PRIVATE)
        val hoy = LocalDate.now()
        val zona = ZoneId.systemDefault()
        fun ms(d: LocalDate) = d.atStartOfDay(zona).toInstant().toEpochMilli()

        val tarjetas = dao.tarjetasConfig()
        AvisoEstado.revisar(applicationContext, tarjetas, hoy)
        runCatching { Alcanza.revisar(applicationContext, hoy) }.onFailure { Bitacora.falla(applicationContext, Bitacora.Area.APP, "No pude revisar si te alcanza", it) }
        for (t in tarjetas) {
            if (t.avisarDiasAntes <= 0) continue
            val ciclo = Ciclos.para(t.diaCorte, t.diaLimite, hoy)
            if (t.pagadoCorte == ciclo.ultimoCorte.toEpochDay()) continue
            val dias = Ciclos.diasEntre(hoy, ciclo.limitePago)
            val clave = EstadosTarjeta.clave(t.nombre, ciclo.ultimoCorte)
            if (!AvisoPago.toca(dias, t.avisarDiasAntes, avisadas.getInt(clave, 0))) continue

            val registrado = dao.sumaGastosTarjeta(
                t.nombre,
                ms(ciclo.periodoCerrado.start),
                ms(ciclo.periodoCerrado.endInclusive.plusDays(1)),
            )
            val cuando = AvisoPago.cuando(dias, ciclo.limitePago.dayOfMonth)
            val texto = AvisoPago.texto(cuando, EstadosTarjeta.de(t.nombre, ciclo.ultimoCorte), registrado) ?: continue
            // Solo cuenta como avisada si de verdad salió la notificación.
            if (notificar(t.nombre.hashCode(), "Paga tu ${t.nombre}", texto))
                avisadas.edit().putInt(clave, AvisoPago.etapa(dias, t.avisarDiasAntes)).apply()
        }
        return Result.success()
    }

    private fun notificar(id: Int, titulo: String, texto: String): Boolean {
        val ctx = applicationContext
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
        ) return false

        val abrir = PendingIntent.getActivity(
            ctx, id,
            Intent(ctx, MainActivity::class.java)
                .putExtra(Cobros.EXTRA_ABRIR, AvisoEstado.ABRIR_TARJETAS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_notificacion)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
        return true
    }

    companion object {
        private const val CANAL = "recordatorios_pago"

        /** Crea el canal y agenda la revisión; es seguro llamarlo en cada arranque. */
        fun programar(ctx: Context) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CANAL, "Recordatorios de pago", NotificationManager.IMPORTANCE_DEFAULT)
            )
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "recordatorio_pago",
                // UPDATE: que lo ya agendado (era cada 24 h) tome el intervalo nuevo sin perder su turno.
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<RecordatorioPagoWorker>(12, TimeUnit.HOURS).build(),
            )
        }
    }
}
