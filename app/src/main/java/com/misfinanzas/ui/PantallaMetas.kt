package com.misfinanzas.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.misfinanzas.Alcanza.corta
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.Metas
import com.misfinanzas.Metas.Estado
import com.misfinanzas.Metas.Meta
import com.misfinanzas.Metas.Mov
import com.misfinanzas.Montos
import com.misfinanzas.data.Deuda
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PantallaMetas(vm: FinanzasViewModel, onVolver: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hoy by vm.hoy.collectAsStateWithLifecycle()
    val deudas by vm.deudas.collectAsStateWithLifecycle()
    val libreta by vm.deudaMovs.collectAsStateWithLifecycle()
    val metas = Metas.metas
    val movs = Metas.movs
    val estados = remember(metas, movs, deudas, libreta, hoy) {
        metas.filter { m -> m.deudaId == null || deudas.any { it.id == m.deudaId } }.map { Metas.estado(it, movs, libreta, hoy) }
    }
    var abierta by rememberSaveable { mutableStateOf<Long?>(null) }
    var editando by remember { mutableStateOf<Meta?>(null) }
    // Monto por apuntar: 1 aparta, -1 saca.
    var signo by remember { mutableStateOf(0) }
    var borrar by remember { mutableStateOf<Mov?>(null) }

    val e = estados.firstOrNull { it.meta.id == abierta }
    if (e == null) ListaMetas(
        estados, onVolver, onAbrir = { abierta = it.meta.id },
        onListo = { tocan -> scope.launch { tocan.forEach { Metas.apartar(ctx, it.meta, it.pendiente) } } },
        onNueva = { editando = Meta(System.currentTimeMillis(), "", 0.0, 0.0, hoy) },
    ) else {
        BackHandler { abierta = null }
        DetalleMeta(
            e, onVolver = { abierta = null }, onEditar = { editando = e.meta }, onUsar = { Metas.guardar(ctx, e.meta.copy(porQuincena = it)) },
            onApartar = { signo = 1 }, onSacar = { signo = -1 }, onMov = { borrar = it },
        )
        if (signo != 0) DialogoMonto(
            e, saca = signo < 0, onCerrar = { signo = 0 },
            onGuardar = { m -> val s = signo; signo = 0; scope.launch { Metas.apartar(ctx, e.meta, s * m) } },
        )
        borrar?.let { x ->
            AlertDialog(
                onDismissRequest = { borrar = null }, title = { Text("¿Borrar este movimiento?") },
                text = { Text("${dinero(abs(x.monto))} del ${corta(x.fecha)}") },
                confirmButton = { BotonTexto("Borrar", { Metas.quitarMov(ctx, x.id); borrar = null }, peligro = true) },
                dismissButton = { BotonTexto("Cancelar", { borrar = null }) },
            )
        }
    }
    editando?.let { m ->
        val nueva = metas.none { it.id == m.id }
        FormularioMeta(
            m, nueva, hoy, Metas.libres(deudas), onCerrar = { editando = null },
            onGuardar = { Metas.guardar(ctx, it); editando = null },
            onQuitar = { Metas.quitar(ctx, m.id); editando = null; abierta = null },
        )
    }
}

private fun mesTexto(m: YearMonth) = textoMes(m).replaceFirstChar { it.lowercase() }.replace(" ", " de ")

/** Avanzar en una meta es bueno: la barra no usa el ámbar de los límites y se pone verde al completarla. */
@Composable
private fun Barra(e: Estado) = BarraFina(e.fraccion, if (e.completa) Ingreso else MaterialTheme.colorScheme.onSurface)

private fun porciento(e: Estado) = "${if (e.completa) 100 else (e.fraccion * 100).toInt().coerceIn(0, 99)} %"

private fun cuando(e: Estado) = when {
    e.completa -> if (e.meta.deudaId != null) "Ya terminaste de pagar" else "¡Ya lo juntaste!"
    e.meta.deudaId != null && e.total <= 0 -> "No tiene saldo en Debo"
    !e.empezo -> "Empiezas el ${corta(e.meta.desde)}" + (e.llegada?.let { " · terminas en ${mesTexto(it)}" } ?: "")
    else -> e.llegada?.let { (if (e.meta.deudaId != null) "A este paso terminas en " else "A este paso llegas en ") + mesTexto(it) } ?: "Pon cuánto apartar por quincena"
}

