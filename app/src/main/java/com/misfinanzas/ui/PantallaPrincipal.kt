package com.misfinanzas.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.misfinanzas.R
import com.misfinanzas.Meses
import com.misfinanzas.Tipos
import androidx.compose.ui.res.painterResource
import com.misfinanzas.Ajustes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.data.Transaccion
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaPrincipal(
    abrirAjustesNotificaciones: () -> Unit,
    /** Abrir el mapa del mes; null = esta versión no tiene mapa. */
    onMapa: (() -> Unit)?,
    /** Tocar la barra de un tope, para cambiarlo. */
    onTope: (com.misfinanzas.Topes.Tope) -> Unit,
    onPresupuesto: () -> Unit,
    /** El ojo: true = ocultar cantidades, false = mostrarlas (pide huella). */
    onOcultar: (Boolean) -> Unit,
    vm: FinanzasViewModel = viewModel(),
    grupos: DatosGrupos? = null,
) {
    val ctx = LocalContext.current
    val mes by vm.mes.collectAsStateWithLifecycle()
    val lista by vm.transacciones.collectAsStateWithLifecycle()
    val tarjetas by vm.tarjetas.collectAsStateWithLifecycle()
    val credito by vm.tarjetasConfig.collectAsStateWithLifecycle()

    var tieneAcceso by remember { mutableStateOf(true) }
    var callado by remember { mutableStateOf<Long?>(null) }
    var ubicacion by remember { mutableStateOf(true) }
    var ubicacionSiempre by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.alVolver()
        tieneAcceso = ctx.packageName in NotificationManagerCompat.getEnabledListenerPackages(ctx)
        callado = com.misfinanzas.Escucha.calladoDesde(ctx)
        ubicacion = com.misfinanzas.Ubicacion.hayPermiso(ctx)
        ubicacionSiempre = com.misfinanzas.Ubicacion.hayPermisoSiempre(ctx)
    }

    var pestana by remember { mutableIntStateOf(0) }
    val scroll = rememberLazyListState()
    val alcance = rememberCoroutineScope()
    // Otro mes: volver arriba para ver su total.
    fun cambiarMes(pasos: Long) {
        vm.cambiarMes(pasos)
        alcance.launch { scroll.scrollToItem(0) }
    }
    // Otra pestaña: si el resumen del mes ya no se ve, empezar justo bajo las pestañas.
    fun elegirPestana(i: Int) {
        pestana = i
        if (scroll.firstVisibleItemIndex > 0) alcance.launch { scroll.scrollToItem(1) }
    }
    var editando by remember { mutableStateOf<Transaccion?>(null) }
    var compartiendo by remember { mutableStateOf<Transaccion?>(null) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { cambiarMes(-1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior")
                        }
                        Text(textoMes(mes), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        IconButton(onClick = { cambiarMes(1) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente")
                        }
                    }
                },
                navigationIcon = {
                    if (onMapa != null) IconButton(onClick = onMapa) { Icon(painterResource(R.drawable.ic_location_on), "Mapa") }
                },
                actions = {
                    val ocultos = Ajustes.saldosOcultos
                    IconButton(onClick = { onOcultar(!ocultos) }) {
                        Icon(
                            painterResource(if (ocultos) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                            if (ocultos) "Mostrar cantidades" else "Ocultar cantidades",
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            BotonAgregar { editando = nuevaTransaccion() }
        },
    ) { padding ->
        ListaInicio(
            lista, pestana, ::elegirPestana, onTope, onClick = { editando = it }, scroll = scroll, modifier = Modifier.padding(padding),
            // El presupuesto es de hoy: en otro mes solo estorba.
            presupuesto = if (mes == java.time.YearMonth.now()) resumenPresupuesto(vm) else null, onPresupuesto = onPresupuesto,
            avisos = buildList {
                if (!tieneAcceso) add { AvisoPermiso(abrirAjustesNotificaciones) }
                // Sin permiso es normal que no entre nada: con ese aviso basta.
                else if ((callado ?: 0L) > com.misfinanzas.Escucha.AVISO_MS) add {
                    AvisoCallado(callado ?: 0L) {
                        com.misfinanzas.Escucha.reconectar(ctx)
                        callado = null
                    }
                }
                if (!ubicacionSiempre && !Ajustes.sinAvisoUbicacion) add { AvisoUbicacion(ubicacionConcedida = ubicacion) { ubicacionSiempre = it } }
            },
        )
    }

    editando?.let { t ->
        DialogoTransaccion(
            inicial = t,
            tarjetasConocidas = tarjetas,
            onGuardar = { nueva -> vm.guardar(nueva, nueva.categoria != t.categoria); editando = null },
            onEliminar = { vm.eliminar(t); editando = null },
            onCerrar = { editando = null },
            onPasarAMeses = { meses: Int, primerMes: java.time.YearMonth -> vm.pasarAMeses(t, meses, primerMes); editando = null }
                .takeIf { t.id != 0L && t.enPesos && t.tipo == Tipos.GASTO && t.fuente != Meses.FUENTE && credito.any { it.nombre == t.tarjeta } },
            onQuitarMeses = { vm.quitarMeses(t); editando = null },
            buscarDuplicados = (suspend { vm.posiblesDuplicados(t) }).takeIf { t.id != 0L && t.fuente != Meses.FUENTE },
            onDuplicadoDe = { conservar -> vm.marcarDuplicado(t, conservar); editando = null },
            onCompartir = { compartiendo = t; editando = null }
                .takeIf { grupos != null && t.id != 0L && t.enPesos && t.tipo == Tipos.GASTO },
            enGrupo = grupos?.deTransaccion(t.id)?.takeIf { it.tipo == com.misfinanzas.Grupos.GASTO }?.let { x ->
                "En ${grupos.grupos.firstOrNull { it.id == x.grupoId }?.nombre ?: "un split"} · tu parte ${dinero(t.mio)}"
            },
        )
    }
    val c = compartiendo
    if (c != null && grupos != null) {
        val existente = grupos.deTransaccion(c.id)
        DialogoGastoGrupo(
            grupos = if (existente != null) grupos.grupos.filter { it.id == existente.grupoId } else grupos.grupos.filter { it.activo },
            datos = grupos,
            inicial = existente,
            transaccion = c,
            onGuardar = { x, p, f -> vm.guardarGrupoGasto(x, p, f); compartiendo = null },
            onBorrar = existente?.let { x -> { vm.borrarGrupoGasto(x); compartiendo = null } },
            onCerrar = { compartiendo = null },
        )
    }
}

/** Una sola lista: avisos y totales se van al bajar; las pestañas se quedan pegadas arriba. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListaInicio(
    lista: List<Transaccion>,
    pestana: Int,
    onPestana: (Int) -> Unit,
    onTope: (com.misfinanzas.Topes.Tope) -> Unit,
    onClick: (Transaccion) -> Unit,
    modifier: Modifier = Modifier,
    scroll: LazyListState = rememberLazyListState(),
    avisos: List<@Composable () -> Unit> = emptyList(),
    presupuesto: com.misfinanzas.Presupuesto.Resumen? = null,
    onPresupuesto: () -> Unit = {},
) = LazyColumn(modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(bottom = 96.dp)) {
    item(key = "totales") {
        Column(Modifier.padding(16.dp, 8.dp, 16.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
            Avisos(avisos)
            Total(lista, onTope, presupuesto, onPresupuesto)
        }
    }
    stickyHeader(key = "pestanas") {
        TabRow(selectedTabIndex = pestana) {
            Tab(pestana == 0, { onPestana(0) }, text = { Text("Movimientos") })
            Tab(pestana == 1, { onPestana(1) }, text = { Text("Resumen") })
        }
    }
    if (pestana == 0) movimientos(lista, onClick) else resumen(lista)
}

/** Uno se ve completo; si se juntan varios, un renglón que se abre, para que no tapen lo gastado. */
@Composable
private fun Avisos(avisos: List<@Composable () -> Unit>) {
    var abiertos by rememberSaveable { mutableStateOf(false) }
    if (avisos.size > 1) Tarjeta(margen = 0.dp, color = AmbarFondo) {
        Row(
            Modifier.fillMaxWidth().clickable { abiertos = !abiertos }.padding(16.dp, 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${avisos.size} avisos por atender", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = AmbarSobreFondo)
            Text(if (abiertos) "Cerrar" else "Ver", style = MaterialTheme.typography.labelMedium, color = AmbarSobreFondo)
        }
    }
    if (avisos.size == 1 || abiertos) avisos.forEach { it() }
}

/** Algo que hay que resolver para que la app siga registrando: qué pasa y el botón que lo arregla. */
@Composable
private fun Alerta(titulo: String, detalle: String, boton: String, onClick: () -> Unit) =
    Tarjeta(color = MaterialTheme.colorScheme.errorContainer, espacio = 6.dp) {
        val color = MaterialTheme.colorScheme.onErrorContainer
        Text(titulo, style = MaterialTheme.typography.titleMedium, color = color)
        Text(detalle, style = MaterialTheme.typography.bodyMedium, color = color)
        BotonPrincipal(boton, onClick, Modifier.fillMaxWidth().padding(top = 6.dp))
    }

@Composable
private fun AvisoPermiso(abrir: () -> Unit) =
    Alerta("Falta el acceso a notificaciones", "Sin él no puedo registrar tus pagos de Google Wallet automáticamente.", "Dar acceso", abrir)

/** El lector tiene permiso pero lleva horas sin recibir nada: Android lo desconectó. */
@Composable
private fun AvisoCallado(calladoMs: Long, reconectar: () -> Unit) = Alerta(
    "No están entrando notificaciones",
    "Llevo ${calladoMs / 3_600_000L} horas sin recibir ninguna. Android a veces desconecta la app. Primero reconecta: los avisos que sigan en la barra entran solos. Después agrega a mano solo lo que falte.",
    "Reconectar", reconectar,
)

/**
 * Pide la ubicación en dos pasos, como exige Android: primero "mientras se usa la app" y luego
 * "todo el tiempo", que es la que necesita el lector de notificaciones con la app cerrada.
 */
@Composable
private fun AvisoUbicacion(ubicacionConcedida: Boolean, onListo: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val segundoPaso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onListo(com.misfinanzas.Ubicacion.hayPermisoSiempre(ctx))
    }
    val primerPaso = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (com.misfinanzas.Ubicacion.hayPermiso(ctx) && android.os.Build.VERSION.SDK_INT >= 29) {
            segundoPaso.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }
    Tarjeta(espacio = 6.dp) {
        Text("¿Dónde gastas?", style = MaterialTheme.typography.titleMedium)
        Text(
            if (ubicacionConcedida)
                "Falta un paso: en la siguiente pantalla elige \"Permitir todo el tiempo\". Así se guarda el lugar aunque la app esté cerrada."
            else
                "Guardo el lugar de cada compra en persona para que la veas en el mapa. Solo leo tu ubicación al momento de pagar.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonPrincipal(if (ubicacionConcedida) "Permitir todo el tiempo" else "Activar", {
                if (ubicacionConcedida && android.os.Build.VERSION.SDK_INT >= 29) {
                    segundoPaso.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                } else {
                    primerPaso.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
                }
            }, Modifier.weight(1f))
            BotonTexto("Ahora no", { Ajustes.ocultarAvisoUbicacion(ctx) })
        }
    }
}

/** En gastos cuenta solo tu parte de lo compartido en grupos. */
private fun List<Transaccion>.total(tipo: String) = filter { it.tipo == tipo }.sumOf { if (tipo == Tipos.GASTO) it.mio else it.pesos }

/** Todo lo del mes en una tarjeta: gastado, ingresos y balance, presupuesto y topes. */
@Composable
private fun Total(
    lista: List<Transaccion>,
    onTope: (com.misfinanzas.Topes.Tope) -> Unit,
    presupuesto: com.misfinanzas.Presupuesto.Resumen?,
    onPresupuesto: () -> Unit,
) {
    val gastos = lista.total(Tipos.GASTO)
    val ingresos = lista.total(Tipos.INGRESO)
    val balance = ingresos - gastos
    Tarjeta(espacio = 4.dp) {
        Rotulo("Gastado este mes")
        Text(dinero(gastos), style = MaterialTheme.typography.displaySmall)
        Detalle(if (lista.size == 1) "1 movimiento" else "${lista.size} movimientos")
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Cifra("Ingresos", "+${dinero(ingresos)}", Modifier.weight(1f), Ingreso)
            Cifra("Balance", dinero(balance), Modifier.weight(1f), if (balance >= 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
        }
        presupuesto?.let {
            Linea(Modifier.padding(top = 12.dp, bottom = 4.dp))
            PresupuestoEnInicio(it, onPresupuesto)
        }
        val topes = com.misfinanzas.Topes.todos.filter { Ajustes.tope(it) > 0 }
        if (topes.isNotEmpty()) {
            Linea(Modifier.padding(vertical = 8.dp))
            topes.forEach { t -> BarraTope(t.nombre, com.misfinanzas.Topes.total(t, lista), Ajustes.tope(t)) { onTope(t) } }
        }
    }
}

/** Cuánto llevas de un tope del mes; ámbar desde el 80 % y roja al llegar. */
@Composable
private fun BarraTope(nombre: String, total: Double, tope: Double, onClick: () -> Unit) {
    val pasado = total >= tope - 0.005
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).clickable(onClickLabel = "Cambiar tope", onClick = onClick).padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(nombre, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                "${dinero(total)} de ${dinero(tope)}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (pasado) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (pasado) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
        Spacer(Modifier.height(6.dp))
        BarraFina((total / tope).toFloat(), colorLimite(total / tope, pasado))
    }
}

/** Fondo de los renglones de un mismo bloque: redondea solo el primero y el último. */
@Composable
private fun Modifier.renglon(i: Int, total: Int): Modifier {
    val r = 16.dp
    val arriba = if (i == 0) r else 0.dp
    val abajo = if (i == total - 1) r else 0.dp
    return padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(arriba, arriba, abajo, abajo)).background(MaterialTheme.colorScheme.surfaceContainerLow)
}

