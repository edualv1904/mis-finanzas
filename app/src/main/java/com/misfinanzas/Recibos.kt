package com.misfinanzas

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.misfinanzas.Documentos.Nomina
import com.misfinanzas.Documentos.Pago
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.Alcanza.corta
import com.misfinanzas.ui.dinero
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs

/**
 * Lee los recibos de nómina (XML del SAT) que se suben a Drive y los compara con lo que llegó a la cuenta, y
 * marca los estados de cuenta que ya están ahí (busca su fecha de corte dentro del PDF, sin bajarlo).
 * El permiso es de solo lectura y va aparte del respaldo; solo busca en carpetas propias: [CARPETA] y [BANCOS].
 * De cada recibo guarda fechas y montos, nunca RFC, CURP ni número de seguro.
 */
object Recibos {
    private const val ARCHIVO = "recibos"
    private const val CARPETA = "Nomina"
    /** Carpeta de Drive de cada estado de cuenta. */
    private val BANCOS = mapOf(
        Tarjetas.RAPPICARD to "Rappi", Tarjetas.NU to "Nu", Tarjetas.BBVA_CREDITO to "Bbva", Tarjetas.BANAMEX to "Banamex",
        Tarjetas.MERCADO_PAGO to "Mercadopago", Tarjetas.BBVA_DEBITO to "Bbva Debito",
    )
    private const val SCOPE = "https://www.googleapis.com/auth/drive.readonly"
    private const val ID_AVISO = 7_500
    private const val CADA_MS = 20 * 3_600_000L
    /** Un recibo pesa ~7 KB; algo mucho mayor no es un recibo. */
    private const val PESO_MAXIMO = 1_000_000L
    /** Solo se avisa que no cuadra si el recibo es de estas fechas. */
    private const val AVISAR_DIAS = 40L

    /** [id]: el del archivo en Drive. [extras]: aguinaldo, prima vacacional… [neto] incluye los vales. */
    data class Recibo(
        val id: String, val uuid: String, val pago: LocalDate, val fin: LocalDate,
        val sueldo: Double, val extras: Double, val vales: Double, val isr: Double, val imss: Double, val otras: Double,
        val neto: Double, val nombreExtra: String,
    ) {
        /** Lo que debe llegar a la cuenta: los vales se pagan en su tarjeta. */
        val deposito get() = neto - vales
        val esExtra get() = sueldo < 0.005
        val mes: YearMonth get() = YearMonth.from(fin)
        val quincena get() = if (fin.dayOfMonth <= 15) Pago.PRIMERA else Pago.SEGUNDA
    }

    // ---------- Lectura del XML ----------

    /** null si no es un recibo de nómina. */
    fun leer(id: String, xml: ByteArray): Recibo? = runCatching {
        if (String(xml, Charsets.ISO_8859_1).contains("<!DOCTYPE", ignoreCase = true)) return null
        // Con SAX y no con DOM: el DOM de Android no acepta la ü del atributo "Antigüedad" que trae todo recibo.
        val elementos = mutableListOf<Pair<String, Map<String, String>>>()
        SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().parse(
            xml.inputStream(),
            object : DefaultHandler() {
                override fun startElement(uri: String?, local: String, completo: String?, a: Attributes) {
                    elementos += local to (0 until a.length).associate { a.getLocalName(it) to a.getValue(it) }
                }
            },
        )
        fun todos(nombre: String) = elementos.filter { it.first == nombre }.map { it.second }
        fun Map<String, String>.n(a: String) = this[a]?.ifBlank { null }?.toDouble() ?: 0.0
        val (nombreRaiz, raiz) = elementos.first()
        if (nombreRaiz != "Comprobante" || raiz["TipoDeComprobante"] != "N") return null
        val nomina = todos("Nomina").single()
        val percepciones = todos("Percepcion").map { Triple(it["TipoPercepcion"], it.n("ImporteGravado") + it.n("ImporteExento"), it["Concepto"].orEmpty()) }
        val deducciones = todos("Deduccion").map { it["TipoDeduccion"] to it.n("Importe") }
        // Claves del catálogo del SAT: 001 sueldo, 029 vales de despensa; en deducciones, 001 IMSS y 002 ISR.
        val extras = percepciones.filter { it.first != "001" && it.first != "029" }
        Recibo(
            id, todos("TimbreFiscalDigital").first().getValue("UUID").uppercase(),
            LocalDate.parse(nomina.getValue("FechaPago")), LocalDate.parse(nomina.getValue("FechaFinalPago")),
            percepciones.filter { it.first == "001" }.sumOf { it.second }, extras.sumOf { it.second }, percepciones.filter { it.first == "029" }.sumOf { it.second },
            deducciones.filter { it.first == "002" }.sumOf { it.second }, deducciones.filter { it.first == "001" }.sumOf { it.second },
            deducciones.filter { it.first != "001" && it.first != "002" }.sumOf { it.second },
            raiz.n("Total"), extras.joinToString(", ") { it.third.trim().replaceFirstChar(Char::uppercase) }.replace("|", " "),
        )
    }.onFailure { e -> runCatching { Log.w("Recibos", "No entendí el XML", e) } }.getOrNull()

