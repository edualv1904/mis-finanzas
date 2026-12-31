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
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Transaccion
import com.misfinanzas.ui.dinero
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max

/**
 * "Me deben": cobros mensuales a otras personas. Es una lista de recordatorios aparte: no cambia
 * tus movimientos ni lo que llevas gastado.
 */
object Cobros {
    private const val CANAL = "cobros"
    const val EXTRA_ABRIR = "abrir"
    const val ABRIR_COBROS = "cobros"

    /** Días de gracia después de la fecha antes de avisarte, y cada cuánto repetir el aviso. */
    const val GRACIA_DIAS = 3
    const val REPETIR_DIAS = 7
    private const val DIA_MS = 86_400_000L

    /** abonoId de un cobro que marcaste "ya no me lo debe" (sin pago de por medio). */
    const val PERDONADO = -1L

    // ---------- Cálculos (sin Android, con pruebas) ----------

    /** Meses (y su número) que ya deberían existir hasta [hasta], respetando el total del acuerdo. */
    fun mesesHasta(desde: YearMonth, meses: Int?, hasta: YearMonth): List<Pair<YearMonth, Int>> {
        if (hasta < desde) return emptyList()
        val n = (hasta.year - desde.year) * 12 + (hasta.monthValue - desde.monthValue) + 1
        val tope = if (meses == null) n else minOf(n, meses)
        return (0 until tope).map { k -> desde.plusMonths(k.toLong()) to (k + 1) }
    }

    /** "Una vez": el mes en que cae ese día (este mes si no ha pasado, si no el siguiente). */
    fun mesDeUnaVez(hoy: java.time.LocalDate, dia: Int): YearMonth =
        if (dia >= hoy.dayOfMonth) YearMonth.from(hoy) else YearMonth.from(hoy).plusMonths(1)

    /** Si este mes va en la mensualidad [actual], el acuerdo empezó [actual - 1] meses antes. */
    fun primerMes(hoy: YearMonth, actual: Int): YearMonth = hoy.minusMonths((actual - 1).coerceAtLeast(0).toLong())

    fun vence(mes: YearMonth, dia: Int, zona: ZoneId = ZoneId.systemDefault()): Long =
        mes.atDay(dia.coerceIn(1, mes.lengthOfMonth())).atTime(12, 0).atZone(zona).toInstant().toEpochMilli()

    /** El que sigue de un acuerdo al corriente, aunque su mes no haya empezado (aún no está guardado); null si ya se completó. */
    fun siguiente(a: Acuerdo, suyos: List<Cobro>, zona: ZoneId = ZoneId.systemDefault()): Cobro? {
        val desde = YearMonth.parse(a.desde)
        val mes = suyos.maxOfOrNull { YearMonth.parse(it.mes) }?.plusMonths(1) ?: desde
        val numero = (mes.year - desde.year) * 12 + (mes.monthValue - desde.monthValue) + 1
        if (a.meses != null && numero > a.meses) return null
        return Cobro(acuerdoId = a.id, mes = mes.toString(), numero = numero, monto = a.monto, vence = vence(mes, a.dia, zona))
    }

    /** Una transferencia "es" el pago si el monto casi coincide (redondeos, comisión de $1–2). */
    fun coincide(abono: Double, cobro: Double): Boolean = abs(abono - cobro) <= max(2.0, cobro * 0.02)

    /** Varios pagos en un solo depósito: al menos dos y que la suma casi coincida. */
    fun cubreVarios(abono: Double, seleccion: Collection<Cobro>): Boolean =
        seleccion.size >= 2 && coincide(abono, seleccion.sumOf { it.monto })

    /**
     * Una pareja te manda $80 por sus dos partes de Spotify: pendientes del mismo concepto y mes entre
     * los que alguna combinación de dos o más suma el depósito. No adivina quiénes (con montos iguales
     * cualquier par sirve): devuelve el grupo completo y tú eliges. Después, lo que una misma persona te
     * paga junto (la bici y la cena): por cada quien, sus pendientes más viejos.
     */
    fun gruposParaDeposito(abono: Double, pendientes: List<Cobro>, personaDe: (Cobro) -> String? = { null }, conceptoDe: (Cobro) -> String?): List<List<Cobro>> =
        (pendientes.groupBy { (conceptoDe(it) ?: "").trim().lowercase() to it.mes }.values.filter { it.size <= 12 } +
            pendientes.filter { personaDe(it) != null }.groupBy { Personas.clave(personaDe(it)!!) }.values.map { g -> g.sortedBy { it.vence }.take(12) })
            .filter { g -> g.size >= 2 && hayCombinacion(abono, g) }

