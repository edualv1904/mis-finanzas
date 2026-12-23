package com.misfinanzas.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Fila(
                "Notificaciones por revisar",
                if (sinRevisar > 0) "Avisos de tus bancos que no supe leer" else "Nada pendiente",
                R.drawable.ic_notifications,
                onClick = onNotificaciones,
            ) {
                if (sinRevisar > 0) Badge(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                ) { Text("$sinRevisar") }
            }
            Separador()
            Topes.todos.forEach { t ->
                val tope = Ajustes.tope(t)
                Fila(
                    "Tope de ${t.frase}",
                    if (tope > 0) "${dinero(tope, mostrar = true)} al mes" else "Sin alerta",
                    if (t == Topes.APPS) R.drawable.ic_sports_esports else R.drawable.ic_restaurant,
                    onClick = { onTope(t) },
                )
            }
            Separador()
            Interruptor(
                "Pedir huella al abrir",
                if (puedeBloquear) "También sirve tu rostro o PIN" else "Primero pon un bloqueo de pantalla en el teléfono",
                R.drawable.ic_lock,
                Ajustes.pedirHuella && puedeBloquear,
                habilitado = puedeBloquear,
                onCambio = onHuella,
            )
            Interruptor(
                "Ocultar cantidades",
                "Para enseñar la app sin que se vean tus saldos (Split sí se ve)",
                R.drawable.ic_visibility_off,
                Ajustes.saldosOcultos,
                onCambio = onOcultar,
            )
            Interruptor(
                "Modo oscuro",
                "Fondo negro en toda la app; los widgets no cambian",
                R.drawable.ic_dark_mode,
                Ajustes.modoOscuro,
                onCambio = onOscuro,
            )
            Separador()
            Fila(
                "Respaldo en Drive",
                resumenRespaldo(),
                R.drawable.ic_cloud_upload,
                onClick = onRespaldo,
                colorDetalle = if (Respaldo.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Separador() = HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

@Composable
private fun Fila(
    titulo: String,
    detalle: String,
    @DrawableRes icono: Int,
    onClick: () -> Unit,
    habilitado: Boolean = true,
    colorDetalle: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    alFinal: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = habilitado, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icono), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(titulo, style = MaterialTheme.typography.bodyLarge)
            Text(detalle, style = MaterialTheme.typography.bodySmall, color = colorDetalle)
        }
        Spacer(Modifier.width(12.dp))
        alFinal()
    }
}

/** Fila con interruptor; tocar cualquier parte de la fila lo cambia. */
@Composable
private fun Interruptor(
    titulo: String,
    detalle: String,
    @DrawableRes icono: Int,
    activo: Boolean,
    habilitado: Boolean = true,
    onCambio: (Boolean) -> Unit,
) {
    Fila(titulo, detalle, icono, onClick = { onCambio(!activo) }, habilitado = habilitado) {
        Switch(checked = activo, onCheckedChange = onCambio, enabled = habilitado)
    }
}
