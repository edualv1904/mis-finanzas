package com.misfinanzas

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Transaccion
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Lista de lo que hay que subir a Drive cada mes: estados de cuenta y recibos de nómina, con una palomita que
 * se pone a mano. El sábado después de cada nómina recuerda lo que falta. Vive en SharedPreferences.
 */
object Documentos {
    const val ABRIR = "documentos"
    private const val ARCHIVO = "documentos"
    private const val HECHOS = "hechos"
    private const val ENLACE = "enlace_recibos"
    private const val AVISADO = "sabado_avisado"
    private const val ID_AVISO = 7_200

    /** La nómina entra a débito como un "Abono a cuenta" cualquiera: se reconoce por el tamaño. */
    const val NOMINA_MINIMA = 10_000.0

    /** El sábado, desde esta hora; si el teléfono estaba apagado, todavía avisa hasta el lunes. */
    private const val HORA = 10
    private const val GRACIA_DIAS = 2L

    /** Lo que lleva más tiempo sin palomita ya no se recuerda (se sigue viendo en la lista). */
    private const val RECORDAR_DIAS = 35L

    /** Día en que corta la cuenta de débito (de ejemplo: pon el tuyo, del 1 al 28); se publica unos días después. */
    const val CORTE_DEBITO = 25
    private const val ESPERA_DEBITO = 3L

    enum class Pago { PRIMERA, SEGUNDA, EXTRA }

    data class Nomina(val mes: YearMonth, val pago: Pago, val fecha: LocalDate, val monto: Double)

    /** [listo]: desde cuándo se puede bajar; null = todavía no llega esa nómina. */
    data class Documento(val clave: String, val nombre: String, val nomina: Boolean, val listo: LocalDate?) {
        fun disponible(hoy: LocalDate) = listo != null && listo <= hoy
    }

    /** Claves de lo que ya tiene palomita. */
    var hechos by mutableStateOf(emptySet<String>())
        private set

    /** Página de donde se bajan los recibos. Trae el identificador del perfil: se pega en la app, nunca va en el código. */
    var enlace by mutableStateOf<String?>(null)
        private set
    private var cargado = false

    // ---------- Cuentas ----------

    fun esNomina(t: Transaccion) =
        t.tipo == Tipos.INGRESO && t.enPesos && t.tarjeta == Tarjetas.BBVA_DEBITO && t.monto >= NOMINA_MINIMA

    /**
     * A qué quincena toca cada depósito: a mitad de mes es la primera; a fin de mes, o en los primeros días del
     * siguiente, la segunda. Otro en la misma quincena o fuera de esas fechas es un pago extra (aguinaldo, bono).
     */
    fun nominas(ingresos: List<Transaccion>, zona: ZoneId = ZoneId.systemDefault()): List<Nomina> {
        val vistas = mutableSetOf<Pair<YearMonth, Pago>>()
        return ingresos.filter(::esNomina).sortedBy { it.fecha }.map { t ->
            val dia = Instant.ofEpochMilli(t.fecha).atZone(zona).toLocalDate()
            val mes = YearMonth.from(dia)
            val toca = when (dia.dayOfMonth) {
                in 10..20 -> mes to Pago.PRIMERA
                in 24..31 -> mes to Pago.SEGUNDA
                in 1..5 -> mes.minusMonths(1) to Pago.SEGUNDA
                else -> null
            }
            if (toca != null && vistas.add(toca)) Nomina(toca.first, toca.second, dia, t.monto) else Nomina(mes, Pago.EXTRA, dia, t.monto)
        }
    }

    /** Todo lo de [mes]: un estado por tarjeta (el que corta ese mes), el de débito y los recibos. */
    fun delMes(mes: YearMonth, cortes: Map<String, Int>, nominas: List<Nomina>): List<Documento> {
        val estados = cortes.toSortedMap().map { (tarjeta, dia) ->
            val corte = mes.atDay(dia.coerceIn(1, mes.lengthOfMonth()))
            Documento("$mes|estado|$tarjeta", tarjeta, false, corte.plusDays(AvisoEstado.ESPERA))
        } + Documento("$mes|estado|${Tarjetas.BBVA_DEBITO}", Tarjetas.BBVA_DEBITO, false, mes.atDay(CORTE_DEBITO).plusDays(ESPERA_DEBITO))
        val suyas = nominas.filter { it.mes == mes }
        fun recibo(p: Pago, nombre: String) = Documento("$mes|nomina|$p", nombre, true, suyas.firstOrNull { it.pago == p }?.fecha)
        val extras = suyas.filter { it.pago == Pago.EXTRA }.map { Documento("$mes|nomina|${it.fecha}", "Pago extra del día ${it.fecha.dayOfMonth}", true, it.fecha) }
        return estados + recibo(Pago.PRIMERA, "Primera quincena") + recibo(Pago.SEGUNDA, "Segunda quincena") + extras
    }

