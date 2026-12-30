package com.misfinanzas

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Transaccion
import com.misfinanzas.ui.dinero
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Cuánto quieres gastar con tarjeta de crédito entre dos fechas, repartido por grupos. Cuenta solo compras
 * nuevas y solo tu parte: las mensualidades y los intereses ya estaban comprometidos. Vive en
 * SharedPreferences (no es un movimiento) y es estado de Compose, como [Ajustes].
 */
object Presupuesto {
    private const val ARCHIVO = "presupuesto"
    const val ABRIR = "presupuesto"

    /** Suscripciones que por categoría caerían en Entretenimiento o Compras, pero se cobran solas cada mes. */
    private val suscripcion = Regex("""SPOTIFY|YOUTUBE|NETFLIX|DISNEY|HBO|CRUNCHYROLL|PRIMESUB""")

    enum class Grupo(val id: String, val nombre: String, @DrawableRes val icono: Int) {
        SUPER("super", "Súper", R.drawable.ic_shopping_cart),
        COMIDA("comida", "Comida fuera", R.drawable.ic_restaurant),
        COMPRAS("compras", "Compras e imprevistos", R.drawable.ic_shopping_bag),
        TRANSPORTE("transporte", "Gasolina y transporte", R.drawable.ic_local_gas_station),
        FIJOS("fijos", "Fijos", R.drawable.ic_receipt_long),
        APPS("apps", "Apps y juegos", R.drawable.ic_sports_esports),
    }

    data class Plan(
        val desde: LocalDate,
        /** Último día, incluido. Con [repetir] no se usa: cada periodo termina un día antes del siguiente. */
        val hasta: LocalDate,
        val repetir: Boolean,
        val total: Double,
        /** Por [Grupo.id]; los que faltan no tienen límite propio (cuentan solo en el total). */
        val limites: Map<String, Double>,
    )

    data class Periodo(val desde: LocalDate, val hasta: LocalDate) {
        val dias get() = ChronoUnit.DAYS.between(desde, hasta).toInt() + 1
    }

    data class Avance(val gastado: Double, val limite: Double) {
        val quedan get() = limite - gastado
        val nivel get() = Topes.nivel(gastado, limite)
        /** Pasado de verdad; gastar justo el límite no es pasarse. */
        val pasado get() = limite > 0 && gastado > limite + 0.005
        val fraccion get() = if (limite > 0) (gastado / limite).coerceIn(0.0, 1.0).toFloat() else 0f
    }

    data class Resumen(
        val periodo: Periodo,
        val hoy: LocalDate,
        val total: Avance,
        val grupos: Map<Grupo, Avance>,
    ) {
        val porEmpezar get() = hoy < periodo.desde
        val terminado get() = hoy > periodo.hasta
        /** Días que faltan contando hoy. */
        val diasQuedan get() = when {
            terminado -> 0
            porEmpezar -> periodo.dias
            else -> ChronoUnit.DAYS.between(hoy, periodo.hasta).toInt() + 1
        }
        val porDia get() = if (diasQuedan == 0) 0.0 else total.quedan.coerceAtLeast(0.0) / diasQuedan
        /** En qué punto del periodo va hoy, de 0 a 1. */
        val tiempo get() = (1f - diasQuedan.toFloat() / periodo.dias).coerceIn(0f, 1f)
    }

    class Aviso(val titulo: String, val texto: String, val niveles: Map<String, Int>)

    var plan by mutableStateOf<Plan?>(null)
        private set
    private var cargado = false

    // ---------- Cuentas ----------

    fun periodo(p: Plan, hoy: LocalDate): Periodo {
        if (!p.repetir) return Periodo(p.desde, p.hasta)
        var k = ChronoUnit.MONTHS.between(p.desde, hoy).coerceAtLeast(0)
        // Se suma siempre desde la fecha original: uno que empieza el 31 no se recorre al 28 después de febrero.
        while (p.desde.plusMonths(k + 1) <= hoy) k++
        return Periodo(p.desde.plusMonths(k), p.desde.plusMonths(k + 1).minusDays(1))
    }

    fun cuenta(t: Transaccion, credito: Set<String>) =
        t.tipo == Tipos.GASTO && t.enPesos && t.fuente != Meses.FUENTE && t.categoria != Categorias.INTERESES && t.tarjeta in credito

    fun grupoDe(t: Transaccion): Grupo = when {
        suscripcion.containsMatchIn(t.comercio.uppercase()) && t.categoria != Categorias.APPS -> Grupo.FIJOS
        else -> when (t.categoria) {
            "Súper", Categorias.TIENDITAS -> Grupo.SUPER
            "Comida" -> Grupo.COMIDA
            "Gasolina", "Transporte" -> Grupo.TRANSPORTE
            "Servicios" -> Grupo.FIJOS
            Categorias.APPS -> Grupo.APPS
            else -> Grupo.COMPRAS
        }
    }

    fun porGrupo(movs: List<Transaccion>, credito: Set<String>): Map<Grupo, Double> =
        movs.filter { cuenta(it, credito) }.groupBy(::grupoDe).mapValues { e -> e.value.sumOf { it.mio } }

