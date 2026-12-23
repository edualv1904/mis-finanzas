package com.misfinanzas.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.misfinanzas.Ajustes
import com.misfinanzas.Topes

/** Cambia el tope mensual de [t] (0 o vacío = sin alerta). */
@Composable
fun DialogoTope(t: Topes.Tope, onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    var texto by remember {
        mutableStateOf(Ajustes.tope(t).takeIf { it > 0 }?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "")
    }
    val valor = texto.replace(",", "").trim().let { if (it.isEmpty()) 0.0 else it.toDoubleOrNull() }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Tope de ${t.frase}") },
        text = {
            Column {
                Text(
                    "Te aviso al llegar al 80 % y con cada compra después de pasarte. Cuenta ${t.detalle}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                CampoMonto(
                    texto, { texto = it },
                    etiqueta = "Al mes",
                    ayuda = if (valor == 0.0) "Sin alerta" else "Déjalo vacío para quitar la alerta",
                    error = valor == null,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valor != null, onClick = {
                Ajustes.cambiarTope(ctx, t, valor ?: return@TextButton)
                onCerrar()
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } },
    )
}
