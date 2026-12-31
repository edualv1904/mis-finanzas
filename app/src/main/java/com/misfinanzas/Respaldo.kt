package com.misfinanzas

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.misfinanzas.data.FinanzasDb
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Respaldo semanal de la base a Google Drive: cada sábado, solo en el WiFi de casa.
 * La app solo ve los archivos que ella misma crea (permiso drive.file), no el resto de tu Drive.
 */
object Respaldo {
    private const val TAG = "Respaldo"
    private const val ARCHIVO = "respaldo"
    private const val CONECTADO = "conectado"
    private const val RED_CASA = "red_casa"
    private const val ULTIMO = "ultimo"
    private const val ERROR = "error"
    private const val CARPETA = "carpeta"
    private const val TICKETS = "tickets"
    /** Fotos que están en Drive y no han bajado a este teléfono. */
    private const val FALTAN = "tickets_faltan"

    /** Nunca dos respaldos a la vez (el del sábado y el de un split): así no se crea una carpeta dos veces. */
    private val candado = kotlinx.coroutines.sync.Mutex()
    private const val SPLITS = "splits"

    const val NOMBRE_CARPETA = "Respaldos Mis Finanzas"
    /** Aparte de los respaldos. */
    const val CARPETA_BITACORA = "Bitácora Mis Finanzas"
    private const val MOTIVO = "motivo"
    private const val AVISADO = "avisado"
    private const val VIGILADO_DESDE = "vigilado_desde"
    private const val DIAS_SIN_RESPALDO = 14
    private const val DIA_MS = 86_400_000L
    /** Semanas de respaldo que se conservan en Drive (además, uno por mes). */
    const val CONSERVAR = 8
    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    private const val CANAL = "respaldo"

    var conectado by mutableStateOf(false)
        private set
    var redCasa by mutableStateOf<String?>(null)
        private set
    /** Hora del último respaldo bueno (epoch ms); 0 = nunca. */
    var ultimo by mutableStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var trabajando by mutableStateOf(false)
        private set

