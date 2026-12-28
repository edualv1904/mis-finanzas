package com.misfinanzas.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.misfinanzas.Bitacora
import com.misfinanzas.Bitacora.Entrada
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val fmt = DateTimeFormatter.ofPattern("d 'de' MMMM, H:mm", Locale("es", "MX"))

@Composable
fun PantallaBitacora(entradas: List<Entrada>, onVolver: () -> Unit) {
    var fallas by rememberSaveable { mutableStateOf(false) }
    var area by rememberSaveable { mutableStateOf<Bitacora.Area?>(null) }
    val vistas = entradas.filter { (!fallas || it.falla) && (area == null || it.area == area) }
    Scaffold(topBar = { BarraVolver("Bitácora", onVolver) }) { margen ->
        LazyColumn(Modifier.padding(margen).fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Detalle("Lo que la app hace sola y lo que le falla. No guarda montos ni comercios. Cada ${Bitacora.LOTE} anotaciones se guarda una copia en tu Drive por ${Bitacora.MESES_EN_DRIVE} meses.")
                    Segmentos(listOf(false to "Todo", true to "Solo fallas"), fallas, { fallas = it })
                    Fichas { Bitacora.Area.entries.forEach { a -> Ficha(a.nombre, area == a, { area = if (area == a) null else a }) } }
                    if (vistas.isEmpty()) Text(if (fallas) "Ninguna falla. Todo bien." else "Todavía nada.", Modifier.padding(top = 12.dp))
                }
            }
            items(vistas) { e -> RenglonBitacora(e); Linea() }
        }
    }
}

@Composable
fun RenglonBitacora(e: Entrada) = Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(2.dp)) {
    Text(e.texto, style = MaterialTheme.typography.bodyMedium, color = if (e.falla) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    Detalle(Instant.ofEpochMilli(e.hora).atZone(ZoneId.systemDefault()).format(fmt) + " · ${e.area.nombre}" + if (e.veces > 1) " · ${e.veces} veces" else "")
}