    // ---------- Comparación con la cuenta ----------

    private fun cerca(r: Recibo, n: Nomina) = n.fecha in r.pago.minusDays(4)..r.pago.plusDays(6)

    /** El depósito de ese recibo: el del mismo monto o, si no hay, el de su quincena. */
    fun depositoDe(r: Recibo, nominas: List<Nomina>): Nomina? {
        val posibles = nominas.filter { cerca(r, it) }
        return posibles.firstOrNull { cuadra(r, it) } ?: posibles.firstOrNull { !r.esExtra && it.mes == r.mes && it.pago == r.quincena }
    }

    fun cuadra(r: Recibo, n: Nomina) = abs(n.monto - r.deposito) < 1

    /** Qué renglón de Estados y recibos ya tiene su recibo. */
    fun porClave(recibos: List<Recibo>, nominas: List<Nomina>): Map<String, Recibo> = recibos.mapNotNull { r ->
        val clave = if (!r.esExtra) "${r.mes}|nomina|${r.quincena}"
        else depositoDe(r, nominas)?.let { n -> "${n.mes}|nomina|${if (n.pago == Pago.EXTRA) n.fecha.toString() else n.pago.toString()}" }
        clave?.let { it to r }
    }.toMap()

    /** Lo normal de esa mitad del mes: la mediana de los últimos recibos sin pagos extra; null si no hay. */
    fun normal(recibos: List<Recibo>, pago: Pago): Double? =
        recibos.filter { !it.esExtra && it.extras < 0.005 && it.quincena == pago }.sortedBy { it.fin }.takeLast(5)
            .map { it.deposito }.sorted().let { it.getOrNull((it.size - 1) / 2) }

    // ---------- Guardado ----------