@Composable
fun ListaMetas(estados: List<Estado>, onVolver: () -> Unit, onAbrir: (Estado) -> Unit, onListo: (List<Estado>) -> Unit, onNueva: () -> Unit) {
    Scaffold(topBar = { BarraVolver("Metas", onVolver) }) { margen ->
        Column(
            Modifier.padding(margen).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 32.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            if (estados.isEmpty()) {
                Tarjeta(margen = 20.dp, espacio = 8.dp) {
                    Text("Ponle fecha a lo que quieres", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Junta para algo o termina de pagar una deuda. Dime cuánto puedes apartar cada quincena y te digo cuándo llegas.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BotonPrincipal("Hacer mi primera meta", onNueva, Modifier.fillMaxWidth().padding(top = 8.dp), alto = 52.dp)
                }
                return@Column
            }
            val tocan = estados.filter { it.pendiente > 0 }
            if (tocan.isNotEmpty()) Tarjeta(margen = 20.dp, espacio = 4.dp) {
                val hayDeuda = tocan.any { it.meta.deudaId != null }
                Rotulo("Esta quincena aparta")
                Text(dinero(tocan.sumOf { it.pendiente }), style = MaterialTheme.typography.displaySmall)
                Text(Metas.texto(tocan, !com.misfinanzas.Ajustes.saldosOcultos), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                BotonPrincipal(if (hayDeuda) "Ya lo hice" else "Ya lo aparté", { onListo(tocan) }, Modifier.fillMaxWidth().padding(top = 8.dp), alto = 52.dp)
                if (hayDeuda) Detalle("Los pagos de deudas quedan anotados en Debo.", Modifier.padding(top = 4.dp))
            } else if (estados.any { it.empezo && !it.completa && it.meta.porQuincena > 0 }) Detalle("Ya cumpliste esta quincena.")
            Seccion("Mis metas")
            estados.forEach { e ->
                Tarjeta(onClick = { onAbrir(e) }, espacio = 8.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(e.meta.nombre, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        InsigniaNeutra(if (e.meta.deudaId != null) "Deuda" else "Ahorro")
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(porciento(e), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                        Text(if (e.completa) "Completa" else "Faltan ${dinero(e.falta)}", style = MaterialTheme.typography.titleSmall)
                    }
                    Barra(e)
                    Detalle("Llevas ${dinero(e.llevas)} de ${dinero(e.total)}")
                    Detalle(cuando(e))
                }
            }
            BotonBorde("Nueva meta", onNueva, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun DetalleMeta(
    e: Estado, onVolver: () -> Unit, onEditar: () -> Unit, onUsar: (Double) -> Unit,
    onApartar: () -> Unit, onSacar: () -> Unit, onMov: (Mov) -> Unit,
) {
    val deuda = e.meta.deudaId != null
    Scaffold(
        topBar = { BarraVolver(e.meta.nombre, onVolver) { IconButton(onClick = onEditar) { Icon(Icons.Outlined.Edit, "Editar meta") } } },
        bottomBar = {
            Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
                BotonPrincipal(if (deuda) "Anotar un pago" else "Apartar", onApartar, Modifier.fillMaxWidth(), habilitado = !e.completa, alto = 52.dp)
                if (!deuda) BotonBorde("Sacar dinero", onSacar, Modifier.fillMaxWidth(), habilitado = e.llevas > 0.005)
            }
        },
    ) { margen ->
        Column(
            Modifier.padding(margen).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(dinero(e.llevas), style = MaterialTheme.typography.displaySmall)
                Barra(e)
                Row {
                    Detalle("${porciento(e)} de ${dinero(e.total)}", Modifier.weight(1f))
                    Detalle(if (e.completa) "Completa" else "Faltan ${dinero(e.falta)}")
                }
            }
            if (!e.completa && e.total > 0) Simulador(e, onUsar)
            Seccion(if (deuda) "Lo que has pagado" else "Lo que has apartado")
            if (e.movs.isEmpty()) Detalle("Todavía nada.")
            Column {
                e.movs.forEachIndexed { i, x ->
                    if (i > 0) Linea()
                    // Los pagos de una deuda se corrigen en Debo, que es donde viven.
                    Row(Modifier.fillMaxWidth().then(if (deuda) Modifier else Modifier.clickable(onClickLabel = "Borrar") { onMov(x) }).padding(vertical = 12.dp)) {
                        Text(corta(x.fecha), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            (if (x.monto < 0) "−" else "+") + dinero(abs(x.monto)), style = MaterialTheme.typography.titleSmall,
                            color = if (x.monto < 0) MaterialTheme.colorScheme.onSurface else Ingreso,
                        )
                    }
                }
            }
            if (deuda) Detalle("Esta meta sigue tu libreta de Debo: para corregir un pago, hazlo en Personas.")
        }
    }
}

@Composable
private fun Simulador(e: Estado, onUsar: (Double) -> Unit) {
    val actual = e.meta.porQuincena
    val paso = if (e.total >= 20_000) 100 else 50
    val tope = (ceilA(maxOf(actual * 2, e.falta / 4, paso * 4.0), paso)).coerceAtMost(ceilA(e.falta, paso)).coerceAtLeast(paso)
    var monto by remember(e.meta.id, actual) { mutableStateOf(actual) }
    Tarjeta(margen = 20.dp, espacio = 4.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Si apartas por quincena", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(dinero(monto), style = MaterialTheme.typography.titleMedium)
        }
        Slider(
            monto.toFloat().coerceIn(0f, tope.toFloat()), { monto = ((it / paso).roundToInt() * paso).toDouble() },
            Modifier.semantics { contentDescription = "Cuánto apartar por quincena" }, valueRange = 0f..tope.toFloat(),
        )
        Detalle(e.llegadaCon(monto)?.let { (if (e.meta.deudaId != null) "Terminas en " else "Llegas en ") + mesTexto(it) } ?: "Así no llegas: aparta algo")
        if (monto > 0 && abs(monto - actual) > 0.005) BotonTexto("Apartar ${dinero(monto)} desde ahora", { onUsar(monto) })
    }
}

private fun ceilA(x: Double, paso: Int) = (kotlin.math.ceil(x / paso) * paso).toInt()

@Composable
private fun DialogoMonto(e: Estado, saca: Boolean, onCerrar: () -> Unit, onGuardar: (Double) -> Unit) {
    val deuda = e.meta.deudaId != null
    val sugerido = if (saca) 0.0 else e.pendiente.takeIf { it > 0 } ?: minOf(e.meta.porQuincena, e.falta)
    var t by rememberSaveable { mutableStateOf(numero(sugerido)) }
    val tope = if (saca) e.llevas else e.falta
    val m = t.toDoubleOrNull()?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (saca) "Sacar dinero" else if (deuda) "Anotar un pago" else "Apartar") },
        text = {
            CampoMonto(t, { t = it }, Modifier.fillMaxWidth(), etiqueta = "Monto", error = m != null && m > tope + 0.005,
                ayuda = if (m != null && m > tope + 0.005) (if (saca) "Solo llevas ${dinero(tope)}" else "Solo faltan ${dinero(tope)}") else if (deuda) "Queda anotado en Debo" else null)
        },
        confirmButton = { BotonTexto("Guardar", { onGuardar(m!!) }, habilitado = m != null && m <= tope + 0.005) },
        dismissButton = { BotonTexto("Cancelar", onCerrar) },
    )
}

private fun numero(x: Double) = if (x <= 0) "" else Montos.conCentavos(java.math.BigDecimal.valueOf(x).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())

@Composable
fun FormularioMeta(
    actual: Meta, nueva: Boolean, hoy: LocalDate, deudas: List<Deuda>,
    onCerrar: () -> Unit, onGuardar: (Meta) -> Unit, onQuitar: () -> Unit,
) {
    var esDeuda by rememberSaveable { mutableStateOf(actual.deudaId != null) }
    var deudaId by rememberSaveable { mutableStateOf(actual.deudaId) }
    var nombre by rememberSaveable { mutableStateOf(actual.nombre) }
    var total by rememberSaveable { mutableStateOf(numero(actual.total)) }
    var quincena by rememberSaveable { mutableStateOf(numero(actual.porQuincena)) }
    var desde by rememberSaveable { mutableStateOf(actual.desde) }
    var enCuenta by rememberSaveable { mutableStateOf(actual.enCuenta) }
    var eligiendo by remember { mutableStateOf(false) }
    val t = total.toDoubleOrNull()?.takeIf { it > 0 }
    val q = quincena.toDoubleOrNull()?.takeIf { it > 0 }
    Formulario(
        if (nueva) "Nueva meta" else "Editar meta", onCerrar,
        habilitado = q != null && nombre.isNotBlank() && if (esDeuda) deudaId != null else t != null,
        onGuardar = { onGuardar(actual.copy(nombre = nombre.trim(), total = if (esDeuda) 0.0 else t!!, porQuincena = q!!, desde = desde, deudaId = deudaId.takeIf { esDeuda }, enCuenta = enCuenta && !esDeuda)) },
    ) {
        if (nueva) Segmentos(listOf(false to "Juntar para algo", true to "Pagar una deuda"), esDeuda, { esDeuda = it })
        if (nueva && esDeuda) Campo("¿A quién le debes?", ayuda = if (deudas.isEmpty()) "Primero anótala en Personas, en Debo" else "Sale de tu lista de Debo") {
            Fichas { deudas.forEach { d -> Ficha(d.persona, deudaId == d.id, { deudaId = d.id; nombre = "Pagarle a ${d.persona}" }) } }
        }
        if (!esDeuda || deudaId != null) Campo("Nombre") {
            OutlinedTextField(
                nombre, { nombre = it.replace("\n", " ") }, Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        }
        if (!esDeuda) Campo("Cuánto quieres juntar") { CampoMonto(total, { total = it }, Modifier.fillMaxWidth(), grande = true) }
        Campo(if (esDeuda) "Cuánto le pagas por quincena" else "Cuánto apartas por quincena") { CampoMonto(quincena, { quincena = it }, Modifier.fillMaxWidth()) }
        Campo("Desde cuándo", ayuda = if (Metas.quincena(desde) > Metas.quincena(hoy)) "Antes de esa fecha no te pido nada" else null) {
            BotonBorde("El ${corta(desde)} de ${desde.year}", { eligiendo = true }, Modifier.fillMaxWidth())
        }
        if (!esDeuda) Tarjeta(margen = 0.dp) {
            FilaInterruptor("Lo dejo en mi cuenta de siempre", if (enCuenta) "¿Me alcanza? no contará ese dinero" else "Lo paso a un apartado o a otra cuenta", enCuenta, { enCuenta = it })
        }
        if (!nueva) BotonTexto("Quitar meta", onQuitar, peligro = true)
    }
    if (eligiendo) ElegirFecha(desde, onCerrar = { eligiendo = false }) { desde = it; eligiendo = false }
}
