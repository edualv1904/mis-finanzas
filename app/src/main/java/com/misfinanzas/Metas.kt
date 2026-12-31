package com.misfinanzas

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.misfinanzas.data.Deuda
import com.misfinanzas.data.DeudaMov
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Transaccion
import com.misfinanzas.ui.dinero
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil

/**
 * Metas: juntar para algo o terminar de pagar una deuda, apartando algo cada quincena. La app solo lleva la
 * cuenta. Una meta de deuda no guarda nada propio: avanza con los abonos de "Debo".
 */
object Metas {
    const val ABRIR = "metas"
    private const val ARCHIVO = "metas"
    private const val ID_AVISO = 7_400

    data class Meta(
        val id: Long,
        val nombre: String,
        /** Cuánto juntar; en una de deuda manda lo que diga Debo. */
        val total: Double,
        val porQuincena: Double,
        /** Desde cuándo apartar. */
        val desde: LocalDate,
        val deudaId: Long? = null,
        /** Lo apartado sigue en la cuenta de siempre: "¿Me alcanza?" no debe contar con él. */
        val enCuenta: Boolean = false,
    )

    /** Positivo si apartaste, negativo si sacaste. */
    data class Mov(val id: Long, val metaId: Long, val fecha: LocalDate, val monto: Double)

    data class Estado(val meta: Meta, val total: Double, val llevas: Double, val movs: List<Mov>, val estaQuincena: Double, val hoy: LocalDate) {
        val falta get() = (total - llevas).coerceAtLeast(0.0)
        val completa get() = total > 0 && falta < 0.005
        val fraccion get() = if (total > 0) (llevas / total).toFloat().coerceIn(0f, 1f) else 0f
        val empezo get() = quincena(hoy) >= quincena(meta.desde)
        /** Lo que todavía toca apartar esta quincena. */
        val pendiente get() = if (!empezo) 0.0 else minOf(meta.porQuincena - estaQuincena, falta).takeIf { it > 0.005 } ?: 0.0
        val llegada get() = llegadaCon(meta.porQuincena)

        /** El mes en que se completa apartando [porQuincena]; null = nunca. */
        fun llegadaCon(porQuincena: Double): YearMonth? {
            if (falta < 0.005) return YearMonth.from(hoy)
            if (porQuincena <= 0) return null
            val veces = ceil(falta / porQuincena - 1e-9).toLong()
            // Si ya cumpliste esta quincena, la cuenta sigue desde la próxima.
            val primera = if (!empezo) quincena(meta.desde) else quincena(hoy).let { if (estaQuincena > 0.005 && pendiente == 0.0) siguiente(it) else it }
            if (veces > 24 * 50) return null
            return YearMonth.from((1 until veces).fold(primera) { q, _ -> siguiente(q) })
        }
    }

    // ---------- Quincenas ----------

    /**
     * La nómina llega hasta dos días antes del 15 y de fin de mes: la quincena corre del 13 al 26 y del 27 al 12.
     * Si febrero termina en domingo (2027, 2038), la segunda llega el 26 y empieza ese día.
     */
    fun quincena(d: LocalDate): LocalDate = when {
        d >= segunda(YearMonth.from(d)) -> segunda(YearMonth.from(d))
        d.dayOfMonth >= 13 -> d.withDayOfMonth(13)
        else -> segunda(YearMonth.from(d).minusMonths(1))
    }

    private fun segunda(mes: YearMonth): LocalDate = minOf(mes.atDay(27), habil(mes.atEndOfMonth()))

    fun siguiente(q: LocalDate): LocalDate = if (q.dayOfMonth == 13) segunda(YearMonth.from(q)) else q.plusMonths(1).withDayOfMonth(13)

    /** El día de pago de esa quincena: 15 o fin de mes, o el viernes anterior. */
    fun diaDePago(q: LocalDate): LocalDate = habil(if (q.dayOfMonth == 13) q.withDayOfMonth(15) else YearMonth.from(q).atEndOfMonth())

    private fun habil(d: LocalDate) = if (d.dayOfWeek >= DayOfWeek.SATURDAY) d.with(TemporalAdjusters.previous(DayOfWeek.FRIDAY)) else d

    // ---------- Cálculo ----------

    fun estado(m: Meta, movs: List<Mov>, deudaMovs: List<DeudaMov>, hoy: LocalDate): Estado {
        val suyos: List<Mov>
        val total: Double
        if (m.deudaId != null) {
            val libreta = deudaMovs.filter { it.deudaId == m.deudaId }
            total = libreta.filter { it.tipo != Deudas.ABONO }.sumOf { it.monto }
            suyos = libreta.filter { it.tipo == Deudas.ABONO }.map { Mov(it.id, m.id, com.misfinanzas.ui.diaDe(it.fecha), it.monto) }
        } else {
            total = m.total
            suyos = movs.filter { it.metaId == m.id }
        }
        val q = quincena(hoy)
        return Estado(m, total, suyos.sumOf { it.monto }, suyos.sortedByDescending { it.fecha }, suyos.filter { it.fecha >= q && it.monto > 0 }.sumOf { it.monto }, hoy)
    }

