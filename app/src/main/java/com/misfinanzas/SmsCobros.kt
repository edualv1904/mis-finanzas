package com.misfinanzas

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Transaccion
import com.misfinanzas.ui.diaDe
import com.misfinanzas.ui.dinero
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Recordatorio de cobro por SMS, opcional por persona: el día que toca y cada semana hasta que pague, sin abrir la
 * app. Ante la duda no se manda: si llegó un depósito que parece suyo o si el lector de avisos está callado, espera.
 * Todo vive en SharedPreferences por [Personas.clave]; la CLABE y los teléfonos nunca van en el código.
 */
object SmsCobros {
    private const val ARCHIVO = "sms_cobros"
    private const val CANAL = "sms_cobros"
    const val TOPE = 4
    const val CADA_DIAS = 7L
    private val HORAS = 10..19
    private const val DIA_MS = 86_400_000L

    data class Config(
        val activo: Boolean = false,
        /** Cómo lo saludas; puede no ser el nombre que tiene en la app. */
        val nombre: String,
        val telefono: String,
        val conClabe: Boolean = true,
        /** Marcar el pago solo, sin preguntar, cuando el depósito es exacto. */
        val confirmarSolo: Boolean = false,
        /** Desde cuándo está activo: los depósitos de antes no se confirman solos. */
        val desde: Long = 0,
        /** No mandar antes de este día. */
        val pausa: LocalDate? = null,
        /** Textos propios; vacío = el normal ([PRIMERO], [LUEGO]). */
        val primero: String = "",
        val luego: String = "",
        /** Acuerdos que no se le cobran por SMS. */
        val sin: Set<Long> = emptySet(),
    )

