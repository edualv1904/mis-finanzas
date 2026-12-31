package com.misfinanzas

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.glance.appwidget.updateAll
import com.misfinanzas.data.CategoriaComercio
import com.misfinanzas.data.ClaveDescartada
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.NotificacionCruda
import com.misfinanzas.data.TarjetaConfig
import com.misfinanzas.data.Transaccion
import com.misfinanzas.data.TransaccionDao
import com.misfinanzas.widget.FinanzasWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

/** Llaves que evitan registrar dos veces la misma notificación. */
object Claves {
    /**
     * Wallet reutiliza la misma notificación (misma key) y solo le cambia el nombre del comercio
     * y la hora, así que la key basta. Los bancos mandan una notificación por movimiento con
     * monto en el texto, pero Nu, Rappi, BBVA y Mercado Pago no ponen la hora: dos recargas de $25 en
     * el mismo comercio traen el mismo texto. Por eso al texto se le agrega la hora de la notificación
     * ([fecha], el `when` que pone el banco; no cambia si la vuelve a mostrar).
     * Sin [fecha] da la llave vieja (solo texto), que es la que tienen los movimientos anteriores.
     */
    fun de(fuenteId: String, sbnKey: String, titulo: String, texto: String, fecha: Long? = null) = when {
        // Una de Wallet "por revisar" no guarda su key: se distingue por el texto y la hora, como las de los bancos.
        fuenteId == WalletParser.id && sbnKey.isNotEmpty() -> "${WalletParser.id}|$sbnKey"
        fecha == null -> "$fuenteId|$titulo|$texto"
        else -> "$fuenteId|$titulo|$texto|$fecha"
    }

    /** Margen para reconocer una notificación ya guardada con la llave vieja (las que siguen visibles). */
    const val VENTANA_REPETIDA_MS = 10 * 60 * 1000L

    /** Convierte el formato viejo "fuente|<key de 5 partes>|fecha|titulo|texto" al actual. */
    fun migrar(vieja: String): String {
        val p = vieja.split("|")
        if (p.size < 9) return vieja
        return de(p[0], p.subList(1, 6).joinToString("|"), p[7], p.drop(8).joinToString("|"))
    }
}

/** Toda escritura pasa por aquí para que el widget siempre muestre los totales al día. */
object Registro {
    enum class Resultado { NUEVO, FUSIONADO, REPETIDO }

    // Wallet y el banco avisan casi al mismo tiempo: procesamos un pago a la vez para que no se cuelen ambos.
    private val candado = Mutex()

    suspend fun registrarPago(ctx: Context, pago: Pago, fuente: String, fecha: Long, clave: String): Resultado =
        candado.withLock {
            val dao = FinanzasDb.get(ctx).dao()
            if (dao.claveVista(clave)) return Resultado.REPETIDO
            // Guardado antes de que la llave llevara la hora: mismo texto y casi la misma hora.
            if (fuente != WalletParser.id && dao.textoVistoCerca(
                    base = clave.substringBeforeLast('|'),
                    desde = fecha - Claves.VENTANA_REPETIDA_MS,
                    hasta = fecha + Claves.VENTANA_REPETIDA_MS,
                )
            ) return Resultado.REPETIDO

            val gemela = dao.candidatasGemelas(
                monto = pago.monto,
                moneda = pago.moneda,
                desde = fecha - Gemelas.VENTANA_MS,
                hasta = fecha + Gemelas.VENTANA_MS,
                fuente = fuente,
)
                // Un depósito y una compra del mismo monto no son lo mismo.
                .filter { (it.tipo == Tipos.INGRESO) == (pago.tipo == Tipos.INGRESO) }
                .firstOrNull { Gemelas.sonGemelas(it, pago.tarjeta, pago.comercio, fecha) }
                ?: gemelaEnOtraMoneda(dao, pago, fuente, fecha)

            if (gemela != null) {
                // BBVA avisa "cargo a tu cuenta" sin decir dónde: si llegó primero, el nombre lo pone la otra.
                val sinNombre = gemela.comercio.startsWith(BbvaParser.CARGO) && !pago.comercio.startsWith(BbvaParser.CARGO)
                val pasarAPesos = !gemela.enPesos && pago.moneda == "MXN"
                val junta = gemela.copy(
                        monto = if (pasarAPesos) pago.monto else gemela.monto,
                        moneda = if (pasarAPesos) pago.moneda else gemela.moneda,
                        comercio = if (sinNombre) pago.comercio else gemela.comercio,
                        categoria = if (sinNombre) categoriaPara(dao, pago.comercio) else gemela.categoria,
                        tarjeta = Gemelas.mejorTarjeta(gemela.tarjeta, pago.tarjeta),
                        tipo = Gemelas.mejorTipo(gemela.tipo, pago.tipo),
                        claveVinculada = clave,
                )
                dao.actualizar(junta)
                refrescarWidgets(ctx)
                // Apenas ahora cuenta: ya está en pesos, o BBVA avisó primero sin decir que era una compra.
                if (pasarAPesos || (gemela.tipo != Tipos.GASTO && junta.tipo == Tipos.GASTO)) revisarLimites(ctx, junta)
                return Resultado.FUSIONADO
            }

            val categoria = categoriaPara(dao, pago.comercio)
            val nueva = Transaccion(
                monto = pago.monto,
                moneda = pago.moneda,
                comercio = pago.comercio,
                tarjeta = pago.tarjeta,
                fecha = fecha,
                categoria = categoria,
                fuente = fuente,
                claveUnica = clave,
                tipo = pago.tipo,
            )
            val id = dao.insertar(nueva)
            refrescarWidgets(ctx)
            if (id > 0) revisarLimites(ctx, nueva)
            Resultado.NUEVO
        }