    /** Para "¿Me alcanza?": lo ya apartado que sigue en la cuenta y lo que toca apartar hasta [hasta]. */
    fun eventos(estados: List<Estado>, hasta: LocalDate): List<Alcanza.Evento> = estados.flatMap { e ->
        val salen = mutableListOf<Alcanza.Evento>()
        val hoy = e.hoy
        if (e.meta.deudaId == null && e.meta.enCuenta && e.llevas > 0.005) salen += Alcanza.Evento(hoy, "Apartado: ${e.meta.nombre}", -e.llevas, "No es para gastar", alFinal = true)
        var falta = e.falta
        fun aparta(dia: LocalDate, monto: Double) {
            if (monto <= 0.005 || dia > hasta) return
            salen += Alcanza.Evento(dia, e.meta.nombre, -monto, "Lo de esta meta", alFinal = true)
            falta -= monto
        }
        if (e.pendiente > 0) aparta(maxOf(hoy, diaDePago(quincena(hoy)), e.meta.desde), e.pendiente)
        var q = if (e.empezo) siguiente(quincena(hoy)) else quincena(e.meta.desde)
        while (falta > 0.005 && e.meta.porQuincena > 0 && q <= hasta) {
            aparta(maxOf(diaDePago(q), e.meta.desde), minOf(e.meta.porQuincena, falta))
            q = siguiente(q)
        }
        salen
    }

    fun texto(tocan: List<Estado>, mostrar: Boolean = true): String =
        tocan.map { "${dinero(it.pendiente, mostrar)} para ${it.meta.nombre}" }.let { l -> if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString(", ") + " y " + l.last() }

    // ---------- Guardado ----------

    var metas by mutableStateOf(emptyList<Meta>())
        private set
    var movs by mutableStateOf(emptyList<Mov>())
        private set
    private var cargado = false

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        val p = prefs(ctx)
        metas = p.getStringSet("metas", null).orEmpty().mapNotNull(::leerMeta).sortedBy { it.id }
        movs = p.getStringSet("movs", null).orEmpty().mapNotNull(::leerMov)
        cargado = true
    }

    fun guardar(ctx: Context, m: Meta) { cargar(ctx); escribir(ctx, metas.filter { it.id != m.id } + m, movs) }
    fun quitar(ctx: Context, id: Long) { cargar(ctx); escribir(ctx, metas.filter { it.id != id }, movs.filter { it.metaId != id }) }
    fun quitarMov(ctx: Context, id: Long) { cargar(ctx); escribir(ctx, metas, movs.filter { it.id != id }) }

    @Synchronized
    private fun escribir(ctx: Context, nuevas: List<Meta>, nuevos: List<Mov>) {
        metas = nuevas.sortedBy { it.id }
        movs = nuevos
        prefs(ctx).edit().putStringSet("metas", metas.map(::texto).toSet()).putStringSet("movs", movs.map(::texto).toSet()).apply()
    }

    /** En una de ahorro queda aquí; en una de deuda es un abono en Debo. */
    suspend fun apartar(ctx: Context, m: Meta, monto: Double, dia: LocalDate = LocalDate.now()) {
        cargar(ctx)
        if (m.deudaId != null) FinanzasDb.get(ctx).dao().insertarDeudaMov(DeudaMov(deudaId = m.deudaId, fecha = Deudas.mediodia(dia), monto = monto, tipo = Deudas.ABONO, nota = "Meta"))
        else escribir(ctx, metas, movs + Mov((movs.maxOfOrNull { it.id } ?: 0) + 1, m.id, dia, monto))
    }

    internal fun texto(m: Meta) = listOf(m.id, m.total, m.porQuincena, m.desde.toEpochDay(), m.deudaId ?: "", m.enCuenta, m.nombre).joinToString("|")
    internal fun texto(x: Mov) = "${x.id}|${x.metaId}|${x.fecha.toEpochDay()}|${x.monto}"
    internal fun leerMeta(s: String): Meta? = runCatching {
        val p = s.split("|", limit = 7)
        Meta(p[0].toLong(), p[6], p[1].toDouble(), p[2].toDouble(), LocalDate.ofEpochDay(p[3].toLong()), p[4].toLongOrNull(), p[5].toBoolean())
    }.getOrNull()
    internal fun leerMov(s: String): Mov? = runCatching { s.split("|").let { p -> Mov(p[0].toLong(), p[1].toLong(), LocalDate.ofEpochDay(p[2].toLong()), p[3].toDouble()) } }.getOrNull()

    /** Sin las de una deuda que ya se borró de Debo. */
    suspend fun estados(ctx: Context, hoy: LocalDate): List<Estado> {
        cargar(ctx)
        val dao = FinanzasDb.get(ctx).dao()
        return metas.mapNotNull { m ->
            if (m.deudaId != null && dao.deudaPorId(m.deudaId) == null) null
            else estado(m, movs, m.deudaId?.let { dao.movsDe(it) }.orEmpty(), hoy)
        }
    }

    /** Tras guardar un movimiento: si es la nómina, recuerda qué apartar. */
    suspend fun revisar(ctx: Context, nuevo: Transaccion, hoy: LocalDate = LocalDate.now()) {
        if (!Documentos.esNomina(nuevo) || com.misfinanzas.ui.diaDe(nuevo.fecha) < hoy.minusDays(2)) return
        val tocan = estados(ctx, hoy).filter { it.pendiente > 0 }
        if (tocan.isEmpty()) return
        Topes.notificar(ctx, ID_AVISO, "Llegó tu quincena: aparta ${dinero(tocan.sumOf { it.pendiente }, mostrar = true)}", texto(tocan) + ".", ABRIR, "metas" to "Metas")
    }

    /** Deudas que todavía no son una meta. */
    fun libres(deudas: List<Deuda>) = deudas.filter { d -> d.activa && metas.none { it.deudaId == d.id } }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
}
