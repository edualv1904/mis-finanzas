package com.misfinanzas.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.sp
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PantallaPrincipal(
    abrirAjustesNotificaciones: () -> Unit,
    /** Abrir el mapa del mes; null = esta versión no tiene mapa. */
    onMapa: (() -> Unit)?,
    /** Tocar la barra de un tope, para cambiarlo. */
    onTope: (com.misfinanzas.Topes.Tope) -> Unit,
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
                        Text(textoMes(mes))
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
            FloatingActionButton(onClick = { editando = nuevaTransaccion() }) {
                Icon(Icons.Default.Add, "Agregar gasto")
            }
        },
    ) { padding ->
        // Una sola lista: avisos y totales se van al bajar; las pestañas se quedan pegadas arriba.
        LazyColumn(Modifier.padding(padding).fillMaxSize(), state = scroll, contentPadding = PaddingValues(bottom = 88.dp)) {
            item(key = "totales") {
                Column {
                    if (!tieneAcceso) AvisoPermiso(abrirAjustesNotificaciones)
                    else if ((callado ?: 0L) > com.misfinanzas.Escucha.AVISO_MS) AvisoCallado(callado!!) {
                        com.misfinanzas.Escucha.reconectar(ctx)
                        callado = null
                    }
                    else if (!ubicacionSiempre && !Ajustes.sinAvisoUbicacion) AvisoUbicacion(ubicacionConcedida = ubicacion) { ubicacionSiempre = it }

                    Total(lista, onTope)
                }
            }
            stickyHeader(key = "pestanas") {
                TabRow(selectedTabIndex = pestana) {
                    Tab(pestana == 0, { elegirPestana(0) }, text = { Text("Movimientos") })
                    Tab(pestana == 1, { elegirPestana(1) }, text = { Text("Resumen") })
                }
            }
            when (pestana) {
                0 -> movimientos(lista, onClick = { editando = it })
                else -> resumen(lista)
            }
        }
    }

    editando?.let { t ->
        DialogoTransaccion(
            inicial = t,
            tarjetasConocidas = tarjetas,
            onGuardar = { nueva -> vm.guardar(nueva, nueva.categoria != t.categoria); editando = null },
            onEliminar = { vm.eliminar(t); editando = null },
            onCerrar = { editando = null },
            onPasarAMeses = { meses: Int, primerMes: java.time.YearMonth -> vm.pasarAMeses(t, meses, primerMes); editando = null }
                .takeIf { t.id != 0L && t.tipo == Tipos.GASTO && t.fuente != Meses.FUENTE && credito.any { it.nombre == t.tarjeta } },
            onQuitarMeses = { vm.quitarMeses(t); editando = null },
            buscarDuplicados = (suspend { vm.posiblesDuplicados(t) }).takeIf { t.id != 0L && t.fuente != Meses.FUENTE },
            onDuplicadoDe = { conservar -> vm.marcarDuplicado(t, conservar); editando = null },
            onCompartir = { compartiendo = t; editando = null }
                .takeIf { grupos != null && t.id != 0L && t.tipo == Tipos.GASTO },
            enGrupo = grupos?.deTransaccion(t.id)?.let { x ->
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

@Composable
private fun AvisoPermiso(abrir: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Falta el acceso a notificaciones", fontWeight = FontWeight.Bold)
            Text("Sin él no puedo registrar tus pagos de Google Wallet automáticamente.")
            Spacer(Modifier.height(8.dp))
            Button(onClick = abrir) { Text("Dar acceso") }
        }
    }
}

/** El lector tiene permiso pero lleva horas sin recibir nada: Android lo desconectó. */
@Composable
private fun AvisoCallado(calladoMs: Long, reconectar: () -> Unit) {
    val horas = calladoMs / 3_600_000L
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("No están entrando notificaciones", fontWeight = FontWeight.Bold)
            Text(
                "Llevo $horas horas sin recibir ninguna. Android a veces desconecta la app; " +
                    "los pagos de estas horas hay que agregarlos a mano.",
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = reconectar) { Text("Reconectar") }
        }
    }
}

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
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("¿Dónde gastas?", fontWeight = FontWeight.Bold)
            Text(
                if (ubicacionConcedida)
                    "Falta un paso: en la siguiente pantalla elige \"Permitir todo el tiempo\". Así se guarda el lugar aunque la app esté cerrada."
                else
                    "Guardo el lugar de cada compra en persona para que la veas en el mapa. Solo leo tu ubicación al momento de pagar.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = {
                    if (ubicacionConcedida && android.os.Build.VERSION.SDK_INT >= 29) {
                        segundoPaso.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } else {
                        primerPaso.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                }) { Text(if (ubicacionConcedida) "Permitir todo el tiempo" else "Activar") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { Ajustes.ocultarAvisoUbicacion(ctx) }) { Text("Ahora no") }
            }
        }
    }
}

/** En gastos cuenta solo tu parte de lo compartido en grupos. */
private fun List<Transaccion>.total(tipo: String) = filter { it.tipo == tipo }.sumOf { if (tipo == Tipos.GASTO) it.mio else it.monto }

/** Rótulo pequeño en mayúsculas para nombrar una cifra o una sección. */
@Composable
private fun Etiqueta(texto: String, modifier: Modifier = Modifier) {
    Text(
        texto.uppercase(),
        modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = 0.8.sp,
    )
}