    /** Avisos de topes, de presupuesto y de metas. Si algo falla ahí, el movimiento ya quedó guardado. */
    private suspend fun revisarLimites(ctx: Context, t: Transaccion) {
        runCatching { Topes.revisar(ctx, t) }.onFailure { Bitacora.falla(ctx, Bitacora.Area.MOVIMIENTOS, "No pude revisar los topes", it) }
        runCatching { Presupuesto.revisar(ctx, t) }.onFailure { Bitacora.falla(ctx, Bitacora.Area.MOVIMIENTOS, "No pude revisar el presupuesto", it) }
        runCatching { Metas.revisar(ctx, t) }.onFailure { Bitacora.falla(ctx, Bitacora.Area.MOVIMIENTOS, "No pude revisar las metas", it) }
    }

    private suspend fun gemelaEnOtraMoneda(dao: TransaccionDao, pago: Pago, fuente: String, fecha: Long): Transaccion? {
        if (pago.tipo != Tipos.GASTO) return null
        return dao.candidatasOtraMoneda(pago.moneda, fecha - Gemelas.CERCA_MS, fecha + Gemelas.CERCA_MS, fuente).firstOrNull {
            (it.enPesos || pago.moneda == "MXN") &&
                Gemelas.mismoBanco(it.tarjeta, pago.tarjeta) && Gemelas.mismoComercio(it.comercio, pago.comercio)
        }
    }

    private suspend fun categoriaPara(dao: TransaccionDao, comercio: String) =
        dao.categoriaDe(comercio) ?: Categorias.adivinar(comercio)

    /**
     * Registra las notificaciones que etiquetaste en la pantalla de recolección y que ahora sí
     * sabemos leer. Tu etiqueta manda sobre el tipo que adivine el parser. Es seguro repetirlo.
     */
    /**
     * Aplica [Ruido] y los parsers nuevos a lo que ya estaba guardado. Solo una vez: si después regresas
     * una ignorada a "sin revisar", se respeta.
     */
    suspend fun depurarCrudasUnaVez(ctx: Context) {
        val prefs = ctx.getSharedPreferences("registro", Context.MODE_PRIVATE)
        if (prefs.getBoolean(DEPURADAS, false)) return
        val dao = FinanzasDb.get(ctx).dao()
        val codigos = mutableListOf<Long>()
        for (n in dao.crudasTodas()) {
            val fuente = Fuentes.para(n.paquete)
            val pago = fuente?.parse(n.titulo, n.texto)
            if (fuente != null && pago != null) {
                if (n.etiqueta != null) continue
                registrarPago(ctx, pago, fuente.id, n.fecha, Claves.de(fuente.id, sbnKey = "", n.titulo, n.texto, n.fecha))
                dao.etiquetarCruda(n.id, pago.tipo)
                continue
            }
            when (Ruido.destino(n.titulo, n.texto)) {
                Ruido.Destino.DESCARTAR -> codigos += n.id
                Ruido.Destino.IGNORAR -> if (n.etiqueta == null) dao.etiquetarCruda(n.id, "ignorar")
                Ruido.Destino.REVISAR -> Unit
            }
        }
        dao.borrarCrudas(codigos)
        prefs.edit().putBoolean(DEPURADAS, true).apply()
        Log.i("Registro", "Notificaciones depuradas: ${codigos.size} códigos borrados")
    }

