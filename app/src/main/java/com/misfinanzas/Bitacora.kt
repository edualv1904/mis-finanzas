package com.misfinanzas

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Lo que la app hace por su cuenta y lo que le falla, para saber después si algo dejó de funcionar (el registro
 * del sistema se borra solo). Nunca lleva montos, comercios, nombres ni el texto de una notificación.
 */
object Bitacora {
    enum class Area(val nombre: String) { LECTOR("Lector"), MOVIMIENTOS("Movimientos"), DRIVE("Drive"), RESPALDO("Respaldo"), APP("App") }

    /** [veces]: cuántas veces seguidas pasó lo mismo; [hora] es la última. */
    data class Entrada(val hora: Long, val area: Area, val falla: Boolean, val texto: String, val veces: Int = 1)

    private const val ARCHIVO = "bitacora.txt"
    /** Más que [LOTE], para no perder nada si pasan días sin poder subirlas. */
    private const val MAXIMO = 1000
    /** Cada tantas anotaciones nuevas se sube un archivo a Drive; ahí duran [MESES_EN_DRIVE] meses. */
    const val LOTE = 300
    const val MESES_EN_DRIVE = 2L
    private const val TAG = "Bitacora"

    /** Lo más nuevo primero. */
    var entradas by mutableStateOf(emptyList<Entrada>())
        private set
    private var cargada = false

    /** Si lo último de esa área es lo mismo, se queda en un solo renglón con la cuenta. */
    internal fun agregar(antes: List<Entrada>, e: Entrada): List<Entrada> {
        val ultima = antes.firstOrNull { it.area == e.area }
        return (if (ultima != null && ultima.texto == e.texto && ultima.falla == e.falla) listOf(e.copy(veces = ultima.veces + 1)) + (antes - ultima) else listOf(e) + antes).take(MAXIMO)
    }

    internal fun aTexto(e: Entrada) = "${e.hora}|${e.area}|${e.falla}|${e.veces}|${e.texto.replace('\n', ' ')}"
    internal fun deTexto(s: String): Entrada? = runCatching {
        s.split("|", limit = 5).let { Entrada(it[0].toLong(), Area.valueOf(it[1]), it[2].toBoolean(), it[4], it[3].toInt()) }
    }.getOrNull()

    @Synchronized
    fun cargar(ctx: Context) {
        if (cargada) return
        entradas = runCatching { File(ctx.filesDir, ARCHIVO).takeIf { it.exists() }?.readLines() }.getOrNull().orEmpty().mapNotNull(::deTexto)
        cargada = true
    }

    /** Nunca debe tirar a quien la llama. */
    @Synchronized
    fun anotar(ctx: Context, area: Area, texto: String, falla: Boolean = false) {
        runCatching {
            cargar(ctx)
            entradas = agregar(entradas, Entrada(System.currentTimeMillis(), area, falla, texto))
            val nuevo = File(ctx.filesDir, "$ARCHIVO.tmp")
            nuevo.writeText(entradas.joinToString("\n", transform = ::aTexto))
            nuevo.renameTo(File(ctx.filesDir, ARCHIVO))
        }.onFailure { Log.w(TAG, "No pude anotar", it) }
    }

    /** El detalle técnico va al registro del sistema; aquí solo qué falló y el tipo de error. */
    fun falla(ctx: Context, area: Area, texto: String, e: Throwable) {
        Log.w(TAG, texto, e)
        anotar(ctx, area, "$texto (${tipo(e)})", falla = true)
    }

    /** Clase del error y dónde pasó, sin su mensaje: podría traer datos. */
    internal fun tipo(e: Throwable): String {
        val raiz = generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.take(10).last()
        val lugar = (raiz.stackTrace + e.stackTrace).firstOrNull { it.className.startsWith("com.misfinanzas") }
        return raiz.javaClass.simpleName + (lugar?.let { " en ${it.fileName}:${it.lineNumber}" } ?: "")
    }

