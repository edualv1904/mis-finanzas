package com.misfinanzas.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.misfinanzas.Montos
import com.misfinanzas.Tickets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misfinanzas.Ajustes
import com.misfinanzas.Grupos
import com.misfinanzas.Grupos.YO
import com.misfinanzas.Personas
import com.misfinanzas.R
import com.misfinanzas.data.Grupo
import com.misfinanzas.data.GrupoGasto
import com.misfinanzas.data.GrupoMiembro
import com.misfinanzas.data.GrupoParte
import com.misfinanzas.data.Transaccion
import kotlin.math.abs

/** Todo lo de los grupos, ya agrupado por grupo. */
class DatosGrupos(
    val grupos: List<Grupo>,
    miembros: List<GrupoMiembro>,
    gastos: List<GrupoGasto>,
    partes: List<GrupoParte>,
) {
    val miembrosDe: Map<Long, List<String>> = miembros.groupBy { it.grupoId }.mapValues { e -> e.value.map { it.persona }.sortedBy { it.lowercase() } }
    val gastosDe: Map<Long, List<GrupoGasto>> = gastos.groupBy { it.grupoId }
    val partesDe: Map<Long, List<GrupoParte>> = partes.groupBy { it.gastoId }
    private val partesTodas = partes

    fun partesDelGrupo(id: Long): List<GrupoParte> {
        val ids = gastosDe[id].orEmpty().map { it.id }.toSet()
        return partesTodas.filter { it.gastoId in ids }
    }

    fun saldos(id: Long) = Grupos.saldos(gastosDe[id].orEmpty(), partesDelGrupo(id))
    fun transferencias(id: Long) = Grupos.simplificar(saldos(id))

    /** Para el perfil de cada persona: en qué grupos está y cómo queda contigo. */
    fun porPersona(): Map<String, List<Personas.EnGrupo>> {
        val r = HashMap<String, MutableList<Personas.EnGrupo>>()
        for (g in grupos) {
            val t = transferencias(g.id)
            for (m in miembrosDe[g.id].orEmpty()) {
                r.getOrPut(m) { ArrayList() } += Personas.EnGrupo(g.id, g.nombre, Grupos.conmigo(m, t), g.activo)
            }
        }
        return r
    }

    /** El gasto de grupo hecho con este movimiento de tu tarjeta, si lo compartiste. */
    fun deTransaccion(id: Long): GrupoGasto? = gastosDe.values.flatten().firstOrNull { it.transaccionId == id }
}