    /** Las notificaciones que marcaste "Ignorar" se borran solas a los 30 días de haber llegado. */
    suspend fun limpiarIgnoradas(ctx: Context): Int {
        val limite = System.currentTimeMillis() - DIAS_IGNORADAS * 86_400_000L
        return FinanzasDb.get(ctx).dao().borrarIgnoradasViejas(limite).also {
            if (it > 0) Log.i("Registro", "Borradas $it notificaciones ignoradas de hace más de $DIAS_IGNORADAS días")
        }
    }

    suspend fun importarCrudasEtiquetadas(ctx: Context): Int {
        var nuevas = 0
        for (n in FinanzasDb.get(ctx).dao().crudasEtiquetadas()) {
            val fuente = Fuentes.para(n.paquete) ?: continue
            val pago = fuente.parse(n.titulo, n.texto)?.copy(tipo = n.etiqueta ?: continue) ?: continue
            val clave = Claves.de(fuente.id, sbnKey = "", n.titulo, n.texto, n.fecha)
            if (registrarPago(ctx, pago, fuente.id, n.fecha, clave) == Resultado.NUEVO) nuevas++
        }
        return nuevas
    }

    /**
     * Carga movimientos preparados en la PC (herramientas/importar_estados.py --exportar), p. ej. de
     * estados de cuenta. El archivo se deja en files/importar.json y se borra al terminar. Las llaves
     * únicas evitan duplicar si se carga dos veces. Si el archivo viene mal se aparta como
     * importar.error.json, para que no falle en cada arranque.
     */
    suspend fun importarArchivo(ctx: Context): Int {
        val archivo = File(ctx.filesDir, ARCHIVO_IMPORTAR)
        if (!archivo.exists()) return 0
        return try {
            cargarArchivo(ctx, archivo)
        } catch (e: CancellationException) {
            throw e // girar la pantalla cancela la carga: se reintenta al volver a abrir
        } catch (e: Exception) {
            Bitacora.falla(ctx, Bitacora.Area.MOVIMIENTOS, "No se pudo cargar $ARCHIVO_IMPORTAR", e)
            archivo.renameTo(File(ctx.filesDir, ARCHIVO_ERROR))
            0
        }
    }

