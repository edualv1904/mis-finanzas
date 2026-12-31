package com.misfinanzas.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.misfinanzas.Montos
import com.misfinanzas.Cobros
import com.misfinanzas.Deudas
import com.misfinanzas.R
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import com.misfinanzas.data.Deuda
import com.misfinanzas.data.DeudaMov
import java.time.LocalDate
import java.time.YearMonth

// Formularios y diálogos de Personas: lo que te deben (acuerdos y cobros) y lo que debes (libretas).

internal fun leerMonto(t: String) = t.replace(",", "").replace("$", "").trim().toDoubleOrNull()?.takeIf { it > 0 }

/** Lo que capturas al dar de alta un cobro. */
data class Datos(
    val personas: List<String>,
    val concepto: String,
    val monto: Double,
    val dia: Int,
    /** null = cada mes, 1 = una vez, N = N meses. */
    val meses: Int?,
    val actual: Int,
    val esteMesPagado: Boolean,
    /** Mes del primer pago cuando no es este; null = según [dia] y [actual]. */
    val desde: YearMonth? = null,
    /** false = al editar a varios que pagan distinto, cada quien conserva su monto. */
    val cambiaMonto: Boolean = true,
)

/** "Cambiar a todos": a cada quien solo se le cambia lo que moviste; [base] es de quien salió lo que mostraba el formulario. */
internal fun Acuerdo.con(d: Datos, base: Acuerdo) = copy(
    concepto = d.concepto,
    monto = if (d.cambiaMonto) d.monto else monto,
    dia = if (d.dia != base.dia) d.dia else dia,
    meses = if (d.meses != base.meses) d.meses else meses,
)

enum class TipoCobro(val texto: String) { UNA_VEZ("Una vez"), CADA_MES("Cada mes"), MESES("Varios meses") }

/**
 * Alta ([inicial] null; con [plantilla] llega lleno con lo de ese cobro compartido, solo falta quién),
 * edición de una persona ([inicial]) o de todas las de un cobro ([grupo]: cambia concepto, monto, día y tipo).
 */