    // ---------- Copia en Drive ----------

    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val NOMBRE = Regex("""bitacora-(\d{4}-\d{2}-\d{2})\.txt""")

    /** Lo que falta subir, ya completo el lote (lo más nuevo primero); si no, vacío. */
    internal fun lote(todas: List<Entrada>, subidoHasta: Long) = todas.filter { it.hora > subidoHasta }.takeIf { it.size >= LOTE }.orEmpty()

    /** Para leerse en Drive: lo más viejo primero. */
    internal fun paraDrive(l: List<Entrada>) = l.sortedBy { it.hora }.joinToString("\n") { e ->
        Instant.ofEpochMilli(e.hora).atZone(ZoneId.systemDefault()).format(FMT) + "  ${e.area.nombre}  " + (if (e.falla) "FALLA: " else "") + e.texto + if (e.veces > 1) " (${e.veces} veces)" else ""
    }

    /** Solo archivos con el nombre exacto de una bitácora y de hace más de [MESES_EN_DRIVE] meses. */
    internal fun vencida(nombre: String, hoy: LocalDate): Boolean {
        val dia = NOMBRE.matchEntire(nombre)?.let { runCatching { LocalDate.parse(it.groupValues[1]) }.getOrNull() } ?: return false
        return dia < hoy.minusMonths(MESES_EN_DRIVE)
    }

    /** Se revisa cada 2 h: sube el lote si ya se juntó y, cada semana, manda a la papelera las viejas. */
    suspend fun alDia(ctx: Context) {
        cargar(ctx)
        Respaldo.cargar(ctx)
        if (!Respaldo.conectado) return
        val p = ctx.getSharedPreferences("bitacora", Context.MODE_PRIVATE)
        val hoy = LocalDate.now()
        val nuevas = lote(entradas, p.getLong("subido_hasta", 0))
        val limpiar = p.contains("subido_hasta") && hoy.toEpochDay() - p.getLong("limpiado", 0) >= 7
        if (nuevas.isEmpty() && !limpiar) return
        val token = Respaldo.tokenEnSilencio(ctx) ?: return
        Respaldo.guardarBitacora(ctx, token, "bitacora-$hoy.txt", nuevas.takeIf { it.isNotEmpty() }?.let(::paraDrive)) { vencida(it, hoy) }
        p.edit().putLong("limpiado", hoy.toEpochDay()).apply {
            if (nuevas.isNotEmpty()) putLong("subido_hasta", nuevas.maxOf { it.hora })
        }.apply()
        if (nuevas.isNotEmpty()) anotar(ctx, Area.RESPALDO, "Subí la bitácora a Drive")
    }

    /** Al arrancar el proceso: atrapa los cierres y anota los que Android provocó desde la última vez. */
    internal fun iniciar(app: Application) {
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, e ->
            anotar(app, Area.APP, "La app se cerró por un error (${tipo(e)})", falla = true)
            anterior?.uncaughtException(hilo, e)
        }
        runCatching {
            val p = app.getSharedPreferences("bitacora", Context.MODE_PRIVATE)
            val instalada = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
            if (p.getLong("instalada", 0) != instalada) anotar(app, Area.APP, "Versión nueva instalada")
            val desde = p.getLong("revisado", 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && desde > 0)
                app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 10).filter { it.timestamp > desde }.reversed().forEach { x ->
                    when (x.reason) {
                        ApplicationExitInfo.REASON_ANR -> anotar(app, Area.APP, "Android la cerró porque no respondía", falla = true)
                        ApplicationExitInfo.REASON_CRASH_NATIVE -> anotar(app, Area.APP, "La app se cerró por un error del sistema", falla = true)
                        ApplicationExitInfo.REASON_LOW_MEMORY -> anotar(app, Area.APP, "Android la cerró por falta de memoria")
                    }
                }
            p.edit().putLong("instalada", instalada).putLong("revisado", System.currentTimeMillis()).apply()
        }.onFailure { Log.w(TAG, "No pude revisar los cierres", it) }
    }
}

class FinanzasApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Bitacora.iniciar(this)
    }
}
