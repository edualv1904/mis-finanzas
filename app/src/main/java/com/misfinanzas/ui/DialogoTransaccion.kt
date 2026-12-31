package com.misfinanzas.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.misfinanzas.Montos
import com.misfinanzas.Categorias
import com.misfinanzas.Tipos
import com.misfinanzas.data.Transaccion
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.misfinanzas.Meses
import com.misfinanzas.R
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun nuevaTransaccion(categoria: String = "Otros") = Transaccion(
    monto = 0.0,
    comercio = "",
    tarjeta = "Efectivo",
    fecha = System.currentTimeMillis(),
    categoria = categoria,
    fuente = "manual",
)

@Composable
fun DialogoTransaccion(
    inicial: Transaccion,
    tarjetasConocidas: List<String>,
    onGuardar: (Transaccion) -> Unit,
    onEliminar: () -> Unit,
    onCerrar: () -> Unit,
    /** Solo en gastos de tarjeta de crédito; null = no se ofrece. */
    onPasarAMeses: ((meses: Int, primerMes: YearMonth) -> Unit)? = null,
    onQuitarMeses: (() -> Unit)? = null,
    /** Busca movimientos del mismo monto en días cercanos; null = no se ofrece "Es duplicado". */
    buscarDuplicados: (suspend () -> List<Transaccion>)? = null,
    onDuplicadoDe: (conservar: Transaccion) -> Unit = {},
    /** Solo en gastos ya guardados: compartirlo en un grupo (o cambiar cómo se reparte). */
    onCompartir: (() -> Unit)? = null,
    /** "En Viaje · tu parte $400" si ya está en un grupo. */
    enGrupo: String? = null,
    /** Va arriba del formulario: el aviso del que sale el movimiento. */
    arriba: (@Composable () -> Unit)? = null,
    /** Va debajo del monto y lo recibe; arriba lo empujaría fuera de la vista mientras escribes. */
    bajoMonto: (@Composable (monto: Double?) -> Unit)? = null,
    puedeEliminar: Boolean = true,
) {
    val esNueva = inicial.id == 0L
    var modo by remember { mutableStateOf(Modo.EDITAR) }
    var monto by remember { mutableStateOf(if (inicial.monto <= 0 || !inicial.enPesos) "" else Montos.paraCampo(inicial.monto)) }
    var comercio by remember { mutableStateOf(inicial.comercio) }
    var tarjeta by remember { mutableStateOf(inicial.tarjeta) }
    var categoria by remember { mutableStateOf(inicial.categoria) }
    var tipo by remember { mutableStateOf(inicial.tipo) }
    var nota by remember { mutableStateOf(inicial.nota) }
    var lat by remember { mutableStateOf(inicial.lat) }
    var lon by remember { mutableStateOf(inicial.lon) }
    var lugar by remember { mutableStateOf(inicial.lugar) }
    val ctx = androidx.compose.ui.platform.LocalContext.current

    // Un gasto que capturas a mano normalmente lo registras donde estás: se propone tu ubicación.
    LaunchedEffect(Unit) {
        // Uno que sale de un aviso pudo pasar en otro lado.
        if (esNueva && arriba == null && com.misfinanzas.Ubicacion.hayPermiso(ctx)) {
            com.misfinanzas.Ubicacion.actual(ctx)?.let { p ->
                if (lat == null) {
                    lat = p.latitude; lon = p.longitude
                    lugar = com.misfinanzas.Ubicacion.direccion(ctx, p.latitude, p.longitude)
                }
            }
        }
    }

    // En un gasto nuevo, el cursor arranca en el monto con el teclado abierto.
    val focoMonto = remember { FocusRequester() }
    val teclado = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        if (esNueva && inicial.monto <= 0) {
            delay(150)
            focoMonto.requestFocus()
            teclado?.show()
        }
    }

    val montoValido = monto.replace(",", "").toDoubleOrNull()?.takeIf { it > 0 }
    val sugerenciasTarjeta = (listOf("Efectivo") + tarjetasConocidas).distinct()

    // Lo básico siempre a la vista; nota y ubicación solo si ya traen algo o si las pides.
    var detalles by remember { mutableStateOf(!esNueva && (inicial.nota.isNotBlank() || inicial.lat != null)) }
    var otraTarjeta by remember { mutableStateOf(tarjeta !in sugerenciasTarjeta) }
    var todasCategorias by remember { mutableStateOf(false) }
    var borrando by remember { mutableStateOf(false) }

    Formulario(
        if (esNueva) "Agregar movimiento" else "Editar movimiento", onCerrar, habilitado = montoValido != null && comercio.isNotBlank(),
        onGuardar = {
            onGuardar(
                inicial.copy(
                    monto = montoValido!!,
                    moneda = "MXN",
                    comercio = comercio.trim(),
                    tarjeta = tarjeta.trim().ifEmpty { "Efectivo" },
                    categoria = categoria,
                    nota = nota.trim(),
                    tipo = tipo,
                    lat = lat,
                    lon = lon,
                    lugar = lugar,
                )
            )
        },
    ) {
        arriba?.invoke()
        // Una compra a meses y sus mensualidades no cambian de tipo aquí: se contarían dos veces (ver "Quitar meses").
        if (inicial.tipo != Tipos.MSI && inicial.fuente != Meses.FUENTE) Segmentos(listOf(Tipos.GASTO to "Gasto", Tipos.INGRESO to "Ingreso", Tipos.TRANSFERENCIA to "Transferencia"), tipo, { tipo = it })
        Campo("Cuánto") { CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth().focusRequester(focoMonto), grande = true) }
        if (!inicial.enPesos) Detalle("Se cobró en ${dinero(inicial)}. Escribe cuánto te cobraron en pesos; mientras tanto no suma en tus gastos.")
        bajoMonto?.invoke(montoValido)
        if (inicial.tipo == Tipos.MSI) Detalle("Compra a meses: lo que suma son sus mensualidades. El desglose está en Tarjetas.")
        if (inicial.fuente == Meses.FUENTE) Detalle("Mensualidad ${inicial.nota} de una compra a meses.")
        Campo("Dónde o qué fue") {
            OutlinedTextField(comercio, { comercio = it }, Modifier.fillMaxWidth(), placeholder = { Text("Tacos, gasolina, súper…") }, singleLine = true)
        }
        Campo("Con qué") {
            Fichas {
                sugerenciasTarjeta.forEach { s -> Ficha(s, tarjeta == s && !otraTarjeta, { tarjeta = s; otraTarjeta = false }, conPalomita = true) }
                Ficha("Otra", otraTarjeta, { if (!otraTarjeta) tarjeta = ""; otraTarjeta = true })
            }
            if (otraTarjeta) OutlinedTextField(tarjeta, { tarjeta = it }, Modifier.fillMaxWidth(), placeholder = { Text("Nombre de la tarjeta o método") }, singleLine = true)
        }
        Campo("Categoría") {
            // Las primeras y la elegida; "Ver todas" muestra el resto.
            val cortas = Categorias.todas.take(8)
            val visibles = if (todasCategorias) Categorias.todas else (cortas + categoria).distinct()
            Fichas {
                visibles.forEach { c -> Ficha(c, categoria == c, { categoria = c }, icono = Iconos.de(c).icono) }
                if (!todasCategorias && Categorias.todas.any { it !in visibles }) Ficha("Ver todas", false, { todasCategorias = true })
            }
        }
        if (!detalles) Tarjeta(margen = 0.dp) {
            FilaAccion("Más detalles", if (lat != null) "Nota · ${lugar ?: "con ubicación"}" else "Nota y ubicación", icono = R.drawable.ic_location_on, onClick = { detalles = true })
        } else {
            Campo("Nota") { OutlinedTextField(nota, { nota = it }, Modifier.fillMaxWidth(), placeholder = { Text("Opcional") }) }
            if (tipo == Tipos.GASTO || lat != null) SeccionUbicacion(lat, lon, lugar, etiqueta = comercio.ifBlank { "Gasto" }, onCambio = { a, b, c ->
                lat = a; lon = b; lugar = c
            })
        }
        val acciones = buildList<@Composable () -> Unit> {
            if (onCompartir != null) add {
                FilaAccion(if (enGrupo != null) "Cambiar reparto" else "Agregar a un split", enGrupo ?: "Divide el gasto; en tu mes cuenta solo tu parte", R.drawable.ic_people, onClick = onCompartir)
            }
            if (inicial.tipo == Tipos.MSI && onQuitarMeses != null) add { FilaAccion("Quitar meses", "Vuelve a contar completa en su fecha", R.drawable.ic_credit_card, onClick = onQuitarMeses) }
            else if (onPasarAMeses != null) add { FilaAccion("Pasar a meses", "Reparte la compra en mensualidades", R.drawable.ic_credit_card, onClick = { modo = Modo.MESES }) }
            if (buscarDuplicados != null) add { FilaAccion("Es duplicado", "Quita este y conserva el otro", R.drawable.ic_receipt_long, onClick = { modo = Modo.DUPLICADO }) }
            if (!esNueva && puedeEliminar) add { FilaAccion("Eliminar", peligro = true, onClick = { borrando = true }) }
        }
        if (acciones.isNotEmpty()) Tarjeta(margen = 0.dp) {
            acciones.forEachIndexed { i, accion ->
                if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
                accion()
            }
        }
    }
    when (modo) {
        Modo.MESES -> FormularioMeses(inicial.monto, onAceptar = { m, p -> onPasarAMeses?.invoke(m, p) }, onCerrar = { modo = Modo.EDITAR })
        Modo.DUPLICADO -> FormularioDuplicado(inicial, buscarDuplicados!!, onDuplicadoDe, onCerrar = { modo = Modo.EDITAR })
        Modo.EDITAR -> Unit
    }
    if (borrando) Confirmar("¿Eliminar este movimiento?", "${inicial.comercio} · ${dinero(inicial)}", "Eliminar", onEliminar) { borrando = false }
}