    private suspend fun cargarArchivo(ctx: Context, archivo: File): Int {
        val datos = JSONObject(archivo.readText())
        val db = FinanzasDb.get(ctx)
        val dao = db.dao()
        var cargados = 0
        val recorridos = mutableMapOf<String, (LocalDate) -> LocalDate>()
        db.withTransaction {
            // {"tarjetas": [{"nombre": "Mercado Pago", "diaLimite": 4}]}: corregir fechas de una tarjeta.
            val tarjetas = datos.optJSONArray("tarjetas")
            if (tarjetas != null) {
                val actuales = dao.tarjetasConfig().associateBy { it.nombre }
                for (i in 0 until tarjetas.length()) {
                    val c = tarjetas.getJSONObject(i)
                    val t = actuales[c.getString("nombre")] ?: continue
                    val nueva = t.copy(diaCorte = c.optInt("diaCorte", t.diaCorte), diaLimite = c.optInt("diaLimite", t.diaLimite))
                    guardarTarjetaSinRefrescar(dao, nueva, LocalDate.now())?.let { recorridos[t.nombre] = it }
                }
            }
            val nuevos = datos.optJSONArray("nuevos")
            for (i in 0 until (nuevos?.length() ?: 0)) {
                val n = nuevos!!.getJSONObject(i)
                val id = dao.insertar(
                    Transaccion(
                        monto = n.getDouble("monto"),
                        moneda = n.getString("moneda"),
                        comercio = n.getString("comercio"),
                        tarjeta = n.getString("tarjeta"),
                        fecha = n.getLong("fecha"),
                        categoria = n.getString("categoria"),
                        fuente = n.getString("fuente"),
                        claveUnica = n.getString("clave"),
                        tipo = n.getString("tipo"),
                    )
                )
                if (id != -1L) cargados++
            }
            // Compras a meses que solo están en el estado de cuenta (la compra original nunca llegó por
            // notificación): {"compra": {campos de "nuevos" + "miParte" opcional}, "meses": 12, "primerMes": "2026-09"}.
            val compraMeses = datos.optJSONArray("compraMeses")
            for (i in 0 until (compraMeses?.length() ?: 0)) {
                val m = compraMeses!!.getJSONObject(i)
                val n = m.getJSONObject("compra")
                val compra = Transaccion(
                    monto = n.getDouble("monto"),
                    moneda = n.getString("moneda"),
                    comercio = n.getString("comercio"),
                    tarjeta = n.getString("tarjeta"),
                    fecha = n.getLong("fecha"),
                    categoria = n.getString("categoria"),
                    fuente = n.getString("fuente"),
                    claveUnica = n.getString("clave"),
                    tipo = Tipos.MSI,
                    miParte = if (n.has("miParte")) n.getDouble("miParte") else null,
                )
                val id = dao.insertar(compra)
                if (id == -1L) continue // ya se había cargado
                pasarAMesesSinRefrescar(ctx, compra.copy(id = id), m.getInt("meses"), YearMonth.parse(m.getString("primerMes")))
                cargados++
            }
            val recategorizar = datos.optJSONArray("recategorizar")
            for (i in 0 until (recategorizar?.length() ?: 0)) {
                val r = recategorizar!!.getJSONObject(i)
                dao.recategorizar(r.getLong("id"), r.getString("categoria"))
            }
            // {"id": id, "categoria": "Salud"}: cambios que ya aprobaste (a diferencia de "recategorizar", no solo los de Otros).
            val categorias = datos.optJSONArray("categorias")
            for (i in 0 until (categorias?.length() ?: 0)) {
                val c = categorias!!.getJSONObject(i)
                val categoria = c.getString("categoria")
                require(categoria in Categorias.todas) { "no existe la categoría $categoria" }
                dao.cambiarCategoria(listOf(c.getLong("id")), categoria)
            }
            // {"comercio": "...", "categoria": "Tienditas"}: lo que se recuerda para los siguientes pagos ahí, como al elegirla en la app.
            val comercios = datos.optJSONArray("comercios")
            for (i in 0 until (comercios?.length() ?: 0)) {
                val c = comercios!!.getJSONObject(i)
                val categoria = c.getString("categoria")
                require(categoria in Categorias.todas) { "no existe la categoría $categoria" }
                dao.guardarCategoria(CategoriaComercio(c.getString("comercio"), categoria))
            }
            // Arreglos preparados en la PC: {"conservar": id, "quitar": id}
            val duplicados = datos.optJSONArray("duplicados")
            for (i in 0 until (duplicados?.length() ?: 0)) {
                val d = duplicados!!.getJSONObject(i)
                val quitar = dao.porId(d.getLong("quitar")) ?: continue
                val conservar = dao.porId(d.getLong("conservar")) ?: continue
                marcarDuplicadoSinRefrescar(ctx, quitar, conservar)
            }
            // {"id": id, "monto": 99.5}: el banco cobró otro monto que el del aviso (preautorización, tipo de cambio).
            val ajustar = datos.optJSONArray("ajustarMonto")
            for (i in 0 until (ajustar?.length() ?: 0)) {
                val a = ajustar!!.getJSONObject(i)
                val t = dao.porId(a.getLong("id")) ?: continue
                actualizarConLigas(dao, t, t.copy(monto = a.getDouble("monto"), moneda = "MXN"))
            }
            // {"compra": id, "devolucion": id} (o "compraClave" / "devolucionClave" si vienen en este archivo).
            val devoluciones = datos.optJSONArray("devoluciones")
            for (i in 0 until (devoluciones?.length() ?: 0)) {
                val d = devoluciones!!.getJSONObject(i)
                val compra = (if (d.has("compra")) dao.porId(d.getLong("compra")) else dao.porClave(d.getString("compraClave"))) ?: continue
                val dev = (if (d.has("devolucion")) dao.porId(d.getLong("devolucion")) else dao.porClave(d.getString("devolucionClave"))) ?: continue
                ligarDevolucion(dao, compra, dev)
            }
            // {"gasto": id en grupo_gastos, "movimiento": id}: un gasto de split capturado a mano que salió de tu tarjeta.
            val ligarSplit = datos.optJSONArray("ligarSplit")
            for (i in 0 until (ligarSplit?.length() ?: 0)) {
                val l = ligarSplit!!.getJSONObject(i)
                val g = dao.grupoGastoPorId(l.getLong("gasto")) ?: continue
                val t = dao.porId(l.getLong("movimiento")) ?: continue
                if (g.transaccionId != null || g.pago != Grupos.YO || dao.gastoDeMovimiento(t.id) != null) continue
                dao.actualizarGrupoGasto(g.copy(transaccionId = t.id))
                val parte = Grupos.seguirMovimiento(dao, t.id, t.monto)
                dao.ponerMiParte(t.id, parte)
            }
            // {"id": id, "meses": 3, "primerMes": "2027-03"}
            val aMeses = datos.optJSONArray("aMeses")
            for (i in 0 until (aMeses?.length() ?: 0)) {
                val m = aMeses!!.getJSONObject(i)
                val compra = dao.porId(m.getLong("id")) ?: continue
                pasarAMesesSinRefrescar(ctx, compra, m.getInt("meses"), YearMonth.parse(m.getString("primerMes")))
            }
            // {"borrar": [id, ...]}: movimientos que no existen en el banco (preautorizaciones, devoluciones
            // de cargos que nunca entraron). Sus claves se recuerdan para que la notificación no los regrese.
            val borrar = datos.optJSONArray("borrar")
            for (i in 0 until (borrar?.length() ?: 0)) {
                val t = dao.porId(borrar!!.getLong(i)) ?: continue
                eliminarSinRefrescar(dao, t)
            }
        }
        archivo.delete()
        // Fuera de la transacción: si el archivo viene mal, tampoco esto debe cambiar.
        recorridos.forEach { (tarjeta, mover) -> EstadosTarjeta.recorrer(ctx, tarjeta, mover) }
        refrescarWidgets(ctx)
        Bitacora.anotar(ctx, Bitacora.Area.MOVIMIENTOS, "Cargué $cargados movimientos de tus estados")
        Log.i("Registro", "Importados $cargados movimientos de $ARCHIVO_IMPORTAR")
        return cargados
    }