    fun resumen(p: Plan, movs: List<Transaccion>, credito: Set<String>, hoy: LocalDate, zona: ZoneId = ZoneId.systemDefault()): Resumen {
        val periodo = periodo(p, hoy)
        val (desde, hasta) = rango(periodo, zona)
        val gastado = porGrupo(movs.filter { it.fecha in desde until hasta }, credito)
        return Resumen(
            periodo, hoy, Avance(gastado.values.sum(), p.total),
            Grupo.entries.associateWith { Avance(gastado[it] ?: 0.0, p.limites[it.id] ?: 0.0) },
        )
    }

    fun rango(p: Periodo, zona: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> =
        p.desde.atStartOfDay(zona).toInstant().toEpochMilli() to p.hasta.plusDays(1).atStartOfDay(zona).toInstant().toEpochMilli()

    /**
     * Qué decir tras una compra del [grupo]. Cada nivel (80 % y pasarse) se avisa una vez por periodo, y si
     * tocan a la vez el total y el grupo sale un solo aviso, el del total. [avisado]: hasta dónde ya se avisó.
     */
    fun aviso(r: Resumen, grupo: Grupo, avisado: Map<String, Int>): Aviso? {
        fun d(x: Double) = dinero(x, mostrar = true)
        fun nivel(a: Avance) = if (a.pasado) 100 else if (a.nivel >= 80) 80 else 0
        val delGrupo = r.grupos.getValue(grupo)
        val nuevos = listOf(TOTAL to r.total, grupo.id to delGrupo).filter { (id, a) -> nivel(a) > (avisado[id] ?: 0) }
        val (id, a) = nuevos.firstOrNull() ?: return null
        val de = if (id == TOTAL) "tu presupuesto" else "tu presupuesto de ${grupo.nombre.lowercase()}"
        val dias = if (r.diasQuedan == 1) "Hoy es el último día." else "Quedan ${r.diasQuedan} días."
        val niveles = nuevos.associate { (i, x) -> i to nivel(x) }
        return if (a.pasado) Aviso("Te pasaste de $de", "Llevas ${d(a.gastado)}, ${d(-a.quedan)} arriba de ${d(a.limite)}. $dias", niveles)
        else Aviso("Ya usaste el 80 % de $de", "Te quedan ${d(a.quedan)} de ${d(a.limite)}. $dias", niveles)
    }

    // ---------- Guardado ----------

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        val p = prefs(ctx)
        val total = p.getString("total", null)?.toDoubleOrNull()
        plan = if (total == null) null else Plan(
            LocalDate.ofEpochDay(p.getLong("desde", 0)), LocalDate.ofEpochDay(p.getLong("hasta", 0)), p.getBoolean("repetir", false), total,
            Grupo.entries.mapNotNull { g -> p.getString("limite_${g.id}", null)?.toDoubleOrNull()?.let { g.id to it } }.toMap(),
        )
        cargado = true
    }

    /** null lo quita. Cambiarlo olvida lo ya avisado: los límites son otros. */
    fun guardar(ctx: Context, nuevo: Plan?) {
        val e = prefs(ctx).edit().clear()
        if (nuevo != null) {
            e.putLong("desde", nuevo.desde.toEpochDay()).putLong("hasta", nuevo.hasta.toEpochDay())
                .putBoolean("repetir", nuevo.repetir).putString("total", nuevo.total.toString())
            nuevo.limites.forEach { (id, x) -> if (x > 0) e.putString("limite_$id", x.toString()) }
        }
        e.apply()
        plan = nuevo
        cargado = true
    }

    /** Llamar después de guardar un movimiento nuevo de una notificación. */
    suspend fun revisar(ctx: Context, nueva: Transaccion) {
        cargar(ctx)
        val p = plan ?: return
        val dao = FinanzasDb.get(ctx).dao()
        val credito = dao.tarjetasConfig().map { it.nombre }.toSet()
        if (!cuenta(nueva, credito)) return
        val hoy = LocalDate.now()
        val periodo = periodo(p, hoy)
        val dia = Instant.ofEpochMilli(nueva.fecha).atZone(ZoneId.systemDefault()).toLocalDate()
        if (hoy !in periodo.desde..periodo.hasta || dia !in periodo.desde..periodo.hasta) return

        val (desde, hasta) = rango(periodo)
        val r = resumen(p, dao.gastosRango(desde, hasta), credito, hoy)
        val prefs = prefs(ctx)
        val mismo = prefs.getLong("avisos_de", -1) == periodo.desde.toEpochDay()
        val ids = listOf(TOTAL) + Grupo.entries.map { it.id }
        val avisado = if (mismo) ids.associateWith { prefs.getInt("nivel_$it", 0) } else emptyMap()
        val aviso = aviso(r, grupoDe(nueva), avisado) ?: return
        Topes.notificar(ctx, ID_AVISO, aviso.titulo, aviso.texto, ABRIR)
        val e = prefs.edit().putLong("avisos_de", periodo.desde.toEpochDay())
        ids.forEach { e.putInt("nivel_$it", aviso.niveles[it] ?: avisado[it] ?: 0) }
        e.apply()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)

    const val TOTAL = "total"
    private const val ID_AVISO = 7_100
}