private enum class Modo { EDITAR, MESES, DUPLICADO }

private val fmtMesAnio = DateTimeFormatter.ofPattern("MMMM yyyy", Locale("es", "MX"))
private val fmtDiaHora = DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale("es", "MX"))

/** Número de mensualidades y el mes en que pagas la primera. */
@Composable
private fun FormularioMeses(total: Double, onAceptar: (Int, YearMonth) -> Unit, onCerrar: () -> Unit) {
    var meses by remember { mutableIntStateOf(3) }
    var primerMes by remember { mutableStateOf(YearMonth.now().plusMonths(1)) }
    val montos = Meses.montos(total, meses)
    val mes = { m: YearMonth -> m.format(fmtMesAnio) }
    Formulario("Pasar a meses", onCerrar, boton = "Pasar a meses", onGuardar = { onAceptar(meses, primerMes) }) {
        Tarjeta(espacio = 4.dp) {
            Rotulo("Cada mes")
            Text(dinero(montos.first()), style = MaterialTheme.typography.displaySmall)
            Detalle("$meses pagos · ${dinero(total)} en total")
        }
        Campo("Mensualidades") { Fichas { listOf(2, 3, 6, 9, 12, 18, 24).forEach { n -> Ficha("$n", meses == n, { meses = n }) } } }
        Campo("Primera mensualidad") {
            Tarjeta(margen = 4.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { primerMes = primerMes.minusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior") }
                    Text(mes(primerMes).replaceFirstChar { it.uppercase() }, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { primerMes = primerMes.plusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente") }
                }
            }
        }
        Detalle("De ${mes(primerMes)} a ${mes(primerMes.plusMonths(meses - 1L))}. Cada una cuenta como gasto de su mes, en el corte que la cobra.")
    }
}

/** Eliges cuál es el movimiento bueno; el que estás viendo se borra y no vuelve a entrar. */
@Composable
private fun FormularioDuplicado(
    t: Transaccion,
    buscar: suspend () -> List<Transaccion>,
    onElegir: (Transaccion) -> Unit,
    onCerrar: () -> Unit,
) {
    val candidatos by produceState<List<Transaccion>?>(null) { value = buscar() }
    var elegido by remember { mutableStateOf<Transaccion?>(null) }
    Formulario("¿Duplicado de cuál?", onCerrar, boton = "Quitar duplicado", habilitado = elegido != null, onGuardar = { elegido?.let(onElegir) }) {
        val lista = candidatos
        when {
            lista == null -> Detalle("Buscando…")
            lista.isEmpty() -> Text("No hay otro movimiento de ${dinero(t)} tres días antes o después.", style = MaterialTheme.typography.bodyMedium)
            else -> {
                Detalle("Elige el que se queda. Este (${t.comercio}) se borra y, si la notificación vuelve a llegar, no se registra otra vez.")
                Tarjeta(margen = 0.dp) {
                    lista.forEachIndexed { i, c ->
                        if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
                        Row(Modifier.fillMaxWidth().clickable { elegido = c }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = elegido == c, onClick = null)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(c.comercio, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Detalle("${nombreTipo(c.tipo)} · ${c.tarjeta} · ${diaHora(c.fecha)} · ${origen(c.fuente)}")
                            }
                            Text(dinero(c), style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }
    }
}

private fun diaHora(millis: Long) =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(fmtDiaHora).replace(".", "")

private fun origen(fuente: String) = when (fuente) {
    "wallet" -> "Wallet"
    "manual" -> "manual"
    "estado" -> "estado de cuenta"
    else -> "notificación del banco"
}

private fun nombreTipo(tipo: String) = when (tipo) {
    Tipos.INGRESO -> "Ingreso"
    Tipos.TRANSFERENCIA -> "Transferencia"
    Tipos.MSI -> "A meses"
    else -> "Gasto"
}