    private const val ARCHIVO_IMPORTAR = "importar.json"
    private const val ARCHIVO_ERROR = "importar.error.json"
    private const val DIAS_IGNORADAS = 30
    private const val DEPURADAS = "crudas_depuradas_1"

    /** Para llenar el formulario de un aviso "por revisar": el movimiento que ya salió de él, o uno nuevo con lo que se entendió. */
    suspend fun borrador(ctx: Context, n: NotificacionCruda, tipo: String): Transaccion {
        val dao = FinanzasDb.get(ctx).dao()
        val clave = Borrador.clave(n)
        dao.deAviso(clave, clave.substringBeforeLast('|'), n.fecha)?.let { return if (it.tipo == Tipos.MSI) it else it.copy(tipo = tipo) }
        val b = Borrador.de(n, tipo)
        return b.copy(categoria = categoriaPara(dao, b.comercio))
    }

    /**
     * Guarda el movimiento de un aviso "por revisar" y lo marca como revisado. Lleva la llave del aviso: cuando la app
     * aprenda a leer ese formato no lo registra otra vez.
     */
    suspend fun registrarAviso(ctx: Context, n: NotificacionCruda, t: Transaccion, recordarCategoria: Boolean) {
        val dao = FinanzasDb.get(ctx).dao()
        val nuevo = t.id == 0L
        guardar(ctx, t, recordarCategoria)
        dao.etiquetarCruda(n.id, if (t.tipo == Tipos.MSI) Tipos.GASTO else t.tipo)
        if (nuevo) revisarLimites(ctx, t)
    }

    /** Ese aviso es de un movimiento que ya tenías: se marca como revisado y no se registra otro. */
    suspend fun avisoYaRegistrado(ctx: Context, n: NotificacionCruda, tipo: String) {
        val db = FinanzasDb.get(ctx)
        db.withTransaction {
            db.dao().descartarClave(ClaveDescartada(Borrador.clave(n)))
            db.dao().etiquetarCruda(n.id, tipo)
        }
    }

