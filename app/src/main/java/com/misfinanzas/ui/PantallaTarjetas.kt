package com.misfinanzas.ui

import android.Manifest
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.misfinanzas.R
import com.misfinanzas.Ajustes
import com.misfinanzas.AvisoPago
import com.misfinanzas.Ciclo
import com.misfinanzas.Ciclos
import com.misfinanzas.EstadosTarjeta
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.Lineas
import com.misfinanzas.Meses
import com.misfinanzas.Tipos
import com.misfinanzas.data.TarjetaConfig
import com.misfinanzas.data.Transaccion
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val fmtCorto = DateTimeFormatter.ofPattern("d MMM", Locale("es", "MX"))
private fun corta(d: LocalDate) = d.format(fmtCorto).removeSuffix(".")

private fun cuandoFalta(dias: Long) = when {
    dias == 0L -> "hoy"
    dias == 1L -> "mañana"
    else -> "en $dias días"
}

/** Gastos de [tarjeta] cuyas fechas caen dentro de [dias] (ambos extremos incluidos). */
private fun List<Transaccion>.gastoEn(tarjeta: String, dias: ClosedRange<LocalDate>) =
    filter { it.tipo == Tipos.GASTO && it.tarjeta == tarjeta && diaDe(it.fecha) in dias }.sumOf { it.pesos }

/** Fechas de corte y pago de cada tarjeta de crédito, con lo gastado en cada periodo. */
@Composable
fun PantallaTarjetas(vm: FinanzasViewModel) {
    val sinOrden by vm.tarjetasConfig.collectAsStateWithLifecycle()
    val tarjetas = Ajustes.enOrden(sinOrden, Ajustes.ordenTarjetas) { it.nombre }
    val movimientos by vm.recientes.collectAsStateWithLifecycle()
    val primeraFecha by vm.primeraFecha.collectAsStateWithLifecycle()
    val planes by vm.meses.collectAsStateWithLifecycle()
    PedirPermisoNotificaciones()
    val hoy by vm.hoy.collectAsStateWithLifecycle()
    ContenidoTarjetas(hoy, tarjetas, movimientos, planes, primeraFecha?.let(::diaDe), { vm.guardarTarjeta(it) }, { vm.eliminarTarjeta(it) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContenidoTarjetas(
    hoy: LocalDate,
    tarjetas: List<TarjetaConfig>,
    movimientos: List<Transaccion>,
    planes: List<Meses.Plan>,
    primerDia: LocalDate?,
    onGuardar: (TarjetaConfig) -> Unit,
    onEliminar: (TarjetaConfig) -> Unit,
) {
    val ctx = LocalContext.current
    var editando by remember { mutableStateOf<TarjetaConfig?>(null) }
    // 0 = hoy; 1 = un corte atrás, etc.
    var atras by remember { mutableStateOf(0) }
    var montoBanco by remember { mutableStateOf<Pair<String, LocalDate>?>(null) }
    remember { EstadosTarjeta.cargar(ctx); Lineas.cargar(ctx) }
    var detalle by remember { mutableStateOf<String?>(null) }
    val enDetalle = tarjetas.firstOrNull { it.nombre == detalle }
    val nueva = { editando = TarjetaConfig(nombre = "", diaCorte = 1, diaLimite = 20) }
    val lista = remember { LazyListState() }
    var ordenando by remember { mutableStateOf(false) }

    // Lo de una tarjeta que cambia según el corte que ves.
    val datosDe = { t: TarjetaConfig, cuantos: Int ->
        val ciclo = Ciclos.haceCortes(t.diaCorte, t.diaLimite, hoy, cuantos)
        Vista(
            t, ciclo, hoy, esHoy = cuantos == 0,
            gastoCerrado = movimientos.gastoEn(t.nombre, ciclo.periodoCerrado),
            gastoActual = movimientos.gastoEn(t.nombre, ciclo.periodoActual),
            primerDia = primerDia,
            onPagada = { pagada -> onGuardar(t.copy(pagadoCorte = if (pagada) ciclo.ultimoCorte.toEpochDay() else null)) },
            onMontoBanco = { corte -> montoBanco = t.nombre to corte },
            linea = { porPagar -> Lineas.de(t.nombre)?.let { Lineas.Uso(Lineas.usado(t.nombre, porPagar, ciclo, movimientos, planes), it) } },
        )
    }

    if (enDetalle != null) {
        DetalleTarjeta(datosDe(enDetalle, 0), movimientos, planes.filter { it.tarjeta == enDetalle.nombre }, onEditar = { editando = enDetalle }, onVolver = { detalle = null })
    } else Scaffold(
        topBar = {
            TopAppBar(title = { Text("Tarjetas") }, actions = { if (tarjetas.size > 1) BotonTexto("Ordenar", { ordenando = true }) })
        },
        floatingActionButton = { if (tarjetas.isNotEmpty()) BotonAgregar(onClick = nueva) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            state = lista,
            contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (tarjetas.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 72.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    CirculoIcono(R.drawable.ic_credit_card, 64.dp)
                    Text("Todavía no hay tarjetas", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Con el día de corte y el de pago te digo cuánto llevas, cuánto toca pagar y te aviso antes de la fecha límite.",
                        Modifier.padding(horizontal = 16.dp), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BotonPrincipal("Agregar tarjeta", nueva, Modifier.fillMaxWidth().padding(top = 12.dp), alto = 48.dp)
                }
            } else item(key = "navegar") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { atras++ }, enabled = atras < 12) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Corte anterior") }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when (atras) { 0 -> "Ahora"; 1 -> "Hace un corte"; else -> "Hace $atras cortes" },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (atras > 0) BotonTexto("Volver a hoy", { atras = 0 })
                        else {
                            val deben = tarjetas.map { datosDe(it, 0).porPagar }.filter { it > 0.005 }
                            Detalle(if (deben.isEmpty()) "Nada por pagar" else "Por pagar ${dinero(deben.sum())} en ${deben.size} ${if (deben.size == 1) "tarjeta" else "tarjetas"}")
                        }
                    }
                    IconButton(onClick = { atras-- }, enabled = atras > 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Corte siguiente") }
                }
            }
            items(tarjetas, key = { it.nombre }) { t -> TarjetaCredito(datosDe(t, atras)) { detalle = t.nombre } }
        }
    }

    if (ordenando) FormularioOrden(tarjetas) { ordenando = false }

    editando?.let { t ->
        FormularioTarjeta(
            inicial = t,
            onGuardar = { onGuardar(it); editando = null },
            onEliminar = { onEliminar(t); editando = null; detalle = null },
            onCerrar = { editando = null },
        )
    }
    montoBanco?.let { (tarjeta, corte) -> FormularioMontoBanco(tarjeta, corte, onCerrar = { montoBanco = null }) }
}

