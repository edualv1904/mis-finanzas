package com.misfinanzas

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Transaccion
import com.misfinanzas.ui.dinero
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * Topes de gasto por mes calendario (apps y juegos, pedidos a domicilio). Cada compra nueva que llega por
 * notificación se compara contra su tope: avisa una vez al llegar al 80 % y, ya pasado el tope, con cada
 * compra más. Los montos se cambian en Más o tocando su barra en Inicio ([Ajustes.topes]; 0 = sin alerta).
 */
object Topes {
    class Tope(
        val id: String,
        val nombre: String,
        /** En minúsculas, para las frases: "tu tope de <frase>". */
        val frase: String,
        val detalle: String,
        val inicial: Double,
        val cuenta: (Transaccion) -> Boolean,
    )

    val APPS = Tope(
        "apps", "Apps y juegos", "apps y juegos",
        "Roblox, Supercell, TikTok, consolas y compras en Google Play.",
        1000.0,
    ) { it.categoria == Categorias.APPS }

    val DOMICILIO = Tope(
        "domicilio", "Pedidos a domicilio", "pedidos a domicilio",
        "Rappi, Uber Eats y DiDi Food.",
        1000.0,
    ) { Categorias.esDomicilio(it.comercio) }

    val todos = listOf(APPS, DOMICILIO)

    private const val ARCHIVO = "topes"
    private const val RECLASIFICADO = "reclasificado_apps_v1"
    private const val CANAL = "topes"

    class Aviso(val nivel: Int, val titulo: String, val texto: String)

    /** 0, 80 o 100 según cuánto del tope llevas. */
    fun nivel(total: Double, tope: Double): Int = when {
        tope <= 0 -> 0
        total >= tope - 0.005 -> 100
        total >= tope * 0.8 -> 80
        else -> 0
    }

    /** Lo que llevas este mes en [t] (tu parte, si fue compartido). */
    fun total(t: Tope, gastos: List<Transaccion>): Double =
        gastos.filter { it.tipo == Tipos.GASTO && t.cuenta(it) }.sumOf { it.mio }

    /**
     * Qué decir tras una compra de [compra] en [comercio] que deja el mes en [total]. [nivelAvisado] es
     * hasta dónde ya avisó este mes: el 80 % se dice una sola vez; pasado el tope, cada compra avisa.
     */
    fun aviso(t: Tope, total: Double, tope: Double, nivelAvisado: Int, comercio: String, compra: Double): Aviso? {
        fun d(x: Double) = dinero(x, mostrar = true)
        val compraTxt = "$comercio ${d(compra)}"
        return when (nivel(total, tope)) {
            100 -> Aviso(
                100,
                "Te pasaste de tu tope de ${t.frase}",
                "$compraTxt · llevas ${d(total)} este mes, ${d(total - tope)} arriba de tu tope de ${d(tope)}.",
            )
            80 -> if (nivelAvisado >= 80) null else Aviso(
                80,
                "Ya vas en el 80 % de tu tope de ${t.frase}",
                "$compraTxt · llevas ${d(total)} de ${d(tope)}; te quedan ${d(tope - total)} este mes.",
            )
            else -> null
        }
    }

    fun rango(mes: YearMonth, zona: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> =
        mes.atDay(1).atStartOfDay(zona).toInstant().toEpochMilli() to
            mes.plusMonths(1).atDay(1).atStartOfDay(zona).toInstant().toEpochMilli()

    /** Llamar después de guardar un movimiento nuevo de una notificación. */
    suspend fun revisar(ctx: Context, nueva: Transaccion) {
        if (nueva.tipo != Tipos.GASTO || !nueva.enPesos) return
        val aplican = todos.filter { it.cuenta(nueva) }
        if (aplican.isEmpty()) return
        Ajustes.cargar(ctx)
        val zona = ZoneId.systemDefault()
        val mes = YearMonth.from(Instant.ofEpochMilli(nueva.fecha).atZone(zona))
        if (mes != YearMonth.now(zona)) return

        val (desde, hasta) = rango(mes, zona)
        val gastos = FinanzasDb.get(ctx).dao().gastosRango(desde, hasta)
        val prefs = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
        for (t in aplican) {
            val tope = Ajustes.tope(t)
            if (tope <= 0) continue
            val avisado = if (prefs.getString("mes_${t.id}", null) == mes.toString()) prefs.getInt("nivel_${t.id}", 0) else 0
            val aviso = aviso(t, total(t, gastos), tope, avisado, nueva.comercio, nueva.mio) ?: continue
            notificar(ctx, 7_000 + todos.indexOf(t), aviso.titulo, aviso.texto)
            prefs.edit().putString("mes_${t.id}", mes.toString()).putInt("nivel_${t.id}", maxOf(avisado, aviso.nivel)).apply()
        }
    }

    /**
     * Una sola vez: pasa a "Apps y juegos" los gastos viejos que ahora caen en esa regla (estaban en
     * Entretenimiento, Otros o Súper). Respeta las categorías que elegiste a mano.
     */
    suspend fun reclasificarUnaVez(ctx: Context) {
        val prefs = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
        if (prefs.getBoolean(RECLASIFICADO, false)) return
        val dao = FinanzasDb.get(ctx).dao()
        val ids = dao.gastosFueraDe(Categorias.APPS)
            .filter { Categorias.adivinar(it.comercio) == Categorias.APPS }
            .map { it.id }
        ids.chunked(500).forEach { dao.cambiarCategoria(it, Categorias.APPS) }
        prefs.edit().putBoolean(RECLASIFICADO, true).apply()
        Log.i("Topes", "Pasados ${ids.size} gastos a ${Categorias.APPS}")
    }

    /** También lo usan [Presupuesto], [Documentos] y [Alcanza]. [abrirEn]: pantalla que se abre al tocarlo (null = Inicio). */
    internal fun notificar(ctx: Context, id: Int, titulo: String, texto: String, abrirEn: String? = null, canal: Pair<String, String> = CANAL to "Topes de gasto") {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(canal.first, canal.second, if (canal.first == CANAL) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT)
        )
        val intent = Intent(ctx, MainActivity::class.java)
        if (abrirEn != null) intent.putExtra(Cobros.EXTRA_ABRIR, abrirEn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val abrir = PendingIntent.getActivity(ctx, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, canal.first)
            .setSmallIcon(R.drawable.ic_notificacion)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}