    private var cargado = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)

    @Synchronized
    fun cargar(ctx: Context) {
        if (cargado) return
        val p = prefs(ctx)
        conectado = p.getBoolean(CONECTADO, false)
        redCasa = p.getString(RED_CASA, null)
        ultimo = p.getLong(ULTIMO, 0L)
        error = p.getString(ERROR, null)
        cargado = true
    }

    fun ponerRedCasa(ctx: Context, red: String) {
        redCasa = red
        prefs(ctx).edit().putString(RED_CASA, red).apply()
    }

    fun marcarConectado(ctx: Context, valor: Boolean) {
        conectado = valor
        prefs(ctx).edit().putBoolean(CONECTADO, valor).apply()
    }

    private fun ponerError(ctx: Context, msg: String?) {
        error = msg
        prefs(ctx).edit().putString(ERROR, msg).apply()
    }

    /** Por qué no se pudo en la última revisión (sin WiFi de casa, sin permiso…); sale en el aviso de [vigilar]. */
    fun ponerMotivo(ctx: Context, motivo: String?) = prefs(ctx).edit().putString(MOTIVO, motivo).apply()

    /** ¿Avisar que el respaldo dejó de hacerse? A los [DIAS_SIN_RESPALDO] días y luego cada semana. */
    fun tocaAvisar(ultimo: Long, avisado: Long, ahora: Long): Boolean =
        ahora - ultimo >= DIAS_SIN_RESPALDO * DIA_MS && ahora - avisado >= 7 * DIA_MS

    fun vigilar(ctx: Context, ahora: Long = System.currentTimeMillis()) {
        cargar(ctx)
        if (!conectado) return
        val p = prefs(ctx)
        // Conectado pero sin ningún respaldo: se cuenta desde la primera vez que se revisa.
        val desde = if (ultimo > 0) ultimo else p.getLong(VIGILADO_DESDE, 0L).takeIf { it > 0 }
            ?: ahora.also { p.edit().putLong(VIGILADO_DESDE, it).apply() }
        if (!tocaAvisar(desde, p.getLong(AVISADO, 0L), ahora)) return
        val motivo = error ?: p.getString(MOTIVO, null) ?: "El teléfono no ha estado en el WiFi de casa con batería suficiente."
        avisar(ctx, "Llevas ${(ahora - desde) / DIA_MS} días sin respaldo. $motivo Puedes hacerlo a mano en Más → Respaldo en Drive.")
        p.edit().putLong(AVISADO, ahora).apply()
    }

    /** ¿Ya toca? Sí si no hay respaldo desde el sábado más reciente (o nunca se ha hecho). */
    fun toca(ultimo: LocalDate?, hoy: LocalDate): Boolean {
        val sabado = hoy.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY))
        return ultimo == null || ultimo < sabado
    }

    // ---------- Permiso de Google ----------

    fun pedirPermiso(ctx: Context, scope: String = SCOPE, alTerminar: (AuthorizationResult?, Exception?) -> Unit) {
        Identity.getAuthorizationClient(ctx)
            .authorize(AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(scope))).build())
            .addOnSuccessListener { alTerminar(it, null) }
            .addOnFailureListener { alTerminar(null, it) }
    }

    /** Token sin interfaz; null si hay que volver a dar permiso desde la app. */
    suspend fun tokenEnSilencio(ctx: Context, scope: String = SCOPE): String? = suspendCancellableCoroutine { c ->
        pedirPermiso(ctx, scope) { r, e ->
            when {
                e != null -> c.resumeWithException(e)
                r == null || r.hasResolution() -> c.resume(null)
                else -> c.resume(r.accessToken)
            }
        }
    }

    // ---------- Red de casa ----------

    /** Nombre del WiFi al que está conectado el teléfono; null si no hay WiFi o no hay permiso de ubicación. */
    suspend fun redActual(ctx: Context): String? {
        val crudo: String? = if (Build.VERSION.SDK_INT >= 31) {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            var cb: ConnectivityManager.NetworkCallback? = null
            try {
                withTimeoutOrNull(4_000) {
                    suspendCancellableCoroutine<String?> { c ->
                        // Sin FLAG_INCLUDE_LOCATION_INFO Android esconde el nombre de la red.
                        val callback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                                val ssid = (caps.transportInfo as? WifiInfo)?.ssid
                                if (c.isActive) c.resume(ssid)
                            }
                        }
                        cb = callback
                        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
                        cm.registerNetworkCallback(req, callback)
                    }
                }
            } finally {
                cb?.let { runCatching { cm.unregisterNetworkCallback(it) } }
            }
        } else {
            @Suppress("DEPRECATION")
            ctx.applicationContext.getSystemService(WifiManager::class.java).connectionInfo?.ssid
        }
        // Android devuelve "<unknown ssid>" cuando no deja ver el nombre.
        return crudo?.trim('"')?.takeIf { it.isNotBlank() && !it.startsWith("<") }
    }

    // ---------- Respaldo ----------

    /** Un respaldo que se puede restaurar. [movs]: cuántos movimientos trae (null en los de antes del 23 dic 2026). */
    data class Copia(val id: String, val nombre: String, val movs: Int?)

    private val FMT_NOMBRE = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")
    private val NOMBRE = Regex("""finanzas-(\d{4}-\d{2}-\d{2})(?:-(\d{6}))?\.db""")

    fun fechaDe(nombre: String): LocalDate? =
        NOMBRE.matchEntire(nombre)?.let { runCatching { LocalDate.parse(it.groupValues[1]) }.getOrNull() }

    /** Para ordenar por fecha y hora: con el ".db" puesto, uno sin hora quedaría después de los que sí la traen. */
    private fun orden(nombre: String) = nombre.removeSuffix(".db")

    /** Se conservan los últimos [CONSERVAR] días con respaldo (el más nuevo de cada día) y el último de cada uno de los 12 meses recientes. */
    fun sobran(nombres: List<String>): Set<String> {
        val validos = nombres.filter { fechaDe(it) != null }.sortedByDescending(::orden)
        val porDia = validos.groupBy { fechaDe(it)!! }.values.map { it.first() }
        val porMes = porDia.groupBy { YearMonth.from(fechaDe(it)!!) }.values.map { it.first() }
        return validos.toSet() - porDia.take(CONSERVAR).toSet() - porMes.take(12).toSet()
    }

    /** ¿Trae menos de la mitad que el anterior? Pasa al respaldar una app recién instalada. */
    fun sospechoso(movs: Int, antes: Int?): Boolean = antes != null && movs * 2 < antes

    /** Respaldos en Drive, el más nuevo primero. */
    private fun previos(drive: Drive, carpeta: String): List<Copia> =
        drive.listar("'$carpeta' in parents and trashed = false and mimeType != 'application/vnd.google-apps.folder' and name contains 'finanzas-'", "createdTime desc")
            .filter { fechaDe(it.nombre) != null }.sortedByDescending { orden(it.nombre) }

    /** Revisa que la copia esté sana y cuenta sus movimientos. */
    private fun contar(archivo: File): Int = SQLiteDatabase.openDatabase(archivo.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        val sana = db.rawQuery("PRAGMA quick_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
        check(sana) { "la copia de la base salió dañada" }
        db.rawQuery("SELECT COUNT(*) FROM transacciones", null).use { it.moveToFirst(); it.getInt(0) }
    }

    /** Esta instalación nunca ha respaldado y en Drive ya hay respaldos: antes de subir hay que decidir si se restaura. */
    const val HAY_PREVIOS = "En tu Drive ya hay respaldos de antes. Restaura uno, o toca \"Respaldar ahora\" para empezar de cero sin borrarlos."

    /** Copia la base y la sube. Devuelve null si salió bien, o el mensaje de error. Ver [HAY_PREVIOS] para [deTodosModos]. */
    suspend fun respaldar(ctx: Context, token: String, deTodosModos: Boolean = false): String? = withContext(Dispatchers.IO) { candado.withLock {
        trabajando = true
        try {
            val drive = Drive(token)
            val carpeta = carpeta(ctx, drive)
            val previos = previos(drive, carpeta)
            if (!deTodosModos && ultimo == 0L && previos.isNotEmpty()) return@withLock HAY_PREVIOS
            // Primero los splits: así el respaldo ya sabe dónde quedó cada foto. Si fallan, la base se sube igual.
            try {
                sincronizarSplits(ctx, drive, carpeta)
            } catch (e: Exception) {
                Bitacora.falla(ctx, Bitacora.Area.RESPALDO, "No se pudieron subir los tickets", e)
            }
            val copia = copiaDeLaBase(ctx)
            val movs = contar(copia)
            val nombre = "finanzas-${LocalDateTime.now().format(FMT_NOMBRE)}.db"
            drive.subir(nombre, carpeta, copia, movs = movs)
            copia.delete()
            // Los viejos se quitan solo con el nuevo ya arriba, y van a la papelera. Si este trae muchos menos
            // movimientos que el anterior algo anda mal: no se quita ninguno.
            if (!sospechoso(movs, previos.firstOrNull()?.movs)) {
                val sobran = sobran(listOf(nombre) + previos.map { it.nombre })
                previos.filter { it.nombre in sobran }.forEach { p -> runCatching { drive.aPapelera(p.id) } }
            } else Bitacora.anotar(ctx, Bitacora.Area.RESPALDO, "Este respaldo trae $movs movimientos y el anterior ${previos.first().movs}: no borré ninguno", falla = true)
            ultimo = System.currentTimeMillis()
            prefs(ctx).edit().putLong(ULTIMO, ultimo).apply()
            ponerError(ctx, null)
            ponerMotivo(ctx, null)
            Bitacora.anotar(ctx, Bitacora.Area.RESPALDO, "Subí el respaldo a Drive: $movs movimientos")
            null
        } catch (e: Exception) {
            Bitacora.falla(ctx, Bitacora.Area.RESPALDO, "Falló el respaldo", e)
            val msg = if (e is Drive.HttpError && e.codigo == 401) "Google pidió volver a conectar Drive."
            else "No se pudo subir el respaldo (${e.message ?: e.javaClass.simpleName})."
            ponerError(ctx, msg)
            msg
        } finally {
            trabajando = false
        }
    } }

    /**
     * Sube a la carpeta "Split - <nombre>" de cada split (dentro de la de respaldos) sus fotos de tickets
     * nuevas o cambiadas y "Resumen - <nombre>.md" si cambió; renombra la carpeta si cambiaste el nombre y
     * manda a la papelera de Drive lo que borraste en la app. Con [soloGrupo], solo ese split (al terminarlo).
     * Recuerda lo subido en las preferencias: archivo → id en Drive + huella. Nunca crea una carpeta que
     * ya tiene: guarda su id y la reutiliza.
     */
    internal suspend fun sincronizarSplits(ctx: Context, drive: Drive, raiz: String, soloGrupo: Long? = null) {
        val dao = FinanzasDb.get(ctx).dao()
        val grupos = dao.gruposTodos()
        val gastosLista = dao.grupoGastosTodos()
        val gastos = gastosLista.associateBy { it.id }
        val datos = com.misfinanzas.ui.DatosGrupos(grupos, dao.miembrosTodos(), gastosLista, dao.partesTodas())
        val p = prefs(ctx)
        val subidos = JSONObject(p.getString(TICKETS, null) ?: "{}")
        val carpetas = JSONObject(p.getString(SPLITS, null) ?: "{}")
        val vivos = HashSet<String>()
        val faltan = p.getStringSet(FALTAN, null).orEmpty().toMutableSet()
        val guardar = {
            p.edit().putString(TICKETS, subidos.toString()).putString(SPLITS, carpetas.toString()).putStringSet(FALTAN, faltan.toSet()).apply()
        }
        val patron = Regex("""gasto-(\d+)-(\d+)\.jpg""")
        // Las que no bajaron al restaurar se vuelven a intentar; mientras, no cuentan como borradas.
        for (k in faltan.toList().filter { soloGrupo == null || it.startsWith("$soloGrupo/") }) {
            val gasto = patron.find(k)?.groupValues?.get(1)?.toLongOrNull()
            if (!subidos.has(k) || gasto !in gastos) { faltan -= k; continue } // borraste el gasto: se limpia abajo
            if (File(Tickets.carpetaRaiz(ctx), k).exists()) continue // le pusiste otra foto: se sube sin quitar la de Drive
            try {
                bajarFoto(ctx, drive, k, subidos.getString(k))
                faltan -= k
            } catch (e: Exception) {
                // 404: ya no está en Drive, no hay nada que cuidar.
                if ((e as? Drive.HttpError)?.codigo == 404) { faltan -= k; subidos.remove(k) } else Log.w(TAG, "Sigue sin bajar $k", e)
            }
        }
        guardar()
        val prohibidos = Regex("""[\\/:*?"<>|]""")
        val nombreFoto = { f: File ->
            val m = patron.find(f.name)
            val gasto = m?.groupValues?.get(1)?.toLongOrNull()?.let { gastos[it] }
            val fecha = gasto?.let { diaDe(it.fecha).toString() } ?: ""
            val concepto = gasto?.concepto?.replace(prohibidos, " ")?.trim() ?: "ticket"
            "$fecha $concepto (${m?.groupValues?.get(2) ?: "1"}).jpg".trim()
        }
        for (g in grupos.filter { soloGrupo == null || it.id == soloGrupo }) {
            val clave = g.id.toString()
            val fotos = Tickets.carpetaGrupo(ctx, g.id).listFiles { f -> patron.matches(f.name) }.orEmpty().sortedBy { it.name }
            val previa = carpetas.optJSONObject(clave)
            // Un split sin gastos ni carpeta todavía no necesita nada en Drive.
            if (previa == null && datos.gastosDe[g.id].isNullOrEmpty()) continue
            val nombre = "Split - ${g.nombre}".replace(prohibidos, " ")
            val idCarpeta = previa?.optString("id")?.takeIf { it.isNotEmpty() && drive.existe(it) }
                ?: drive.crearCarpeta(nombre, raiz).also { nueva ->
                    // Carpeta nueva (o la borraron en Drive): se vuelve a subir todo lo de este split.
                    subidos.keys().asSequence().toList().filter { it.startsWith("$clave/") }.forEach { subidos.remove(it) }
                    carpetas.put(clave, JSONObject().put("id", nueva).put("nombre", nombre))
                    guardar()
                }
            val info = carpetas.getJSONObject(clave)
            if (info.optString("nombre") != nombre) {
                drive.renombrar(idCarpeta, nombre)
                info.put("nombre", nombre)
                // El resumen lleva el nombre del split: se vuelve a subir con el nuevo.
                info.remove("resumenHuella")
                guardar()
            }
            for (f in fotos) {
                val k = "$clave/${f.name}"
                val huella = "${f.length()}-${f.lastModified()}"
                vivos += k
                val antes = subidos.optString(k)
                val cuidar = faltan.remove(k)
                if (antes.endsWith("|$huella")) continue
                if (antes.isNotEmpty() && !cuidar) runCatching { drive.aPapelera(antes.substringBefore("|")) }
                subidos.put(k, drive.subir(nombreFoto(f), idCarpeta, f, "image/jpeg") + "|$huella")
                guardar()
            }
            // Resumen en Markdown, solo si cambió algo.
            val fotosPorGasto = fotos.groupBy { patron.find(it.name)?.groupValues?.get(1)?.toLongOrNull() ?: -1L }
                .mapValues { e -> e.value.map(nombreFoto) }
            val texto = ResumenSplit.texto(g, datos, markdown = true, fotos = fotosPorGasto)
            val huella = texto.hashCode().toString()
            if (info.optString("resumenHuella") != huella) {
                info.optString("resumen").takeIf { it.isNotEmpty() }?.let { runCatching { drive.borrar(it) } }
                val tmp = File(ctx.cacheDir, "resumen-split.md").apply { writeText(texto) }
                info.put("resumen", drive.subir("Resumen - ${g.nombre}.md".replace(Regex("""[\\/:*?"<>|]"""), " "), idCarpeta, tmp, "text/markdown"))
                info.put("resumenHuella", huella)
                tmp.delete()
                guardar()
            }
        }
        // Lo que ya no está en la app: fotos borradas y splits borrados. A la papelera, por si acaso.
        vivos += faltan
        for (k in subidos.keys().asSequence().toList().filter { k -> k !in vivos && (soloGrupo == null || k.startsWith("$soloGrupo/")) }) {
            runCatching { drive.aPapelera(subidos.getString(k).substringBefore("|")) }
            subidos.remove(k)
        }
        if (soloGrupo == null) {
            val existentes = grupos.map { it.id.toString() }.toSet()
            for (id in carpetas.keys().asSequence().toList().filter { it !in existentes }) {
                runCatching { drive.aPapelera(carpetas.getJSONObject(id).getString("id")) }
                carpetas.remove(id)
            }
        }
        guardar()
    }

    /** Respalda en Drive un solo split (al terminarlo): fotos y resumen. Null si salió bien; si no, el error. */
    suspend fun respaldarSplit(ctx: Context, token: String, grupoId: Long): String? = withContext(Dispatchers.IO) {
        candado.withLock {
            try {
                val drive = Drive(token)
                sincronizarSplits(ctx, drive, carpeta(ctx, drive), soloGrupo = grupoId)
                null
            } catch (e: Exception) {
                Bitacora.falla(ctx, Bitacora.Area.RESPALDO, "Falló el respaldo del split", e)
                if (e is Drive.HttpError && e.codigo == 401) "Google pidió volver a conectar Drive."
                else "No se pudo subir el split (${e.message ?: e.javaClass.simpleName})."
            }
        }
    }

    /** Sube [texto] (si hay) a su propia carpeta y manda a la papelera las bitácoras que [vencida] señale. */
    internal suspend fun guardarBitacora(ctx: Context, token: String, nombre: String, texto: String?, vencida: (String) -> Boolean) = withContext(Dispatchers.IO) {
        candado.withLock {
            val drive = Drive(token)
            val carpeta = carpeta(ctx, drive, CARPETA_BITACORA, "carpeta_bitacora")
            if (texto != null) {
                val tmp = File(ctx.cacheDir, "bitacora-subir.txt").apply { writeText(texto) }
                try { drive.subir(nombre, carpeta, tmp, "text/plain") } finally { tmp.delete() }
            }
            drive.listar("'$carpeta' in parents and trashed = false and mimeType = 'text/plain' and name contains 'bitacora-'")
                .filter { vencida(it.nombre) }.forEach { drive.aPapelera(it.id) }
        }
    }

    /** Al terminar un split: lo sube en cuanto haya internet (cualquier red; son pocos KB). */
    fun programarSplit(ctx: Context, grupoId: Long) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "split-$grupoId",
            androidx.work.ExistingWorkPolicy.REPLACE,
            androidx.work.OneTimeWorkRequestBuilder<SplitWorker>()
                .setInputData(androidx.work.workDataOf("grupo" to grupoId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    /** Copia consistente de la base aunque la app la esté usando. */
    private fun copiaDeLaBase(ctx: Context, destino: File = File(ctx.cacheDir, "respaldo.db")): File {
        destino.delete()
        val db = FinanzasDb.get(ctx).openHelper.writableDatabase
        try {
            db.execSQL("VACUUM INTO '${destino.absolutePath}'")
        } catch (e: Exception) {
            // SQLite viejo (Android < 11): vaciar el WAL al archivo principal y copiarlo.
            db.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
            ctx.getDatabasePath("finanzas.db").copyTo(destino, overwrite = true)
        }
        AjustesEnRespaldo.guardar(ctx, destino)
        return destino
    }

    @androidx.annotation.VisibleForTesting
    internal fun copiaParaPruebas(ctx: Context, destino: File) = copiaDeLaBase(ctx, destino)

    // ---------- Restaurar ----------

    /** Id de la copia que se guarda en el teléfono justo antes de restaurar, por si te arrepientes. */
    const val LOCAL = "local"
    private const val POR_RESTAURAR = "restaurar.db"
    private fun copiaPrevia(ctx: Context) = File(ctx.filesDir, "antes-de-restaurar.db")

    /** Lo que trae un respaldo ya descargado, para que confirmes. */
    data class Contenido(val movs: Int, val hasta: Long?, val movsHoy: Int)

    suspend fun copias(ctx: Context, token: String): List<Copia> = withContext(Dispatchers.IO) {
        val drive = Drive(token)
        val deDrive = previos(drive, carpeta(ctx, drive))
        val local = copiaPrevia(ctx).takeIf { it.exists() }?.let { f -> runCatching { Copia(LOCAL, "", contar(f)) }.getOrNull() }
        deDrive + listOfNotNull(local)
    }

    /** Baja el respaldo y lo abre aparte (si es viejo, ahí se actualiza). No toca tus datos. */
    suspend fun preparar(ctx: Context, token: String, c: Copia): Contenido = withContext(Dispatchers.IO) {
        val bajado = File(ctx.cacheDir, "bajado.db").apply { delete() }
        try {
            if (c.id == LOCAL) copiaPrevia(ctx).copyTo(bajado) else Drive(token).bajar(c.id, bajado)
            prepararArchivo(ctx, bajado)
        } finally {
            bajado.delete()
        }
    }

    internal suspend fun prepararArchivo(ctx: Context, archivo: File): Contenido {
        contar(archivo)
        val version = SQLiteDatabase.openDatabase(archivo.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
        check(version <= FinanzasDb.VERSION) { "es de una versión más nueva de la app: actualízala primero" }
        ctx.deleteDatabase(POR_RESTAURAR)
        val destino = ctx.getDatabasePath(POR_RESTAURAR)
        destino.parentFile?.mkdirs()
        archivo.copyTo(destino, overwrite = true)
        val db = FinanzasDb.abrir(ctx, POR_RESTAURAR)
        try {
            return Contenido(db.dao().cuantos(), db.dao().ultimaFechaReal(), FinanzasDb.get(ctx).dao().cuantos())
        } finally {
            db.close()
        }
    }

    /**
     * Cambia tus datos por los del respaldo que dejó listo [preparar]. No reemplaza el archivo de la base (el
     * lector la tiene abierta): copia tabla por tabla en una sola transacción, así que o entra todo o nada.
     * Devuelve cuántas fotos de tickets no se pudieron bajar.
     */
    suspend fun restaurar(ctx: Context, token: String?): Int = withContext(Dispatchers.IO) { candado.withLock {
        val origen = ctx.getDatabasePath(POR_RESTAURAR)
        check(origen.exists()) { "no hay un respaldo listo" }
        // A un archivo aparte primero: si lo que restauras es justo la copia anterior, ya se leyó.
        val previa = copiaDeLaBase(ctx, File(ctx.filesDir, "antes-de-restaurar.tmp"))
        check(previa.renameTo(copiaPrevia(ctx))) { "no se pudo guardar la copia de lo que tienes hoy" }

        val viva = FinanzasDb.get(ctx)
        SQLiteDatabase.openDatabase(origen.path, null, SQLiteDatabase.OPEN_READONLY).use { de ->
            viva.withTransaction { copiarTablas(de, viva.openHelper.writableDatabase) }
            AjustesEnRespaldo.aplicar(ctx, de)
        }
        anotarFaltantes(ctx)
        ctx.deleteDatabase(POR_RESTAURAR)
        Ajustes.cargar(ctx, deNuevo = true)
        EstadosTarjeta.cargar(ctx, deNuevo = true)
        Lineas.cargar(ctx, deNuevo = true)
        Presupuesto.cargar(ctx, deNuevo = true)
        Documentos.cargar(ctx, deNuevo = true)
        Recibos.cargar(ctx, deNuevo = true)
        Alcanza.cargar(ctx, deNuevo = true)
        Metas.cargar(ctx, deNuevo = true)
        SmsCobros.cargar(ctx, deNuevo = true)
        val faltaron = if (token == null) 0 else bajarFotos(ctx, Drive(token))
        // Ya no es una instalación vacía: el próximo respaldo no debe preguntar otra vez.
        if (ultimo == 0L) {
            ultimo = System.currentTimeMillis()
            prefs(ctx).edit().putLong(ULTIMO, ultimo).apply()
        }
        ponerError(ctx, null)
        runCatching { Registro.refrescarWidgets(ctx) }
        com.misfinanzas.widget.SplitWidget.refrescar(ctx)
        Bitacora.anotar(ctx, Bitacora.Area.RESPALDO, "Restauré un respaldo")
        faltaron
    } }

    private fun copiarTablas(de: SQLiteDatabase, a: SupportSQLiteDatabase) {
        val tablas = de.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
            generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList()
        }.filter { it != "android_metadata" && it != "room_master_table" && it != AjustesEnRespaldo.TABLA && !it.startsWith("sqlite_") }
        for (t in tablas) {
            a.execSQL("DELETE FROM `$t`")
            de.rawQuery("SELECT * FROM `$t`", null).use { c ->
                val columnas = c.columnNames
                val sql = "INSERT INTO `$t` (${columnas.joinToString { "`$it`" }}) VALUES (${columnas.joinToString { "?" }})"
                while (c.moveToNext()) a.execSQL(sql, Array(columnas.size) { i ->
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                        else -> c.getString(i)
                    }
                })
            }
        }
    }

    /**
     * Las fotos que el respaldo tiene en Drive y no están en el teléfono. Quedan anotadas hasta que bajen, para que
     * [sincronizarSplits] no crea que las borraste.
     */
    private fun anotarFaltantes(ctx: Context) {
        val subidos = JSONObject(prefs(ctx).getString(TICKETS, null) ?: "{}")
        val faltan = subidos.keys().asSequence().filter { !File(Tickets.carpetaRaiz(ctx), it).exists() }.toSet()
        prefs(ctx).edit().putStringSet(FALTAN, faltan).commit()
    }

    /** Intenta bajar las que faltan y devuelve cuántas no se pudo. El respaldo trae qué archivo de Drive es cada una. */
    private fun bajarFotos(ctx: Context, drive: Drive): Int {
        val subidos = JSONObject(prefs(ctx).getString(TICKETS, null) ?: "{}")
        val faltan = prefs(ctx).getStringSet(FALTAN, null).orEmpty().toMutableSet()
        for (k in faltan.toList()) runCatching { bajarFoto(ctx, drive, k, subidos.getString(k)) }
            .onSuccess { faltan -= k; prefs(ctx).edit().putStringSet(FALTAN, faltan.toSet()).apply() }
            .onFailure { Log.w(TAG, "No se pudo bajar $k", it) }
        return faltan.size
    }

    /** [dato] es "id en Drive|tamaño-fecha". Baja aparte y luego la pone en su lugar: nunca queda una a medias. */
    private fun bajarFoto(ctx: Context, drive: Drive, clave: String, dato: String) {
        val tmp = File(ctx.filesDir, "foto-bajando.tmp")
        try {
            drive.bajar(dato.substringBefore("|"), tmp)
            // Con la misma fecha no se vuelve a subir.
            dato.substringAfterLast('-').toLongOrNull()?.let { tmp.setLastModified(it) }
            val f = File(Tickets.carpetaRaiz(ctx), clave)
            f.parentFile?.mkdirs()
            check(tmp.renameTo(f)) { "no se pudo guardar la foto" }
        } finally {
            tmp.delete()
        }
    }

    private fun carpeta(ctx: Context, drive: Drive, nombre: String = NOMBRE_CARPETA, llave: String = CARPETA): String {
        prefs(ctx).getString(llave, null)?.let { id ->
            if (drive.existe(id)) return id
        }
        val id = drive.listar(
            "name = '$nombre' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        ).firstOrNull()?.id ?: drive.crearCarpeta(nombre)
        prefs(ctx).edit().putString(llave, id).apply()
        return id
    }

    fun avisar(ctx: Context, texto: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CANAL, "Respaldo en Drive", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val abrir = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Respaldo en Drive")
            .setContentText(texto)
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(CANAL.hashCode(), n)
    }

    /** Revisión cada 6 h; la tarea decide si ya toca. Seguro de llamar en cada arranque. */
    fun programar(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "respaldo_drive",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RespaldoWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build())
                .build(),
        )
    }

    fun diaDe(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
}

/** Sube un split que acabas de terminar (ver [Respaldo.programarSplit]). */
class SplitWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val grupoId = inputData.getLong("grupo", -1)
        Respaldo.cargar(ctx)
        if (grupoId < 0 || !Respaldo.conectado) return Result.success()
        val token = try {
            Respaldo.tokenEnSilencio(ctx)
        } catch (e: Exception) {
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        }
        if (token == null) {
            Respaldo.avisar(ctx, "Abre Mis Finanzas y vuelve a conectar Drive para guardar el split.")
            return Result.success()
        }
        val nombre = FinanzasDb.get(ctx).dao().gruposTodos().firstOrNull { it.id == grupoId }?.nombre ?: return Result.success()
        val error = Respaldo.respaldarSplit(ctx, token, grupoId)
        return when {
            error == null -> { Respaldo.avisar(ctx, "Split \"$nombre\" guardado en Drive con su resumen y sus tickets."); Result.success() }
            runAttemptCount < 3 -> Result.retry()
            else -> { Respaldo.avisar(ctx, error); Result.success() }
        }
    }
}

class RespaldoWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        Respaldo.cargar(ctx)
        if (!Respaldo.conectado) return Result.success()
        val ultimo = Respaldo.ultimo.takeIf { it > 0 }?.let(Respaldo::diaDe)
        if (!Respaldo.toca(ultimo, LocalDate.now())) return Result.success()
        val casa = Respaldo.redCasa ?: return Result.success().also { Respaldo.ponerMotivo(ctx, "Falta elegir el WiFi de casa.") }
        val red = Respaldo.redActual(ctx)
        if (red != casa) {   // se intenta en la próxima revisión
            Respaldo.ponerMotivo(ctx, if (red == null) "No puedo ver a qué WiFi estás conectado: revisa el permiso de ubicación." else "No has estado en el WiFi \"$casa\".")
            return Result.success()
        }

        val token = try {
            Respaldo.tokenEnSilencio(ctx)
        } catch (e: Exception) {
            Bitacora.falla(ctx, Bitacora.Area.RESPALDO, "Google no dio acceso a Drive", e)
            Respaldo.ponerMotivo(ctx, "Google no dio acceso a Drive.")
            return Result.success()
        }
        if (token == null) {
            Respaldo.avisar(ctx, "Abre Mis Finanzas y vuelve a conectar Drive para seguir respaldando.")
            return Result.success()
        }
        Respaldo.respaldar(ctx, token)?.let { Respaldo.avisar(ctx, it) }
        return Result.success()
    }
}

