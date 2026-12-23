package com.misfinanzas.ui

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.misfinanzas.R

/** Lo único que se ve mientras no te identificas. */
@Composable
fun PantallaBloqueo(onDesbloquear: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(24.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            CirculoIcono(R.drawable.ic_lock, 64.dp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Mis Finanzas", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Usa tu huella, rostro o PIN para ver tus saldos.", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BotonPrincipal("Desbloquear", onDesbloquear, Modifier.widthIn(min = 200.dp), alto = 52.dp)
        }
    }
}