    suspend fun guardar(ctx: Context, t: Transaccion, recordarCategoria: Boolean) {
        val db = FinanzasDb.get(ctx)
        val dao = db.dao()
        db.withTransaction {
            val antes = if (t.id == 0L) null else dao.porId(t.id)
            when {
                t.id == 0L -> dao.insertar(t)
                antes != null -> actualizarConLigas(
                    dao, antes,
                    // El formulario pudo abrirse antes de que llegara el aviso del banco: las claves y tu parte son las de la base.
                    t.copy(
                        claveUnica = antes.claveUnica, claveVinculada = antes.claveVinculada, miParte = antes.miParte,
                        // Una compra a meses solo deja de serlo con quitarMeses, y su mensualidad siempre es gasto.
                        tipo = if (antes.tipo == Tipos.MSI || antes.fuente == Meses.FUENTE) antes.tipo else t.tipo,
                    ),
                )
            }
            // Si elegiste otra categoría, la recordamos para los siguientes pagos en ese comercio.
            if (recordarCategoria) dao.guardarCategoria(CategoriaComercio(t.comercio, t.categoria))
        }
        refrescarWidgets(ctx)
    }

    /** Guarda [t] y lleva el cambio a lo que depende de él: su gasto en un split y sus mensualidades. */
    private suspend fun actualizarConLigas(dao: TransaccionDao, antes: Transaccion, t: Transaccion) {
        val otroMonto = abs(antes.monto - t.monto) > 0.004
        val miParte = when {
            !otroMonto -> t.miParte
            else -> Grupos.seguirMovimiento(dao, t.id, t.monto)
                ?: t.miParte?.let { if (antes.monto > 0) Grupos.centavos(it * t.monto / antes.monto) else it }
        }
        val nuevo = t.copy(miParte = miParte)
        dao.actualizar(nuevo)
        if (nuevo.tipo != Tipos.MSI) return
        if (otroMonto) repartirEnMensualidades(dao, nuevo)
        if (antes.comercio != t.comercio || antes.categoria != t.categoria) dao.mensualidadesDe(Meses.prefijo(t.id)).forEach {
            dao.actualizar(it.copy(comercio = t.comercio, categoria = t.categoria))
        }
        if (antes.tarjeta != t.tarjeta) {
            // Se siguen pagando los mismos meses, ahora con los cortes de la otra tarjeta.
            val (corteAntes, limiteAntes) = diasDe(dao, antes.tarjeta)
            val (corte, limite) = diasDe(dao, t.tarjeta)
            val cuotas = dao.mensualidadesDe(Meses.prefijo(t.id)).sortedBy { it.claveUnica?.substringAfterLast('|')?.toIntOrNull() }
            if (cuotas.isNotEmpty()) {
                val primerMes = Meses.mesDePago(cuotas.first().fecha, corteAntes, limiteAntes)
                val fechas = Meses.fechas(primerMes, cuotas.size, corte, limite)
                cuotas.forEachIndexed { i, c -> dao.actualizar(c.copy(tarjeta = t.tarjeta, fecha = fechas[i])) }
            }
        }
    }

    /** Día de corte y límite de pago; una que no es de crédito cobra como si venciera el día 1. */
    private suspend fun diasDe(dao: TransaccionDao, tarjeta: String): Pair<Int, Int> {
        val config = dao.tarjetasConfig().firstOrNull { it.nombre == tarjeta }
        val limite = config?.diaLimite ?: 1
        return (config?.diaCorte ?: limite) to limite
    }

    /** Guarda las fechas de una tarjeta. Si cambió el corte, lo que se guarda por corte se va con él. */
    suspend fun guardarTarjeta(ctx: Context, t: TarjetaConfig, hoy: LocalDate = LocalDate.now()) {
        val db = FinanzasDb.get(ctx)
        val mover = db.withTransaction { guardarTarjetaSinRefrescar(db.dao(), t, hoy) } ?: return
        EstadosTarjeta.recorrer(ctx, t.nombre, mover)
        refrescarWidgets(ctx)
    }

    /**
     * Mueve también las mensualidades que faltan y la marca de pagada. Regresa cómo recorrer lo que vive fuera de la
     * base ([EstadosTarjeta.recorrer]), o null si el corte no cambió.
     */
    private suspend fun guardarTarjetaSinRefrescar(dao: TransaccionDao, t: TarjetaConfig, hoy: LocalDate): ((LocalDate) -> LocalDate)? {
        val antes = dao.tarjetasConfig().firstOrNull { it.nombre == t.nombre }
        if (antes == null || antes.diaCorte == t.diaCorte) {
            dao.guardarTarjeta(t)
            return null
        }
        val zona = ZoneId.systemDefault()
        val ultimo = Ciclos.para(antes.diaCorte, antes.diaLimite, hoy).ultimoCorte
        val mover = Ciclos.alCambiar(antes.diaCorte, antes.diaLimite, t.diaCorte, t.diaLimite, ultimo)
        dao.observarMeses().first().filter { it.fuente == Meses.FUENTE && it.tarjeta == t.nombre }.forEach {
            val dia = Instant.ofEpochMilli(it.fecha).atZone(zona).toLocalDate()
            // Lo ya pagado se queda en su mes.
            if (dia >= ultimo) dao.actualizar(it.copy(fecha = mover(dia).atTime(12, 0).atZone(zona).toInstant().toEpochMilli()))
        }
        val ahora = Ciclos.para(t.diaCorte, t.diaLimite, hoy).ultimoCorte
        dao.guardarTarjeta(t.copy(
            // Si el que tocaba pagar vuelve a quedar abierto, el que ahora sale como último es uno anterior, ya pagado.
            pagadoCorte = if (mover(ultimo) > ahora) ahora.toEpochDay() else t.pagadoCorte?.let { mover(LocalDate.ofEpochDay(it)).toEpochDay() },
        ))
        return mover
    }

