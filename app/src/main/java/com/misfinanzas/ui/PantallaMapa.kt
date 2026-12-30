package com.misfinanzas.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.Tipos
import com.misfinanzas.data.Transaccion
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.ComposeMapColorScheme
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState
import java.time.LocalDate
import java.time.YearMonth
import com.misfinanzas.R

/** Centro de México, por si el mes aún no tiene gastos con ubicación. */
val CENTRO_INICIAL = LatLng(19.4326, -99.1332)

/** El mapa va con el modo de la app, no con el del teléfono. */
fun colorMapa() = if (com.misfinanzas.Ajustes.modoOscuro) ComposeMapColorScheme.DARK else ComposeMapColorScheme.LIGHT

/** Los días que tienen compras y cuántas. */
fun diasConCompras(gastos: List<Transaccion>): Map<LocalDate, Int> = gastos.groupingBy { diaDe(it.fecha) }.eachCount()

/** Las semanas del mes, de lunes a domingo; null donde el día es de otro mes. */
fun semanasDe(mes: YearMonth): List<List<LocalDate?>> {
    val antes = List<LocalDate?>(mes.atDay(1).dayOfWeek.value - 1) { null }
    return (antes + (1..mes.lengthOfMonth()).map { mes.atDay(it) }).chunked(7).map { it + List(7 - it.size) { null } }
}