private fun leer(t: String) = t.replace(",", "").replace("$", "").trim().toDoubleOrNull()
private fun quien(p: String) = if (p == YO) "Tú" else p

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaGrupos(
    datos: DatosGrupos,
    conocidas: List<String>,
    abierto: Long?,
    onAbrir: (Long?) -> Unit,
    onCrear: (nombre: String, personas: List<String>) -> Unit,
    onEditar: (Grupo, personas: List<String>) -> Unit,
    onBorrar: (Grupo) -> Unit,
    onGuardarGasto: (GrupoGasto, Map<String, Double>, List<File>?) -> Unit,
    onBorrarGasto: (GrupoGasto) -> Unit,
    /** Depósitos recientes: uno puede ser el pago de alguien del split. */
    ingresos: List<Transaccion>,
    /** Los que ya son el pago de un cobro de "Me deben". */
    yaSonCobro: Set<Long>,
    /** Pestañas de Personas, bajo el título mientras no hay nada abierto. */
    pestanas: @Composable () -> Unit,
    /** Cambia cada vez que se guardan o borran fotos de tickets. */
    versionTickets: Int = 0,
    /** Abrir de una vez el formulario de split nuevo. */
    crear: Boolean = false,
    onCreado: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val grupo = datos.grupos.firstOrNull { it.id == abierto }
    val conFoto = remember(grupo?.id, versionTickets, datos) { grupo?.let { Tickets.cuentas(ctx, it.id) } ?: emptyMap() }
    var nuevo by remember { mutableStateOf(crear) }
    if (crear) androidx.compose.runtime.LaunchedEffect(Unit) { onCreado() }
    var editando by remember { mutableStateOf<Grupo?>(null) }
    var gastoAbierto by remember { mutableStateOf<GrupoGasto?>(null) }
    var gastoNuevo by remember { mutableStateOf(false) }
    var pagando by remember { mutableStateOf<Grupos.Transferencia?>(null) }
    var personaViendo by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = grupo != null) { onAbrir(null) }
    val estadoLista = remember(grupo?.id) { LazyListState() }

    val compartir = { g: Grupo ->
        val texto = com.misfinanzas.ResumenSplit.texto(g, datos, markdown = false).trim()
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto), "Compartir cuentas"))
    }

    Scaffold(
        topBar = {
            if (grupo != null) BarraVolver(grupo.nombre, { onAbrir(null) }) { BotonTexto("Compartir", { compartir(grupo) }) }
            else Column {
                TopAppBar(title = { Text("Personas") })
                pestanas()
            }
        },
        floatingActionButton = {
            if (grupo != null) BotonAgregar("Agregar gasto") { gastoNuevo = true }
            else if (datos.grupos.isNotEmpty()) BotonAgregar("Nuevo split") { nuevo = true }
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            state = estadoLista,
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (grupo == null) {
                // ---------- Lista de splits ----------
                if (datos.grupos.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(top = 72.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                        CirculoIcono(R.drawable.ic_receipt_long, 64.dp)
                        Text("Todavía no hay splits", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Un viaje, la casa, una cena: anota quién pagó qué y la app te dice quién le paga a quién. Las fotos de los tickets se guardan en Drive, en la carpeta de cada split.",
                            Modifier.padding(horizontal = 16.dp), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        BotonPrincipal("Nuevo split", { nuevo = true }, Modifier.fillMaxWidth().padding(top = 12.dp), alto = 48.dp)
                    }
                } else item {
                    Detalle(
                        "De lo que pagas tú con tarjeta, en tu gasto del mes cuenta solo tu parte." +
                            if (Ajustes.saldosOcultos) " En Splits las cantidades siempre se muestran." else "",
                    )
                }
                val activos = datos.grupos.filter { it.activo }
                if (activos.isNotEmpty()) item { Seccion("Activos") }
                items(activos, key = { "g${it.id}" }) { g -> TarjetaGrupo(g, datos) { onAbrir(g.id) } }
                val terminados = datos.grupos.filter { !it.activo }
                if (terminados.isNotEmpty()) item { Seccion("Terminados") }
                items(terminados, key = { "t${it.id}" }) { g ->
                    Row(Modifier.fillMaxWidth().clickable { onAbrir(g.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(g.nombre, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Detalle("Tu gasto ${dineroSplit(Grupos.miGasto(datos.gastosDe[g.id].orEmpty(), datos.partesDelGrupo(g.id)))}")
                    }
                }
            } else {
                // ---------- Detalle de un split ----------
                val g = grupo
                val gastos = datos.gastosDe[g.id].orEmpty()
                val mio = datos.saldos(g.id)[YO] ?: 0.0
                val transf = datos.transferencias(g.id)
                val total = gastos.filter { it.tipo == Grupos.GASTO }.sumOf { it.monto }
                item {
                    Tarjeta(espacio = 4.dp) {
                        Rotulo(when { mio > 0.005 -> "Te deben"; mio < -0.005 -> "Debes"; else -> "Estás a mano" })
                        Text(dineroSplit(abs(mio)), style = MaterialTheme.typography.displaySmall, color = if (mio > 0.005) Ingreso else MaterialTheme.colorScheme.onSurface)
                        Detalle("Gastaron ${dineroSplit(total)} entre todos · tu parte ${dineroSplit(Grupos.miGasto(gastos, datos.partesDelGrupo(g.id)))}")
                        Linea(Modifier.padding(top = 8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Detalle("Con: " + datos.miembrosDe[g.id].orEmpty().joinToString(", ").ifEmpty { "nadie más todavía" }, Modifier.weight(1f))
                            BotonTexto("Editar split", { editando = g })
                        }
                    }
                }
                if (transf.isNotEmpty()) item { Seccion("Para quedar a mano") }
                if (transf.isNotEmpty()) item(key = "transferencias") { Tarjeta(margen = 0.dp) {
                    transf.forEachIndexed { i, t ->
                        if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
                        Row(Modifier.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                                Text(
                                    when { t.a == YO -> "${t.de} te paga"; t.de == YO -> "Le pagas a ${t.a}"; else -> "${t.de} le paga a ${t.a}" },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(dineroSplit(t.monto), style = MaterialTheme.typography.titleMedium, color = if (t.a == YO) Ingreso else MaterialTheme.colorScheme.onSurface)
                            }
                            BotonTonal(if (t.de == YO) "Ya le pagué" else "Ya pagó", { pagando = t })
                        }
                    }
                } }
                val porPersona = cuentas(g, datos)
                if (porPersona.any { it.gasto > 0 || it.pago > 0 }) {
                    item {
                        // Leyenda: siempre, porque son dos series.
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Seccion("Cada quien", Modifier.weight(1f))
                            Muestra(BarraGasto, "Gastó")
                            Muestra(BarraPago, "Pagó")
                        }
                    }
                    item { GraficaCadaQuien(porPersona) { personaViendo = it } }
                }
                item { if (gastos.isNotEmpty()) Seccion("Gastos") else Detalle("Todavía no hay gastos. Agrega el primero con el botón de abajo.") }
                if (gastos.isNotEmpty()) item(key = "gastos") { Tarjeta(margen = 0.dp) {
                    gastos.forEachIndexed { i, x ->
                        val partes = datos.partesDe[x.id].orEmpty()
                        val miParte = partes.firstOrNull { it.persona == YO }?.monto ?: 0.0
                        val pago = x.tipo == Grupos.PAGO
                        if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
                        Row(Modifier.fillMaxWidth().clickable { gastoAbierto = x }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                                Text(
                                    if (pago) textoPago(x.pago, partes.firstOrNull()?.persona ?: "") else x.concepto,
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Detalle(
                                    textoDia(diaDe(x.fecha)) + if (pago) (if (x.transaccionId != null) " · con su depósito" else "") else (if (x.pago == YO) " · pagaste tú" else " · pagó ${x.pago}") +
                                        (if (x.transaccionId != null) " con tarjeta" else "") +
                                        (conFoto[x.id]?.let { n -> " · $n ${if (n == 1) "foto" else "fotos"}" } ?: ""),
                                )
                            }
                            Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
                                Text(
                                    dineroSplit(x.monto), style = if (pago) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                                    color = if (pago) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                )
                                if (!pago) Detalle(if (miParte > 0) "tu parte ${dineroSplit(miParte)}" else "no te toca")
                            }
                        }
                    }
                } }
            }
        }
    }

    if (nuevo) DialogoGrupo(null, emptyList(), conocidas, onGuardar = { n, p -> onCrear(n, p); nuevo = false }, onCerrar = { nuevo = false })

    editando?.let { g ->
        DialogoGrupo(
            g, datos.miembrosDe[g.id].orEmpty(), conocidas,
            onGuardar = { n, p -> onEditar(g.copy(nombre = n), p); editando = null },
            onCerrar = { editando = null },
            onTerminar = { onEditar(g.copy(activo = !g.activo), datos.miembrosDe[g.id].orEmpty()); editando = null },
            onBorrar = { onBorrar(g); editando = null; onAbrir(null) },
            usados = (datos.gastosDe[g.id].orEmpty().map { it.pago } + datos.partesDelGrupo(g.id).map { it.persona }).toSet(),
        )
    }

    val libres = ingresos.filter { it.id !in yaSonCobro && datos.deTransaccion(it.id) == null }
    val g = grupo
    if (g != null && gastoNuevo) DialogoGastoGrupo(
        grupos = listOf(g), datos = datos, inicial = null, transaccion = null,
        onGuardar = { x, p, f -> onGuardarGasto(x, p, f); gastoNuevo = false },
        onCerrar = { gastoNuevo = false },
    )
    gastoAbierto?.let { x ->
        if (x.tipo == Grupos.PAGO) {
            val a = datos.partesDe[x.id].orEmpty().firstOrNull()?.persona ?: ""
            DialogoPago(Grupos.Transferencia(x.pago, a, x.monto), x, libres, onGuardar = { onGuardarGasto(it, mapOf(a to it.monto), null); gastoAbierto = null },
                onBorrar = { onBorrarGasto(x); gastoAbierto = null }, onCerrar = { gastoAbierto = null })
        } else DialogoGastoGrupo(
            grupos = datos.grupos.filter { it.id == x.grupoId }, datos = datos, inicial = x, transaccion = null,
            onGuardar = { y, p, f -> onGuardarGasto(y, p, f); gastoAbierto = null },
            onBorrar = { onBorrarGasto(x); gastoAbierto = null },
            onCerrar = { gastoAbierto = null },
        )
    }
    if (g != null) personaViendo?.let { p -> DialogoPersonaSplit(p, g, datos) { personaViendo = null } }
    if (g != null) pagando?.let { t ->
        DialogoPago(t, null, libres, onGuardar = { x ->
            onGuardarGasto(x.copy(grupoId = g.id), mapOf(t.a to x.monto), null); pagando = null
        }, onCerrar = { pagando = null })
    }
}

@Composable
private fun TarjetaGrupo(g: Grupo, datos: DatosGrupos, onClick: () -> Unit) {
    val mio = datos.saldos(g.id)[YO] ?: 0.0
    val gastos = datos.gastosDe[g.id].orEmpty()
    val n = gastos.count { it.tipo == Grupos.GASTO }
    Tarjeta(onClick = onClick) {
        Encabezado(
            g.nombre,
            datos.miembrosDe[g.id].orEmpty().joinToString(", ").ifEmpty { "Solo tú" } +
                "\n$n ${if (n == 1) "gasto" else "gastos"} · tu parte ${dineroSplit(Grupos.miGasto(gastos, datos.partesDelGrupo(g.id)))}",
            if (abs(mio) > 0.005) dineroSplit(abs(mio)) else "—",
            when { mio > 0.005 -> "te deben"; mio < -0.005 -> "debes"; else -> "a mano" },
            colorMonto = if (mio > 0.005) Ingreso else Color.Unspecified, renglonesDetalle = 3,
        )
    }
}

private fun textoPago(de: String, a: String) = when { a == YO -> "$de te pagó"; de == YO -> "Le pagaste a $a"; else -> "$de le pagó a $a" }

/** Alta o edición de un grupo: nombre y con quién. */
@Composable
private fun DialogoGrupo(
    inicial: Grupo?,
    miembros: List<String>,
    conocidas: List<String>,
    onGuardar: (String, List<String>) -> Unit,
    onCerrar: () -> Unit,
    onTerminar: (() -> Unit)? = null,
    onBorrar: (() -> Unit)? = null,
    /** Quienes ya tienen gastos en el grupo: no se pueden quitar. */
    usados: Set<String> = emptySet(),
) {
    var nombre by remember { mutableStateOf(inicial?.nombre ?: "") }
    var elegidas by remember { mutableStateOf(miembros) }
    var escrito by remember { mutableStateOf("") }
    var borrando by remember { mutableStateOf(false) }
    Formulario(
        if (inicial == null) "Nuevo split" else "Editar split", onCerrar, habilitado = nombre.isNotBlank(),
        onGuardar = { onGuardar(nombre.trim(), conEscrito(elegidas, escrito, conocidas).filter { Personas.clave(it) != Personas.clave(YO) }) },
    ) {
        Campo("Nombre") {
            OutlinedTextField(nombre, { nombre = it }, Modifier.fillMaxWidth(), placeholder = { Text("Viaje, cena, casa…") }, singleLine = true)
        }
        CampoPersonas(
            elegidas, { elegidas = it }, conocidas, varias = true, etiqueta = "Con quién (tú ya estás)",
            fijas = usados, excluir = setOf(YO), onEscribiendo = { escrito = it },
        )
        if (usados.isNotEmpty()) Detalle("Quien ya tiene gastos en el split no se puede quitar.")
        if (inicial != null && onTerminar != null && onBorrar != null) Tarjeta(margen = 0.dp) {
            FilaAccion(
                if (inicial.activo) "Terminar split" else "Volver a abrir",
                if (inicial.activo) "Se guarda en Terminados y sus tickets se suben a Drive" else null, R.drawable.ic_check_circle, onClick = onTerminar,
            )
            Linea(Modifier.padding(horizontal = 16.dp))
            FilaAccion("Borrar split", "Elimina sus gastos y sus fotos, también en Drive", peligro = true, onClick = { borrando = true })
        }
    }
    if (borrando) Confirmar(
        "¿Borrar ${inicial?.nombre}?", "Se eliminan sus gastos y sus fotos (también en Drive). Tus movimientos de tarjeta vuelven a contar completos.",
        "Borrar", { onBorrar?.invoke() },
    ) { borrando = false }
}

/**
 * Un gasto del grupo: qué, cuánto, quién pagó y entre quiénes (igual o por cantidades). Desde un
 * movimiento de tarjeta llega con [transaccion]: pagaste tú, y si hay varios grupos eliges cuál.
 */
@Composable
fun DialogoGastoGrupo(
    grupos: List<Grupo>,
    datos: DatosGrupos,
    inicial: GrupoGasto?,
    transaccion: Transaccion?,
    onGuardar: (GrupoGasto, Map<String, Double>, fotos: List<File>?) -> Unit,
    onCerrar: () -> Unit,
    onBorrar: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    if (grupos.isEmpty()) {
        AlertDialog(
            onDismissRequest = onCerrar,
            title = { Text("Agregar a un split") },
            text = { Text("Primero crea un split en Personas, en la pestaña Splits (por ejemplo, el viaje o la cena).") },
            confirmButton = { BotonTexto("Entendido", onCerrar) },
        )
        return
    }
    var grupoId by remember { mutableStateOf(inicial?.grupoId ?: grupos.first().id) }
    val gente = listOf(YO) + datos.miembrosDe[grupoId].orEmpty()
    val partesIniciales = inicial?.let { x -> datos.partesDe[x.id].orEmpty().associate { it.persona to it.monto } }
    var concepto by remember { mutableStateOf(inicial?.concepto ?: transaccion?.comercio ?: "") }
    var monto by remember { mutableStateOf((inicial?.monto ?: transaccion?.monto)?.let { Montos.paraCampo(it) } ?: "") }
    var pago by remember { mutableStateOf(inicial?.pago ?: YO) }
    val entre = remember(grupoId) { mutableStateListOf<String>().apply { addAll(partesIniciales?.keys?.filter { it in gente }?.takeIf { it.isNotEmpty() } ?: gente) } }
    // Si las partes guardadas no son iguales entre sí, se abre en "por cantidades".
    val eranIguales = partesIniciales.isNullOrEmpty() || partesIniciales.values.let { v -> v.max() - v.min() < 0.015 }
    var porCantidades by remember { mutableStateOf(!eranIguales) }
    val cantidades = remember(grupoId) {
        mutableStateMapOf<String, String>().apply { partesIniciales?.forEach { (p, m) -> put(p, Montos.paraCampo(m)) } }
    }
    val total = leer(monto)?.takeIf { it > 0 }
    val partes: Map<String, Double>? = when {
        total == null || entre.isEmpty() -> null
        !porCantidades -> entre.zip(Grupos.repartirIgual(total, entre.size)).toMap()
        else -> entre.associateWith { leer(cantidades[it] ?: "") ?: 0.0 }.takeIf { Grupos.cuadra(total, it.values) }
    }
    val desdeTarjeta = transaccion != null || inicial?.transaccionId != null
    val fotos = remember { mutableStateListOf<File>().apply { inicial?.let { addAll(Tickets.de(ctx, it.grupoId, it.id)) } } }
    var fotosCambiaron by remember { mutableStateOf(false) }

    var borrando by remember { mutableStateOf(false) }

    Formulario(
        if (inicial != null) "Editar gasto" else "Agregar gasto a split", onCerrar, habilitado = partes != null && concepto.isNotBlank(),
        onGuardar = {
            val base = inicial ?: GrupoGasto(
                grupoId = grupoId, fecha = transaccion?.fecha ?: System.currentTimeMillis(),
                concepto = "", monto = 0.0, pago = YO, tipo = Grupos.GASTO, transaccionId = transaccion?.id,
            )
            onGuardar(
                base.copy(grupoId = grupoId, concepto = concepto.trim(), monto = total!!, pago = if (desdeTarjeta) YO else pago),
                partes!!,
                if (fotosCambiaron) fotos.toList() else null,
            )
        },
    ) {
        if (grupos.size > 1) Campo("Split") { Fichas { grupos.forEach { g -> Ficha(g.nombre, grupoId == g.id, { grupoId = g.id }, conPalomita = true) } } }
        else Detalle("En ${grupos.first().nombre}")
        Campo("Cuánto", ayuda = if (desdeTarjeta) "Lo pagaste con tu tarjeta" else null) {
            CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth(), habilitado = !desdeTarjeta, grande = true, ocultar = false)
        }
        Campo("Qué fue") {
            OutlinedTextField(concepto, { concepto = it }, Modifier.fillMaxWidth(), placeholder = { Text("Gasolina, cena, hospedaje…") }, singleLine = true)
        }
        if (!desdeTarjeta) Campo("Quién pagó") { Fichas { gente.forEach { p -> Ficha(quien(p), pago == p, { pago = p }, conPalomita = true) } } }
        Campo("Reparto") {
            Segmentos(listOf(false to "Igual", true to "Cantidades"), porCantidades, { nuevo ->
                // Al pasar a cantidades, arranca con el reparto igual para solo ajustar.
                if (nuevo && !porCantidades && total != null && entre.isNotEmpty())
                    entre.zip(Grupos.repartirIgual(total, entre.size)).forEach { (p, m) -> cantidades[p] = Montos.paraCampo(m) }
                porCantidades = nuevo
            })
            if (porCantidades && total != null && partes == null && entre.isNotEmpty()) {
                val falta = total - entre.sumOf { leer(cantidades[it] ?: "") ?: 0.0 }
                Tarjeta(color = MaterialTheme.colorScheme.errorContainer, margen = 12.dp) {
                    Text(
                        if (falta > 0) "Faltan ${dineroSplit(falta)} por repartir" else "Te pasaste por ${dineroSplit(-falta)}",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Tarjeta(margen = 8.dp) {
                gente.forEach { p ->
                    val dentro = p in entre
                    val cambiar = { if (dentro) entre.remove(p) else entre.add(p); Unit }
                    Row(
                        Modifier.fillMaxWidth().clickable(onClick = cambiar).heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(dentro, null)
                        Text(quien(p), Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        if (dentro) {
                            if (porCantidades) CampoMonto(cantidades[p] ?: "", { cantidades[p] = it }, Modifier.width(148.dp).padding(vertical = 4.dp), ocultar = false)
                            else partes?.get(p)?.let { Text(dineroSplit(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
            partes?.let {
                Row(Modifier.padding(horizontal = 4.dp)) {
                    Text("Te toca", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(dineroSplit(it[YO] ?: 0.0), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        SeccionTickets(fotos) { fotosCambiaron = true }
        if (onBorrar != null) BotonTexto("Borrar este gasto", { borrando = true }, peligro = true)
    }
    if (borrando) Confirmar("¿Borrar este gasto?", "Se quita del split junto con sus fotos.", "Borrar", { onBorrar?.invoke() }) { borrando = false }
}

/**
 * Fotos del ticket de un gasto: miniaturas, "Tomar foto" y "Galería" (máximo [Tickets.MAXIMO]).
 * Las nuevas se comprimen en blanco y negro al momento; se quedan en [fotos] hasta que guardas.
 */
@Composable
private fun SeccionTickets(fotos: MutableList<File>, onCambio: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var paraCamara by remember { mutableStateOf<File?>(null) }
    var viendo by remember { mutableStateOf<File?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    val agregar = { uri: Uri, borrarDespues: File? ->
        trabajando = true
        scope.launch {
            val f = withContext(Dispatchers.IO) { Tickets.comprimir(ctx, uri).also { borrarDespues?.delete() } }
            if (f != null && fotos.size < Tickets.MAXIMO) { fotos += f; onCambio() }
            trabajando = false
        }
    }
    val camara = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = paraCamara
        if (ok && f != null) agregar(Uri.fromFile(f), f) else f?.delete()
        paraCamara = null
    }
    val galeria = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) agregar(uri, null)
    }

    Tarjeta(espacio = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ticket (opcional)", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Detalle("Máximo ${Tickets.MAXIMO} fotos")
        }
        if (fotos.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fotos.forEach { f -> Miniatura(f, 72.dp) { viendo = f } }
        }
        if (fotos.size < Tickets.MAXIMO) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BotonBorde("Tomar foto", {
                val f = Tickets.paraCamara(ctx)
                paraCamara = f
                camara.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".archivos", f))
            }, Modifier.weight(1f), habilitado = !trabajando)
            BotonBorde("Galería", {
                galeria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, Modifier.weight(1f), habilitado = !trabajando)
            if (trabajando) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }

    viendo?.let { f ->
        Dialog(onDismissRequest = { viendo = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth().padding(16.dp), shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(12.dp)) {
                    val imagen by produceState<ImageBitmap?>(null, f) {
                        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }
                    }
                    imagen?.let {
                        Image(it, "Ticket", Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()), contentScale = ContentScale.FillWidth)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        BotonTexto("Quitar foto", { fotos.remove(f); onCambio(); viendo = null }, peligro = true)
                        BotonTexto("Cerrar", { viendo = null })
                    }
                }
            }
        }
    }
}

/** Miniatura cuadrada de una foto de ticket (se lee chiquita para no gastar memoria). */
@Composable
private fun Miniatura(f: File, lado: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val imagen by produceState<ImageBitmap?>(null, f.absolutePath, f.lastModified()) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = 8 })?.asImageBitmap()
        }
    }
    Box(
        Modifier.size(lado).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        imagen?.let { Image(it, "Ticket", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Tonos de la gráfica "Cada quien": validados (contraste ≥ 3:1, distinguibles con daltonismo). */
private val BarraGasto get() = if (Ajustes.modoOscuro) Color(0xFFECEEF1) else Color(0xFF111418)
private val BarraPago get() = if (Ajustes.modoOscuro) Color(0xFF6B7380) else Color(0xFF8A919E)

/** Lo de una persona en un split: su parte de los gastos, lo que pagó y cómo queda. */
private data class Cuenta(val persona: String, val gasto: Double, val pago: Double, val saldo: Double)

private fun cuentas(g: Grupo, datos: DatosGrupos): List<Cuenta> {
    val gastos = datos.gastosDe[g.id].orEmpty().filter { it.tipo == Grupos.GASTO }
    val ids = gastos.map { it.id }.toSet()
    val partes = datos.partesDelGrupo(g.id).filter { it.gastoId in ids }
    val saldos = datos.saldos(g.id)
    return (listOf(YO) + datos.miembrosDe[g.id].orEmpty()).map { p ->
        Cuenta(p, partes.filter { it.persona == p }.sumOf { it.monto }, gastos.filter { it.pago == p }.sumOf { it.monto }, saldos[p] ?: 0.0)
    }.sortedWith(compareByDescending<Cuenta> { it.gasto }.thenBy { quien(it.persona).lowercase() })
}

/**
 * "Cada quien": por persona, una barra con lo que gastó (su parte) y otra con lo que pagó, en la
 * misma escala, con la cifra en la punta. Tocar a alguien abre su desglose.
 */
@Composable
private fun GraficaCadaQuien(lista: List<Cuenta>, onPersona: (String) -> Unit) {
    val tope = lista.maxOfOrNull { maxOf(it.gasto, it.pago) }?.takeIf { it > 0 } ?: 1.0
    val apagado = MaterialTheme.colorScheme.onSurfaceVariant
    Tarjeta(margen = 8.dp) {
        lista.forEach { c ->
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onPersona(c.persona) }.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(quien(c.persona), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    val tu = c.persona == YO
                    Text(
                        when {
                            c.saldo > 0.005 -> (if (tu) "te deben " else "le deben ") + dineroSplit(c.saldo)
                            c.saldo < -0.005 -> (if (tu) "debes " else "debe ") + dineroSplit(-c.saldo)
                            else -> if (tu) "estás a mano" else "a mano"
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (tu && c.saldo > 0.005) Ingreso else apagado,
                    )
                }
                Barra(c.gasto / tope, BarraGasto, dineroSplit(c.gasto))
                Barra(c.pago / tope, BarraPago, dineroSplit(c.pago))
            }
        }
    }
}

@Composable
private fun Muestra(color: Color, texto: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color))
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        Text(texto, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Barra horizontal delgada desde la izquierda sobre un riel, con la cifra a la derecha. */
@Composable
private fun Barra(fraccion: Double, color: Color, etiqueta: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            if (fraccion > 0.0) Box(
                Modifier.fillMaxWidth(fraccion.toFloat().coerceIn(0.01f, 1f)).fillMaxHeight()
                    .clip(RoundedCornerShape(5.dp)).background(color)
            )
        }
        Text(
            etiqueta, Modifier.width(96.dp), textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Desglose de una persona: cada gasto con lo que le tocó y si lo pagó ella. */
@Composable
private fun DialogoPersonaSplit(persona: String, g: Grupo, datos: DatosGrupos, onCerrar: () -> Unit) {
    val gastos = datos.gastosDe[g.id].orEmpty().sortedBy { it.fecha }
    val c = cuentas(g, datos).firstOrNull { it.persona == persona } ?: return
    val apagado = MaterialTheme.colorScheme.onSurfaceVariant
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(quien(persona)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (persona == YO) "Gastaste ${dineroSplit(c.gasto)} · pagaste ${dineroSplit(c.pago)}" else "Gastó ${dineroSplit(c.gasto)} · pagó ${dineroSplit(c.pago)}", fontWeight = FontWeight.SemiBold)
                gastos.filter { it.tipo == Grupos.GASTO }.forEach { x ->
                    val parte = datos.partesDe[x.id].orEmpty().firstOrNull { it.persona == persona }?.monto ?: 0.0
                    if (parte > 0 || x.pago == persona) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(x.concepto)
                            Text(
                                textoDia(diaDe(x.fecha)) + if (x.pago == persona) " · lo pagó (${dineroSplit(x.monto)})" else "",
                                style = MaterialTheme.typography.bodySmall, color = apagado,
                            )
                        }
                        Text(if (parte > 0) dineroSplit(parte) else "no le toca", color = if (parte > 0) MaterialTheme.colorScheme.onSurface else apagado)
                    }
                }
                gastos.filter { it.tipo == Grupos.PAGO }.forEach { x ->
                    val a = datos.partesDe[x.id].orEmpty().firstOrNull()?.persona
                    if (x.pago == persona || a == persona) Text(
                        "${textoDia(diaDe(x.fecha))} · ${textoPago(x.pago, a ?: "")} ${dineroSplit(x.monto)}",
                        style = MaterialTheme.typography.bodySmall, color = apagado,
                    )
                }
                val tu = persona == YO
                Text(
                    when {
                        c.saldo > 0.005 -> (if (tu) "Te deben " else "Le deben ") + dineroSplit(c.saldo)
                        c.saldo < -0.005 -> (if (tu) "Debes " else "Debe ") + dineroSplit(-c.saldo)
                        else -> if (tu) "Estás a mano" else "Está a mano"
                    },
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        confirmButton = { BotonTexto("Cerrar", onCerrar) },
    )
}

/** "Ana te pagó $400": registra (o corrige) un pago entre dos del grupo. */
@Composable
private fun DialogoPago(
    t: Grupos.Transferencia,
    inicial: GrupoGasto?,
    ingresos: List<Transaccion>,
    onGuardar: (GrupoGasto) -> Unit,
    onCerrar: () -> Unit,
    onBorrar: (() -> Unit)? = null,
) {
    var monto by remember { mutableStateOf(Montos.paraCampo(t.monto)) }
    val n = leer(monto)?.takeIf { it > 0 }
    val fecha = inicial?.fecha ?: remember { System.currentTimeMillis() }
    val candidatos = if (t.a == YO && n != null) Grupos.depositosDe(n, fecha, ingresos) else emptyList()
    val ligado = inicial?.transaccionId
    // null = no lo has tocado: en un pago nuevo se propone el único que coincide.
    var tocado by remember { mutableStateOf(false) }
    var elegido by remember { mutableStateOf(ligado) }
    val deposito = when {
        tocado -> elegido?.takeIf { id -> id == ligado || candidatos.any { it.id == id } }
        inicial != null -> ligado
        else -> candidatos.singleOrNull()?.id
    }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = {
            Text(
                when {
                    t.a == YO -> "${t.de} te pagó"
                    t.de == YO -> "Le pagaste a ${t.a}"
                    else -> "${t.de} le pagó a ${t.a}"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth(), etiqueta = "Cuánto", ocultar = false)
                if (candidatos.isNotEmpty() || ligado != null) Column {
                    Text("¿Es este depósito?", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val opciones = (if (ligado != null) listOf(ligado to "El que ya elegiste") else emptyList()) +
                        candidatos.map { it.id to "${dineroSplit(it.monto)} · ${corta(it.fecha)}" } + (null to "Ninguno")
                    opciones.forEach { (id, texto) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { tocado = true; elegido = id }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            androidx.compose.material3.RadioButton(deposito == id, null)
                            Text(texto, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Text(
                    if (deposito != null) "Ese depósito deja de contar como ingreso: es dinero tuyo que te regresaron."
                    else "Solo queda anotado en el split: la transferencia en sí ya aparece en tus movimientos si llegó al banco.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onBorrar != null) BotonTexto("Borrar este pago", onBorrar, peligro = true)
            }
        },
        confirmButton = {
            BotonTexto("Guardar", habilitado = n != null, onClick = {
                val base = inicial ?: GrupoGasto(grupoId = 0, fecha = fecha, concepto = "Pago", monto = 0.0, pago = t.de, tipo = Grupos.PAGO)
                onGuardar(base.copy(monto = n!!, transaccionId = deposito))
            })
        },
        dismissButton = { BotonTexto("Cancelar", onCerrar) },
    )
}