    /** Vuelve a repartir el monto y tu parte de [compra] entre las mensualidades que ya tiene. */
    internal suspend fun repartirEnMensualidades(dao: TransaccionDao, compra: Transaccion) {
        val cuotas = dao.mensualidadesDe(Meses.prefijo(compra.id))
        if (cuotas.isEmpty()) return
        val montos = Meses.montos(compra.monto, cuotas.size)
        val partes = compra.miParte?.let { Meses.montos(it, cuotas.size) }
        cuotas.forEachIndexed { i, c -> dao.actualizar(c.copy(monto = montos[i], miParte = partes?.get(i))) }
    }

    /**
     * Te regresaron (todo o parte de) [compra]: deja de contar en "Gastado" en la misma proporción y la
     * devolución ya no suma como ingreso. El monto de la compra no cambia: es lo que cobró la tarjeta.
     */
    private suspend fun ligarDevolucion(dao: TransaccionDao, compra: Transaccion, devolucion: Transaccion) {
        if (compra.tipo != Tipos.GASTO || devolucion.tipo != Tipos.INGRESO || compra.monto <= 0 || !compra.enPesos || !devolucion.enPesos) return
        if (devolucion.monto > compra.monto + 0.01) return
        dao.actualizar(compra.copy(miParte = Grupos.centavos((compra.mio * (1 - devolucion.monto / compra.monto)).coerceAtLeast(0.0))))
        val nota = "Devolución de ${compra.comercio}"
        dao.actualizar(devolucion.copy(tipo = Tipos.TRANSFERENCIA, nota = if (devolucion.nota.isBlank()) nota else "${devolucion.nota} · $nota"))
    }

    suspend fun eliminar(ctx: Context, t: Transaccion) {
        val db = FinanzasDb.get(ctx)
        db.withTransaction { eliminarSinRefrescar(db.dao(), t) }
        refrescarWidgets(ctx)
    }

    private suspend fun eliminarSinRefrescar(dao: TransaccionDao, t: Transaccion) {
        // Si borras una compra a meses, sus mensualidades se van con ella.
        if (t.tipo == Tipos.MSI) dao.borrarMensualidades(Meses.prefijo(t.id))
        // Sus claves se recuerdan: si la notificación sigue visible o la app la reescribe, no regresa.
        if (t.fuente != Meses.FUENTE) descartarClaves(dao, dao.porId(t.id) ?: t)
        // Lo que estaba ligado se queda, sin liga: en el split ya se puede corregir el monto.
        dao.religarSplit(t.id, null)
        dao.religarCobros(t.id, null)
        dao.religarDeudas(t.id, null)
        dao.eliminar(t)
    }

    /**
     * [quitar] es el mismo movimiento que [conservar]: se borra y sus claves se recuerdan para que la
     * notificación (o el estado de cuenta) no lo vuelva a meter.
     */
    suspend fun marcarDuplicado(ctx: Context, quitar: Transaccion, conservar: Transaccion) {
        FinanzasDb.get(ctx).withTransaction { marcarDuplicadoSinRefrescar(ctx, quitar, conservar) }
        refrescarWidgets(ctx)
    }