    var recibos by mutableStateOf(emptyList<Recibo>())
        private set
    var activo by mutableStateOf(false)
        private set
    var ultimo by mutableStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var trabajando by mutableStateOf(false)
        private set
    /** Cuánto de los vales usas tú (0 a 100). */
    var valesMios by mutableStateOf(100)
        private set
    private var cargado = false
    private val candado = Mutex()

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        val p = prefs(ctx)
        recibos = p.getStringSet("recibos", null).orEmpty().mapNotNull(::deTexto).sortedBy { it.pago }
        activo = p.getBoolean("activo", false)
        ultimo = p.getLong("ultimo", 0)
        valesMios = p.getInt("vales_mios", 100)
        cargado = true
    }

    fun ponerValesMios(ctx: Context, porciento: Int) {
        cargar(ctx)
        valesMios = porciento.coerceIn(0, 100)
        prefs(ctx).edit().putInt("vales_mios", valesMios).apply()
    }

    /** Al apagarlo deja de leer Drive; lo ya leído se queda. */
    fun activar(ctx: Context, valor: Boolean) {
        cargar(ctx)
        activo = valor
        error = null
        prefs(ctx).edit().putBoolean("activo", valor).apply()
    }

    fun ponerError(texto: String?) { error = texto }

    internal fun aTexto(r: Recibo) = listOf(r.id, r.uuid, r.pago.toEpochDay(), r.fin.toEpochDay(), r.sueldo, r.extras, r.vales, r.isr, r.imss, r.otras, r.neto, r.nombreExtra).joinToString("|")
    internal fun deTexto(s: String): Recibo? = runCatching {
        val p = s.split("|", limit = 12)
        fun d(i: Int) = p[i].toDouble()
        Recibo(p[0], p[1], LocalDate.ofEpochDay(p[2].toLong()), LocalDate.ofEpochDay(p[3].toLong()), d(4), d(5), d(6), d(7), d(8), d(9), d(10), p[11])
    }.getOrNull()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)

    // ---------- Drive ----------

    fun pedirPermiso(ctx: Context, alTerminar: (com.google.android.gms.auth.api.identity.AuthorizationResult?, Exception?) -> Unit) =
        Respaldo.pedirPermiso(ctx, SCOPE, alTerminar)

    /** Una vez al día, desde la revisión de cada 2 horas. */
    suspend fun alDia(ctx: Context) {
        cargar(ctx)
        if (activo && System.currentTimeMillis() - ultimo > CADA_MS) sincronizar(ctx)
    }

    /** Busca recibos nuevos y los estados de [mes] y los dos anteriores. [token] null = el permiso ya dado, sin preguntar nada. */
    suspend fun sincronizar(ctx: Context, token: String? = null, mes: YearMonth = YearMonth.now()) = withContext(Dispatchers.IO) { candado.withLock {
        cargar(ctx)
        if (!activo) return@withLock
        trabajando = true
        val hecho = mutableListOf<Pair<String, Boolean>>()
        try {
            val t = token ?: Respaldo.tokenEnSilencio(ctx, SCOPE)
            error = null
            if (t == null) { error = "Google pide que vuelvas a dar permiso"; return@withLock }
            val drive = Drive(t)
            val nombres = (BANCOS.values + CARPETA).joinToString(" or ") { "name = '$it'" }
            val todas = drive.listar("($nombres) and mimeType = 'application/vnd.google-apps.folder' and 'me' in owners and trashed = false")
            marcarEstados(ctx, drive, todas, mes, hecho)
            val carpetas = todas.filter { it.nombre == CARPETA }
            if (carpetas.isEmpty()) { error = "No encontré la carpeta $CARPETA en tu Drive"; return@withLock }
            val archivos = carpetas.flatMap { drive.listar("'${it.id}' in parents and name contains '.xml' and trashed = false") }.filter { it.nombre.endsWith(".xml", ignoreCase = true) }
            val conocidos = recibos.associateBy { it.id }
            val temporal = File(ctx.cacheDir, "recibo.xml")
            var ilegibles = 0
            val nuevos = mutableListOf<Recibo>()
            val todos = try {
                archivos.mapNotNull { a ->
                    conocidos[a.id] ?: run {
                        drive.bajar(a.id, temporal)
                        val r = if (temporal.length() > PESO_MAXIMO) null else leer(a.id, temporal.readBytes())
                        if (r == null) ilegibles++ else nuevos += r
                        r
                    }
                }
            } finally {
                temporal.delete()
            }
            recibos = todos.distinctBy { it.uuid }.sortedBy { it.pago }
            ultimo = System.currentTimeMillis()
            error = if (ilegibles > 0) "No pude leer $ilegibles ${if (ilegibles == 1) "archivo" else "archivos"} de $CARPETA" else null
            prefs(ctx).edit().putStringSet("recibos", recibos.map(::aTexto).toSet()).putLong("ultimo", ultimo).apply()
            avisar(ctx, nuevos, hecho)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Recibos", "No pude leer los recibos", e)
            error = if (e is java.io.IOException) "Sin conexión; lo intento después" else "No pude leer tu Drive; lo intento después"
        } finally {
            error?.let { hecho += it to true }
            for ((texto, falla) in hecho.distinct().ifEmpty { listOf("Revisé tu Drive: nada nuevo" to false) }) Bitacora.anotar(ctx, Bitacora.Area.DRIVE, texto, falla)
            trabajando = false
        }
    } }

    private val MES_CORTO = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
    private val MES_LARGO = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")

    /**
     * La búsqueda de Drive que encuentra el estado de [tarjeta] que corta cerca de [corte] (el banco a veces lo
     * recorre un par de días). Cada banco escribe el periodo a su modo: "al 05-ene-2030", "AL 05/01/2030", "6 diciembre - 5 enero".
     */
    internal fun busqueda(tarjeta: String, corte: LocalDate, carpetas: List<String>): String {
        val fechas = (-2L..2L).map { corte.plusDays(it) }.flatMap { d ->
            when (tarjeta) {
                Tarjetas.BBVA_DEBITO -> listOf("al %02d/%02d/%d".format(d.dayOfMonth, d.monthValue, d.year))
                Tarjetas.MERCADO_PAGO -> listOf("${MES_LARGO[corte.minusMonths(1).monthValue - 1]} ${d.dayOfMonth} ${MES_LARGO[d.monthValue - 1]}")
                // "al 05-ene-2030" o "Fecha de corte: 05 ENE 2030"; Rappi abrevia septiembre como "sept".
                else -> listOfNotNull(MES_CORTO[d.monthValue - 1], "sept".takeIf { d.monthValue == 9 }).flatMap { m ->
                    listOf("al", "corte").map { "$it ${"%02d".format(d.dayOfMonth)} $m ${d.year}" }
                }
            }
        }
        val dentro = carpetas.joinToString(" or ") { "'$it' in parents" }
        // Mercado Pago no imprime el año: que no lo confunda con el del siguiente.
        val hasta = if (tarjeta == Tarjetas.MERCADO_PAGO) " and createdTime < '${corte.plusMonths(11)}T00:00:00'" else ""
        return "($dentro) and trashed = false and mimeType = 'application/pdf' and createdTime > '${corte.minusDays(2)}T00:00:00'$hasta and (" +
            fechas.joinToString(" or ") { "fullText contains '\"$it\"'" } + ")"
    }

    /** Pone la palomita a los estados que ya están en Drive. Cada uno se marca una sola vez, para poder quitársela a mano. */
    private suspend fun marcarEstados(ctx: Context, drive: Drive, carpetas: List<Respaldo.Copia>, mes: YearMonth, hecho: MutableList<Pair<String, Boolean>>) {
        Documentos.cargar(ctx)
        val hoy = LocalDate.now()
        val cortes = FinanzasDb.get(ctx).dao().tarjetasConfig().associate { it.nombre to it.diaCorte }
        val vistos = prefs(ctx).getStringSet("estados", null).orEmpty().toMutableSet()
        for (m in (0L..2L).map { mes.minusMonths(it) }) for (d in Documentos.delMes(m, cortes, emptyList())) {
            val tarjeta = d.nombre
            val suyas = carpetas.filter { it.nombre == BANCOS[tarjeta] }.map { it.id }
            val corte = m.atDay((if (tarjeta == Tarjetas.BBVA_DEBITO) Documentos.CORTE_DEBITO else cortes[tarjeta] ?: continue).coerceAtMost(m.lengthOfMonth()))
            if (d.nomina || suyas.isEmpty() || corte > hoy || d.clave in vistos || d.clave in Documentos.hechos) continue
            val nombreMes = "${MES_LARGO[m.monthValue - 1]} ${m.year}"
            if (drive.listar(busqueda(tarjeta, corte, suyas)).isEmpty()) {
                // Subiste algo después del corte y no trae esa fecha: el banco pudo cambiar el formato.
                val hasta = minOf(corte.plusDays(27), hoy.plusDays(1))
                val otros = suyas.flatMap { drive.listar("'$it' in parents and trashed = false and mimeType = 'application/pdf' and createdTime > '${corte.plusDays(1)}T06:00:00' and createdTime < '${hasta}T06:00:00'") }
                if (otros.isNotEmpty() && corte >= hoy.minusDays(27)) hecho += "Subiste un PDF a ${BANCOS[tarjeta]}, pero no reconozco el estado de $tarjeta de $nombreMes" to true
                continue
            }
            Documentos.marcar(ctx, d, true)
            hecho += "Encontré el estado de $tarjeta de $nombreMes" to false
            vistos += d.clave
            prefs(ctx).edit().putStringSet("estados", vistos.toSet()).apply()
        }
    }

    /** Texto del aviso de los recibos que no coinciden con su depósito, o null. */
    fun diferencias(nuevos: List<Recibo>, nominas: List<Nomina>, hoy: LocalDate, mostrar: Boolean = true): String? = nuevos
        .filter { it.pago >= hoy.minusDays(AVISAR_DIAS) }
        .mapNotNull { r -> depositoDe(r, nominas)?.takeIf { !cuadra(r, it) }?.let { "El recibo del ${corta(r.pago)} dice ${dinero(r.deposito, mostrar)} y te llegaron ${dinero(it.monto, mostrar)}." } }
        .takeIf { it.isNotEmpty() }?.joinToString(" ")

    private suspend fun avisar(ctx: Context, nuevos: List<Recibo>, hecho: MutableList<Pair<String, Boolean>>) {
        val hoy = LocalDate.now()
        val desde = hoy.minusDays(AVISAR_DIAS + 10).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val nominas = Documentos.nominas(FinanzasDb.get(ctx).dao().ingresosDesde(desde))
        nuevos.filter { it.pago >= hoy.minusDays(AVISAR_DIAS) }.forEach { r ->
            val n = depositoDe(r, nominas)
            hecho += "Leí el recibo del ${corta(r.pago)}: ${if (n == null) "no veo su depósito" else if (cuadra(r, n)) "cuadra" else "no cuadra"}" to (n != null && !cuadra(r, n))
        }
        nuevos.count { it.pago < hoy.minusDays(AVISAR_DIAS) }.let { if (it > 0) hecho += "Leí $it recibos anteriores" to false }
        val texto = diferencias(nuevos, nominas, hoy) ?: return
        Topes.notificar(ctx, ID_AVISO, "Tu nómina no cuadra", texto, Documentos.ABRIR, "documentos" to "Estados y recibos")
    }
}