@Composable
private fun Total(lista: List<Transaccion>, onTope: (com.misfinanzas.Topes.Tope) -> Unit) {
    val gastos = lista.total(Tipos.GASTO)
    val ingresos = lista.total(Tipos.INGRESO)
    val balance = ingresos - gastos
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(20.dp)) {
            Etiqueta("Gastado este mes")
            Text(dinero(gastos), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
            Text(
                "${lista.size} movimientos",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Row {
                Column(Modifier.weight(1f)) {
                    Etiqueta("Ingresos")
                    Text("+${dinero(ingresos)}", style = MaterialTheme.typography.titleMedium, color = Ingreso)
                }
                Column(Modifier.weight(1f)) {
                    Etiqueta("Balance")
                    Text(
                        dinero(balance),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (balance >= 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    )
                }
            }
            val topes = com.misfinanzas.Topes.todos.filter { Ajustes.tope(it) > 0 }
            if (topes.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 16.dp))
                topes.forEachIndexed { i, t ->
                    if (i > 0) Spacer(Modifier.height(4.dp))
                    BarraTope(t.nombre, com.misfinanzas.Topes.total(t, lista), Ajustes.tope(t)) { onTope(t) }
                }
            }
        }
    }
}

/** Cuánto llevas de un tope del mes; la barra se pone roja al pasarte. */
@Composable
private fun BarraTope(nombre: String, total: Double, tope: Double, onClick: () -> Unit) {
    val pasado = total >= tope - 0.005
    val color = if (pasado) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Cambiar tope", onClick = onClick).padding(vertical = 4.dp)) {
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
        LinearProgressIndicator(
            progress = { (total / tope).coerceIn(0.0, 1.0).toFloat() },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

private fun LazyListScope.movimientos(lista: List<Transaccion>, onClick: (Transaccion) -> Unit) {
    if (lista.isEmpty()) {
        item(key = "vacio") {
            Text(
                "Aún no hay movimientos este mes.\nPaga con Google Wallet o agrégalos con el botón +.",
                Modifier.fillMaxWidth().padding(32.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    lista.groupBy { diaDe(it.fecha) }.forEach { (dia, items) ->
        item(key = "dia-$dia") {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Etiqueta(textoDia(dia))
                Etiqueta(dinero(items.total(Tipos.GASTO)))
            }
        }
        items(items, key = { it.id }) { t -> FilaTransaccion(t) { onClick(t) } }
    }
}

@Composable
private fun FilaTransaccion(t: Transaccion, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconoMovimiento(t.categoria, t.tipo)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.comercio, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                // Lo cargado de estados de cuenta no trae hora, solo el día.
                when {
                    t.tipo == Tipos.MSI -> "${t.tarjeta} · a meses"
                    t.fuente == Meses.FUENTE -> "${t.tarjeta} · mensualidad ${t.nota}"
                    t.fuente == "manual" -> "${t.tarjeta} · ${hora(t.fecha)} · manual"
                    t.fuente == "estado" -> "${t.tarjeta} · estado de cuenta"
                    else -> "${t.tarjeta} · ${hora(t.fecha)}"
                } + (t.miParte?.let { " · tu parte ${dinero(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        when (t.tipo) {
            Tipos.INGRESO -> Text("+${dinero(t.monto)}", fontWeight = FontWeight.SemiBold, color = Ingreso)
            Tipos.TRANSFERENCIA, Tipos.MSI -> Text(dinero(t.monto), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Text(dinero(t.monto), fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun LazyListScope.resumen(todos: List<Transaccion>) {
    val lista = todos.filter { it.tipo == Tipos.GASTO }
    val total = lista.sumOf { it.mio }.takeIf { it > 0 } ?: 1.0
    val porCategoria = lista.groupBy { it.categoria }.mapValues { e -> e.value.sumOf { it.mio } }.toList().sortedByDescending { it.second }
    val porTarjeta = lista.groupBy { it.tarjeta }.mapValues { e -> e.value.sumOf { it.mio } }.toList().sortedByDescending { it.second }
    val lados = Modifier.padding(horizontal = 16.dp)

    item(key = "por-categoria") { Etiqueta("Por categoría", lados.padding(top = 20.dp, bottom = 4.dp)) }
    items(porCategoria, key = { "c-" + it.first }) { (cat, monto) ->
        val estilo = Iconos.de(cat)
        Box(lados) { Barra(cat, monto, monto / total, estilo.color) { IconoCaja(estilo.icono, estilo.color) } }
    }
    item(key = "por-tarjeta") { Etiqueta("Por tarjeta", lados.padding(top = 24.dp, bottom = 4.dp)) }
    items(porTarjeta, key = { "t-" + it.first }) { (tarjeta, monto) ->
        Box(lados) {
            Barra(tarjeta, monto, monto / total, MaterialTheme.colorScheme.onSurface) {
                LogoTarjeta(tarjeta) { IconoCaja(R.drawable.ic_credit_card, MaterialTheme.colorScheme.onSurface) }
            }
        }
    }
    item(key = "no-cuentan") {
        Column(lados) {
            Etiqueta("No cuentan como gasto", Modifier.padding(top = 24.dp, bottom = 4.dp))
            FilaOtros("Ingresos", "+${dinero(todos.total(Tipos.INGRESO))}", Tipos.INGRESO)
            FilaOtros("Transferencias", dinero(todos.total(Tipos.TRANSFERENCIA)), Tipos.TRANSFERENCIA)
        }
    }
}

@Composable
private fun FilaOtros(nombre: String, monto: String, tipo: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconoMovimiento("", tipo)
        Spacer(Modifier.width(12.dp))
        Text(nombre, Modifier.weight(1f), fontWeight = FontWeight.Medium)
        Text(monto, fontWeight = FontWeight.SemiBold, color = if (tipo == Tipos.INGRESO) Ingreso else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun Barra(etiqueta: String, monto: Double, fraccion: Double, color: Color, icono: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        icono()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth()) {
                Text(etiqueta, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(dinero(monto), fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { fraccion.toFloat() },
                    modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
                    color = color.legible(),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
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