    /** Lo que ya salió, no tiene palomita y todavía vale la pena recordar. */
    fun pendientes(hoy: LocalDate, cortes: Map<String, Int>, nominas: List<Nomina>, hechos: Set<String>): List<Documento> =
        (2L downTo 0L).flatMap { delMes(YearMonth.from(hoy).minusMonths(it), cortes, nominas) }
            .filter { it.disponible(hoy) && it.clave !in hechos && it.listo!! >= hoy.minusDays(RECORDAR_DIAS) }

    /** El sábado que toca avisar ahora, o null. [avisado]: el último sábado del que ya se avisó. */
    fun sabadoQueToca(ahora: LocalDateTime, nominas: List<Nomina>, avisado: LocalDate?): LocalDate? =
        nominas.map { it.fecha.with(TemporalAdjusters.next(DayOfWeek.SATURDAY)) }.lastOrNull { s ->
            ahora >= s.atTime(HORA, 0) && ahora.toLocalDate() <= s.plusDays(GRACIA_DIAS) && (avisado == null || s > avisado)
        }

    fun texto(faltan: List<Documento>): String {
        val (recibos, estados) = faltan.partition { it.nomina }
        return listOfNotNull(
            recibos.takeIf { it.isNotEmpty() }?.let { r -> (if (r.size == 1) "Recibo de nómina: " else "Recibos de nómina: ") + r.joinToString(", ") { it.nombre.lowercase() } },
            estados.takeIf { it.isNotEmpty() }?.let { e -> (if (e.size == 1) "Estado de cuenta: " else "Estados de cuenta: ") + e.joinToString(", ") { it.nombre } },
        ).joinToString(". ") + "."
    }

    // ---------- Guardado y aviso ----------

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        hechos = prefs(ctx).getStringSet(HECHOS, null).orEmpty().toSet()
        enlace = prefs(ctx).getString(ENLACE, null)
        cargado = true
    }

    fun marcar(ctx: Context, d: Documento, hecho: Boolean) {
        cargar(ctx)
        hechos = if (hecho) hechos + d.clave else hechos - d.clave
        prefs(ctx).edit().putStringSet(HECHOS, hechos).apply()
    }

    /** El enlace sin espacios, o null si no es una página segura (https). */
    fun enlaceValido(texto: String): String? = texto.trim().takeIf { t ->
        t.none(Char::isWhitespace) && runCatching { java.net.URI(t.substringBefore('#')) }.getOrNull()
            ?.let { it.scheme.equals("https", ignoreCase = true) && it.host?.contains('.') == true } == true
    }

    fun guardarEnlace(ctx: Context, texto: String) {
        cargar(ctx)
        enlace = enlaceValido(texto) ?: return
        prefs(ctx).edit().putString(ENLACE, enlace).apply()
    }

    /** Lo llama la revisión de cada 2 horas. */
    suspend fun recordar(ctx: Context, ahora: LocalDateTime = LocalDateTime.now()) {
        cargar(ctx)
        val dao = FinanzasDb.get(ctx).dao()
        val desde = ahora.toLocalDate().minusMonths(4).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val nominas = nominas(dao.ingresosDesde(desde))
        val avisado = prefs(ctx).getLong(AVISADO, -1).takeIf { it >= 0 }?.let(LocalDate::ofEpochDay)
        val sabado = sabadoQueToca(ahora, nominas, avisado) ?: return
        // Por si subiste el recibo hace un rato.
        Recibos.sincronizar(ctx)
        val conRecibo = Recibos.porClave(Recibos.recibos, nominas).keys
        val faltan = pendientes(ahora.toLocalDate(), dao.tarjetasConfig().associate { it.nombre to it.diaCorte }, nominas, hechos + conRecibo)
        if (faltan.isNotEmpty()) Topes.notificar(ctx, ID_AVISO, "Ya puedes subir tus documentos", texto(faltan), ABRIR, "documentos" to "Estados y recibos")
        prefs(ctx).edit().putLong(AVISADO, sabado.toEpochDay()).apply()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
}
