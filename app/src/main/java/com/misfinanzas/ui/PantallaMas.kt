package com.misfinanzas.ui

import androidx.compose.ui.Alignment
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.misfinanzas.Presupuesto
import com.misfinanzas.R
import com.misfinanzas.Respaldo
import com.misfinanzas.Topes

/** Lo que no es de todos los días: lo pendiente arriba, luego planear, privacidad, respaldo y ayuda. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaMas(
    sinRevisar: Int,
    puedeBloquear: Boolean,
    onNotificaciones: () -> Unit,
    onPresupuesto: () -> Unit,
    onConoce: () -> Unit,
    onBitacora: () -> Unit,
    onMetas: () -> Unit,
    onAlcanza: () -> Unit,
    onDocumentos: () -> Unit,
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
            // Lo que espera algo de ti va primero; si no hay nada, no ocupa lugar.
            if (sinRevisar > 0 || Respaldo.error != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sinRevisar > 0) Pendiente(
                    if (sinRevisar == 1) "1 notificación por revisar" else "$sinRevisar notificaciones por revisar",
                    "Avisos de tus bancos que no supe leer", R.drawable.ic_notifications, onNotificaciones,
                )
                if (Respaldo.error != null) Pendiente("Revisa tu respaldo en Drive", resumenRespaldo(), R.drawable.ic_cloud_upload, onRespaldo, falla = true)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Rotulo("Planeación")
                Pareja {
                    Cuadro(
                        "Presupuesto", Presupuesto.plan?.let { p -> "${dinero(p.total)} · ${textoPeriodo(Presupuesto.periodo(p, java.time.LocalDate.now()))}" } ?: "Cuánto gastar",
                        R.drawable.ic_payments, onPresupuesto,
                    )
                    Cuadro("¿Me alcanza?", "Tus pagos o una compra", R.drawable.ic_account_balance, onAlcanza)
                }
                Pareja {
                    Cuadro("Metas", "Junta o paga una deuda", R.drawable.ic_check_circle, onMetas)
                    Cuadro("Documentos", "Estados y recibos", R.drawable.ic_receipt_long, onDocumentos)
                }
                Tarjeta(margen = 0.dp) {
                    Topes.todos.forEachIndexed { i, t ->
                        val tope = Ajustes.tope(t)
                        if (i > 0) Raya()
                        FilaAccion(
                            "Tope de ${t.frase}", if (tope > 0) "${dinero(tope)} al mes" else "Sin alerta",
                            if (t == Topes.APPS) R.drawable.ic_sports_esports else R.drawable.ic_restaurant, onClick = { onTope(t) },
                        )
                    }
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
            Bloque("Ayuda y registro") {
                FilaAccion("Notificaciones", if (sinRevisar > 0) "$sinRevisar por revisar" else "Nada pendiente", R.drawable.ic_notifications, onClick = onNotificaciones)
                Raya()
                FilaAccion("Conoce la app", "Prueba lo que puede hacer, con datos de ejemplo", R.drawable.ic_category, onClick = onConoce)
                Raya()
                FilaAccion("Bitácora", "Qué ha hecho la app y si algo falló", R.drawable.ic_receipt_long, onClick = onBitacora)
            }
        }
    }
}

@Composable
private fun Bloque(titulo: String, contenido: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Rotulo(titulo)
    Tarjeta(margen = 0.dp, contenido = contenido)
}

/** Dos cuadros del mismo alto, uno junto al otro. */
@Composable
private fun Pareja(contenido: @Composable RowScope.() -> Unit) =
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp), content = contenido)

@Composable
private fun RowScope.Cuadro(titulo: String, detalle: String, @DrawableRes icono: Int, onClick: () -> Unit) =
    Tarjeta(Modifier.weight(1f).fillMaxHeight(), onClick = onClick, espacio = 2.dp) {
        CirculoIcono(icono, 36.dp)
        Text(titulo, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
        Detalle(detalle)
    }

@Composable
private fun Pendiente(titulo: String, detalle: String, @DrawableRes icono: Int, onClick: () -> Unit, falla: Boolean = false) {
    val color = if (falla) MaterialTheme.colorScheme.onErrorContainer else AmbarSobreFondo
    Tarjeta(onClick = onClick, color = if (falla) MaterialTheme.colorScheme.errorContainer else AmbarFondo) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(icono), null, Modifier.size(22.dp), tint = color)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Text(titulo, style = MaterialTheme.typography.titleSmall, color = color)
                Detalle(detalle, color = color)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = color)
        }
    }
}

@Composable
private fun Raya() = Linea(Modifier.padding(horizontal = 16.dp))

@Composable
private fun Icono(@DrawableRes icono: Int) = Icon(painterResource(icono), null, Modifier.size(22.dp))