/**
 * Todos los gastos del mes con ubicación, como pines. Tocar el globo abre el movimiento. Con un día elegido en el
 * calendario solo salen los suyos, numerados en el orden en que los hiciste.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaMapa(vm: FinanzasViewModel, onVolver: () -> Unit) {
    val mes by vm.mes.collectAsStateWithLifecycle()
    val puntos by vm.conUbicacion.collectAsStateWithLifecycle()
    val tarjetas by vm.tarjetas.collectAsStateWithLifecycle()
    val delMes = remember(puntos) { puntos.filter { it.tipo == Tipos.GASTO || it.tipo == Tipos.MSI } }
    val dias = remember(delMes) { diasConCompras(delMes) }
    var diaElegido by remember(mes) { mutableStateOf<LocalDate?>(null) }
    val dia = diaElegido?.takeIf { it in dias }
    val gastos = remember(delMes, dia) {
        if (dia == null) delMes.sortedByDescending { it.fecha } else delMes.filter { diaDe(it.fecha) == dia }.sortedBy { it.fecha }
    }
    var editando by remember { mutableStateOf<Transaccion?>(null) }
    val camara = rememberCameraPositionState {
        position = com.google.android.gms.maps.model.CameraPosition.fromLatLngZoom(CENTRO_INICIAL, 11f)
    }

    val scope = rememberCoroutineScope()
    // Al mover el mapa desde la orilla, Android lo toma como "atrás" y te sacaba: se sale con la flecha o con dos seguidos.
    val ctx = LocalContext.current
    val densidad = LocalDensity.current.density
    var calendario by remember { mutableStateOf(false) }
    var altoAbajo by remember { mutableIntStateOf(0) } // lo que tapa la hoja o las compras: el mapa encuadra arriba de eso
    var ultimoAtras by remember { mutableStateOf(0L) }
    BackHandler {
        val ahora = System.currentTimeMillis()
        if (calendario) calendario = false
        else if (ahora - ultimoAtras < 2_000) onVolver()
        else {
            ultimoAtras = ahora
            Toast.makeText(ctx, "Otra vez para salir del mapa", Toast.LENGTH_SHORT).show()
        }
    }
    var elegida by remember(dia) { mutableStateOf<Long?>(null) }
    val pines = remember { HashMap<Long, MarkerState>() }

    // Encuadra todos los pines del mes (o del día) cada vez que cambian.
    LaunchedEffect(gastos.map { it.id }, altoAbajo) {
        if (gastos.isEmpty()) return@LaunchedEffect
        val update = if (gastos.size == 1) {
            CameraUpdateFactory.newLatLngZoom(LatLng(gastos[0].lat!!, gastos[0].lon!!), 15f)
        } else {
            val b = LatLngBounds.builder()
            gastos.forEach { b.include(LatLng(it.lat!!, it.lon!!)) }
            CameraUpdateFactory.newLatLngBounds(b.build(), 120)
        }
        runCatching { camara.animate(update) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.cambiarMes(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior") }
                        Text(textoMes(mes), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { vm.cambiarMes(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente") }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onVolver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = {
                    // Negro mientras hay un día elegido o el calendario está abierto.
                    val activo = calendario || dia != null
                    IconButton(
                        onClick = { calendario = !calendario }, modifier = Modifier.padding(end = 8.dp),
                        colors = if (activo) IconButtonDefaults.iconButtonColors(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                        else IconButtonDefaults.iconButtonColors(),
                    ) { Icon(painterResource(R.drawable.ic_calendar_today), if (calendario) "Cerrar calendario" else "Elegir un día") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            GoogleMap(
                modifier = Modifier.fillMaxSize(),
                cameraPositionState = camara,
                mapColorScheme = colorMapa(),
                contentPadding = PaddingValues(top = 24.dp, bottom = (altoAbajo / densidad).dp), // que las compras no tapen el logo de Google ni los pines
                uiSettings = MapUiSettings(zoomControlsEnabled = false, mapToolbarEnabled = false),
            ) {
                gastos.forEachIndexed { i, t ->
                    key(t.id) { Marker(
                        state = pines.getOrPut(t.id) { MarkerState() }.apply { LatLng(t.lat!!, t.lon!!).let { if (position != it) position = it } },
                        title = t.comercio,
                        snippet = "${dinero(t)} · ${cuando(t, dia != null)}",
                        icon = remember(dia != null, i, t.categoria) {
                            val estilo = Iconos.de(t.categoria)
                            if (dia == null) BitmapDescriptorFactory.defaultMarker(estilo.tono())
                            else BitmapDescriptorFactory.fromBitmap(circuloConNumero(i + 1, estilo.color.toArgb(), densidad))
                        },
                        anchor = if (dia == null) Offset(0.5f, 1f) else Offset(0.5f, 0.5f),
                        onInfoWindowClick = { editando = t },
                    ) }
                }
            }
            if (calendario) HojaCalendario(
                Modifier.align(Alignment.BottomCenter).onSizeChanged { altoAbajo = it.height }, mes, dias, dia,
                resumen = "${dia?.let(::textoDiaCorto) ?: "Todo el mes"} · ${compras(gastos.size)} · ${dinero(gastos.sumOf { it.pesos })}",
                onDia = { diaElegido = it }, onCerrar = { calendario = false },
            ) else Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { altoAbajo = it.height }.padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
                Tarjeta(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surface, borde = bordeSuave(), margen = 12.dp) {
                    if (gastos.isEmpty()) {
                        Text("Sin compras con ubicación este mes", style = MaterialTheme.typography.titleSmall)
                        Detalle("Las compras en línea no salen en el mapa.")
                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (dia == null) "${compras(gastos.size)} en persona" else "${textoDiaCorto(dia)} · ${compras(gastos.size)}", style = MaterialTheme.typography.titleSmall)
                            if (dia != null) Text(
                                "Ver todo el mes", Modifier.clickable(role = Role.Button) { diaElegido = null }.padding(vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium, textDecoration = TextDecoration.Underline,
                            )
                        }
                        Text(dinero(gastos.sumOf { it.pesos }), style = MaterialTheme.typography.titleMedium)
                    }
                }
                // Tocar una compra la busca en el mapa; tocarla otra vez la abre.
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(gastos, key = { _, t -> t.id }) { i, t ->
                        val esta = elegida == t.id
                        Tarjeta(
                            Modifier.width(220.dp), color = MaterialTheme.colorScheme.surface, margen = 12.dp,
                            borde = if (esta) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else bordeSuave(),
                            onClick = {
                                if (esta) editando = t
                                else {
                                    elegida = t.id
                                    scope.launch {
                                        runCatching { camara.animate(CameraUpdateFactory.newLatLngZoom(LatLng(t.lat!!, t.lon!!), 16f)) }
                                        pines[t.id]?.showInfoWindow()
                                    }
                                }
                            },
                        ) {
                            Text(if (dia == null) t.comercio else "${i + 1} · ${t.comercio}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row {
                                Detalle(if (esta) "Toca para abrirla" else cuando(t, dia != null), Modifier.weight(1f))
                                Text(dinero(t), style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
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
        )
    }
}

private fun compras(n: Int) = if (n == 1) "1 compra" else "$n compras"

/**
 * El calendario del mes sobre el mapa, que sigue visible arriba: un punto en los días con compras, y tocar uno deja
 * en el mapa solo lo suyo. Se cierra con el botón de arriba, tocando el resumen o deslizándolo hacia abajo.
 */