@Composable
fun FormularioMeDebe(
    inicial: Acuerdo?,
    onGuardar: (Datos) -> Unit,
    onCerrar: () -> Unit,
    plantilla: Acuerdo? = null,
    grupo: List<Acuerdo>? = null,
    conocidas: List<String> = emptyList(),
    persona: String? = null,
    tipoInicial: TipoCobro = TipoCobro.UNA_VEZ,
) {
    val editar = inicial != null
    val base = inicial ?: plantilla
    var elegidas by remember { mutableStateOf(if (grupo == null) listOfNotNull(inicial?.persona ?: persona) else emptyList()) }
    var escrito by remember { mutableStateOf("") }
    var concepto by remember { mutableStateOf(base?.concepto ?: "") }
    val montosDistintos = grupo != null && grupo.distinctBy { it.monto }.size > 1
    var monto by remember { mutableStateOf(base?.monto?.takeIf { !montosDistintos }?.let { Montos.paraCampo(it) } ?: "") }
    var dia by remember { mutableStateOf((base?.dia ?: LocalDate.now().dayOfMonth).toString()) }
    var tipo by remember {
        mutableStateOf(when (base?.meses) { null -> if (base == null) tipoInicial else TipoCobro.CADA_MES; 1 -> TipoCobro.UNA_VEZ; else -> TipoCobro.MESES })
    }
    var total by remember { mutableStateOf(base?.meses?.takeIf { it > 1 }?.toString() ?: "") }
    var actual by remember { mutableStateOf("1") }
    var esteMesPagado by remember { mutableStateOf(false) }

    // Mes del primer pago, solo si lo mueves; de entrada es este (o el siguiente si el día ya pasó y es una vez).
    var elegido by remember { mutableStateOf<YearMonth?>(null) }

    val lista = conEscrito(elegidas, escrito, conocidas, varias = !editar)
    val montoN = leerMonto(monto)
    val diaN = dia.toIntOrNull()?.takeIf { it in 1..31 }
    val totalN = total.toIntOrNull()?.takeIf { it >= 2 }
    val esteMes = YearMonth.now()
    val normal = if (tipo == TipoCobro.UNA_VEZ && diaN != null) Cobros.mesDeUnaVez(LocalDate.now(), diaN) else esteMes
    val primero = elegido?.takeIf { it > normal } ?: normal
    val futuro = primero > esteMes
    val actualN = if (tipo == TipoCobro.MESES && !editar && !futuro) actual.toIntOrNull()?.takeIf { totalN != null && it in 1..totalN } else 1
    val valido = (grupo != null || (lista.isNotEmpty() && (!editar || lista.size == 1))) && concepto.isNotBlank() && (montoN != null || montosDistintos && monto.isBlank()) &&
        diaN != null && (tipo != TipoCobro.MESES || (totalN != null && actualN != null))

    Formulario(
        titulo = when { grupo != null -> "Cambiar a todos"; editar -> "Editar cobro"; plantilla != null -> "Agregar a ${plantilla.concepto}"; else -> "Me debe dinero" },
        onCerrar = onCerrar,
        habilitado = valido,
        onGuardar = {
            val meses = when (tipo) { TipoCobro.UNA_VEZ -> 1; TipoCobro.CADA_MES -> null; TipoCobro.MESES -> totalN }
            onGuardar(Datos(lista, concepto.trim(), montoN ?: 0.0, diaN!!, meses, actualN ?: 1, esteMesPagado && !futuro, primero.takeIf { it > normal }, cambiaMonto = montoN != null))
        },
    ) {
        if (grupo != null) Campo("Se aplica a") { Text(grupo.joinToString(", ") { it.persona }) }
        else CampoPersonas(
            elegidas, { elegidas = it }, conocidas, varias = !editar,
            ayuda = if (!editar && elegidas.isEmpty()) "Una o varias personas" else null,
            onEscribiendo = { escrito = it },
        )
        Campo("De qué") {
            OutlinedTextField(
                concepto, { concepto = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text(if (tipo == TipoCobro.UNA_VEZ) "Préstamo, la cena…" else "Spotify, compra de…") },
            )
        }
        Campo("Tipo") { Segmentos(TipoCobro.entries.map { it to it.texto }, tipo, { tipo = it }) }
        Campo(
            if (tipo == TipoCobro.UNA_VEZ) "Cuánto" else "Cuánto cada mes",
            ayuda = if (montosDistintos) "Cada quien paga distinto. Vacío = no cambiar." else null,
        ) {
            CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth(), grande = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNumero(if (tipo == TipoCobro.UNA_VEZ) "Paga el día" else "Día", dia, Modifier.weight(1f)) { dia = it }
            if (tipo == TipoCobro.MESES) {
                CampoNumero("Total de meses", total, Modifier.weight(1f)) { total = it }
                if (!editar && !futuro) CampoNumero("En qué mes va", actual, Modifier.weight(1f)) { actual = it }
            }
        }
        if (!editar) Campo(if (tipo == TipoCobro.UNA_VEZ) "En qué mes" else "Primer pago") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { elegido = primero.minusMonths(1) }, enabled = primero > normal) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior") }
                Text(textoMes(primero), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { elegido = primero.plusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente") }
            }
        }
        if (tipo == TipoCobro.UNA_VEZ && diaN != null && !editar)
            Detalle("Te recuerdo si no te paga para el $diaN de ${textoMes(primero).substringBefore(" ").lowercase()}.")
        if (tipo == TipoCobro.MESES && !editar && totalN != null && actualN != null && actualN > 1)
            Detalle("Las ${actualN - 1} anteriores se marcan como pagadas.")
        if (!editar && tipo != TipoCobro.UNA_VEZ && !futuro) Tarjeta(margen = 0.dp) {
            FilaInterruptor("Este mes ya me pagó", "Marca este mes como cobrado", esteMesPagado, { esteMesPagado = it })
        }
        if (editar) Detalle("Los meses ya pagados no cambian; lo pendiente toma el monto y día nuevos.")
    }
}

