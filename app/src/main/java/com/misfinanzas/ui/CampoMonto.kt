package com.misfinanzas.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.misfinanzas.Ajustes
import com.misfinanzas.Montos

/**
 * El campo para escribir dinero en toda la app: pone las comas mientras escribes y los centavos al
 * salir (2345 → 2,345.00). [valor] siempre va sin comas.
 */
@Composable
fun CampoMonto(
    valor: String,
    onCambio: (String) -> Unit,
    modifier: Modifier = Modifier,
    etiqueta: String? = null,
    ayuda: String? = null,
    error: Boolean = false,
    habilitado: Boolean = true,
    /** El monto principal de un formulario: cifra grande y borde marcado. */
    grande: Boolean = false,
    /** Con "ocultar cantidades", lo que ya traía sale con puntos; al escribir se reemplaza completo. En Splits no aplica. */
    ocultar: Boolean = Ajustes.saldosOcultos,
) {
    var sinTocar by remember { mutableStateOf(valor.isNotBlank()) }
    val tapado = ocultar && sinTocar && valor.isNotBlank()
    val cifra = if (grande) MaterialTheme.typography.displaySmall else LocalTextStyle.current
    var enfocado by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = if (!tapado) valor else if (enfocado) "" else PUNTOS,
        onValueChange = {
            // Tapado solo se cambia escribiendo: si nada más lo tocas, se queda con lo que tenía.
            if (!tapado || it.isNotEmpty() && it != PUNTOS) { sinTocar = false; onCambio(Montos.limpiar(it)) }
        },
        modifier = modifier.onFocusChanged { f ->
            if (f.isFocused != enfocado) {
                enfocado = f.isFocused
                val nuevo = if (tapado) valor else if (enfocado) Montos.sinCentavosEnCero(valor) else Montos.conCentavos(valor)
                if (nuevo != valor) onCambio(nuevo)
            }
        },
        label = etiqueta?.let { { Text(it) } },
        textStyle = cifra,
        shape = if (grande) MaterialTheme.shapes.medium else OutlinedTextFieldDefaults.shape,
        colors = if (grande) OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) else OutlinedTextFieldDefaults.colors(),
        prefix = { Text("$", style = cifra, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        supportingText = ayuda?.let { { Text(it) } },
        isError = error,
        enabled = habilitado,
        singleLine = true,
        visualTransformation = if (tapado) VisualTransformation.None else ConComas,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

private const val PUNTOS = "••••"

private object ConComas : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val limpio = text.text
        return TransformedText(AnnotatedString(Montos.conComas(limpio)), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = Montos.aConComas(limpio, offset)
            override fun transformedToOriginal(offset: Int) = Montos.aLimpio(limpio, offset)
        })
    }
}