/** Una tarjeta en el corte que se está viendo, con lo que se puede hacer con él. */
private class Vista(
    val t: TarjetaConfig,
    val ciclo: Ciclo,
    val hoy: LocalDate,
    val esHoy: Boolean,
    val gastoCerrado: Double,
    val gastoActual: Double,
    val primerDia: LocalDate?,
    val onPagada: (Boolean) -> Unit,
    val onMontoBanco: (LocalDate) -> Unit,
    /** Línea usada según lo que falta del último corte; null si no has puesto el límite. */
    linea: (Double) -> Lineas.Uso?,
) {
    val pagada = t.pagadoCorte == ciclo.ultimoCorte.toEpochDay()
    /** Lo que falta del último corte: lo del banco menos lo abonado o, sin él, las compras vistas. */
    val porPagar = if (pagada) 0.0 else EstadosTarjeta.de(t.nombre, ciclo.ultimoCorte)?.falta ?: gastoCerrado
    val uso = if (esHoy) linea(porPagar) else null
    // Si el periodo empezó antes del primer movimiento registrado, el monto está incompleto.
    val cerradoIncompleto = primerDia == null || ciclo.periodoCerrado.start < primerDia
    val cerradoSinDatos = primerDia == null || ciclo.periodoCerrado.endInclusive < primerDia
    val actualIncompleto = primerDia == null || ciclo.periodoActual.start < primerDia
}

private fun rango(r: ClosedRange<LocalDate>) = "${corta(r.start)} – ${corta(r.endInclusive)}"

/**
 * Un corte ya cerrado: cuánto (lo del banco manda; si no hay, "~" lo que vio la app), para cuándo y qué
 * hacer. El de hoy se pone rojo cuando la fecha límite está cerca y no la has pagado.
 */