@Composable
private fun Bloque(texto: String, alFinal: String? = null) = Row(Modifier.fillMaxWidth().padding(16.dp, 20.dp, 16.dp, 8.dp)) {
    Rotulo(texto, Modifier.weight(1f))
    alFinal?.let { Rotulo(it) }
}

private fun LazyListScope.movimientos(lista: List<Transaccion>, onClick: (Transaccion) -> Unit) {
    if (lista.isEmpty()) {
        item(key = "vacio") {
            Column(Modifier.fillMaxWidth().padding(32.dp, 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                CirculoIcono(R.drawable.ic_receipt_long, 64.dp)
                Text("Sin movimientos este mes", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Paga con Google Wallet y aparecerá aquí, o agrégalo a mano con el botón de abajo.", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    lista.groupBy { diaDe(it.fecha) }.forEach { (dia, items) ->
        item(key = "dia-$dia") { Bloque(textoDia(dia), dinero(items.total(Tipos.GASTO))) }
        itemsIndexed(items, key = { _, t -> t.id }) { i, t ->
            Column(Modifier.renglon(i, items.size)) {
                if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
                FilaTransaccion(t) { onClick(t) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilaTransaccion(t: Transaccion, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconoMovimiento(t.categoria, t.tipo)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.comercio, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            FlowRow(
                Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Lo cargado de estados de cuenta y las mensualidades no traen hora, solo el día.
                val sinHora = t.tipo == Tipos.MSI || t.fuente == Meses.FUENTE || t.fuente == "estado"
                Detalle(if (sinHora) t.tarjeta else "${t.tarjeta} · ${hora(t.fecha)}", Modifier.align(Alignment.CenterVertically))
                if (!t.enPesos) Etiqueta("Falta el monto en pesos", alerta = true)
                t.miParte?.let { Etiqueta("Tu parte ${dinero(it)}") }
                when {
                    t.tipo == Tipos.MSI -> Etiqueta("A meses")
                    t.fuente == Meses.FUENTE -> Etiqueta(t.nota.orEmpty().replace("/", " de ").ifBlank { "Mensualidad" })
                    t.fuente == "manual" -> Etiqueta("Manual")
                    t.fuente == "estado" -> Etiqueta("Estado de cuenta")
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        when (t.tipo) {
            Tipos.INGRESO -> Text("+${dinero(t)}", style = MaterialTheme.typography.titleSmall, color = Ingreso)
            Tipos.TRANSFERENCIA, Tipos.MSI -> Text(dinero(t), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Text(dinero(t), style = MaterialTheme.typography.titleSmall)
        }
    }
}

private fun LazyListScope.resumen(todos: List<Transaccion>) {
    val lista = todos.filter { it.tipo == Tipos.GASTO }
    val total = lista.sumOf { it.mio }.takeIf { it > 0 } ?: 1.0
    val porCategoria = lista.groupBy { it.categoria }.mapValues { e -> e.value.sumOf { it.mio } }.toList().sortedByDescending { it.second }
    val porTarjeta = lista.groupBy { it.tarjeta }.mapValues { e -> e.value.sumOf { it.mio } }.toList().sortedByDescending { it.second }

    if (porCategoria.isEmpty()) item(key = "sin-gastos") { Detalle("Sin gastos este mes.", Modifier.padding(16.dp, 20.dp, 16.dp, 0.dp)) }
    else item(key = "por-categoria") { Bloque("Por categoría") }
    itemsIndexed(porCategoria, key = { _, c -> "c-" + c.first }) { i, (cat, monto) ->
        val estilo = Iconos.de(cat)
        Box(Modifier.renglon(i, porCategoria.size).padding(horizontal = 16.dp)) { Barra(cat, monto, monto / total, estilo.color) { IconoCaja(estilo.icono, estilo.color) } }
    }
    if (porTarjeta.isNotEmpty()) item(key = "por-tarjeta") { Bloque("Por tarjeta") }
    itemsIndexed(porTarjeta, key = { _, t -> "t-" + t.first }) { i, (tarjeta, monto) ->
        Box(Modifier.renglon(i, porTarjeta.size).padding(horizontal = 16.dp)) {
            Barra(tarjeta, monto, monto / total, MaterialTheme.colorScheme.onSurface) {
                LogoTarjeta(tarjeta) { IconoCaja(R.drawable.ic_credit_card, MaterialTheme.colorScheme.onSurface) }
            }
        }
    }
    item(key = "no-cuentan") {
        Bloque("No cuentan como gasto")
        Column(Modifier.renglon(0, 1).padding(horizontal = 16.dp)) {
            FilaOtros("Ingresos", "+${dinero(todos.total(Tipos.INGRESO))}", Tipos.INGRESO)
            Linea()
            FilaOtros("Transferencias", dinero(todos.total(Tipos.TRANSFERENCIA)), Tipos.TRANSFERENCIA)
        }
    }
}

@Composable
private fun FilaOtros(nombre: String, monto: String, tipo: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconoMovimiento("", tipo)
        Spacer(Modifier.width(12.dp))
        Text(nombre, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(monto, style = MaterialTheme.typography.titleSmall, color = if (tipo == Tipos.INGRESO) Ingreso else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun Barra(etiqueta: String, monto: Double, fraccion: Double, color: Color, icono: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        icono()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth()) {
                Text(etiqueta, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(dinero(monto), style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { fraccion.toFloat() },
                    modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
                    color = color.legible(),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Text(
                    "${"%.0f".format(fraccion * 100)}%",
                    Modifier.width(44.dp),
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
