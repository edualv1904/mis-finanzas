package com.misfinanzas.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.Presupuesto
import com.misfinanzas.Presupuesto.Avance
import com.misfinanzas.Presupuesto.Grupo
import com.misfinanzas.Presupuesto.Plan
import com.misfinanzas.Presupuesto.Resumen
import com.misfinanzas.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val mx = Locale("es", "MX")
private val fmtCorta = DateTimeFormatter.ofPattern("d MMM", mx)
private fun corta(d: LocalDate) = d.format(fmtCorta).replace(".", "")

/** "3 – 20 mar", "28 dic – 15 ene". */
fun textoPeriodo(p: Presupuesto.Periodo) =
    if (p.desde.month == p.hasta.month && p.desde.year == p.hasta.year) "${p.desde.dayOfMonth} – ${corta(p.hasta)}" else "${corta(p.desde)} – ${corta(p.hasta)}"

private fun textoDias(n: Int) = if (n == 1) "queda 1 día" else "quedan $n días"

/** Cómo vas en el presupuesto; null = no hay ninguno. */
@Composable
fun resumenPresupuesto(vm: FinanzasViewModel): Resumen? {
    val plan = Presupuesto.plan ?: return null
    val hoy by vm.hoy.collectAsStateWithLifecycle()
    val periodo = Presupuesto.periodo(plan, hoy)
    val movs by remember(periodo) { vm.gastosDe(periodo) }.collectAsStateWithLifecycle(null)
    val tarjetas by vm.tarjetasConfig.collectAsStateWithLifecycle()
    val lista = movs ?: return null
    return remember(plan, lista, tarjetas, hoy) { Presupuesto.resumen(plan, lista, tarjetas.map { it.nombre }.toSet(), hoy) }
}

@Composable
fun PantallaPresupuesto(vm: FinanzasViewModel, onVolver: () -> Unit) {
    val ctx = LocalContext.current
    var editando by rememberSaveable { mutableStateOf(false) }
    val r = resumenPresupuesto(vm)
    ContenidoPresupuesto(r, hayPlan = Presupuesto.plan != null, onVolver = onVolver, onEditar = { editando = true })
    if (editando) {
        var antes by remember { mutableStateOf(emptyMap<Grupo, Double>()) }
        LaunchedEffect(Unit) { antes = vm.gastosUltimos30() }
        FormularioPresupuesto(
            Presupuesto.plan, vm.hoy.value, antes,
            onGuardar = { Presupuesto.guardar(ctx, it); editando = false },
            onQuitar = { Presupuesto.guardar(ctx, null); editando = false },
            onCerrar = { editando = false },
        )
    }
}