@Composable
private fun BloqueCorte(v: Vista, corte: LocalDate, dias: ClosedRange<LocalDate>, limite: LocalDate, gasto: Double, sinDatos: Boolean, incompleto: Boolean) {
    val tocaPagar = v.esHoy && corte == v.ciclo.ultimoCorte
    val pagada = v.t.pagadoCorte == corte.toEpochDay()
    val faltan = Ciclos.diasEntre(v.hoy, limite)
    val estado = EstadosTarjeta.de(v.t.nombre, corte)
    val urge = tocaPagar && !pagada && AvisoPago.urge(faltan, v.t.avisarDiasAntes, estado?.falta ?: gasto)
    val suave = if (urge) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant

    Tarjeta(color = if (urge) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer, margen = 14.dp, espacio = 8.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(
                    if (tocaPagar) (if (pagada) "ÚLTIMO CORTE" else "POR PAGAR") else "CORTE DEL ${corta(corte).uppercase()}",
                    style = MaterialTheme.typography.labelSmall, color = suave,
                )
                Detalle(rango(dias), color = suave)
            }
            if (tocaPagar && pagada) InsigniaBien("Pagada")
            else Insignia(
                if (estado != null) "Del banco" else if (sinDatos) "Sin datos" else "Solo compras vistas",
                MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    estado != null -> dinero(if (estado.abonado > 0) estado.falta else estado.monto)
                    sinDatos -> "—"
                    else -> "~${dinero(gasto)}"
                },
                Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, maxLines = 1,
            )
            if (estado != null && estado.abonado > 0) Detalle("falta de ${dinero(estado.monto)}", color = suave)
        }
        if (!(tocaPagar && pagada)) Text(
            when {
                !tocaPagar -> "Se pagaba antes del ${corta(limite)}"
                faltan < 0 -> "Venció el ${corta(limite)} · si ya la pagaste, márcala"
                else -> "Pagar antes del ${corta(limite)} · ${cuandoFalta(faltan)}"
            },
            style = if (urge) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
            color = if (urge) MaterialTheme.colorScheme.error else if (tocaPagar && faltan >= 0) MaterialTheme.colorScheme.onSurface else suave,
        )
        if (estado == null && incompleto && !sinDatos) Detalle("Monto incompleto: la app no tiene datos de todo ese periodo.", color = suave)

        val poner = { v.onMontoBanco(corte) }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                tocaPagar && pagada -> {
                    BotonBorde("Deshacer", { v.onPagada(false) }, Modifier.weight(1f))
                    BotonBorde(if (estado != null) "Cambiar monto" else "Poner monto", poner, Modifier.weight(1f))
                }
                // También vencida: si no, quedaría pendiente hasta el siguiente corte aunque ya la hayas pagado.
                tocaPagar -> if (estado != null) {
                    BotonPrincipal("Ya la pagué", { v.onPagada(true) }, Modifier.weight(1f))
                    BotonBorde("Cambiar monto", poner, Modifier.weight(1f))
                } else {
                    // Sin el monto del banco lo de la app es solo un estimado: ponerlo va primero.
                    BotonPrincipal("Poner monto", poner, Modifier.weight(1f))
                    BotonBorde("Ya la pagué", { v.onPagada(true) }, Modifier.weight(1f))
                }
                else -> BotonBorde(if (estado != null) "Cambiar monto" else "Poner monto del banco", poner, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun BloqueCerrado(v: Vista) = BloqueCorte(v, v.ciclo.ultimoCorte, v.ciclo.periodoCerrado, v.ciclo.limitePago, v.gastoCerrado, v.cerradoSinDatos, v.cerradoIncompleto)

@Composable
internal fun LogoOColor(t: TarjetaConfig) = LogoTarjeta(t.nombre, tamano = 36.dp) {
    // Recuadro relleno con el color de la tarjeta; el icono va en blanco o en tinta según contraste.
    val relleno = t.color?.let { Color(it) } ?: MaterialTheme.colorScheme.onSurface
    Box(Modifier.size(36.dp).background(relleno, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_credit_card), contentDescription = null,
            tint = if (relleno.luminance() > 0.6f) Color(0xFF111418) else Color.White, modifier = Modifier.size(18.dp),
        )
    }
}

