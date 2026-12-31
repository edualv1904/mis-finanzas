package com.misfinanzas

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.TarjetaConfig
import com.misfinanzas.data.Transaccion
import com.misfinanzas.ui.dinero
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * "¿Me alcanza?": parte de lo que tienes en la cuenta y le va sumando y restando lo que viene (quincenas,
 * tarjetas, lo que te pagan) hasta la última fecha límite de lo que ya compraste. Ante la duda, cuenta de
 * menos: lo que sale va antes que lo que entra el mismo día, y lo atrasado que te deben no se suma.
 */
object Alcanza {
    const val ABRIR = "alcanza"
    private const val ARCHIVO = "alcanza"
    private const val ID_AVISO = 7_300

    /** Con un saldo más viejo que esto, avisar sería adivinar. */
    private const val SALDO_VIGENTE_DIAS = 21L
    /** Movimientos que se leen hacia atrás (el periodo cerrado y las últimas nóminas) y hacia adelante. */
    private const val VENTANA_DIAS = 100L

    /** Lo que escribiste. [momento]: cuándo pusiste el saldo; [quincena] null = la que ve la app. */
    data class Ajuste(val saldo: Double? = null, val momento: Long = 0, val quincena: Double? = null, val otrosMes: Double = 0.0)

    /** Algo que viene y la app no sabe: positivo si entra, negativo si sale. */
    data class Extra(val id: Long, val nombre: String, val monto: Double, val fecha: LocalDate)

    data class Evento(val fecha: LocalDate, val nombre: String, val monto: Double, val detalle: String? = null, val extra: Extra? = null, val alFinal: Boolean = false)
    data class Paso(val evento: Evento, val queda: Double)

    data class Resultado(
        val hoy: LocalDate,
        val saldo: Double,
        /** Movimientos de la cuenta que la app vio después de que escribiste el saldo. */
        val vistos: Int,
        val eventos: List<Evento>,
        val hasta: LocalDate,
        /** Primera fecha límite de lo que compres hoy con tarjeta. */
        val primerPago: LocalDate,
        /** Lo que te deben de antes: no se suma. */
        val atrasado: Double,
    ) {
        val pasos: List<Paso> = eventos.sortedWith(compareBy({ it.fecha }, { it.alFinal }, { it.monto > 0 })).let { l ->
            var queda = saldo
            l.map { e -> queda += e.monto; Paso(e, queda) }
        }
        val alFinal get() = pasos.lastOrNull()?.queda ?: saldo
        /** El momento con menos dinero. */
        val bajo: Pair<LocalDate, Double> get() = pasos.minByOrNull { it.queda }?.takeIf { it.queda < saldo }?.let { it.evento.fecha to it.queda } ?: (hoy to saldo)
        /** El primer pago que ya no se completa. */
        val falla get() = pasos.firstOrNull { it.queda < -0.005 }
        val alcanza get() = saldo > -0.005 && falla == null

        /** Cómo quedaría si compras algo de [precio]; [meses] 1 = sale hoy de la cuenta. */
        fun conCompra(precio: Double, meses: Int): Resultado {
            val pagos = if (meses <= 1) listOf(Evento(hoy, "Compra", -precio))
            else Meses.montos(precio, meses).mapIndexed { k, m -> Evento(primerPago.plusMonths(k.toLong()), "Compra", -m) }
            return copy(eventos = eventos + pagos.filter { it.fecha <= hasta })
        }
    }

    // ---------- Cálculo ----------

    private fun Transaccion.dia(zona: ZoneId) = Instant.ofEpochMilli(fecha).atZone(zona).toLocalDate()

    /** El banco deposita el viernes si el día cae en fin de semana. */
    private fun habil(d: LocalDate) = if (d.dayOfWeek >= DayOfWeek.SATURDAY) d.with(TemporalAdjusters.previous(DayOfWeek.FRIDAY)) else d