@Composable
internal fun CampoNumero(nombre: String, valor: String, modifier: Modifier = Modifier, error: Boolean = false, onCambio: (String) -> Unit) {
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        Text(nombre, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        OutlinedTextField(
            valor, { onCambio(it.filter(Char::isDigit).take(3)) }, Modifier.fillMaxWidth(), singleLine = true, isError = error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}

/** Alta o edición de a quién le debes. */
@Composable
fun FormularioLeDebo(
    inicial: Deuda?,
    conocidas: List<String>,
    onGuardar: (persona: String, debesAhora: Double?, tarifa: Double?, preguntar: Boolean) -> Unit,
    onCerrar: () -> Unit,
    onTerminar: (() -> Unit)? = null,
    onBorrar: (() -> Unit)? = null,
    persona: String? = null,
) {
    var elegidas by remember { mutableStateOf(listOfNotNull(inicial?.persona ?: persona)) }
    var escrito by remember { mutableStateOf("") }
    val quien = conEscrito(elegidas, escrito, conocidas, varias = false).firstOrNull() ?: ""
    var debes by remember { mutableStateOf("") }
    var porSesion by remember { mutableStateOf(inicial?.tarifa != null) }
    var tarifa by remember { mutableStateOf(inicial?.tarifa?.let { Montos.paraCampo(it) } ?: "") }
    var preguntar by remember { mutableStateOf(inicial?.preguntarSabado ?: true) }
    var borrando by remember { mutableStateOf(false) }
    val tarifaN = leerMonto(tarifa)

    Formulario(
        titulo = if (inicial == null) "Le debo a alguien" else "Editar deuda",
        onCerrar = onCerrar,
        habilitado = quien.isNotBlank() && (!porSesion || tarifaN != null),
        onGuardar = { onGuardar(quien.trim(), leerMonto(debes), if (porSesion) tarifaN else null, preguntar) },
    ) {
        CampoPersonas(elegidas, { elegidas = it }, conocidas, varias = false, etiqueta = "A quién", onEscribiendo = { escrito = it })
        if (inicial == null) Campo("Cuánto le debes hoy", ayuda = "Déjalo vacío si todavía no le debes nada") {
            CampoMonto(debes, { debes = it }, Modifier.fillMaxWidth(), grande = true)
        }
        Tarjeta(margen = 0.dp) {
            FilaInterruptor("Se suma cada vez que voy", "Sesiones, clases…", porSesion, { porSesion = it })
            if (porSesion) {
                Linea(Modifier.padding(horizontal = 16.dp))
                Column(Modifier.padding(16.dp)) {
                    Campo("Cuánto cuesta cada vez", ayuda = if (inicial != null) "Si sube, cámbiala aquí: lo ya anotado no cambia" else null) {
                        CampoMonto(tarifa, { tarifa = it }, Modifier.fillMaxWidth())
                    }
                }
                Linea(Modifier.padding(horizontal = 16.dp))
                FilaInterruptor("Preguntarme cada sábado si fui", null, preguntar, { preguntar = it })
            }
        }
        if (inicial != null && onTerminar != null && onBorrar != null) Tarjeta(margen = 0.dp) {
            FilaAccion(if (inicial.activa) "Ya terminé de pagar" else "Volver a activar", icono = R.drawable.ic_check_circle, onClick = onTerminar)
            Linea(Modifier.padding(horizontal = 16.dp))
            FilaAccion("Borrar", "Elimina también todo su historial", peligro = true, onClick = { borrando = true })
        }
    }
    if (borrando) Confirmar("¿Borrar esta deuda?", "Se elimina también todo su historial.", "Borrar", { onBorrar?.invoke() }) { borrando = false }
}

/** Abono o cargo: monto, día y cómo pagaste. Para una sesión ofrece viernes y sábado de esta semana. */
@Composable
fun FormularioAnotar(
    deuda: Deuda,
    saldo: Double,
    abono: Boolean,
    onGuardar: (DeudaMov) -> Unit,
    onCerrar: () -> Unit,
) {
    val sesion = !abono && deuda.tarifa != null
    val hoy = LocalDate.now()
    val dias = buildList {
        add("Hoy" to hoy)
        add("Ayer" to hoy.minusDays(1))
        if (sesion) listOf(true to "Viernes", false to "Sábado").forEach { (viernes, nombre) ->
            Deudas.diaDeSesion(hoy, viernes).takeIf { it.isBefore(hoy.minusDays(1)) }?.let { add(nombre to it) }
        }
    }
    var monto by remember { mutableStateOf(deuda.tarifa?.takeIf { sesion }?.let { Montos.paraCampo(it) } ?: "") }
    var dia by remember { mutableStateOf(hoy) }
    var como by remember { mutableStateOf<String?>(null) }
    val n = leerMonto(monto)

    Formulario(
        titulo = if (abono) "Abonar" else if (sesion) "Fui a sesión" else "Sumar a la deuda",
        onCerrar = onCerrar,
        habilitado = n != null,
        onGuardar = {
            onGuardar(
                DeudaMov(
                    deudaId = deuda.id, fecha = Deudas.mediodia(dia), monto = n!!,
                    tipo = if (abono) Deudas.ABONO else Deudas.CARGO, nota = como ?: if (sesion) "Sesión" else "",
                )
            )
        },
    ) {
        Tarjeta {
            Encabezado(
                deuda.persona, if (deuda.tarifa != null) "${dinero(deuda.tarifa)} por sesión" else "Libreta",
                dinero(saldo.coerceAtLeast(0.0)), "le debes", antes = { Inicial(deuda.persona, 40.dp) },
            )
        }
        Campo(if (abono) "Cuánto abonaste" else "Cuánto se suma") { CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth(), grande = true) }
        Campo("Qué día") { Fichas { dias.forEach { (t, d) -> Ficha(t, dia == d, { dia = d }) } } }
        if (abono) Campo("Cómo pagaste") {
            Fichas {
                Ficha("Efectivo", como == "Efectivo", { como = if (como == "Efectivo") null else "Efectivo" }, icono = R.drawable.ic_payments)
                Ficha("Transferencia", como == "Transferencia", { como = if (como == "Transferencia") null else "Transferencia" }, icono = R.drawable.ic_account_balance)
            }
        }
        if (n != null) Tarjeta(color = MaterialTheme.colorScheme.surfaceContainerLow, borde = bordeSuave()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (abono) "Te quedará por pagar" else "Le deberás", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(dinero((if (abono) saldo - n else saldo + n).coerceAtLeast(0.0)), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** Un mes pendiente: corregir cuánto falta, marcarlo pagado o perdonarlo. */
@Composable
fun DialogoCobro(
    c: Cobro,
    a: Acuerdo?,
    onMarcar: (Cobro, pagado: Long?, abonoId: Long?) -> Unit,
    onCambiarMonto: (Cobro, Double) -> Unit,
    onCerrar: () -> Unit,
) {
    var monto by remember(c.id) { mutableStateOf(Montos.paraCampo(c.monto)) }
    val m = leerMonto(monto)
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("${a?.persona ?: ""} · ${etiquetaCobro(c, a)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                a?.let { Text(it.concepto) }
                if (c.pagado == null) {
                    CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth(), etiqueta = "Lo que te debe", ayuda = "Si te pagó una parte, deja aquí lo que falta")
                    BotonTonal("Ya me pagó", { onMarcar(c, System.currentTimeMillis(), null); onCerrar() }, Modifier.fillMaxWidth())
                    BotonBorde("Ya no me lo debe", { onMarcar(c, System.currentTimeMillis(), Cobros.PERDONADO); onCerrar() }, Modifier.fillMaxWidth())
                } else {
                    Text(
                        if (c.abonoId == Cobros.PERDONADO) "${dinero(c.monto)}: marcaste que ya no te lo debe."
                        else "Te pagó ${dinero(c.monto)} el ${corta(c.pagado)}${if (c.abonoId != null) " (depósito)" else ""}.",
                    )
                    BotonBorde("Deshacer", { onMarcar(c, null, null); onCerrar() }, Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            if (c.pagado == null) BotonTexto("Guardar monto", { onCambiarMonto(c, m!!); onCerrar() }, habilitado = m != null && m != c.monto)
        },
        dismissButton = { BotonTexto("Cerrar", onCerrar) },
    )
}

/** Todo lo de un acuerdo: sus pagos del más nuevo al más viejo, editarlo, terminarlo o borrarlo. */
@Composable
fun DetalleAcuerdo(
    a: Acuerdo,
    suyos: List<Cobro>,
    onCobro: (Cobro) -> Unit,
    onEditar: () -> Unit,
    onTerminar: () -> Unit,
    onReactivar: () -> Unit,
    onBorrar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val ahora = System.currentTimeMillis()
    var confirmar by remember { mutableStateOf<String?>(null) }
    Formulario("${a.persona} · ${a.concepto}", onCerrar, onGuardar = null, acciones = { BotonTexto("Editar", onEditar) }) {
        Tarjeta(espacio = 4.dp) {
            Rotulo("Te ha pagado")
            Text(
                dinero(suyos.filter { it.pagado != null && it.abonoId != Cobros.PERDONADO }.sumOf { it.monto }),
                style = MaterialTheme.typography.headlineMedium, color = Ingreso,
            )
            Detalle(plan(a, suyos.count { it.pagado != null }) + if (a.activo) "" else " · terminado")
        }
        if (suyos.isNotEmpty()) Column {
            Seccion("Pagos", Modifier.padding(bottom = 4.dp))
            suyos.sortedByDescending { it.mes }.forEach { c ->
                val mal = Cobros.atrasado(c, ahora)
                Row(Modifier.fillMaxWidth().clickable { onCobro(c) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val mes = textoMes(YearMonth.parse(c.mes))
                        Text(if (a.meses != null && a.meses > 1) "${c.numero} de ${a.meses} · $mes" else mes, style = MaterialTheme.typography.bodyMedium)
                        Detalle(
                            when {
                                c.abonoId == Cobros.PERDONADO -> "Ya no te lo debe"
                                c.pagado != null -> "Pagado el ${corta(c.pagado)}" + if (c.abonoId != null) " (depósito)" else ""
                                mal -> "Atrasado"
                                else -> "Pendiente"
                            },
                            color = if (mal) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(dinero(c.monto), style = MaterialTheme.typography.bodyMedium)
                }
                Linea()
            }
        }
        Tarjeta(margen = 0.dp) {
            if (a.activo) {
                FilaAccion("Terminar", "Ya no se cobra; lo pagado se queda en el historial", R.drawable.ic_check_circle, onClick = { confirmar = "terminar" })
                Linea(Modifier.padding(horizontal = 16.dp))
            } else if (!Cobros.cerradoSolo(a, suyos)) {
                FilaAccion(
                    "Volver a activar", if (a.meses == null) "Se cobra desde este mes; los que estuvo parado no" else "Se cobran los meses que faltaban",
                    R.drawable.ic_check_circle, onClick = onReactivar,
                )
                Linea(Modifier.padding(horizontal = 16.dp))
            }
            FilaAccion("Borrar", "Elimina el cobro y todo su historial", peligro = true, onClick = { confirmar = "borrar" })
        }
    }
    when (confirmar) {
        "terminar" -> Confirmar("¿Terminar ${a.concepto} con ${a.persona}?", "No se generan cobros nuevos y se quitan los pendientes.", "Terminar", onTerminar) { confirmar = null }
        "borrar" -> Confirmar("¿Borrar ${a.concepto} con ${a.persona}?", "Se elimina también todo su historial.", "Borrar", onBorrar) { confirmar = null }
    }
}

/** Corregir o borrar un renglón de la libreta de lo que debes. */
@Composable
fun DialogoRenglon(m: DeudaMov, onEditar: (DeudaMov) -> Unit, onBorrar: (DeudaMov) -> Unit, onCerrar: () -> Unit) {
    var monto by remember(m.id) { mutableStateOf(Montos.paraCampo(m.monto)) }
    val n = leerMonto(monto)
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("${m.nota.ifBlank { if (m.tipo == Deudas.ABONO) "Abono" else "Se sumó" }} · ${corta(m.fecha)}") },
        text = { CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth(), etiqueta = if (m.tipo == Deudas.ABONO) "Abonaste" else "Se sumó") },
        confirmButton = { BotonTexto("Guardar", { onEditar(m.copy(monto = n!!)); onCerrar() }, habilitado = n != null && n != m.monto) },
        dismissButton = {
            Row {
                BotonTexto("Borrar", { onBorrar(m); onCerrar() }, peligro = true)
                BotonTexto("Cerrar", onCerrar)
            }
        },
    )
}

/** Pregunta antes de algo que no se puede deshacer. */
@Composable
fun Confirmar(titulo: String, detalle: String, boton: String, onSi: () -> Unit, onCerrar: () -> Unit) = AlertDialog(
    onDismissRequest = onCerrar,
    title = { Text(titulo) },
    text = { Text(detalle) },
    confirmButton = { BotonTexto(boton, { onSi(); onCerrar() }, peligro = true) },
    dismissButton = { BotonTexto("Cancelar", onCerrar) },
)