/** Una tarjeta de la lista: el corte que toca pagar y, abajo, el periodo que sigue abierto. */
@Composable
private fun TarjetaCredito(v: Vista, onAbrir: () -> Unit) {
    val t = v.t
    Tarjeta(
        onClick = onAbrir, color = MaterialTheme.colorScheme.surface, espacio = 14.dp,
        borde = BorderStroke(1.5.dp, t.color?.let { Color(it).legible() } ?: MaterialTheme.colorScheme.outline),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoOColor(t)
            Column(Modifier.weight(1f).padding(start = 12.dp), Arrangement.spacedBy(2.dp)) {
                Text(t.nombre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Detalle("Corte ${t.diaCorte} · Pago ${t.diaLimite}")
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (v.esHoy && v.pagada) CortePagado(v) else BloqueCerrado(v)
        val delBanco = EstadosTarjeta.de(t.nombre, v.ciclo.proximoCorte)
        if (v.esHoy) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text("Periodo actual · ${rango(v.ciclo.periodoActual)}", style = MaterialTheme.typography.labelMedium)
                Detalle("Corta ${cuandoFalta(Ciclos.diasEntre(v.hoy, v.ciclo.proximoCorte))} · se paga el ${corta(v.ciclo.limiteProximo)}")
                if (v.actualIncompleto) Detalle("Solo lo registrado desde que instalaste la app")
            }
            Text(dinero(delBanco?.falta ?: v.gastoActual), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
        } else BloqueCorte(
            v, v.ciclo.proximoCorte, v.ciclo.periodoActual, v.ciclo.limiteProximo, v.gastoActual,
            sinDatos = v.actualIncompleto && v.gastoActual == 0.0, incompleto = v.actualIncompleto,
        )
        // Nu avisa de su estado el mismo día del corte, cuando para la app el periodo sigue abierto.
        if (v.esHoy && v.hoy == v.ciclo.proximoCorte) BotonBorde(
            if (delBanco != null) "Cambiar monto del corte de hoy" else "Poner monto del corte de hoy",
            { v.onMontoBanco(v.ciclo.proximoCorte) }, Modifier.fillMaxWidth(),
        )
        v.uso?.let { LineaUsada(it) }
    }
}

/** Ya no hay nada que hacer con ese corte: un renglón basta. Deshacer y cambiar el monto quedan al abrir la tarjeta. */
@Composable
private fun CortePagado(v: Vista) {
    val estado = EstadosTarjeta.de(v.t.nombre, v.ciclo.ultimoCorte)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text("Último corte · ${corta(v.ciclo.ultimoCorte)}", style = MaterialTheme.typography.labelMedium)
            Detalle(when { estado != null -> dinero(estado.monto); v.cerradoSinDatos -> "Sin datos"; else -> "~${dinero(v.gastoCerrado)}" })
        }
        InsigniaBien("Pagada")
    }
}

/** Cuánto de la línea de crédito está ocupado, contando completas las compras a meses. */
@Composable
private fun LineaUsada(u: Lineas.Uso) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Línea usada", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        Text("${u.porciento} %", style = MaterialTheme.typography.labelLarge, color = colorLimite(u.fraccion, u.lleno, texto = true))
    }
    BarraFina(u.fraccion.toFloat(), colorLimite(u.fraccion, u.lleno))
    Detalle(if (u.lleno) "Sin espacio en tu límite de ${dinero(u.limite)}" else "Quedan ${dinero(u.libre)} de ${dinero(u.limite)}")
}

/** Escribir lo que dice la app del banco para un corte: pago para no generar intereses y lo ya abonado. */
@Composable
private fun FormularioMontoBanco(tarjeta: String, corte: LocalDate, onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    val previo = EstadosTarjeta.de(tarjeta, corte)
    fun texto(v: Double?) = v?.takeIf { it > 0 }?.let { "%.2f".format(Locale.US, it) } ?: ""
    var monto by remember { mutableStateOf(texto(previo?.monto)) }
    var abonado by remember { mutableStateOf(texto(previo?.abonado)) }
    fun numero(s: String) = s.replace(",", "").replace("$", "").trim().toDoubleOrNull()
    val montoOk = numero(monto)?.takeIf { it >= 0 }
    val abonoOk = if (abonado.isBlank()) 0.0 else numero(abonado)?.takeIf { it >= 0 }

    Formulario(
        "Monto del banco", onCerrar, habilitado = montoOk != null && abonoOk != null,
        onGuardar = { EstadosTarjeta.guardar(ctx, tarjeta, corte, montoOk, abonoOk ?: 0.0); onCerrar() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$tarjeta · corte del ${corta(corte)}", style = MaterialTheme.typography.titleMedium)
            Detalle("Cópialo de la app del banco. Reemplaza al que calcula la app, que solo ve compras.")
        }
        Campo("Pago para no generar intereses") { CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth(), grande = true) }
        Campo("Ya abonaste (opcional)") { CampoMonto(abonado, { abonado = it }, Modifier.fillMaxWidth()) }
        if (montoOk != null && abonoOk != null && abonoOk > 0) Tarjeta {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Te falta pagar", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(dinero((montoOk - abonoOk).coerceAtLeast(0.0)), style = MaterialTheme.typography.titleMedium)
            }
        }
        if (previo != null) BotonTexto("Quitar monto del banco", { EstadosTarjeta.guardar(ctx, tarjeta, corte, null, 0.0); onCerrar() }, peligro = true)
    }
}