    private fun hayCombinacion(abono: Double, g: List<Cobro>) = combinacion(abono, g) != null

    private fun combinacion(abono: Double, g: List<Cobro>): List<Cobro>? =
        (1 until (1 shl g.size)).asSequence()
            .map { bits -> g.filterIndexed { i, _ -> bits and (1 shl i) != 0 } }
            .firstOrNull { cubreVarios(abono, it) }

    /**
     * Pendientes que parecen ya pagados con un depósito sin confirmar: ese dinero ya está en la cuenta. Cada
     * depósito cubre un solo cobro (el que vence primero) o varios del mismo concepto o de la misma persona si suman eso.
     */
    fun yaDepositados(pendientes: List<Cobro>, ingresos: List<Transaccion>, fuera: Set<Long>, personaDe: (Cobro) -> String? = { null }, conceptoDe: (Cobro) -> String?): Set<Cobro> {
        val libres = ingresos.filter { it.id !in fuera }.sortedBy { it.fecha }.toMutableList()
        val cubiertos = mutableSetOf<Cobro>()
        for (c in pendientes.sortedBy { it.vence }) {
            val i = libres.indexOfFirst { coincide(it.monto, c.monto) && vigente(it, c) }
            if (i >= 0) { libres.removeAt(i); cubiertos += c }
        }
        for (t in libres) {
            val quedan = pendientes.filter { it !in cubiertos && vigente(t, it) }
            gruposParaDeposito(t.monto, quedan, personaDe, conceptoDe).firstOrNull()?.let { g -> cubiertos += combinacion(t.monto, g).orEmpty() }
        }
        return cubiertos
    }

    /** Un depósito muy anterior a la fecha no es de ese cobro. */
    fun vigente(t: Transaccion, c: Cobro) = t.fecha >= c.vence - 25L * DIA_MS

    /** Un depósito que parece ser el pago de alguien. [varios]: cubre a dos o más a la vez; si no, es de uno de [candidatos]. */
    data class Deposito(val t: Transaccion, val candidatos: List<Cobro>, val varios: Boolean)

    /**
     * Depósitos por confirmar, uno por movimiento: primero los que cuadran con un solo pendiente (el más
     * reciente de cada quien) y luego los que cubren a varios del mismo concepto o persona. [fuera]: movimientos
     * que ya se ligaron o de los que dijiste "No es esto".
     */
    fun depositos(pendientes: List<Cobro>, ingresos: List<Transaccion>, fuera: Set<Long>, personaDe: (Cobro) -> String? = { null }, conceptoDe: (Cobro) -> String?): List<Deposito> {
        val libres = ingresos.filter { it.id !in fuera }
        val solos = pendientes
            .mapNotNull { c -> libres.firstOrNull { coincide(it.monto, c.monto) && vigente(it, c) }?.let { it to c } }
            .groupBy({ it.first }, { it.second })
            .map { (t, l) -> Deposito(t, l, varios = false) }
        val juntos = libres.mapNotNull { t ->
            val vigentes = pendientes.filter { vigente(t, it) }
            if (vigentes.any { coincide(t.monto, it.monto) }) null
            else gruposParaDeposito(t.monto, vigentes, personaDe, conceptoDe).firstOrNull()?.let { Deposito(t, it, varios = true) }
        }
        return (solos + juntos).sortedByDescending { it.t.fecha }
    }

    private const val PREFS = "cobros"

