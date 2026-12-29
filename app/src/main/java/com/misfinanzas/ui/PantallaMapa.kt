package com.misfinanzas.ui

import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.platform.LocalContext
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

/** Centro de México, por si el mes aún no tiene gastos con ubicación. */
val CENTRO_INICIAL = LatLng(19.4326, -99.1332)

/** El mapa va con el modo de la app, no con el del teléfono. */
fun colorMapa() = if (com.misfinanzas.Ajustes.modoOscuro) ComposeMapColorScheme.DARK else ComposeMapColorScheme.LIGHT

/** Todos los gastos del mes con ubicación, como pines. Tocar el globo abre el movimiento. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaMapa(vm: FinanzasViewModel, onVolver: () -> Unit) {
    val mes by vm.mes.collectAsStateWithLifecycle()
    val puntos by vm.conUbicacion.collectAsStateWithLifecycle()
    val tarjetas by vm.tarjetas.collectAsStateWithLifecycle()
    val gastos = puntos.filter { it.tipo == Tipos.GASTO || it.tipo == Tipos.MSI }
    var editando by remember { mutableStateOf<Transaccion?>(null) }
    val camara = rememberCameraPositionState {
        position = com.google.android.gms.maps.model.CameraPosition.fromLatLngZoom(CENTRO_INICIAL, 11f)
    }

    val scope = rememberCoroutineScope()
    // Al mover el mapa desde la orilla, Android lo toma como "atrás" y te sacaba: se sale con la flecha o con dos seguidos.
    val ctx = LocalContext.current
    var ultimoAtras by remember { mutableStateOf(0L) }
    BackHandler {
        val ahora = System.currentTimeMillis()
        if (ahora - ultimoAtras < 2_000) onVolver()
        else {
            ultimoAtras = ahora
            Toast.makeText(ctx, "Otra vez para salir del mapa", Toast.LENGTH_SHORT).show()
        }
    }
    var elegida by remember { mutableStateOf<Long?>(null) }
    val pines = remember { HashMap<Long, MarkerState>() }

    // Encuadra todos los pines del mes cada vez que cambian.
    LaunchedEffect(gastos.map { it.id }) {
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
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            GoogleMap(
                modifier = Modifier.fillMaxSize(),
                cameraPositionState = camara,
                mapColorScheme = colorMapa(),
                contentPadding = PaddingValues(bottom = 168.dp), // que las compras no tapen el logo de Google ni los pines
                uiSettings = MapUiSettings(zoomControlsEnabled = false, mapToolbarEnabled = false),
            ) {
                gastos.forEach { t ->
                    Marker(
                        state = pines.getOrPut(t.id) { MarkerState() }.apply { LatLng(t.lat!!, t.lon!!).let { if (position != it) position = it } },
                        title = t.comercio,
                        snippet = "${dinero(t)} · ${textoDia(diaDe(t.fecha))}",
                        icon = BitmapDescriptorFactory.defaultMarker(Iconos.de(t.categoria).tono()),
                        onInfoWindowClick = { editando = t },
                    )
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
                Tarjeta(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surface, borde = bordeSuave(), margen = 12.dp) {
                    if (gastos.isEmpty()) {
                        Text("Sin compras con ubicación este mes", style = MaterialTheme.typography.titleSmall)
                        Detalle("Las compras en línea no salen en el mapa.")
                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${gastos.size} ${if (gastos.size == 1) "compra" else "compras"} en persona", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text(dinero(gastos.sumOf { it.pesos }), style = MaterialTheme.typography.titleMedium)
                    }
                }
                // Tocar una compra la busca en el mapa; tocarla otra vez la abre.
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(gastos.sortedByDescending { it.fecha }, key = { it.id }) { t ->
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
                            Text(t.comercio, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row {
                                Detalle(if (esta) "Toca para abrirla" else textoDia(diaDe(t.fecha)), Modifier.weight(1f))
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

/** El color de la categoría convertido al tono (0–360) que usan los pines de Google Maps. */
private fun Iconos.Estilo.tono(): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(android.graphics.Color.argb(255, (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt()), hsv)
    return hsv[0]
}