/** Periodos de la tarjeta, del actual hacia atrás, mientras haya movimientos registrados. */
private fun periodosDe(t: TarjetaConfig, hoy: LocalDate, primerDia: LocalDate?): List<ClosedRange<LocalDate>> {
    val periodos = ArrayList<ClosedRange<LocalDate>>()
    var referencia = hoy
    repeat(6) {
        val ciclo = Ciclos.para(t.diaCorte, t.diaLimite, referencia)
        if (periodos.isNotEmpty() && (primerDia == null || ciclo.periodoActual.endInclusive < primerDia)) return periodos
        periodos += ciclo.periodoActual
        referencia = ciclo.ultimoCorte
    }
    return periodos
}

/** Lo que toca pagar, las compras a meses y cada periodo con las compras que lo forman. */
@Composable
private fun DetalleTarjeta(v: Vista, movimientos: List<Transaccion>, planes: List<Meses.Plan>, onEditar: () -> Unit, onVolver: () -> Unit) {
    BackHandler(onBack = onVolver)
    val t = v.t
    val periodos = periodosDe(t, v.hoy, v.primerDia)
    val gastos = movimientos.filter { it.tipo == Tipos.GASTO && it.tarjeta == t.nombre }

    Scaffold(topBar = { BarraVolver(t.nombre, onVolver) { BotonTexto("Editar tarjeta", onEditar) } }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "pago") { BloqueCerrado(v) }
            v.uso?.let { u -> item(key = "linea") { Tarjeta { LineaUsada(u) } } }
            if (planes.isNotEmpty()) {
                val porPagar = planes.sumOf { p -> p.mensualidades.filter { diaDe(it.fecha) >= v.hoy }.sumOf { it.monto } }
                item(key = "meses") { Titulo("Meses sin intereses", "Por pagar de ${planes.size} ${if (planes.size == 1) "compra" else "compras"}", dinero(porPagar)) }
                items(planes) { p -> PlanMeses(p, v.hoy) }
            }
            periodos.forEachIndexed { i, dias ->
                val compras = gastos.filter { diaDe(it.fecha) in dias }
                item(key = "periodo-$i") {
                    Titulo(
                        when (i) { 0 -> "Periodo actual"; 1 -> "Último corte"; else -> "Periodo anterior" },
                        "${rango(dias)} · ${compras.size} ${if (compras.size == 1) "compra" else "compras"}" +
                            if (v.primerDia == null || dias.start < v.primerDia) "\nIncompleto: la app no tiene datos de todo el periodo." else "",
                        dinero(compras.sumOf { it.pesos }),
                    )
                }
                itemsIndexed(compras, key = { _, c -> c.id }) { j, c ->
                    if (j > 0) Linea(Modifier.padding(bottom = 12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconoMovimiento(c.categoria, tamano = 36.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(c.comercio, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Detalle("${corta(diaDe(c.fecha))} · ${hora(c.fecha)}")
                        }
                        Text(dinero(c), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun Titulo(texto: String, detalle: String, monto: String) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(texto, style = MaterialTheme.typography.titleMedium)
            Detalle(detalle)
        }
        Text(monto, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
    }
}

/** Compra a meses: cuánto fue y cuándo cae cada mensualidad (las pasadas, apagadas). */
@Composable
private fun PlanMeses(p: Meses.Plan, hoy: LocalDate) {
    Tarjeta(espacio = 10.dp) {
        Encabezado(p.comercio, (p.compra?.let { "Compra del ${corta(diaDe(it.fecha))} · " } ?: "") + "${p.mensualidades.size} meses", dinero(p.total))
        Linea()
        p.mensualidades.forEach { m ->
            val color = if (diaDe(m.fecha) < hoy) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            Row {
                Text("${m.nota} · ${diaDe(m.fecha).format(fmtMesCorto).replace(".", "")}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = color)
                Text(dinero(m.monto), style = MaterialTheme.typography.bodyMedium, color = color)
            }
        }
    }
}

/** Colores de los bancos más comunes, para no escribir el código. */
private val COLORES = listOf("#004481", "#820AD1", "#EC0000", "#FF441F", "#00A650", "#009EE3", "#111418")

@Composable
private fun FormularioTarjeta(
    inicial: TarjetaConfig,
    onGuardar: (TarjetaConfig) -> Unit,
    onEliminar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val ctx = LocalContext.current
    val esNueva = inicial.nombre.isEmpty()
    var linea by remember { mutableStateOf(Lineas.de(inicial.nombre)?.let { "%.2f".format(Locale.US, it).removeSuffix(".00") } ?: "") }
    val lineaOk = linea.isBlank() || linea.toDoubleOrNull() != null
    var nombre by remember { mutableStateOf(inicial.nombre) }
    var corte by remember { mutableStateOf(inicial.diaCorte.toString()) }
    var limite by remember { mutableStateOf(inicial.diaLimite.toString()) }
    var aviso by remember { mutableStateOf(inicial.avisarDiasAntes.toString()) }
    var hex by remember { mutableStateOf(inicial.color?.let { "#%06X".format(it and 0xFFFFFF) } ?: "") }
    var borrando by remember { mutableStateOf(false) }
    // Vacío = sin color; si no, seis dígitos hexadecimales con o sin "#".
    fun color(h: String) = h.trim().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.let { it or 0xFF000000.toInt() }
    val colorNuevo = color(hex)
    val hexValido = hex.isBlank() || colorNuevo != null
    fun dia(txt: String) = txt.toIntOrNull()?.takeIf { it in 1..31 }
    val valido = nombre.isNotBlank() && dia(corte) != null && dia(limite) != null && (aviso.toIntOrNull() ?: -1) in 0..30 && hexValido && lineaOk

    Formulario(
        if (esNueva) "Nueva tarjeta" else "Editar ${inicial.nombre}", onCerrar, habilitado = valido,
        onGuardar = {
            Lineas.guardar(ctx, nombre.trim(), linea.toDoubleOrNull())
            onGuardar(inicial.copy(nombre = nombre.trim(), diaCorte = dia(corte)!!, diaLimite = dia(limite)!!, avisarDiasAntes = aviso.toInt(), color = colorNuevo))
        },
    ) {
        if (esNueva) Campo("Nombre", ayuda = "Igual que aparece en tus movimientos") {
            OutlinedTextField(nombre, { nombre = it }, Modifier.fillMaxWidth(), placeholder = { Text("BBVA Crédito, Nu…") }, singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNumero("Día de corte", corte, Modifier.weight(1f), error = dia(corte) == null) { corte = it }
            CampoNumero("Día límite de pago", limite, Modifier.weight(1f), error = dia(limite) == null) { limite = it }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CampoNumero("Avisarme días antes", aviso, error = (aviso.toIntOrNull() ?: -1) !in 0..30) { aviso = it }
            Detalle("0 = no avisar")
        }
        Campo("Límite de crédito (opcional)", ayuda = "Viene en la app del banco. Con él te digo cuánto llevas usado.") {
            CampoMonto(linea, { linea = it }, Modifier.fillMaxWidth(), error = !lineaOk)
        }
        Campo("Color") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                COLORES.forEach { c ->
                    val elegido = color(c) == colorNuevo
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable { hex = if (elegido) "" else c }
                            .border(if (elegido) 2.dp else 0.dp, if (elegido) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape).padding(5.dp),
                    ) { Box(Modifier.fillMaxSize().background(Color(color(c)!!), CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)) }
                }
            }
            OutlinedTextField(
                hex, { hex = it }, Modifier.fillMaxWidth(), placeholder = { Text("O escribe el código, ej. #820AD1") }, singleLine = true, isError = !hexValido,
                trailingIcon = { Box(Modifier.size(24.dp).background(colorNuevo?.let { Color(it) } ?: Color.Transparent, CircleShape)) },
            )
        }
        if (!esNueva) BotonTexto("Eliminar tarjeta", { borrando = true }, peligro = true)
    }
    if (borrando) Confirmar("¿Eliminar ${inicial.nombre}?", "Se quitan sus fechas y avisos. Tus movimientos no se borran.", "Eliminar", { Lineas.guardar(ctx, inicial.nombre, null); onEliminar() }) { borrando = false }
}

/** Desde Android 13 hay que pedir permiso para mostrar los recordatorios de pago. */
@Composable
private fun PedirPermisoNotificaciones() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val permiso = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(ctx, permiso) != PackageManager.PERMISSION_GRANTED) launcher.launch(permiso)
    }
}

private val fmtMesCorto = DateTimeFormatter.ofPattern("d MMM yyyy", Locale("es", "MX"))