    /** Mitad y fin de cada mes entre [hoy] y [hasta]. */
    private fun quincenas(hoy: LocalDate, hasta: LocalDate): List<Triple<YearMonth, Documentos.Pago, LocalDate>> =
        generateSequence(YearMonth.from(hoy)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(hasta) }
            .flatMap { m -> sequenceOf(Triple(m, Documentos.Pago.PRIMERA, habil(m.atDay(15))), Triple(m, Documentos.Pago.SEGUNDA, habil(m.atEndOfMonth()))) }
            .filter { it.third in hoy..hasta }.toList()

    /** Lo normal de una quincena: la mediana de las últimas, para que un bono no la infle. */
    fun quincenaVista(nominas: List<Documentos.Nomina>): Double? =
        nominas.filter { it.pago != Documentos.Pago.EXTRA }.takeLast(5).map { it.monto }.sorted().let { it.getOrNull((it.size - 1) / 2) }

    fun calcular(
        ajuste: Ajuste,
        extras: List<Extra>,
        movs: List<Transaccion>,
        tarjetas: List<TarjetaConfig>,
        acuerdos: List<Acuerdo>,
        cobros: List<Cobro>,
        plan: Presupuesto.Plan?,
        estado: (String, LocalDate) -> EstadosTarjeta.Estado?,
        hoy: LocalDate,
        zona: ZoneId = ZoneId.systemDefault(),
        metas: List<Metas.Estado> = emptyList(),
        recibos: List<Recibos.Recibo> = emptyList(),
        /** Depósitos que ya se ligaron a un cobro o de los que dijiste "No es esto". */
        noSonPago: Set<Long> = emptySet(),
    ): Resultado? {
        val escrito = ajuste.saldo ?: return null
        // Lo que la app vio moverse en la cuenta desde entonces mantiene el saldo al día.
        val vistos = movs.filter {
            it.tarjeta == Tarjetas.BBVA_DEBITO && it.enPesos && it.fecha > ajuste.momento && it.dia(zona) <= hoy &&
                it.fuente != "estado" && it.tipo in setOf(Tipos.INGRESO, Tipos.GASTO, Tipos.TRANSFERENCIA)
        }
        val saldo = escrito + vistos.sumOf { if (it.entro) it.monto else -it.monto }

        val ciclos = tarjetas.associateWith { Ciclos.para(it.diaCorte, it.diaLimite, hoy) }
        val hasta = ciclos.values.maxOfOrNull { it.limiteProximo } ?: hoy.plusDays(45)
        val primerPago = ciclos.values.minOfOrNull { it.limiteProximo } ?: hoy.plusMonths(1)
        val eventos = mutableListOf<Evento>()

        fun registrado(t: TarjetaConfig, dias: ClosedRange<LocalDate>) =
            movs.filter { it.tipo == Tipos.GASTO && it.tarjeta == t.nombre && it.dia(zona) in dias }.sumOf { it.pesos }
        for ((t, c) in ciclos) {
            if (t.pagadoCorte != c.ultimoCorte.toEpochDay()) {
                val e = estado(t.nombre, c.ultimoCorte)
                val monto = e?.falta ?: registrado(t, c.periodoCerrado)
                val detalle = when {
                    c.limitePago < hoy -> "Ya venció; si la pagaste, márcala en Tarjetas"
                    e == null -> "Lo que registré; pon en Tarjetas lo de tu banco"
                    else -> null
                }
                if (monto > 0.005) eventos += Evento(maxOf(c.limitePago, hoy), t.nombre, -monto, detalle)
            }
            val e = estado(t.nombre, c.proximoCorte)
            val monto = e?.falta ?: registrado(t, c.periodoActual)
            if (monto > 0.005) eventos += Evento(c.limiteProximo, t.nombre, -monto, if (e == null) "Lo que llevas de este corte" else null)
        }
        if (plan != null) {
            val r = Presupuesto.resumen(plan, movs, tarjetas.map { it.nombre }.toSet(), hoy, zona)
            if (!r.terminado && r.total.quedan > 0.005)
                eventos += Evento(primerPago, "Lo que falta de tu presupuesto", -r.total.quedan, "Si lo gastas todo")
        }

        val nominas = Documentos.nominas(movs, zona)
        val fechas = quincenas(hoy, hasta)
        for ((mes, pago, dia) in fechas) {
            val quincena = ajuste.quincena ?: Recibos.normal(recibos, pago) ?: quincenaVista(nominas) ?: continue
            if (quincena > 0 && nominas.none { it.mes == mes && it.pago == pago }) eventos += Evento(dia, "Quincena", quincena)
        }

        val porAcuerdo = cobros.groupBy { it.acuerdoId }
        val porCobrar = acuerdos.filter { it.activo }.flatMap { a ->
            Cobros.mesesHasta(YearMonth.parse(a.desde), a.meses, YearMonth.from(hasta)).mapNotNull { (mes, _) ->
                val c = porAcuerdo[a.id]?.firstOrNull { it.mes == mes.toString() }
                val dia = mes.atDay(a.dia.coerceIn(1, mes.lengthOfMonth()))
                if (c?.pagado != null || dia !in hoy..hasta) null
                else Triple(dia, a, c ?: Cobro(acuerdoId = a.id, mes = mes.toString(), numero = 0, monto = a.monto, vence = Cobros.vence(mes, a.dia, zona)))
            }
        }
        // Lo que te pagaron antes de su fecha ya está en el saldo aunque no lo hayas confirmado: no se espera otra vez.
        val inicioHoy = hoy.atStartOfDay(zona).toInstant().toEpochMilli()
        val vencidos = cobros.filter { it.pagado == null && it.vence < inicioHoy }
        val concepto = acuerdos.associate { it.id to it.concepto }
        val persona = acuerdos.associate { it.id to it.persona }
        val depositos = movs.filter { it.tipo == Tipos.INGRESO && it.enPesos && it.dia(zona) <= hoy }
        val yaLlegaron = Cobros.yaDepositados(vencidos + porCobrar.map { it.third }, depositos, noSonPago + cobros.mapNotNull { it.abonoId }, { persona[it.acuerdoId] }) { concepto[it.acuerdoId] }
        porCobrar.filter { it.third !in yaLlegaron }.groupBy { it.first to it.second.concepto.trim().lowercase() }.forEach { (k, l) ->
            val nombre = if (l.size == 1) "${l[0].second.persona} te paga" else "Te pagan ${l[0].second.concepto}"
            eventos += Evento(k.first, nombre, l.sumOf { it.third.monto }, if (l.size == 1) l[0].second.concepto else "${l.size} personas")
        }
        val atrasado = vencidos.sumOf { it.monto }

        // Se aparta al empezar cada tramo, para no contar con dinero que ya se habrá ido.
        if (ajuste.otrosMes > 0) {
            val cortes = (listOf(hoy) + fechas.map { it.third }).distinct()
            cortes.forEachIndexed { i, d ->
                val fin = cortes.getOrNull(i + 1) ?: hasta.plusDays(1)
                val monto = Math.round(ajuste.otrosMes * 12 / 365 * ChronoUnit.DAYS.between(d, fin) * 100) / 100.0
                if (monto > 0) eventos += Evento(d, "Otros gastos de la cuenta", -monto, "Hasta el ${corta(fin.minusDays(1))}", alFinal = true)
            }
        }
        extras.filter { it.fecha in hoy..hasta }.forEach { eventos += Evento(it.fecha, it.nombre, it.monto, extra = it) }
        eventos += Metas.eventos(metas, hasta)
        return Resultado(hoy, saldo, vistos.size, eventos, hasta, primerPago, atrasado)
    }

