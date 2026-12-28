package com.misfinanzas

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.NotificacionCruda
import com.misfinanzas.data.TarjetaConfig
import com.misfinanzas.data.Transaccion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.ZoneId

/** Si estabas viendo otro mes a propósito, ahí te quedas. */
internal fun mesAlVolver(viendo: YearMonth, antes: YearMonth, hoy: YearMonth) = if (viendo == antes) hoy else viendo

@OptIn(ExperimentalCoroutinesApi::class)
class FinanzasViewModel(app: Application) : AndroidViewModel(app) {
    private val db = FinanzasDb.get(app)
    private val dao = db.dao()
    private val zona = ZoneId.systemDefault()

    private val _mes = MutableStateFlow(YearMonth.now())
    val mes: StateFlow<YearMonth> = _mes.asStateFlow()
    private var mesDeHoy = YearMonth.now()

    /** Al regresar a la app: si cambió el mes mientras seguía abierta y veías el actual, pasa al nuevo. */
    fun alVolver() {
        val hoy = YearMonth.now()
        _mes.value = mesAlVolver(_mes.value, mesDeHoy, hoy)
        mesDeHoy = hoy
        _hoy.value = java.time.LocalDate.now()
    }

    /** La fecha de hoy; se actualiza al regresar a la app. */
    private val _hoy = MutableStateFlow(java.time.LocalDate.now())
    val hoy: StateFlow<java.time.LocalDate> = _hoy.asStateFlow()

    // ---------- Presupuesto ----------

    fun gastosDe(p: Presupuesto.Periodo) = Presupuesto.rango(p, zona).let { (desde, hasta) -> dao.observarRango(desde, hasta) }