@Composable
private fun HojaCalendario(
    modifier: Modifier, mes: YearMonth, dias: Map<LocalDate, Int>, elegido: LocalDate?, resumen: String,
    onDia: (LocalDate?) -> Unit, onCerrar: () -> Unit,
) {
    val colores = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth().pointerInput(Unit) { detectVerticalDragGestures { _, cuanto -> if (cuanto > 12.dp.toPx()) onCerrar() } },
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), color = colores.surface, border = bordeSuave(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 10.dp).size(36.dp, 4.dp).background(colores.outlineVariant, CircleShape))
            TextButton({ onDia(null) }, Modifier.align(Alignment.End), enabled = elegido != null) { Text("Ver todo el mes") }
            Row(Modifier.fillMaxWidth()) {
                listOf("L", "M", "M", "J", "V", "S", "D").forEach { Detalle(it, Modifier.weight(1f).wrapContentWidth()) }
            }
            semanasDe(mes).forEach { semana ->
                Row(Modifier.fillMaxWidth()) {
                    semana.forEach { d ->
                        Box(Modifier.weight(1f).height(44.dp), Alignment.Center) {
                            if (d != null) DiaCalendario(d, dias[d] ?: 0, d == elegido) { onDia(if (d == elegido) null else d) }
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top = 8.dp), color = colores.outlineVariant)
            Text(
                resumen, Modifier.fillMaxWidth().clickable(onClickLabel = "Ver las compras", onClick = onCerrar).padding(vertical = 16.dp),
                style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DiaCalendario(d: LocalDate, cuantas: Int, elegido: Boolean, onClick: () -> Unit) {
    val colores = MaterialTheme.colorScheme
    val color = when {
        elegido -> colores.onPrimary
        cuantas > 0 -> colores.onSurface
        else -> colores.onSurfaceVariant.copy(alpha = 0.6f)
    }
    Column(
        Modifier.size(42.dp).clip(CircleShape).background(if (elegido) colores.primary else Color.Transparent)
            .selectable(elegido, enabled = cuantas > 0, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "${textoDiaCorto(d)}, ${if (cuantas == 0) "sin compras" else compras(cuantas)}" },
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Text("${d.dayOfMonth}", style = MaterialTheme.typography.bodyMedium, color = color)
        Box(Modifier.size(4.dp).background(if (cuantas > 0) color else Color.Transparent, CircleShape))
    }
}

/** En un renglón, para que las tarjetas midan lo mismo: si cambia lo que tapan, el mapa se reacomoda. Viendo el mes, el día; viendo un día, la hora (los del estado de cuenta no la traen). */
private fun cuando(t: Transaccion, unDia: Boolean) = when {
    !unDia -> textoDiaCorto(diaDe(t.fecha))
    t.fuente == "estado" -> "Sin hora"
    else -> hora(t.fecha)
}

private fun circuloConNumero(numero: Int, color: Int, densidad: Float): Bitmap {
    val lado = (34 * densidad).toInt()
    val centro = lado / 2f
    val mapa = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
    val lienzo = Canvas(mapa)
    val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
    pincel.color = android.graphics.Color.WHITE
    lienzo.drawCircle(centro, centro, centro, pincel)
    pincel.color = color
    lienzo.drawCircle(centro, centro, centro - 2.5f * densidad, pincel)
    pincel.color = android.graphics.Color.WHITE
    pincel.textSize = 15 * densidad
    pincel.textAlign = Paint.Align.CENTER
    pincel.typeface = Typeface.DEFAULT_BOLD
    lienzo.drawText("$numero", centro, centro - (pincel.ascent() + pincel.descent()) / 2, pincel)
    return mapa
}

/** El color de la categoría convertido al tono (0–360) que usan los pines de Google Maps. */
private fun Iconos.Estilo.tono(): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(android.graphics.Color.argb(255, (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt()), hsv)
    return hsv[0]
}