    private val fmt = DateTimeFormatter.ofPattern("d MMM", Locale("es", "MX"))
    fun corta(d: LocalDate): String = d.format(fmt).replace(".", "")

    // ---------- Guardado y aviso ----------

    private const val AVISADO = "avisado_de"

    var ajuste by mutableStateOf(Ajuste())
        private set
    var extras by mutableStateOf(emptyList<Extra>())
        private set
    private var cargado = false

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        val p = prefs(ctx)
        ajuste = Ajuste(
            p.getString("saldo", null)?.toDoubleOrNull(), p.getLong("momento", 0),
            p.getString("quincena", null)?.toDoubleOrNull(), p.getString("otros", null)?.toDoubleOrNull() ?: 0.0,
        )
        extras = p.getStringSet("extras", null).orEmpty().mapNotNull(::leer).sortedBy { it.fecha }
        cargado = true
    }

    /** Cambiar solo la quincena o los otros gastos no renueva la fecha del saldo. */
    fun guardar(ctx: Context, nuevo: Ajuste) {
        cargar(ctx)
        ajuste = nuevo
        prefs(ctx).edit().putString("saldo", nuevo.saldo?.toString()).putLong("momento", nuevo.momento)
            .putString("quincena", nuevo.quincena?.toString()).putString("otros", nuevo.otrosMes.toString()).apply()
    }

    fun guardarExtra(ctx: Context, x: Extra) = cambiarExtras(ctx, extras.filter { it.id != x.id } + x)
    fun quitarExtra(ctx: Context, id: Long) = cambiarExtras(ctx, extras.filter { it.id != id })

    private fun cambiarExtras(ctx: Context, lista: List<Extra>) {
        // Lo que ya pasó no vuelve a contar: se limpia solo.
        extras = lista.filter { it.fecha >= LocalDate.now() }.sortedBy { it.fecha }
        prefs(ctx).edit().putStringSet("extras", extras.map(::escribir).toSet()).apply()
    }

    internal fun escribir(x: Extra) = "${x.id}|${x.fecha.toEpochDay()}|${x.monto}|${x.nombre}"
    internal fun leer(s: String): Extra? {
        val p = s.split("|", limit = 4)
        return Extra(p[0].toLongOrNull() ?: return null, p.getOrNull(3) ?: return null, p[2].toDoubleOrNull() ?: return null, LocalDate.ofEpochDay(p[1].toLongOrNull() ?: return null))
    }

    suspend fun resultado(ctx: Context, hoy: LocalDate = LocalDate.now()): Resultado? {
        cargar(ctx)
        if (ajuste.saldo == null) return null
        EstadosTarjeta.cargar(ctx)
        Presupuesto.cargar(ctx)
        val dao = FinanzasDb.get(ctx).dao()
        val (desde, hasta) = Presupuesto.rango(Presupuesto.Periodo(hoy.minusDays(VENTANA_DIAS), hoy.plusDays(VENTANA_DIAS)))
        val acuerdos = dao.acuerdosActivos()
        return calcular(
            ajuste, extras, dao.observarRango(desde, hasta).first(), dao.tarjetasConfig(),
            acuerdos, acuerdos.flatMap { dao.cobrosDe(it.id) }, Presupuesto.plan, EstadosTarjeta::de, hoy, metas = Metas.estados(ctx, hoy), recibos = Recibos.run { cargar(ctx); recibos },
            // También los ligados a acuerdos que ya terminaron.
            noSonPago = Cobros.descartados(ctx) + dao.observarCobros().first().mapNotNull { it.abonoId },
        )
    }

    /**
     * De qué se avisó, para no repetirlo. Lo vencido y los otros gastos siempre caen en [hoy]: ahí cuenta de qué
     * es y no la fecha, que cambia cada día.
     */
    internal fun claveAviso(e: Evento, hoy: LocalDate) = if (e.fecha <= hoy) "hoy|${e.nombre}" else e.fecha.toString()

    /** Lo llama la revisión de pagos: avisa una vez por cada pago que no completarías. */
    suspend fun revisar(ctx: Context, hoy: LocalDate = LocalDate.now()) {
        val r = resultado(ctx, hoy) ?: return
        if (Instant.ofEpochMilli(ajuste.momento).atZone(ZoneId.systemDefault()).toLocalDate() < hoy.minusDays(SALDO_VIGENTE_DIAS)) return
        val falla = r.falla
        if (falla == null) {
            prefs(ctx).edit().remove(AVISADO).apply()
            return
        }
        val clave = claveAviso(falla.evento, hoy)
        if (prefs(ctx).getString(AVISADO, null) == clave) return
        Topes.notificar(
            ctx, ID_AVISO, "El ${corta(falla.evento.fecha)} no completarías",
            "Te faltarían ${dinero(-falla.queda, mostrar = true)} para ${falla.evento.nombre}. Revisa qué puedes mover antes de gastar más.",
            ABRIR, "alcanza" to "¿Me alcanza?",
        )
        prefs(ctx).edit().putString(AVISADO, clave).apply()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
}