    var personas by mutableStateOf(emptyMap<String, Config>())
        private set
    var clabe by mutableStateOf("")
        private set
    private var cargado = false
    private val candado = Mutex()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)

    // ---------- Cálculos (sin Android, con pruebas) ----------

    /** Dígitos y dígito verificador: un número mal escrito mandaría el dinero a otro lado. */
    fun clabeValida(c: String): Boolean {
        if (c.length != 18 || !c.all { it in '0'..'9' }) return false
        val suma = (0 until 17).sumOf { i -> (c[i] - '0') * intArrayOf(3, 7, 1)[i % 3] % 10 }
        return (10 - suma % 10) % 10 == c[17] - '0'
    }

    private val bancos = mapOf(
        "002" to "Banamex", "012" to "BBVA", "014" to "Santander", "021" to "HSBC", "044" to "Scotiabank",
        "127" to "Banco Azteca", "638" to "Nu", "722" to "Mercado Pago",
    )
    fun banco(c: String): String? = bancos[c.take(3)]

    /** Diez dígitos de México como "+52…", o null si no parece un teléfono. */
    fun telefono(texto: String): String? {
        val d = texto.filter(Char::isDigit)
        return when {
            d.length == 10 -> "+52$d"
            d.length == 12 && d.startsWith("52") -> "+$d"
            d.length == 13 && d.startsWith("521") -> "+52${d.drop(3)}"
            else -> null
        }
    }

    /** Con á, í, ó o ú el SMS cambia de alfabeto y cuesta más del doble. La ñ y la é sí caben. */
    fun sinAcentos(s: String) = s.map { "áíóúÁÍÓÚ".indexOf(it).let { i -> if (i >= 0) "aiouAIOU"[i] else it } }.joinToString("")

    /** Lo que toca cobrarle hoy, o null. [pendientes]: los suyos sin pagar ni depósito a la vista. */
    fun toca(pendientes: List<Cobro>, enviados: (Cobro) -> Int, ultimo: LocalDate?, hoy: LocalDate): List<Cobro>? {
        if (ultimo != null && Ciclos.diasEntre(ultimo, hoy) < CADA_DIAS) return null
        return pendientes.filter { diaDe(it.vence) <= hoy && enviados(it) < TOPE }.ifEmpty { null }
    }

    private val fmt = DateTimeFormatter.ofPattern("d 'de' MMMM", Locale("es", "MX"))

    const val PRIMERO = "Hola {nombre}, te recuerdo {cobro}. {clabe} Gracias!"
    const val LUEGO = "Hola {nombre}, siguen pendientes {cobro}. {clabe} Si ya pagaste, avísame. Gracias!"

    private fun juntar(l: List<String>) = if (l.size < 2) l.joinToString("") else l.dropLast(1).joinToString(", ") + " y " + l.last()

    /** Una sola cosa: "los $500.00 de Bici (pago 5 de 10), que tocan hoy". Varias: el total y cuánto es de cada una. */
    private fun desglose(cobros: List<Pair<Cobro, Acuerdo>>, hoy: LocalDate, mostrar: Boolean): String {
        val total = dinero(cobros.sumOf { it.first.monto }, mostrar)
        val partes = cobros.sortedBy { it.first.vence }.groupBy({ it.second }, { it.first }).toList()
        fun cuales(a: Acuerdo, l: List<Cobro>) = when {
            a.meses == null -> " (${juntar(l.map { YearMonth.parse(it.mes).format(DateTimeFormatter.ofPattern("MMMM", Locale("es", "MX"))) })})"
            a.meses > 1 -> " (${if (l.size == 1) "pago" else "pagos"} ${juntar(l.map { "${it.numero}" })} de ${a.meses})"
            else -> ""
        }
        val (a, l) = partes.first()
        if (partes.size > 1) return "$total: " + juntar(partes.map { (a, l) -> "${a.concepto.trim()} ${dinero(l.sumOf { it.monto }, mostrar)}${cuales(a, l)}" })
        val dia = diaDe(l.first().vence)
        val cuando = if (l.size > 1) "" else if (dia == hoy) ", que tocan hoy" else ", del ${dia.format(fmt)}"
        return "los $total de ${a.concepto.trim()}${cuales(a, l)}$cuando"
    }

    /** Llena la plantilla de [p] (o la normal). [mostrar]: el monto aunque estén ocultas las cantidades; lo que se manda siempre lo lleva. */
    fun mensaje(p: Config, cobros: List<Pair<Cobro, Acuerdo>>, hoy: LocalDate, primero: Boolean, clabe: String?, mostrar: Boolean = true): String {
        val datos = mapOf(
            "{nombre}" to p.nombre.trim(),
            "{cobro}" to desglose(cobros, hoy, mostrar),
            "{clabe}" to if (clabe != null && p.conClabe && clabeValida(clabe)) "CLABE $clabe" + banco(clabe)?.let { " ($it)" }.orEmpty() + "." else "",
        )
        val texto = (if (primero) p.primero else p.luego).ifBlank { if (primero) PRIMERO else LUEGO }
        return sinAcentos(datos.entries.fold(texto) { t, (k, v) -> t.replace(k, v) }.replace(Regex(" {2,}"), " ").trim())
    }

    /** Qué día saldría el siguiente mensaje si no paga, o null si ya no hay ninguno. */
    fun proximo(ctx: Context, clave: String, pendientes: List<Cobro>, hoy: LocalDate = LocalDate.now()): LocalDate? {
        val vence = pendientes.filter { enviados(ctx, it.id) < TOPE }.minOfOrNull { diaDe(it.vence) } ?: return null
        return listOfNotNull(vence, ultimo(ctx, clave)?.plusDays(CADA_DIAS), personas[clave]?.pausa, hoy).max()
    }

    /**
     * Depósitos que se pueden confirmar solos, al centavo y de alguien con [solo] activado: el pago de un solo
     * acuerdo (el que vence primero) o todo lo vencido de una persona junto. Si pudiera ser otra cosa, no.
     */
    fun exactos(depositos: List<Transaccion>, pendientes: List<Cobro>, acuerdos: Map<Long, Acuerdo>, solo: (Cobro, Transaccion) -> Boolean): List<Pair<List<Cobro>, Transaccion>> {
        val quedan = pendientes.sortedBy { it.vence }.toMutableList()
        val persona = { c: Cobro -> acuerdos[c.acuerdoId]?.persona?.let(Personas::clave) }
        return depositos.sortedBy { it.fecha }.mapNotNull { t ->
            val vigentes = quedan.filter { Cobros.vigente(t, it) }
            val suyos = vigentes.filter { Cobros.coincide(t.monto, it.monto) }
            val paga = if (suyos.isNotEmpty()) listOf(suyos.first()).takeIf { suyos.all { it.acuerdoId == suyos[0].acuerdoId } }
            else {
                val quienes = Cobros.gruposParaDeposito(t.monto, vigentes, persona) { acuerdos[it.acuerdoId]?.concepto }.flatten().map(persona).distinct()
                vigentes.filter { quienes.size == 1 && persona(it) == quienes[0] && diaDe(it.vence) <= diaDe(t.fecha) }.takeIf { it.size > 1 }
            }
            if (paga == null || abs(t.monto - paga.sumOf { it.monto }) > 0.004 || !paga.all { solo(it, t) }) return@mapNotNull null
            quedan -= paga.toSet()
            paga to t
        }
    }

    // ---------- Guardado ----------

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        val p = prefs(ctx)
        clabe = p.getString("clabe", null).orEmpty()
        personas = p.all.filterKeys { it.startsWith("p|") }.mapNotNull { (k, v) -> runCatching { k.drop(2) to leer(v as String) }.getOrNull() }.toMap()
        cargado = true
    }

    internal fun escribir(c: Config) = JSONObject().put("activo", c.activo).put("nombre", c.nombre).put("telefono", c.telefono)
        .put("conClabe", c.conClabe).put("solo", c.confirmarSolo).put("desde", c.desde).put("pausa", c.pausa?.toEpochDay() ?: -1)
        .put("primero", c.primero).put("luego", c.luego).put("sin", c.sin.joinToString(",")).toString()

    internal fun leer(s: String) = JSONObject(s).let { j ->
        Config(j.getBoolean("activo"), j.getString("nombre"), j.getString("telefono"), j.getBoolean("conClabe"), j.getBoolean("solo"), j.getLong("desde"),
            j.getLong("pausa").takeIf { it >= 0 }?.let(LocalDate::ofEpochDay), j.optString("primero"), j.optString("luego"),
            j.optString("sin").split(",").mapNotNull { it.toLongOrNull() }.toSet())
    }

    /** null = quitar lo de esa persona. */
    @Synchronized
    fun guardar(ctx: Context, clave: String, c: Config?) {
        cargar(ctx)
        val nueva = c?.copy(desde = if (c.activo && personas[clave]?.activo != true) System.currentTimeMillis() else c.desde)
        personas = if (nueva == null) personas - clave else personas + (clave to nueva)
        prefs(ctx).edit().apply { if (nueva == null) remove("p|$clave") else putString("p|$clave", escribir(nueva)) }.apply()
    }

    fun guardarClabe(ctx: Context, c: String) {
        clabe = c
        prefs(ctx).edit().putString("clabe", c).apply()
    }

    /** Si ya había algo con el nombre nuevo, se queda eso. */
    fun renombrar(ctx: Context, antes: String, ahora: String) {
        cargar(ctx)
        val c = personas[antes] ?: return
        if (antes == ahora) return
        if (ahora !in personas) guardar(ctx, ahora, c)
        ultimo(ctx, antes)?.let { prefs(ctx).edit().putLong("u|$ahora", it.toEpochDay()).apply() }
        guardar(ctx, antes, null)
    }

    fun enviados(ctx: Context, cobroId: Long) = prefs(ctx).getInt("e|$cobroId", 0)
    fun ultimo(ctx: Context, clave: String): LocalDate? = prefs(ctx).getLong("u|$clave", -1).takeIf { it >= 0 }?.let(LocalDate::ofEpochDay)

    fun hayPermiso(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    // ---------- Revisión ----------

    /** Confirma solos los depósitos exactos de quien lo tenga activado. Devuelve si confirmó alguno. */
    suspend fun confirmarExactos(ctx: Context): Boolean = candado.withLock {
        cargar(ctx)
        if (personas.values.none { it.activo && it.confirmarSolo }) return false
        val dao = FinanzasDb.get(ctx).dao()
        val acuerdos = dao.acuerdosTodos().associateBy { it.id }
        // Uno que ya se confirmó solo y deshiciste no se vuelve a confirmar.
        val yaSolos = prefs(ctx).getStringSet("confirmados", null).orEmpty()
        val fuera = noSonPago(ctx) + yaSolos.mapNotNull { it.toLongOrNull() }
        val desde = personas.values.filter { it.activo && it.confirmarSolo }.minOf { it.desde }
        val depositos = dao.ingresosDesde(desde).filter { it.enPesos && it.id !in fuera }
        val listos = exactos(depositos, dao.cobrosPendientes(), acuerdos) { c, t ->
            acuerdos[c.acuerdoId]?.let { personas[Personas.clave(it.persona)] }?.let { it.activo && it.confirmarSolo && t.fecha >= it.desde } == true
        }
        if (listos.isEmpty()) return false
        prefs(ctx).edit().putStringSet("confirmados", yaSolos + listos.map { it.second.id.toString() }).commit()
        for ((l, t) in listos) {
            l.forEach { Cobros.marcar(ctx, it, t.fecha, t.id) }
            val a = acuerdos.getValue(l.first().acuerdoId)
            val que = juntar(l.map { acuerdos.getValue(it.acuerdoId).concepto.trim() }.distinct())
            avisar(ctx, Personas.clave(a.persona), "${a.persona} te pagó ${dinero(t.monto, mostrar = true)}", "Llegó el depósito exacto de $que: ya lo marqué como pagado.")
        }
        true
    }

    private suspend fun noSonPago(ctx: Context) =
        Cobros.descartados(ctx) + FinanzasDb.get(ctx).dao().observarCobros().first().mapNotNull { it.abonoId }

    /** Lo llama la revisión de cada 2 horas. */
    suspend fun revisar(ctx: Context, ahora: LocalDateTime = LocalDateTime.now()) {
        cargar(ctx)
        if (personas.values.none { it.activo } || ahora.hour !in HORAS) return
        confirmarExactos(ctx)
        // Con el lector dormido (o sin permiso) no se sabe si ya pagó.
        if ((Escucha.calladoDesde(ctx) ?: return) > Escucha.CALLADA_MS) return
        if (!hayPermiso(ctx)) {
            Bitacora.anotar(ctx, Bitacora.Area.APP, "Falta el permiso para mandar SMS", falla = true)
            return
        }
        candado.withLock {
            val hoy = ahora.toLocalDate()
            val dao = FinanzasDb.get(ctx).dao()
            val acuerdos = dao.acuerdosActivos().associateBy { it.id }
            val pendientes = dao.cobrosPendientes().filter { it.acuerdoId in acuerdos }
            if (pendientes.isEmpty()) return
            val ingresos = dao.ingresosDesde(pendientes.minOf { it.vence } - 25 * DIA_MS).filter { it.enPesos }
            val llegaron = Cobros.yaDepositados(pendientes, ingresos, noSonPago(ctx), { acuerdos[it.acuerdoId]?.persona }) { acuerdos[it.acuerdoId]?.concepto }
            for ((clave, p) in personas) {
                if (!p.activo || p.pausa?.let { hoy < it } == true) continue
                val suyos = pendientes.filter { it !in llegaron && it.acuerdoId !in p.sin && Personas.clave(acuerdos.getValue(it.acuerdoId).persona) == clave }
                avisarTope(ctx, clave, p, suyos, hoy)
                val lista = toca(suyos, { enviados(ctx, it.id) }, ultimo(ctx, clave), hoy) ?: continue
                val texto = mensaje(p, lista.map { it to acuerdos.getValue(it.acuerdoId) }, hoy, lista.all { enviados(ctx, it.id) == 0 }, clabe)
                enviar(ctx, clave, p, lista, texto, hoy)
            }
        }
    }

    /** Una semana después del último mensaje permitido y sigue sin pagar: ya te toca hablarle a ti. */
    private fun avisarTope(ctx: Context, clave: String, p: Config, suyos: List<Cobro>, hoy: LocalDate) {
        val u = ultimo(ctx, clave) ?: return
        if (Ciclos.diasEntre(u, hoy) < CADA_DIAS) return
        val nuevos = suyos.filter { enviados(ctx, it.id) >= TOPE && !prefs(ctx).getBoolean("t|${it.id}", false) }.ifEmpty { return }
        if (avisar(ctx, clave, "${p.nombre} no ha pagado", "Ya le mandé $TOPE mensajes y no le mando más por ese pago. Mejor háblale tú.", nuevos.map { it.id }))
            prefs(ctx).edit().apply { nuevos.forEach { putBoolean("t|${it.id}", true) } }.apply()
    }

    // ---------- Envío ----------

    /** Se cuenta antes de mandar: si algo truena a medias se pierde un mensaje, pero nunca le llegan dos. */
    private fun enviar(ctx: Context, clave: String, p: Config, cobros: List<Cobro>, texto: String, hoy: LocalDate) {
        val numero = telefono(p.telefono) ?: return
        val ids = cobros.map { it.id }.toLongArray()
        val antes = ultimo(ctx, clave)?.toEpochDay() ?: -1L
        prefs(ctx).edit().apply {
            ids.forEach { putInt("e|$it", enviados(ctx, it) + 1) }
            putLong("u|$clave", hoy.toEpochDay())
        }.commit()
        val resultado = Intent(ctx, SmsCobrosReceiver::class.java).setAction(ENVIADO).putExtra(CLAVE, clave).putExtra(IDS, ids).putExtra(ANTES, antes)
        try {
            mandar(ctx, numero, texto, PendingIntent.getBroadcast(ctx, clave.hashCode(), resultado, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } catch (e: Exception) {
            noSalio(ctx, clave, ids, antes)
            Bitacora.falla(ctx, Bitacora.Area.APP, "No pude mandar un SMS", e)
        }
    }

    /** Uno a tu propio número, para ver cómo llega. No cuenta. */
    fun probar(ctx: Context, numero: String, texto: String): Boolean = runCatching { mandar(ctx, numero, texto, null) }
        .onFailure { Bitacora.falla(ctx, Bitacora.Area.APP, "No pude mandar el SMS de prueba", it) }.isSuccess

    private fun mandar(ctx: Context, numero: String, texto: String, resultado: PendingIntent?) = porAndroid(ctx, numero, texto, resultado)

    /** Se cambia en las pruebas: ahí no hay servicio de SMS. */
    internal var porAndroid: (ctx: Context, numero: String, texto: String, resultado: PendingIntent?) -> Unit = { ctx, numero, texto, resultado ->
        val sms = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
        val partes = sms.divideMessage(texto)
        if (partes.size == 1) sms.sendTextMessage(numero, null, texto, resultado, null)
        // Solo avisa la última parte: un resultado por mensaje.
        else sms.sendMultipartTextMessage(numero, null, partes, ArrayList(List(partes.size) { if (it == partes.lastIndex) resultado else null }), null)
    }

    /** No salió (sin señal, sin saldo): se descuenta y se intenta en la siguiente revisión. */
    private fun noSalio(ctx: Context, clave: String, ids: LongArray, antes: Long) = prefs(ctx).edit().apply {
        ids.forEach { putInt("e|$it", (enviados(ctx, it) - 1).coerceAtLeast(0)) }
        if (antes >= 0) putLong("u|$clave", antes) else remove("u|$clave")
    }.commit()

    internal suspend fun recibir(ctx: Context, intent: Intent, salio: Boolean) {
        cargar(ctx)
        val clave = intent.getStringExtra(CLAVE) ?: return
        val ids = intent.getLongArrayExtra(IDS) ?: return
        val nombre = personas[clave]?.nombre ?: clave
        when (intent.action) {
            ENVIADO -> if (salio) {
                Bitacora.anotar(ctx, Bitacora.Area.APP, "Mandé un recordatorio de cobro por SMS")
                avisar(ctx, clave, "Le mandé recordatorio a $nombre", "Van ${ids.maxOf { enviados(ctx, it) }} de $TOPE por este pago. Si ya te pagó, márcalo.", ids.toList())
            } else {
                noSalio(ctx, clave, ids, intent.getLongExtra(ANTES, -1))
                Bitacora.anotar(ctx, Bitacora.Area.APP, "Un SMS de cobro no salió; lo intento más tarde", falla = true)
            }
            PAGO -> {
                val ahora = System.currentTimeMillis()
                FinanzasDb.get(ctx).dao().cobrosPendientes().filter { it.id in ids }.forEach { Cobros.marcar(ctx, it, ahora, null) }
                avisar(ctx, clave, nombre, "Listo, lo marqué como pagado.")
            }
            PAUSA -> {
                pausar(ctx, clave)
                avisar(ctx, clave, nombre, "En pausa $CADA_DIAS días.")
            }
        }
    }

    /** [hasta] null = quitar la pausa. */
    fun pausar(ctx: Context, clave: String, hasta: LocalDate? = LocalDate.now().plusDays(CADA_DIAS)) {
        cargar(ctx)
        personas[clave]?.let { guardar(ctx, clave, it.copy(pausa = hasta)) }
    }

    /** Con [ids], lleva los botones "Ya me pagó" y "Pausar 7 días". */
    private fun avisar(ctx: Context, clave: String, titulo: String, texto: String, ids: List<Long>? = null): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CANAL, "Recordatorios por SMS", NotificationManager.IMPORTANCE_DEFAULT))
        val id = "$CANAL|$clave".hashCode()
        val abrir = PendingIntent.getActivity(
            ctx, id,
            Intent(ctx, MainActivity::class.java).putExtra(Cobros.EXTRA_ABRIR, Cobros.ABRIR_COBROS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(ctx, CANAL).setSmallIcon(R.drawable.ic_notificacion).setContentTitle(titulo).setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto)).setContentIntent(abrir).setAutoCancel(true)
        if (ids != null) for ((accion, etiqueta) in listOf(PAGO to "Ya me pagó", PAUSA to "Pausar $CADA_DIAS días")) b.addAction(
            0, etiqueta,
            PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, SmsCobrosReceiver::class.java).setAction(accion).putExtra(CLAVE, clave).putExtra(IDS, ids.toLongArray()),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        NotificationManagerCompat.from(ctx).notify(id, b.build())
        return true
    }

    private const val ENVIADO = "sms_enviado"
    private const val PAGO = "sms_pago"
    private const val PAUSA = "sms_pausa"
    private const val CLAVE = "clave"
    private const val IDS = "ids"
    private const val ANTES = "antes"
}

/** Android dice si el SMS salió, y los botones del aviso. */
class SmsCobrosReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val salio = resultCode == android.app.Activity.RESULT_OK
        val pendiente = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { SmsCobros.recibir(ctx.applicationContext, intent, salio) } finally { pendiente.finish() }
        }
    }
}