    /** Depósitos de nómina de los meses que se pueden ver en Estados y recibos. */
    val nominas: StateFlow<List<Documentos.Nomina>> =
        dao.observarIngresosDesde(YearMonth.now().minusMonths(14).atDay(1).atStartOfDay(zona).toInstant().toEpochMilli())
            .map { Documentos.nominas(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Sigue aunque salgas de la pantalla. */
    fun leerDrive(mes: YearMonth, token: String? = null) = viewModelScope.launch { Recibos.sincronizar(getApplication(), token, mes) }

    suspend fun alcanza(hoy: java.time.LocalDate) = Alcanza.resultado(getApplication(), hoy)

    suspend fun gastosUltimos30(): Map<Presupuesto.Grupo, Double> {
        val hoy = java.time.LocalDate.now()
        val (desde, hasta) = Presupuesto.rango(Presupuesto.Periodo(hoy.minusDays(29), hoy), zona)
        return Presupuesto.porGrupo(dao.gastosRango(desde, hasta), dao.tarjetasConfig().map { it.nombre }.toSet())
    }

    val transacciones: StateFlow<List<Transaccion>> = _mes
        .flatMapLatest { m ->
            val desde = m.atDay(1).atStartOfDay(zona).toInstant().toEpochMilli()
            val hasta = m.plusMonths(1).atDay(1).atStartOfDay(zona).toInstant().toEpochMilli()
            dao.observarRango(desde, hasta)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Movimientos del mes que tienen ubicación, para el mapa. */
    val conUbicacion: StateFlow<List<Transaccion>> = _mes
        .flatMapLatest { m ->
            val desde = m.atDay(1).atStartOfDay(zona).toInstant().toEpochMilli()
            val hasta = m.plusMonths(1).atDay(1).atStartOfDay(zona).toInstant().toEpochMilli()
            dao.observarConUbicacion(desde, hasta)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tarjetas: StateFlow<List<String>> = dao.observarTarjetas()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val crudas: StateFlow<List<NotificacionCruda>> = dao.observarCrudas()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val crudasSinRevisar: StateFlow<Int> = dao.observarCrudasSinRevisar()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun etiquetar(n: NotificacionCruda, etiqueta: String?) = viewModelScope.launch { dao.etiquetarCruda(n.id, etiqueta) }

    suspend fun borradorDeAviso(n: NotificacionCruda, tipo: String) = Registro.borrador(getApplication(), n, tipo)

    fun registrarAviso(n: NotificacionCruda, t: Transaccion, categoriaCambio: Boolean) =
        viewModelScope.launch { Registro.registrarAviso(getApplication(), n, t, categoriaCambio) }

    fun avisoYaRegistrado(n: NotificacionCruda, tipo: String) =
        viewModelScope.launch { Registro.avisoYaRegistrado(getApplication(), n, tipo) }

    fun borrarIgnoradas() = viewModelScope.launch { dao.borrarCrudasIgnoradas() }

    val tarjetasConfig: StateFlow<List<TarjetaConfig>> = dao.observarTarjetasConfig()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val primeraFecha: StateFlow<Long?> = dao.observarPrimeraFecha()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Movimientos de los últimos 14 meses: alcanzan para los 12 cortes que se pueden ver hacia atrás en Tarjetas. */
    val recientes: StateFlow<List<Transaccion>> = dao.observarRango(
        desde = YearMonth.now().minusMonths(14).atDay(1).atStartOfDay(zona).toInstant().toEpochMilli(),
        hasta = Long.MAX_VALUE,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun guardarTarjeta(t: TarjetaConfig) = viewModelScope.launch { dao.guardarTarjeta(t) }

    fun eliminarTarjeta(t: TarjetaConfig) = viewModelScope.launch { dao.eliminarTarjeta(t) }

    fun cambiarMes(delta: Long) {
        _mes.value = _mes.value.plusMonths(delta)
    }

    fun guardar(t: Transaccion, categoriaCambio: Boolean) = viewModelScope.launch {
        Registro.guardar(getApplication(), t, categoriaCambio)
    }

    fun eliminar(t: Transaccion) = viewModelScope.launch { Registro.eliminar(getApplication(), t) }

    /** Compras a meses (con sus mensualidades), de cualquier fecha. */
    val meses: StateFlow<List<Meses.Plan>> = dao.observarMeses()
        .map(Meses::agrupar)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun pasarAMeses(t: Transaccion, meses: Int, primerMes: YearMonth) =
        viewModelScope.launch { Registro.pasarAMeses(getApplication(), t, meses, primerMes) }

    fun quitarMeses(t: Transaccion) = viewModelScope.launch { Registro.quitarMeses(getApplication(), t) }

    suspend fun posiblesDuplicados(t: Transaccion) = Registro.posiblesDuplicados(getApplication(), t)

    fun marcarDuplicado(quitar: Transaccion, conservar: Transaccion) =
        viewModelScope.launch { Registro.marcarDuplicado(getApplication(), quitar, conservar) }

    // ---------- Me deben ----------

    init {
        viewModelScope.launch { Cobros.generar(getApplication()) }
        // Fotos de ticket tomadas en un gasto que al final no se guardó.
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val viejas = System.currentTimeMillis() - 6L * 3_600_000L
            Tickets.carpetaPendientes(getApplication()).listFiles().orEmpty().filter { it.lastModified() < viejas }.forEach { it.delete() }
        }
    }

    val acuerdos: StateFlow<List<com.misfinanzas.data.Acuerdo>> = dao.observarAcuerdos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val cobros: StateFlow<List<com.misfinanzas.data.Cobro>> = dao.observarCobros()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Transferencias recibidas en los últimos 90 días: posibles pagos de quien te debe. */
    val ingresosRecientes: StateFlow<List<Transaccion>> = dao.observarIngresosDesde(System.currentTimeMillis() - 90L * 86_400_000L)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun crearAcuerdo(d: com.misfinanzas.ui.Datos) = viewModelScope.launch {
        val desde = if (d.meses == 1) Cobros.mesDeUnaVez(java.time.LocalDate.now(), d.dia) else null
        Cobros.crear(getApplication(), d.personas, d.concepto, d.monto, d.dia, d.meses, d.actual, d.esteMesPagado, desde)
    }

    fun editarAcuerdo(a: com.misfinanzas.data.Acuerdo) = viewModelScope.launch { Cobros.editar(getApplication(), a) }

    fun marcarCobro(c: com.misfinanzas.data.Cobro, pagado: Long?, abonoId: Long?) = viewModelScope.launch {
        dao.marcarCobro(c.id, pagado, abonoId)
        // Deshacer en un acuerdo que ya se había cerrado solo (todo pagado): vuelve a estar activo.
        if (pagado == null) acuerdos.value.firstOrNull { it.id == c.acuerdoId && !it.activo }?.let { dao.actualizarAcuerdo(it.copy(activo = true)) }
        Cobros.generar(getApplication())
    }

    fun cambiarMontoCobro(c: com.misfinanzas.data.Cobro, monto: Double) = viewModelScope.launch { dao.cambiarMontoCobro(c.id, monto) }

    fun terminarAcuerdo(a: com.misfinanzas.data.Acuerdo) = viewModelScope.launch {
        db.withTransaction {
            dao.actualizarAcuerdo(a.copy(activo = false))
            dao.borrarCobrosPendientes(a.id)
        }
    }

    fun borrarAcuerdo(a: com.misfinanzas.data.Acuerdo) = viewModelScope.launch {
        db.withTransaction {
            dao.borrarCobros(a.id)
            dao.borrarAcuerdo(a.id)
        }
    }

    // ---------- Personas ----------

    /** Cambia el nombre en todo lo de esa persona (también sirve para unir "Anabel" con "Ana"). */
    fun renombrarPersona(p: Personas.Perfil, nombre: String) = viewModelScope.launch {
        Personas.renombrar(getApplication(), p, nombre)
    }

    // ---------- Grupos ----------

    val grupos: StateFlow<List<com.misfinanzas.data.Grupo>> = dao.observarGrupos()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val miembros: StateFlow<List<com.misfinanzas.data.GrupoMiembro>> = dao.observarMiembros()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val grupoGastos: StateFlow<List<com.misfinanzas.data.GrupoGasto>> = dao.observarGrupoGastos()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val grupoPartes: StateFlow<List<com.misfinanzas.data.GrupoParte>> = dao.observarGrupoPartes()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun crearGrupo(nombre: String, personas: List<String>) = viewModelScope.launch { Grupos.crear(getApplication(), nombre, personas) }
    fun editarGrupo(g: com.misfinanzas.data.Grupo, personas: List<String>) = viewModelScope.launch {
        val estaba = grupos.value.firstOrNull { it.id == g.id }
        Grupos.editar(getApplication(), g, personas)
        // Al terminar el split se guarda en Drive (fotos + resumen) en cuanto haya internet.
        if (estaba?.activo == true && !g.activo) Respaldo.programarSplit(getApplication(), g.id)
        com.misfinanzas.widget.SplitWidget.refrescar(getApplication())
    }
    fun borrarGrupo(g: com.misfinanzas.data.Grupo) = viewModelScope.launch {
        Grupos.borrar(getApplication(), g)
        com.misfinanzas.widget.SplitWidget.refrescar(getApplication())
    }
    fun guardarGrupoGasto(g: com.misfinanzas.data.GrupoGasto, partes: Map<String, Double>, fotos: List<java.io.File>? = null) =
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            Grupos.guardarGasto(getApplication(), g, partes, fotos)
            ticketsCambiados.value++
            com.misfinanzas.widget.SplitWidget.refrescar(getApplication())
        }

    /** Sube cada vez que cambian las fotos de tickets, para que la lista vuelva a leer cuántas hay. */
    val ticketsCambiados = MutableStateFlow(0)
    fun borrarGrupoGasto(g: com.misfinanzas.data.GrupoGasto) = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        Grupos.borrarGasto(getApplication(), g)
        ticketsCambiados.value++
        com.misfinanzas.widget.SplitWidget.refrescar(getApplication())
    }

    // ---------- Debo ----------

    val deudas: StateFlow<List<com.misfinanzas.data.Deuda>> = dao.observarDeudas()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val deudaMovs: StateFlow<List<com.misfinanzas.data.DeudaMov>> = dao.observarDeudaMovs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Transferencias que salieron en los últimos 30 días: posibles abonos a lo que debes. */
    val transferenciasRecientes: StateFlow<List<Transaccion>> = dao.observarTransferenciasDesde(System.currentTimeMillis() - 30L * 86_400_000L)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun crearDeuda(persona: String, debesAhora: Double?, tarifa: Double?, preguntar: Boolean) = viewModelScope.launch {
        Deudas.crear(getApplication(), persona, debesAhora, tarifa, preguntar)
    }

    fun editarDeuda(d: com.misfinanzas.data.Deuda) = viewModelScope.launch { dao.actualizarDeuda(d) }

    fun borrarDeuda(d: com.misfinanzas.data.Deuda) = viewModelScope.launch {
        db.withTransaction {
            dao.borrarMovsDe(d.id)
            dao.borrarDeuda(d.id)
        }
    }

    fun anotarEnDeuda(m: com.misfinanzas.data.DeudaMov) = viewModelScope.launch { dao.insertarDeudaMov(m) }

    fun editarDeudaMov(m: com.misfinanzas.data.DeudaMov) = viewModelScope.launch { dao.actualizarDeudaMov(m) }

    fun borrarDeudaMov(m: com.misfinanzas.data.DeudaMov) = viewModelScope.launch { dao.borrarDeudaMov(m.id) }
}