/** Lo mínimo de la API REST de Drive v3, sin librerías. Es `open` solo para probar con uno simulado. */
internal open class Drive(private val token: String) {
    class HttpError(val codigo: Int, cuerpo: String) : Exception("HTTP $codigo: ${cuerpo.take(200)}")

    private fun pedir(metodo: String, url: String, tipo: String? = null, cuerpo: ByteArray? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        // HttpURLConnection no sabe hacer PATCH: Google acepta un POST con el método en este encabezado.
        if (metodo == "PATCH") {
            c.requestMethod = "POST"
            c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        } else c.requestMethod = metodo
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.setRequestProperty("Authorization", "Bearer $token")
        if (cuerpo != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", tipo)
            c.setFixedLengthStreamingMode(cuerpo.size)
            c.outputStream.use { it.write(cuerpo) }
        }
        val codigo = c.responseCode
        val texto = (if (codigo in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if (codigo !in 200..299) throw HttpError(codigo, texto)
        return texto
    }

    /** Los archivos que cumplen la búsqueda. */
    fun listar(q: String, orden: String? = null): List<Respaldo.Copia> {
        val url = "$API/files?pageSize=100&fields=files(id,name,appProperties)&q=" + URLEncoder.encode(q, "UTF-8") +
            (orden?.let { "&orderBy=" + URLEncoder.encode(it, "UTF-8") } ?: "")
        val files: JSONArray = JSONObject(pedir("GET", url)).getJSONArray("files")
        return (0 until files.length()).map { files.getJSONObject(it).let { f -> Respaldo.Copia(f.getString("id"), f.getString("name"), f.optJSONObject("appProperties")?.optString("movs")?.toIntOrNull()) } }
    }

    open fun existe(id: String): Boolean = try {
        !JSONObject(pedir("GET", "$API/files/$id?fields=id,trashed")).optBoolean("trashed")
    } catch (e: HttpError) {
        if (e.codigo == 404) false else throw e
    }

    open fun crearCarpeta(nombre: String, dentroDe: String? = null): String {
        val meta = JSONObject().put("name", nombre).put("mimeType", "application/vnd.google-apps.folder")
        dentroDe?.let { meta.put("parents", JSONArray().put(it)) }
        return JSONObject(pedir("POST", "$API/files?fields=id", "application/json; charset=UTF-8", meta.toString().toByteArray())).getString("id")
    }

    /** Sube [archivo] a [carpeta] y devuelve su id en Drive. */
    open fun subir(nombre: String, carpeta: String, archivo: File, tipo: String = "application/x-sqlite3", movs: Int? = null): String {
        val limite = "finanzas${System.nanoTime()}"
        val meta = JSONObject().put("name", nombre).put("parents", JSONArray().put(carpeta)).put("mimeType", tipo)
        movs?.let { meta.put("appProperties", JSONObject().put("movs", it.toString())) }
        val cuerpo = buildList<ByteArray> {
            add("--$limite\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$limite\r\nContent-Type: $tipo\r\n\r\n".toByteArray())
            add(archivo.readBytes())
            add("\r\n--$limite--\r\n".toByteArray())
        }.reduce { a, b -> a + b }
        return JSONObject(pedir("POST", "$SUBIR/files?uploadType=multipart&fields=id", "multipart/related; boundary=$limite", cuerpo)).getString("id")
    }

    open fun renombrar(id: String, nombre: String) {
        pedir("PATCH", "$API/files/$id", "application/json; charset=UTF-8", JSONObject().put("name", nombre).toString().toByteArray())
    }

    /** Se puede recuperar durante 30 días. */
    open fun aPapelera(id: String) {
        pedir("PATCH", "$API/files/$id", "application/json; charset=UTF-8", """{"trashed":true}""".toByteArray())
    }

    open fun bajar(id: String, destino: File) {
        val c = URL("$API/files/$id?alt=media").openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.setRequestProperty("Authorization", "Bearer $token")
        try {
            if (c.responseCode !in 200..299) throw HttpError(c.responseCode, c.errorStream?.bufferedReader()?.use { it.readText() } ?: "")
            c.inputStream.use { e -> destino.outputStream().use { e.copyTo(it) } }
        } finally {
            c.disconnect()
        }
    }

    open fun borrar(id: String) {
        pedir("DELETE", "$API/files/$id")
    }

    companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val SUBIR = "https://www.googleapis.com/upload/drive/v3"
    }
}
