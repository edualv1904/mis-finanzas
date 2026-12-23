package com.misfinanzas

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.TarjetaConfig
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Avisa que ya salió el estado de cuenta de una tarjeta, una vez por corte. Nu y Mercado Pago lo mandan como
 * notificación; BBVA, Rappi y Banamex no: a esas se les avisa unos días después del corte.
 */
object AvisoEstado {
    const val ABRIR_TARJETAS = "tarjetas"
    private const val CANAL = "estados_cuenta"

    /** Días después del corte para avisar por fecha: antes puede que el banco todavía no lo publique… */
    const val ESPERA = 2L
    /** …y después ya no es novedad. */
    const val HASTA = 9L

    private val listo = Regex(
        """estado de cuenta(?!\p{L})[^.\n]{0,40}(?:disponible|list[oa]|lleg[oó]|se gener[oó])|""" +
            """(?:ya (?:tienes|puedes (?:ver|consultar|descargar))|lleg[oó]|consulta|descarga)[^.\n]{0,25}estado de cuenta(?!\p{L})|""" +
            """cort[oó] el resumen de movimientos""",
        RegexOption.IGNORE_CASE,
    )
    /** El de la cuenta de débito no es de una tarjeta de crédito. */
    private val debito = Regex("""d[eé]bito|n[oó]mina|ahorro|cuenta\s*\*\s?\d""", RegexOption.IGNORE_CASE)

    /** Tarjeta de la que habla el aviso, o null si no es de un estado de cuenta listo. */
    fun tarjeta(fuente: String, titulo: String, texto: String): String? {
        val todo = "$titulo\n$texto"
        if (!listo.containsMatchIn(todo) || debito.containsMatchIn(todo)) return null
        return when (fuente) {
            NuParser.id -> Tarjetas.NU
            MercadoPagoParser.id -> Tarjetas.MERCADO_PAGO
            BbvaParser.id -> Tarjetas.BBVA_CREDITO
            RappiParser.id -> Tarjetas.RAPPICARD
            BanamexParser.id -> Tarjetas.BANAMEX
            else -> null
        }
    }

    /** Sin aviso del banco: ¿ya toca avisar por la fecha de corte? */
    fun tocaPorFecha(corte: LocalDate, hoy: LocalDate) = Ciclos.diasEntre(corte, hoy) in ESPERA..HASTA

    private val fmt = DateTimeFormatter.ofPattern("d 'de' MMMM", Locale("es", "MX"))

    fun texto(limite: LocalDate): String =
        "Pon en Tarjetas cuánto te toca pagar (vence el ${limite.format(fmt)})" + " y descarga el PDF de la app del banco."

    /** Llegó una notificación del banco. Devuelve true si era de un estado de cuenta. */
    fun reconoce(fuente: String?, titulo: String, texto: String) = fuente != null && tarjeta(fuente, titulo, texto) != null

    suspend fun alRecibir(ctx: Context, fuente: String, titulo: String, texto: String, fecha: Long) {
        val nombre = tarjeta(fuente, titulo, texto) ?: return
        val t = FinanzasDb.get(ctx).dao().tarjetasConfig().firstOrNull { it.nombre == nombre } ?: return
        // Dos días de margen: Nu avisa el mismo día del corte, cuando para la app el periodo sigue abierto.
        val dia = Instant.ofEpochMilli(fecha).atZone(ZoneId.systemDefault()).toLocalDate().plusDays(2)
        val ciclo = Ciclos.para(t.diaCorte, t.diaLimite, dia)
        // Una notificación vieja que sigue en la barra no es novedad.
        if (Ciclos.diasEntre(ciclo.ultimoCorte, LocalDate.now()) > HASTA) return
        avisar(ctx, t, ciclo, "Ya está tu estado de cuenta de $nombre")
    }

    /** Para los bancos que no avisan (o si se perdió el aviso). Lo llama la revisión de pagos. */
    fun revisar(ctx: Context, tarjetas: List<TarjetaConfig>, hoy: LocalDate) {
        for (t in tarjetas) {
            if (t.avisarDiasAntes <= 0) continue
            val ciclo = Ciclos.para(t.diaCorte, t.diaLimite, hoy)
            if (!tocaPorFecha(ciclo.ultimoCorte, hoy) || t.pagadoCorte == ciclo.ultimoCorte.toEpochDay()) continue
            if (EstadosTarjeta.de(t.nombre, ciclo.ultimoCorte) != null) continue // ya lo viste: pusiste el monto
            avisar(ctx, t, ciclo, "Ya debería estar tu estado de cuenta de ${t.nombre}")
        }
    }

    @Synchronized
    private fun avisar(ctx: Context, t: TarjetaConfig, ciclo: Ciclo, titulo: String) {
        val avisados = ctx.getSharedPreferences("avisos_pago", Context.MODE_PRIVATE)
        val clave = "estado|${EstadosTarjeta.clave(t.nombre, ciclo.ultimoCorte)}"
        if (avisados.getBoolean(clave, false)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Estados de cuenta", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val id = CANAL.hashCode() + t.nombre.hashCode()
        val texto = texto(ciclo.limitePago)
        val abrir = PendingIntent.getActivity(
            ctx, id,
            Intent(ctx, MainActivity::class.java)
                .putExtra(Cobros.EXTRA_ABRIR, ABRIR_TARJETAS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        NotificationManagerCompat.from(ctx).notify(
            id,
            NotificationCompat.Builder(ctx, CANAL)
                .setSmallIcon(R.drawable.ic_notificacion)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
                .setContentIntent(abrir)
                .setAutoCancel(true)
                .build(),
        )
        avisados.edit().putBoolean(clave, true).apply()
    }
}
