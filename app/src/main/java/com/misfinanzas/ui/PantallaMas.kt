package com.misfinanzas.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.misfinanzas.Ajustes
import com.misfinanzas.R
import com.misfinanzas.Respaldo
import com.misfinanzas.Topes

/** Lo que no es de todos los días: notificaciones por revisar, topes, privacidad y respaldo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaMas(
    sinRevisar: Int,
    puedeBloquear: Boolean,
    onNotificaciones: () -> Unit,
    onTope: (Topes.Tope) -> Unit,
    onHuella: (Boolean) -> Unit,
    onOcultar: (Boolean) -> Unit,
    onOscuro: (Boolean) -> Unit,
    onRespaldo: () -> Unit,
) {
    Scaffold(topBar = { TopAppBar(title = { Text("Más") }) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 32.dp),
            Arrangement.spacedBy(24.dp),
        ) {
            Bloque("Lectura automática") {
                FilaAccion(
                    "Notificaciones por revisar", if (sinRevisar > 0) "Avisos de tus bancos que no supe leer" else "Nada pendiente",
                    R.drawable.ic_notifications, flecha = sinRevisar == 0, onClick = onNotificaciones,
                    alFinal = {
                        if (sinRevisar > 0) Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                            Text("$sinRevisar", Modifier.padding(horizontal = 4.dp))
                        }
                    },
                )
            }
            Bloque("Topes del mes") {
                Topes.todos.forEachIndexed { i, t ->
                    val tope = Ajustes.tope(t)
                    if (i > 0) Raya()
                    FilaAccion(
                        "Tope de ${t.frase}", if (tope > 0) "${dinero(tope, mostrar = true)} al mes" else "Sin alerta",
                        if (t == Topes.APPS) R.drawable.ic_sports_esports else R.drawable.ic_restaurant, onClick = { onTope(t) },
                    )
                }
            }
            Bloque("Privacidad y aspecto") {
                FilaInterruptor(
                    "Pedir huella al abrir", if (puedeBloquear) "También sirve tu rostro o PIN" else "Primero pon un bloqueo de pantalla en el teléfono",
                    Ajustes.pedirHuella && puedeBloquear, onHuella, habilitado = puedeBloquear, antes = { Icono(R.drawable.ic_lock) },
                )
                Raya()
                FilaInterruptor("Ocultar cantidades", "Para enseñar la app sin tus saldos (Splits sí se ven)", Ajustes.saldosOcultos, onOcultar, antes = { Icono(R.drawable.ic_visibility_off) })
                Raya()
                FilaInterruptor("Modo oscuro", "Fondo negro en toda la app; los widgets no cambian", Ajustes.modoOscuro, onOscuro, antes = { Icono(R.drawable.ic_dark_mode) })
            }
            Bloque("Respaldo") {
                FilaAccion(
                    "Respaldo en Drive", resumenRespaldo(), R.drawable.ic_cloud_upload, onClick = onRespaldo,
                    colorDetalle = if (Respaldo.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Bloque(titulo: String, contenido: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Rotulo(titulo)
    Tarjeta(margen = 0.dp, contenido = contenido)
}

@Composable
private fun Raya() = Linea(Modifier.padding(horizontal = 16.dp))

@Composable
private fun Icono(@DrawableRes icono: Int) = Icon(painterResource(icono), null, Modifier.size(22.dp))