@Composable
fun ContenidoPresupuesto(r: Resumen?, hayPlan: Boolean, onVolver: () -> Unit, onEditar: () -> Unit) {
    Scaffold(topBar = {
        BarraVolver("Presupuesto", onVolver) {
            if (hayPlan) IconButton(onClick = onEditar) { Icon(Icons.Outlined.Edit, "Editar presupuesto") }
        }
    }) { margen ->
        Column(
            Modifier.padding(margen).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 32.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            if (!hayPlan) SinPresupuesto(onEditar)
            else if (r != null) {
                Text(textoPeriodo(r.periodo), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Tarjeta(margen = 20.dp, espacio = 4.dp) { Principal(r) }
                if (r.terminado) BotonPrincipal("Hacer el siguiente", onEditar, Modifier.fillMaxWidth(), alto = 52.dp)
                Seccion("Por grupo")
                Tarjeta(margen = 0.dp) { Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    r.grupos.entries.filter { (_, a) -> a.limite > 0 || a.gastado > 0 }.forEachIndexed { i, (g, a) ->
                        if (i > 0) Linea()
                        FilaGrupo(g, a)
                    }
                } }
                Detalle("Cuenta solo compras con tarjeta de crédito y tu parte en los splits. No incluye mensualidades ni intereses.", Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun SinPresupuesto(onCrear: () -> Unit) = Tarjeta(margen = 20.dp, espacio = 8.dp) {
    Text("Decide cuánto gastar", style = MaterialTheme.typography.titleLarge)
    Text(
        "Pon un total para tus tarjetas de crédito y repártelo por grupos. Te digo cuánto te queda por día y te aviso antes de que te pases.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    BotonPrincipal("Hacer mi presupuesto", onCrear, Modifier.fillMaxWidth().padding(top = 8.dp), alto = 52.dp)
}

@Composable
private fun Principal(r: Resumen) {
    val t = r.total
    Rotulo(when { t.pasado -> "Te pasaste por"; r.terminado -> "Te sobraron"; else -> "Te quedan" })
    Text(
        dinero(kotlin.math.abs(t.quedan)), style = MaterialTheme.typography.displaySmall,
        color = if (t.pasado) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
    Detalle("Llevas ${dinero(t.gastado)} de ${dinero(t.limite)}")
    BarraAvance(t, Modifier.padding(top = 10.dp), hoy = r.tiempo.takeIf { !r.terminado && !r.porEmpezar })
    Text(textoPorDia(r), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun textoPorDia(r: Resumen) = when {
    r.terminado -> "Terminó el ${corta(r.periodo.hasta)}"
    r.porEmpezar -> "Empieza el ${corta(r.periodo.desde)} · ${dinero(r.porDia)} al día"
    r.total.quedan <= 0.005 -> "Ya no queda para gastar · ${textoDias(r.diasQuedan)}"
    else -> "Puedes gastar ${dinero(r.porDia)} al día · ${textoDias(r.diasQuedan)}"
}

@Composable
private fun FilaGrupo(g: Grupo, a: Avance) {
    val alerta = MaterialTheme.colorScheme.error
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CirculoIcono(g.icono, 40.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(g.nombre, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.limite > 0 && a.nivel >= 80 && !a.pasado) InsigniaAviso("${"%.0f".format(a.fraccion * 100)} %")
            }
            Row {
                Detalle(if (a.limite > 0) "${dinero(a.gastado)} de ${dinero(a.limite)}" else "${dinero(a.gastado)} · sin límite", Modifier.weight(1f))
                if (a.limite > 0) Detalle(
                    if (a.pasado) "te pasaste ${dinero(-a.quedan)}" else "quedan ${dinero(a.quedan)}",
                    color = if (a.pasado) alerta else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (a.limite > 0) BarraAvance(a, Modifier.padding(top = 2.dp))
        }
    }
}

/** Barra de lo gastado; ámbar desde el 80 % y roja si se pasó. [hoy] (0 a 1) marca por dónde va el periodo. */
@Composable
private fun BarraAvance(a: Avance, modifier: Modifier = Modifier, hoy: Float? = null) {
    val color = colorLimite(if (a.limite > 0) a.gastado / a.limite else 0.0, a.pasado)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val ancho = maxWidth
        Column {
            Box(Modifier.fillMaxWidth().height(if (hoy != null) 16.dp else 6.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    Box(Modifier.fillMaxWidth(a.fraccion).fillMaxHeight().clip(CircleShape).background(color))
                }
                if (hoy != null) Box(Modifier.offset(x = (ancho - 2.dp) * hoy).width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.onSurfaceVariant))
            }
            if (hoy != null) Detalle("Hoy", Modifier.offset(x = (ancho * hoy - 11.dp).coerceIn(0.dp, ancho - 24.dp)))
        }
    }
}

/** En Inicio, dentro de la tarjeta del mes: lo que queda y cuánto por día; se toca para ver el detalle. */
@Composable
fun PresupuestoEnInicio(r: Resumen, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).clickable(onClickLabel = "Ver presupuesto", onClick = onClick).padding(vertical = 4.dp),
    Arrangement.spacedBy(2.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Presupuesto", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Detalle(textoPeriodo(r.periodo))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(
        (when { r.total.pasado -> "Te pasaste por "; r.terminado -> "Te sobraron "; else -> "Te quedan " }) + dinero(kotlin.math.abs(r.total.quedan)),
        style = MaterialTheme.typography.titleMedium, color = if (r.total.pasado) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
    BarraAvance(r.total, Modifier.padding(top = 4.dp), hoy = r.tiempo.takeIf { !r.terminado && !r.porEmpezar })
    Detalle(textoPorDia(r), Modifier.padding(top = 2.dp))
    val pasados = r.grupos.filter { it.value.pasado }.keys
    if (pasados.isNotEmpty() && !r.total.pasado) Detalle("Te pasaste en ${pasados.joinToString(", ") { it.nombre.lowercase() }}", color = MaterialTheme.colorScheme.error)
}

// ---------- Formulario ----------

private fun texto(x: Double?) = x?.takeIf { it > 0 }?.let { com.misfinanzas.Montos.conCentavos(it.toBigDecimal().toPlainString()) } ?: ""
private fun valor(t: String): Double? = if (t.isBlank()) 0.0 else t.toDoubleOrNull()

@Composable
fun FormularioPresupuesto(
    actual: Plan?,
    hoy: LocalDate,
    /** Lo gastado en los últimos 30 días por grupo, para saber de dónde partes. */
    antes: Map<Grupo, Double>,
    onGuardar: (Plan) -> Unit,
    onQuitar: () -> Unit,
    onCerrar: () -> Unit,
) {
    // Uno que ya terminó da pie al siguiente: desde el otro día y, de entrada, cada mes.
    val siguiente = actual != null && !actual.repetir && actual.hasta < hoy
    val inicio = when { actual == null -> hoy; siguiente -> actual.hasta.plusDays(1); else -> actual.desde }
    var desde by remember { mutableStateOf(inicio) }
    var hasta by remember { mutableStateOf(if (actual == null || siguiente) inicio.plusMonths(1).minusDays(1) else actual.hasta) }
    var repetir by remember { mutableStateOf(siguiente || actual?.repetir == true) }
    var total by remember { mutableStateOf(texto(actual?.total)) }
    val limites = remember { mutableStateMapOf<Grupo, String>().apply { Grupo.entries.forEach { put(it, texto(actual?.limites?.get(it.id))) } } }
    var eligiendo by remember { mutableStateOf<String?>(null) }

    val montos = Grupo.entries.associateWith { valor(limites[it].orEmpty()) }
    val repartido = montos.values.sumOf { it ?: 0.0 }
    val escrito = valor(total)
    // Sin total, es la suma de los grupos.
    val efectivo = if (escrito == 0.0) repartido else escrito
    val fin = if (repetir) desde.plusMonths(1).minusDays(1) else hasta
    val sobra = (efectivo ?: 0.0) - repartido
    val bien = efectivo != null && efectivo > 0 && montos.values.none { it == null } && sobra > -0.005 && fin >= desde

    Formulario(
        if (siguiente) "Siguiente presupuesto" else if (actual == null) "Nuevo presupuesto" else "Editar presupuesto", onCerrar, habilitado = bien,
        onGuardar = {
            onGuardar(Plan(desde, fin, repetir, efectivo!!, montos.filterValues { it != null && it > 0 }.map { (g, x) -> g.id to x!! }.toMap()))
        },
    ) {
        Campo("Periodo", ayuda = if (fin < desde) "La fecha final va después de la inicial" else null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BotonBorde("Desde ${corta(desde)}", { eligiendo = "desde" }, Modifier.weight(1f))
                BotonBorde("Hasta ${corta(fin)}", { eligiendo = "hasta" }, Modifier.weight(1f), habilitado = !repetir)
            }
            Tarjeta(margen = 0.dp) {
                FilaInterruptor("Repetir cada mes", if (repetir) "Empieza de nuevo el día ${desde.dayOfMonth}" else null, repetir, { repetir = it })
            }
        }
        Campo("Total", ayuda = if (escrito == 0.0) "Déjalo vacío para usar la suma de los grupos" else null) {
            CampoMonto(total, { total = it }, Modifier.fillMaxWidth(), error = escrito == null || sobra < -0.005, grande = true)
        }
        Campo("Límite por grupo") {
            Column {
                Grupo.entries.forEachIndexed { i, g ->
                    if (i > 0) Linea()
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CirculoIcono(g.icono, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(g.nombre, style = MaterialTheme.typography.titleSmall)
                            antes[g]?.let { Detalle("Últimos 30 días ${dinero(it)}") }
                        }
                        CampoMonto(limites[g].orEmpty(), { limites[g] = it }, Modifier.width(132.dp), error = montos[g] == null)
                    }
                }
            }
            Text(
                when {
                    sobra < -0.005 -> "Repartiste ${dinero(-sobra)} de más"
                    sobra > 0.005 && repartido > 0 -> "Repartido ${dinero(repartido)} de ${dinero(efectivo ?: 0.0)}"
                    else -> "Repartido ${dinero(repartido)}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (sobra < -0.005) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (actual != null) BotonTexto("Quitar presupuesto", onQuitar, peligro = true)
    }

    eligiendo?.let { cual ->
        ElegirFecha(if (cual == "desde") desde else hasta, onCerrar = { eligiendo = null }) { d ->
            if (cual == "desde") {
                // Mover el inicio conserva la duración, para no tener que mover también el final.
                hasta = hasta.plusDays(java.time.temporal.ChronoUnit.DAYS.between(desde, d))
                desde = d
            } else hasta = d
            eligiendo = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ElegirFecha(inicial: LocalDate, onCerrar: () -> Unit, onElegir: (LocalDate) -> Unit) {
    // El calendario de Material trabaja en UTC; con la zona del teléfono se recorrería un día.
    val estado = rememberDatePickerState(inicial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onCerrar,
        confirmButton = {
            BotonTexto("Aceptar", { estado.selectedDateMillis?.let { onElegir(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onCerrar() })
        },
        dismissButton = { BotonTexto("Cancelar", onCerrar) },
    ) { DatePicker(estado) }
}
