package com.misfinanzas.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
    Formulario(
        "Tope de ${t.frase}", onCerrar, habilitado = valor != null,
        onGuardar = { valor?.let { Ajustes.cambiarTope(ctx, t, it); onCerrar() } },
    ) {
        Campo("Al mes", ayuda = if (valor == 0.0) "Sin alerta" else "Déjalo vacío para quitar la alerta") {
            CampoMonto(texto, { texto = it }, Modifier.fillMaxWidth(), error = valor == null, grande = true)
        }
        Tarjeta(espacio = 6.dp) {
            Text("Cuándo te aviso", style = MaterialTheme.typography.titleSmall)
            Detalle("Al llegar al 80 % y con cada compra después de pasarte.")
            Detalle("Cuenta ${t.detalle}")
        }
    }
}