    private suspend fun marcarDuplicadoSinRefrescar(ctx: Context, quitar: Transaccion, conservar: Transaccion) {
        val dao = FinanzasDb.get(ctx).dao()
        descartarClaves(dao, quitar)
        // Lo que le habías agregado al que se va (split, nota, lugar) pasa al que se queda.
        val lugar = if (conservar.lat != null) conservar else quitar
        // Como al juntar dos avisos: "cargo a tu cuenta" no dice dónde ni que fue compra; si el otro lo sabe, se queda eso.
        val sinNombre = conservar.comercio.startsWith(BbvaParser.CARGO) && !quitar.comercio.startsWith(BbvaParser.CARGO)
        val eraCompra = conservar.tipo == Tipos.TRANSFERENCIA && !conservar.entro && quitar.tipo == Tipos.GASTO
        dao.actualizar(conservar.copy(
            tipo = if (eraCompra) Tipos.GASTO else conservar.tipo,
            comercio = if (sinNombre) quitar.comercio else conservar.comercio,
            categoria = if (conservar.categoria == "Otros") quitar.categoria else conservar.categoria,
            miParte = conservar.miParte ?: quitar.miParte,
            nota = conservar.nota.ifBlank { quitar.nota },
            lat = lugar.lat, lon = lugar.lon, lugar = lugar.lugar,
        ))
        dao.religarSplit(quitar.id, conservar.id.takeIf { dao.gastoDeMovimiento(it) == null })
        if (dao.gastoDeMovimiento(conservar.id)?.tipo == Grupos.PAGO) Grupos.ligarDeposito(dao, conservar.id)
        dao.religarCobros(quitar.id, conservar.id)
        dao.religarDeudas(quitar.id, conservar.id)
        if (quitar.tipo == Tipos.MSI) dao.borrarMensualidades(Meses.prefijo(quitar.id))
        dao.eliminar(quitar)
    }

    private suspend fun descartarClaves(dao: TransaccionDao, t: Transaccion) =
        listOfNotNull(t.claveUnica, t.claveVinculada).forEach {
            dao.descartarClave(ClaveDescartada(it))
            // Una llave vieja (sin hora) también se guarda con ella: así la busca la app si vuelve a leer ese aviso.
            if (!it.startsWith("${WalletParser.id}|") && !it.endsWith("|${t.fecha}")) dao.descartarClave(ClaveDescartada("$it|${t.fecha}"))
        }

    suspend fun posiblesDuplicados(ctx: Context, t: Transaccion): List<Transaccion> {
        val tresDias = 3 * 86_400_000L
        // El de dólares no coincide en monto con su par en pesos: se busca por banco y comercio.
        if (!t.enPesos) return FinanzasDb.get(ctx).dao().gastosRango(t.fecha - tresDias, t.fecha + tresDias)
            .filter { it.id != t.id && it.enPesos && it.fuente != Meses.FUENTE && Gemelas.mismoBanco(it.tarjeta, t.tarjeta) && Gemelas.mismoComercio(it.comercio, t.comercio) }
        return FinanzasDb.get(ctx).dao()
            .posiblesDuplicados(t.id, t.monto, t.fecha, t.fecha - tresDias, t.fecha + tresDias)
            .filter { it.fuente != Meses.FUENTE }
    }

    /** Divide [compra] en [meses] mensualidades a partir de [primerMes]. Si ya estaba a meses, las rehace. */
    suspend fun pasarAMeses(ctx: Context, compra: Transaccion, meses: Int, primerMes: YearMonth) {
        FinanzasDb.get(ctx).withTransaction { pasarAMesesSinRefrescar(ctx, compra, meses, primerMes) }
        refrescarWidgets(ctx)
    }

    private suspend fun pasarAMesesSinRefrescar(ctx: Context, compra: Transaccion, meses: Int, primerMes: YearMonth) {
        require(meses >= 2 && compra.id != 0L)
        val dao = FinanzasDb.get(ctx).dao()
        val (diaCorte, diaLimite) = diasDe(dao, compra.tarjeta)
        dao.borrarMensualidades(Meses.prefijo(compra.id))
        dao.actualizar(compra.copy(tipo = Tipos.MSI))
        Meses.mensualidades(compra, meses, primerMes, diaCorte, diaLimite).forEach { dao.insertar(it) }
    }

    /** Regresa la compra a un gasto normal y borra sus mensualidades. */
    suspend fun quitarMeses(ctx: Context, compra: Transaccion) {
        val db = FinanzasDb.get(ctx)
        db.withTransaction {
            db.dao().borrarMensualidades(Meses.prefijo(compra.id))
            db.dao().actualizar(compra.copy(tipo = Tipos.GASTO))
        }
        refrescarWidgets(ctx)
    }

    suspend fun refrescarWidgets(ctx: Context) = FinanzasWidget().updateAll(ctx)
}
