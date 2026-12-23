package com.misfinanzas.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.misfinanzas.Ajustes
import com.misfinanzas.R
import com.misfinanzas.data.TarjetaConfig

private val ALTO = 64.dp
private val ESPACIO = 8.dp

/** Acomodar las tarjetas arrastrando las rayitas de la derecha. */
@Composable
fun FormularioOrden(tarjetas: List<TarjetaConfig>, onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    val orden = remember { mutableStateListOf<String>().apply { addAll(tarjetas.map { it.nombre }) } }
    var arrastrada by remember { mutableStateOf<String?>(null) }
    var corrida by remember { mutableFloatStateOf(0f) }
    val paso = with(LocalDensity.current) { (ALTO + ESPACIO).toPx() }

    fun mover(nombre: String, a: Int): Boolean {
        val i = orden.indexOf(nombre)
        if (i < 0 || a !in orden.indices) return false
        orden.add(a, orden.removeAt(i))
        return true
    }

    Formulario("Ordenar tarjetas", onCerrar, onGuardar = { Ajustes.cambiarOrdenTarjetas(ctx, orden.toList()); onCerrar() }) {
        Detalle("Arrastra las rayitas de la derecha. La primera sale hasta arriba en Tarjetas.")
        Column(verticalArrangement = Arrangement.spacedBy(ESPACIO)) {
            orden.forEach { nombre ->
                key(nombre) {
                    val activa = arrastrada == nombre
                    Surface(
                        Modifier.fillMaxWidth().height(ALTO).zIndex(if (activa) 1f else 0f)
                            .graphicsLayer { translationY = if (activa) corrida else 0f }
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction("Subir") { mover(nombre, orden.indexOf(nombre) - 1) },
                                    CustomAccessibilityAction("Bajar") { mover(nombre, orden.indexOf(nombre) + 1) },
                                )
                            },
                        shape = RoundedCornerShape(16.dp),
                        color = if (activa) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(Modifier.padding(start = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            tarjetas.firstOrNull { it.nombre == nombre }?.let { LogoOColor(it) }
                            Text(nombre, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Box(
                                Modifier.size(ALTO).pointerInput(nombre) {
                                    detectVerticalDragGestures(
                                        onDragStart = { arrastrada = nombre; corrida = 0f },
                                        onDragEnd = { arrastrada = null },
                                        onDragCancel = { arrastrada = null },
                                    ) { toque, dy ->
                                        toque.consume()
                                        corrida += dy
                                        // Al pasar la mitad de la vecina, cambian de lugar.
                                        while (corrida > paso / 2 && mover(nombre, orden.indexOf(nombre) + 1)) corrida -= paso
                                        while (corrida < -paso / 2 && mover(nombre, orden.indexOf(nombre) - 1)) corrida += paso
                                    }
                                },
                                contentAlignment = Alignment.Center,
                            ) { Icon(painterResource(R.drawable.ic_menu), "Mover $nombre", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }
}
