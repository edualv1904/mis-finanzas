package com.misfinanzas.ui

import androidx.compose.ui.text.style.TextAlign
import com.misfinanzas.R
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.misfinanzas.data.NotificacionCruda

private enum class Filtro(val texto: String, val etiqueta: String?) {
    SIN_REVISAR("Sin revisar", null),
    GASTOS("Gastos", "gasto"),
    INGRESOS("Ingresos", "ingreso"),
    TRANSFERENCIAS("Transferencias", "transferencia"),
    IGNORADAS("Ignoradas", "ignorar"),
}

private val nombresApps = mapOf(
    "com.nu.production" to "Nu",
    "com.grability.rappi" to "Rappi",
    "com.citibanamex.banamexmobile" to "Banamex",
    "com.bancomer.mbanking" to "BBVA",
    "com.mercadopago.wallet" to "Mercado Pago",
    "com.google.android.apps.walletnfcrel" to "Google Wallet",
)

private fun nombreApp(paquete: String) = nombresApps[paquete] ?: paquete

/** Notificaciones de bancos que la app no supo leer; tú marcas cuáles son pagos. */
@Composable
fun PantallaRecolectadas(
    crudas: List<NotificacionCruda>,
    onEtiquetar: (NotificacionCruda, String?) -> Unit,
    onBorrarIgnoradas: () -> Unit,
    onVolver: () -> Unit,
) {
    var filtro by remember { mutableStateOf(Filtro.SIN_REVISAR) }
    var app by remember { mutableStateOf<String?>(null) } // null = todas
    val apps = crudas.map { it.paquete }.distinct().sortedBy { nombreApp(it) }
    val deLaApp = crudas.filter { app == null || it.paquete == app }
    val visibles = deLaApp.filter { it.etiqueta == filtro.etiqueta }

    var borrando by remember { mutableStateOf(false) }

    Scaffold(topBar = { BarraVolver("Notificaciones", onVolver) }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "filtros") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (apps.size > 1) Tira {
                        Ficha("Todas (${crudas.size})", app == null, { app = null })
                        apps.forEach { p -> Ficha("${nombreApp(p)} (${crudas.count { it.paquete == p }})", app == p, { app = p }) }
                    }
                    Tira {
                        Filtro.entries.forEach { f -> Ficha("${f.texto} (${deLaApp.count { it.etiqueta == f.etiqueta }})", filtro == f, { filtro = f }, conPalomita = true) }
                    }
                }
            }
            if (filtro == Filtro.IGNORADAS && visibles.isNotEmpty()) item(key = "borrar") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Detalle("Se borran solas 30 días después de llegar.", Modifier.weight(1f))
                    BotonTexto("Borrar todas", { borrando = true }, peligro = true)
                }
            }
            if (visibles.isEmpty()) item(key = "vacio") {
                Column(Modifier.fillMaxWidth().padding(32.dp, 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    CirculoIcono(R.drawable.ic_notifications, 64.dp)
                    Text(if (filtro == Filtro.SIN_REVISAR) "Nada pendiente" else "Sin ${filtro.texto.lowercase()}", style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (filtro == Filtro.SIN_REVISAR) "Aquí aparecen las notificaciones de tus bancos que aún no sé leer."
                        else "Aquí verás las que marques así.",
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(visibles, key = { it.id }) { n -> Aviso(n, onEtiquetar) }
        }
    }
    if (borrando) Confirmar("¿Borrar todas las ignoradas?", "Se quitan de la lista; tus movimientos no cambian.", "Borrar", onBorrarIgnoradas) { borrando = false }
}

/** Fichas en un renglón que se desliza de lado. */
@Composable
private fun Tira(contenido: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
) { contenido() }

/** Una notificación tal como llegó y qué hacer con ella. */
@Composable
private fun Aviso(n: NotificacionCruda, onEtiquetar: (NotificacionCruda, String?) -> Unit) = Tarjeta(Modifier.padding(horizontal = 16.dp), espacio = 12.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LogoPaquete(n.paquete, tamano = 24.dp)
        Text(nombreApp(n.paquete), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        Detalle("${textoDia(diaDe(n.fecha))} ${hora(n.fecha)}")
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (n.titulo.isNotBlank()) Text(n.titulo, style = MaterialTheme.typography.titleSmall)
        if (n.texto.isNotBlank()) Text(n.texto, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (n.etiqueta == null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val marcar = { f: Filtro -> { onEtiquetar(n, f.etiqueta) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonTonal("Gasto", marcar(Filtro.GASTOS), Modifier.weight(1f))
            BotonTonal("Ingreso", marcar(Filtro.INGRESOS), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonTonal("Transferencia", marcar(Filtro.TRANSFERENCIAS), Modifier.weight(1f))
            BotonBorde("Ignorar", marcar(Filtro.IGNORADAS), Modifier.weight(1f))
        }
    } else BotonBorde("Deshacer", { onEtiquetar(n, null) })
}