    /** Depósitos de los que ya dijiste "No es esto" (para no volver a preguntar). */
    fun descartados(ctx: Context): Set<Long> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("no_son_pago", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    fun descartar(ctx: Context, transaccionId: Long) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet("no_son_pago", (descartados(ctx) + transaccionId).map { it.toString() }.toSet()).apply()

    fun atrasado(c: Cobro, ahora: Long): Boolean = c.pagado == null && ahora - c.vence > GRACIA_DIAS * DIA_MS

    fun toca(c: Cobro, ahora: Long): Boolean =
        atrasado(c, ahora) && (c.ultimoAviso == null || ahora - c.ultimoAviso >= REPETIR_DIAS * DIA_MS)

    /** Se archivó porque ya estaba todo pagado, no porque lo terminaras tú. */
    fun cerradoSolo(a: Acuerdo, cobros: List<Cobro>): Boolean =
        !a.activo && a.meses != null && cobros.size >= a.meses && cobros.all { it.pagado != null }

    // ---------- Base de datos ----------

    /** Crea los cobros que falten hasta este mes para cada acuerdo activo. Seguro de repetir. */
    suspend fun generar(ctx: Context) {
        val dao = FinanzasDb.get(ctx).dao()
        val hoy = YearMonth.now()
        for (a in dao.acuerdosActivos()) {
            val desde = YearMonth.parse(a.desde)
            // Un acuerdo que empieza en un mes futuro (un préstamo que te pagan el mes que entra) ya se ve.
            val nuevos = mesesHasta(desde, a.meses, maxOf(hoy, desde)).map { (mes, k) ->
                Cobro(acuerdoId = a.id, mes = mes.toString(), numero = k, monto = a.monto, vence = vence(mes, a.dia))
            }
            dao.insertarCobros(nuevos)
            // Acuerdo a meses ya completo y pagado: se archiva solo.
            if (a.meses != null && dao.cobrosDe(a.id).let { c -> c.size >= a.meses && c.all { it.pagado != null } }) {
                dao.actualizarAcuerdo(a.copy(activo = false))
            }
        }
    }

    /**
     * Da de alta un acuerdo por persona. [actual] es en qué mensualidad va este mes (1 si empieza hoy);
     * las anteriores se marcan pagadas, y la de este mes también si [esteMesPagado].
     */
    suspend fun crear(
        ctx: Context,
        personas: List<String>,
        concepto: String,
        monto: Double,
        dia: Int,
        meses: Int?,
        actual: Int,
        esteMesPagado: Boolean,
        desdeFijo: YearMonth? = null,
    ) {
        val db = FinanzasDb.get(ctx)
        val dao = db.dao()
        val desde = desdeFijo ?: primerMes(YearMonth.now(), actual)
        db.withTransaction { for (p in personas) {
            val id = dao.insertarAcuerdo(Acuerdo(persona = p, concepto = concepto, monto = monto, dia = dia, desde = desde.toString(), meses = meses))
            generar(ctx)
            for (c in dao.cobrosDe(id)) {
                if (c.numero < actual || (c.numero == actual && esteMesPagado)) dao.marcarCobro(c.id, c.vence, null)
            }
        } }
        generar(ctx)
    }

    /** Cambiaste un acuerdo: lo pendiente toma el monto y día nuevos; lo pagado no se toca. */
    suspend fun editar(ctx: Context, a: Acuerdo) {
        val db = FinanzasDb.get(ctx)
        db.withTransaction { cambiar(db.dao(), a) }
        generar(ctx)
    }

    private suspend fun cambiar(dao: com.misfinanzas.data.TransaccionDao, a: Acuerdo) {
        val antes = dao.acuerdosTodos().firstOrNull { it.id == a.id } ?: return
        val cobros = dao.cobrosDe(a.id)
        // Si se había cerrado solo (una vez, ya pagado) y ahora es cada mes o lleva más meses, vuelve a generar.
        val reabrir = cerradoSolo(antes, cobros) && (a.meses == null || cobros.size < a.meses)
        dao.actualizarAcuerdo(if (reabrir) a.copy(activo = true) else a)
        a.meses?.let { dao.borrarCobrosDespuesDe(a.id, it) }
        for (c in dao.cobrosDe(a.id).filter { it.pagado == null }) {
            // Si el monto del acuerdo no cambió, se respeta lo que corregiste en ese mes (te pagó una parte).
            dao.ajustarCobro(c.id, if (a.monto != antes.monto) a.monto else c.monto, vence(YearMonth.parse(c.mes), a.dia))
        }
    }

    /** Marca un cobro ([pagado] null = deshacer). Deshacer reabre el acuerdo solo si se había cerrado por estar pagado. */
    suspend fun marcar(ctx: Context, c: Cobro, pagado: Long?, abonoId: Long?) {
        val db = FinanzasDb.get(ctx)
        val dao = db.dao()
        db.withTransaction {
            val a = dao.acuerdosTodos().firstOrNull { it.id == c.acuerdoId }
            val reabrir = pagado == null && a != null && cerradoSolo(a, dao.cobrosDe(a.id))
            dao.marcarCobro(c.id, pagado, abonoId)
            if (reabrir) dao.actualizarAcuerdo(a!!.copy(activo = true))
        }
        generar(ctx)
    }

    /**
     * Vuelve a cobrar un acuerdo que habías terminado. Si es de cada mes, los meses que estuvo parado no se deben;
     * si tiene un total de meses, lo que falta se sigue debiendo.
     */
    suspend fun reactivar(ctx: Context, a: Acuerdo) {
        val db = FinanzasDb.get(ctx)
        val dao = db.dao()
        db.withTransaction {
            val habia = dao.cobrosDe(a.id).map { it.id }.toSet()
            dao.actualizarAcuerdo(a.copy(activo = true))
            generar(ctx)
            if (a.meses == null) dao.cobrosDe(a.id).filter { it.id !in habia && YearMonth.parse(it.mes) < YearMonth.now() }
                .forEach { dao.marcarCobro(it.id, it.vence, PERDONADO) }
        }
    }

    /** Llegó una transferencia: si coincide con algo pendiente, te pregunta si es ese pago. */
    suspend fun alRecibirAbono(ctx: Context, monto: Double) {
        val dao = FinanzasDb.get(ctx).dao()
        val acuerdos = dao.observarAcuerdosUnaVez()
        val pendientes = dao.cobrosPendientes()
        val candidatos = pendientes.filter { coincide(monto, it.monto) }
            .ifEmpty { gruposParaDeposito(monto, pendientes, { acuerdos[it.acuerdoId]?.persona }) { acuerdos[it.acuerdoId]?.concepto }.flatten() }
        if (candidatos.isEmpty()) return
        val nombres = candidatos.mapNotNull { c -> acuerdos[c.acuerdoId]?.let { "${it.persona} (${it.concepto})" } }.distinct()
        notificar(
            ctx, 2,
            "¿Te pagaron? Llegó ${dinero(monto, mostrar = true)}",
            "Puede ser de ${nombres.take(3).joinToString(", ")}. Tócalo para confirmarlo en Personas.",
        )
    }

    /** Aviso aparte (no es el recordatorio de tarjetas): quién lleva días sin pagarte. */
    suspend fun avisarAtrasados(ctx: Context) {
        val dao = FinanzasDb.get(ctx).dao()
        val ahora = System.currentTimeMillis()
        val pendientes = dao.cobrosPendientes()
        if (pendientes.none { toca(it, ahora) }) return
        val atrasados = pendientes.filter { atrasado(it, ahora) }
        val acuerdos = dao.observarAcuerdosUnaVez()
        val total = atrasados.sumOf { it.monto }
        val quienes = atrasados.mapNotNull { acuerdos[it.acuerdoId]?.persona }.distinct()
        notificar(
            ctx, 1,
            "Te deben ${dinero(total, mostrar = true)}",
            quienes.take(4).joinToString(", ") + if (quienes.size > 4) " y ${quienes.size - 4} más" else "",
        )
        dao.cobrosAvisados(atrasados.map { it.id }, ahora)
    }

    private suspend fun com.misfinanzas.data.TransaccionDao.observarAcuerdosUnaVez(): Map<Long, Acuerdo> =
        acuerdosTodos().associateBy { it.id }

    private fun notificar(ctx: Context, id: Int, titulo: String, texto: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Me deben", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val abrir = PendingIntent.getActivity(
            ctx, 10 + id,
            Intent(ctx, MainActivity::class.java)
                .putExtra(EXTRA_ABRIR, ABRIR_COBROS)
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
        NotificationManagerCompat.from(ctx).notify(CANAL.hashCode() + id, n)
    }

    fun programar(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "cobros",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CobrosWorker>(12, TimeUnit.HOURS).build(),
        )
    }
}

class CobrosWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Cobros.generar(applicationContext)
        Cobros.avisarAtrasados(applicationContext)
        return Result.success()
    }
}
