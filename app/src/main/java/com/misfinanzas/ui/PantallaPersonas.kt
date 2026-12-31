package com.misfinanzas.ui

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.misfinanzas.Cobros
import com.misfinanzas.Deudas
import com.misfinanzas.Personas
import com.misfinanzas.Personas.Perfil
import com.misfinanzas.R
import com.misfinanzas.SmsCobros
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import com.misfinanzas.data.Deuda
import com.misfinanzas.data.DeudaMov
import com.misfinanzas.data.Transaccion
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

private val fmtDiaCorto = DateTimeFormatter.ofPattern("d MMM", Locale("es", "MX"))

/** "18 dic", con espacio que no se parte entre renglones. */
internal fun corta(millis: Long) = diaDe(millis).format(fmtDiaCorto).replace(".", "").replace(' ', '\u00A0')

/** Cuál mensualidad es: "3 de 12" en un acuerdo a meses, o el mes ("Noviembre 2026") si es cada mes. */
internal fun etiquetaCobro(c: Cobro, a: Acuerdo?) =
    if (a?.meses != null && a.meses > 1) "${c.numero} de ${a.meses}" else textoMes(YearMonth.parse(c.mes))

/** "$40.00 al mes · día 10", "$1,000.00 al mes · 3 de 12 · día 20", "$500.00 · una vez · día 3". */
internal fun plan(a: Acuerdo, pagados: Int) = when (a.meses) {
    null -> "${dinero(a.monto)} al mes · día ${a.dia}"
    1 -> "${dinero(a.monto)} · una vez · día ${a.dia}"
    else -> "${dinero(a.monto)} al mes · $pagados de ${a.meses} · día ${a.dia}"
}

private fun claveConcepto(texto: String) = texto.trim().lowercase()
private fun diasTarde(c: Cobro) = ChronoUnit.DAYS.between(diaDe(c.vence), LocalDate.now())
private fun haceDias(n: Long) = if (n == 1L) "1 día" else "$n días"

/** Todo lo que se puede hacer en Personas (lo cumple el ViewModel). */
class AccionesPersonas(
    val crearAcuerdo: (Datos) -> Unit = {},
    val editarAcuerdo: (Acuerdo) -> Unit = {},
    val marcar: (Cobro, pagado: Long?, abonoId: Long?) -> Unit = { _, _, _ -> },
    val cambiarMonto: (Cobro, Double) -> Unit = { _, _ -> },
    val terminarAcuerdo: (Acuerdo) -> Unit = {},
    val reactivarAcuerdo: (Acuerdo) -> Unit = {},
    val borrarAcuerdo: (Acuerdo) -> Unit = {},
    val crearDeuda: (persona: String, debesAhora: Double?, tarifa: Double?, preguntar: Boolean) -> Unit = { _, _, _, _ -> },
    val editarDeuda: (Deuda) -> Unit = {},
    val borrarDeuda: (Deuda) -> Unit = {},
    val anotar: (DeudaMov) -> Unit = {},
    val editarMov: (DeudaMov) -> Unit = {},
    val borrarMov: (DeudaMov) -> Unit = {},
    val renombrar: (Perfil, String) -> Unit = { _, _ -> },
)

/** Lo que está abierto encima de la pantalla: un formulario, un diálogo o el menú de agregar. */
private sealed interface Encima {
    data class Agregar(val persona: String?) : Encima
    data class MeDebe(val persona: String? = null, val tipo: TipoCobro = TipoCobro.UNA_VEZ, val plantilla: Acuerdo? = null) : Encima
    data class EditarAcuerdo(val a: Acuerdo) : Encima
    data class EditarTodos(val lista: List<Acuerdo>) : Encima
    data class VerAcuerdo(val id: Long) : Encima
    data class LeDebo(val persona: String? = null, val d: Deuda? = null) : Encima
    data class Anotar(val d: Deuda, val abono: Boolean) : Encima
    data class Renglon(val m: DeudaMov) : Encima
    data class Renombrar(val p: Perfil) : Encima
    data class Sms(val p: Perfil) : Encima
}

/**
 * Personas: lo que te deben y lo que debes, por persona. Arriba lo que falta confirmar y los cobros que
 * comparten varios; al tocar a alguien, su perfil, donde se resuelve todo sin saltar de pantalla.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaPersonas(
    perfiles: List<Perfil>,
    /** Transferencias recibidas y enviadas hace poco: posibles pagos y abonos. */
    ingresos: List<Transaccion>,
    salidas: List<Transaccion>,
    conocidas: List<String>,
    acciones: AccionesPersonas,
    abierta: String?,
    onAbrir: (clave: String?) -> Unit,
    onAbrirGrupo: (grupoId: Long) -> Unit,
    onNuevoSplit: () -> Unit,
    /** Pestañas Personas / Splits, bajo el título mientras no hay nada abierto. */
    pestanas: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val ahora = System.currentTimeMillis()
    val acuerdos = perfiles.flatMap { it.acuerdos }
    val cobros = perfiles.flatMap { it.cobros }
    val movs = perfiles.flatMap { it.movs }
    val deudas = perfiles.flatMap { it.deudas }.filter { it.activa }
    val porId = acuerdos.associateBy { it.id }
    val conceptos = acuerdos.groupBy { claveConcepto(it.concepto) }

    val perfil = perfiles.firstOrNull { it.clave == abierta }
    var conceptoAbierto by rememberSaveable { mutableStateOf<String?>(null) }
    val concepto = conceptoAbierto?.takeIf { it in conceptos }
    var encima by remember { mutableStateOf<Encima?>(null) }
    var cobroAbierto by remember { mutableStateOf<Cobro?>(null) }

    var noSonPago by remember { mutableStateOf(Cobros.descartados(ctx)) }
    var noSonAbono by remember { mutableStateOf(Deudas.descartadas(ctx)) }
    val depositos = Cobros.depositos(cobros.filter { it.pagado == null }, ingresos, noSonPago + cobros.mapNotNull { it.abonoId }, { porId[it.acuerdoId]?.persona }) { porId[it.acuerdoId]?.concepto }
    val ligadas = noSonAbono + movs.mapNotNull { it.transaccionId }
    val abonosDe = { d: Deuda, suyos: List<DeudaMov> -> Deudas.posiblesAbonos(d, Deudas.saldo(suyos.filter { it.deudaId == d.id }), salidas, ligadas) }

    val tarjetaDeposito: @Composable (Cobros.Deposito) -> Unit = { d ->
        TarjetaDeposito(d, porId, onConfirmar = { l -> l.forEach { acciones.marcar(it, d.t.fecha, d.t.id) } }, onNo = {
            Cobros.descartar(ctx, d.t.id); noSonPago = Cobros.descartados(ctx)
        })
    }
    val tarjetaAbono: @Composable (Deuda, Transaccion) -> Unit = { d, t ->
        val anotado = Deudas.yaAnotado(d, t, movs)
        TarjetaPosibleAbono(d, t, anotado, onEsEse = { anotado?.let { acciones.editarMov(it.copy(transaccionId = t.id)) } }, onSi = {
            acciones.anotar(DeudaMov(deudaId = d.id, fecha = t.fecha, monto = t.monto, tipo = Deudas.ABONO, nota = "Transferencia", transaccionId = t.id))
        }, onNo = { Deudas.descartar(ctx, t.id); noSonAbono = Deudas.descartadas(ctx) })
    }

    BackHandler(enabled = perfil != null && concepto == null) { onAbrir(null) }
    BackHandler(enabled = concepto != null) { conceptoAbierto = null }
    // Cada vista (la lista, cada perfil, cada cobro) empieza desde arriba; la lista recuerda dónde ibas.
    val listaPrincipal = remember { LazyListState() }
    val estado = if (perfil == null && concepto == null) listaPrincipal else remember(perfil?.clave, concepto) { LazyListState() }

    Scaffold(
        topBar = {
            when {
                concepto != null -> BarraVolver(conceptos.getValue(concepto).first().concepto, { conceptoAbierto = null }) {
                    // Los terminados no se tocan: editarlos no debe volver a cobrarles.
                    val activos = conceptos.getValue(concepto).filter { it.activo }
                    if (activos.isNotEmpty()) BotonTexto("Editar a todos", { encima = Encima.EditarTodos(activos) })
                }
                perfil != null -> BarraVolver(perfil.nombre, { onAbrir(null) }) { BotonTexto("Cambiar nombre", { encima = Encima.Renombrar(perfil) }) }
                else -> Column {
                    TopAppBar(title = { Text("Personas") })
                    pestanas()
                }
            }
        },
        floatingActionButton = {
            if (perfil == null && concepto == null && perfiles.isNotEmpty()) BotonAgregar { encima = Encima.Agregar(null) }
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            state = estado,
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, if (perfil == null && concepto == null) 96.dp else 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                concepto != null -> cobroCompartido(
                    conceptos.getValue(concepto), cobros, ahora,
                    depositos.filter { d -> d.candidatos.any { c -> porId[c.acuerdoId]?.let { claveConcepto(it.concepto) } == concepto } },
                    tarjetaDeposito, acciones,
                    onVer = { encima = Encima.VerAcuerdo(it.id) },
                    onCobro = { cobroAbierto = it },
                    onAgregar = { encima = Encima.MeDebe(plantilla = conceptos.getValue(concepto).first()) },
                )
                perfil != null -> perfilDe(
                    perfil, ahora,
                    depositos = depositos.filter { d -> d.candidatos.any { c -> perfil.acuerdos.any { it.id == c.acuerdoId } } },
                    abonos = perfil.deudas.filter { it.activa }.flatMap { d -> 
                        // Las que traen el nombre de otra persona a la que le debes son de ella, no de esta.
                        abonosDe(d, perfil.movs).filter { t -> deudas.none { it.persona != d.persona && Deudas.mencionaA(it.persona, t) } || Deudas.mencionaA(d.persona, t) }.take(3).map { d to it }
                    }.distinctBy { it.second.id },
                    tarjetaDeposito, tarjetaAbono, acciones,
                    compartido = { a -> conceptos[claveConcepto(a.concepto)].orEmpty().count { it.activo } > 1 },
                    onEncima = { encima = it },
                    onCobro = { cobroAbierto = it },
                    onConcepto = { conceptoAbierto = claveConcepto(it.concepto) },
                    onAbrirGrupo = onAbrirGrupo,
                )
                perfiles.isEmpty() -> item { Vacia({ encima = Encima.MeDebe() }, { encima = Encima.LeDebo() }) }
                else -> lista(
                    perfiles, conceptos, porId, ahora, depositos,
                    abonos = perfiles.flatMap { p -> p.deudas.filter { it.activa }.flatMap { d -> abonosDe(d, p.movs).filter { Deudas.mencionaA(d.persona, it) }.map { d to it } } },
                    tarjetaDeposito, tarjetaAbono, acciones,
                    onAbrir = { onAbrir(it.clave) }, onConcepto = { conceptoAbierto = it },
                )
            }
        }
    }

    val cerrar = { encima = null }
    when (val e = encima) {
        null -> Unit
        is Encima.Agregar -> MenuAgregar(e.persona, onElegir = { encima = it }, onNuevoSplit = { encima = null; onNuevoSplit() }, onCerrar = cerrar)
        is Encima.MeDebe -> FormularioMeDebe(
            null, plantilla = e.plantilla, conocidas = conocidas, persona = e.persona, tipoInicial = e.tipo,
            onGuardar = { acciones.crearAcuerdo(it); cerrar() }, onCerrar = cerrar,
        )
        is Encima.EditarAcuerdo -> FormularioMeDebe(e.a, conocidas = conocidas, onGuardar = { d ->
            acciones.editarAcuerdo(e.a.copy(persona = d.personas.first(), concepto = d.concepto, monto = d.monto, dia = d.dia, meses = d.meses))
            cerrar()
        }, onCerrar = cerrar)
        is Encima.EditarTodos -> FormularioMeDebe(e.lista.first(), grupo = e.lista, onGuardar = { d ->
            e.lista.forEach { acciones.editarAcuerdo(it.con(d, e.lista.first())) }
            conceptoAbierto = claveConcepto(d.concepto)
            cerrar()
        }, onCerrar = cerrar)
        is Encima.VerAcuerdo -> porId[e.id]?.let { a ->
            DetalleAcuerdo(
                a, cobros.filter { it.acuerdoId == a.id }, onCobro = { cobroAbierto = it }, onEditar = { encima = Encima.EditarAcuerdo(a) },
                onTerminar = { acciones.terminarAcuerdo(a); cerrar() }, onReactivar = { acciones.reactivarAcuerdo(a); cerrar() }, onBorrar = { acciones.borrarAcuerdo(a); cerrar() }, onCerrar = cerrar,
            )
        }
        is Encima.LeDebo -> FormularioLeDebo(
            e.d, conocidas, persona = e.persona,
            onGuardar = { persona, debes, tarifa, preguntar ->
                if (e.d == null) acciones.crearDeuda(persona, debes, tarifa, preguntar)
                else acciones.editarDeuda(e.d.copy(persona = persona, tarifa = tarifa, preguntarSabado = tarifa != null && preguntar))
                cerrar()
            },
            onCerrar = cerrar,
            onTerminar = { e.d?.let { acciones.editarDeuda(it.copy(activa = !it.activa)) }; cerrar() },
            onBorrar = { e.d?.let(acciones.borrarDeuda); cerrar() },
        )
        is Encima.Anotar -> FormularioAnotar(
            e.d, Deudas.saldo(movs.filter { it.deudaId == e.d.id }), e.abono, onGuardar = { acciones.anotar(it); cerrar() }, onCerrar = cerrar,
        )
        is Encima.Renglon -> DialogoRenglon(e.m, acciones.editarMov, acciones.borrarMov, cerrar)
        is Encima.Sms -> FormularioSms(e.p, onCerrar = cerrar)
        is Encima.Renombrar -> DialogoNombre(e.p, perfiles, onGuardar = { nuevo ->
            acciones.renombrar(e.p, nuevo)
            onAbrir(Personas.clave(nuevo))
            cerrar()
        }, onCerrar = cerrar)
    }
    cobroAbierto?.let { c -> DialogoCobro(c, porId[c.acuerdoId], acciones.marcar, acciones.cambiarMonto) { cobroAbierto = null } }
}

@Composable
fun BotonAgregar(texto: String = "Agregar", onClick: () -> Unit) = ExtendedFloatingActionButton(
    onClick, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
) {
    Icon(Icons.Default.Add, null)
    Spacer(Modifier.width(8.dp))
    Text(texto)
}

// ---------- Lista ----------

private fun LazyListScope.lista(
    perfiles: List<Perfil>,
    conceptos: Map<String, List<Acuerdo>>,
    porId: Map<Long, Acuerdo>,
    ahora: Long,
    depositos: List<Cobros.Deposito>,
    abonos: List<Pair<Deuda, Transaccion>>,
    tarjetaDeposito: @Composable (Cobros.Deposito) -> Unit,
    tarjetaAbono: @Composable (Deuda, Transaccion) -> Unit,
    acciones: AccionesPersonas,
    onAbrir: (Perfil) -> Unit,
    onConcepto: (String) -> Unit,
) {
    val compartidos = conceptos.filterValues { l -> l.count { it.activo } > 1 }
    val conDeposito = depositos.flatMap { it.candidatos }.map { it.id }.toSet()
    // Los atrasados de un cobro compartido se ven en su propia tarjeta, no uno por uno aquí.
    val atrasados = perfiles.flatMap { it.cobros }.filter { c ->
        Cobros.atrasado(c, ahora) && c.id !in conDeposito && porId[c.acuerdoId]?.let { claveConcepto(it.concepto) } !in compartidos
    }.sortedBy { it.vence }

    item(key = "totales") {
        Tarjeta {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cifra("Te deben", perfiles.sumOf { it.teDebe(ahora) }, Ingreso, Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Cifra("Debes", perfiles.sumOf { it.leDebes() }, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            }
        }
    }
    val pendientes = depositos.size + abonos.size + atrasados.size
    if (pendientes > 0) {
        item(key = "por-confirmar") { Seccion("Por confirmar", alFinal = if (pendientes == 1) "1 pendiente" else "$pendientes pendientes") }
        items(depositos, key = { "dep${it.t.id}" }) { tarjetaDeposito(it) }
        items(abonos, key = { "abo${it.first.id}-${it.second.id}" }) { (d, t) -> tarjetaAbono(d, t) }
        items(atrasados, key = { "atr${it.id}" }) { c -> TarjetaAtrasado(c, porId[c.acuerdoId]) { acciones.marcar(c, System.currentTimeMillis(), null) } }
    }
    if (compartidos.isNotEmpty()) {
        item(key = "compartidos") { Seccion("Cobros compartidos") }
        item(key = "compartidos-lista") { Tarjeta(margen = 0.dp) {
            compartidos.entries.sortedBy { it.key }.forEachIndexed { i, (clave, l) ->
                val activos = l.filter { it.activo }
                val deben = perfiles.flatMap { it.debidos(ahora) }.filter { c -> l.any { it.id == c.acuerdoId } }
                val faltan = activos.filter { a -> deben.any { it.acuerdoId == a.id } }.map { it.persona }
                val tarde = deben.count { Cobros.atrasado(it, ahora) }
                if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
                Column(Modifier.fillMaxWidth().clickable { onConcepto(clave) }.padding(16.dp, 12.dp)) {
                    Encabezado(
                        l.first().concepto, "${activos.size} personas · " + if (faltan.isEmpty()) "Al corriente" else "Falta ${faltan.joinToString(", ")}",
                        if (deben.isEmpty()) "—" else dinero(deben.sumOf { it.monto }), if (deben.isEmpty()) null else "por cobrar",
                        colorMonto = if (deben.isEmpty()) Color.Unspecified else Ingreso, antes = { CirculoIcono(R.drawable.ic_people, 40.dp) },
                    )
                    if (tarde > 0) Row(Modifier.padding(start = 52.dp, top = 4.dp)) { Etiqueta(if (tarde == 1) "1 atrasado" else "$tarde atrasados", alerta = true) }
                }
            }
        } }
    }
    val activas = perfiles.filter { it.activa }
        .sortedWith(compareByDescending<Perfil> { abs(it.neto(ahora)) > 0.005 }.thenBy { it.nombre.lowercase() })
    if (activas.isNotEmpty()) item(key = "personas") { Seccion("Personas") }
    if (activas.isNotEmpty()) item(key = "personas-lista") { Tarjeta(margen = 0.dp) {
        activas.forEachIndexed { i, p ->
            if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
            FilaPersona(p, ahora) { onAbrir(p) }
        }
    } }
    val anteriores = perfiles.filter { !it.activa }.sortedBy { it.nombre.lowercase() }
    if (anteriores.isNotEmpty()) item(key = "anteriores") { Seccion("Ya sin pendientes") }
    items(anteriores, key = { "a${it.clave}" }) { p ->
        Row(Modifier.fillMaxWidth().clickable { onAbrir(p) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Inicial(p.nombre, 36.dp)
            Spacer(Modifier.width(12.dp))
            Text(p.nombre, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Detalle(if (p.pagado() > 0.005) "Te pagó ${dinero(p.pagado())}" else "A mano")
        }
    }
}

@Composable
private fun Cifra(etiqueta: String, monto: Double, color: Color, modifier: Modifier = Modifier, chica: Boolean = false) {
    Column(modifier, Arrangement.spacedBy(4.dp)) {
        Rotulo(etiqueta)
        val texto = dinero(monto)
        // Con seis cifras ("$123,456.00") baja un tamaño para no cortarse.
        Text(
            texto, maxLines = 1, color = if (monto > 0.005) color else MaterialTheme.colorScheme.onSurface,
            style = when { chica -> MaterialTheme.typography.titleLarge; texto.length > 10 -> MaterialTheme.typography.headlineSmall; else -> MaterialTheme.typography.headlineMedium },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilaPersona(p: Perfil, ahora: Long, onClick: () -> Unit) {
    val neto = p.neto(ahora)
    val teDebe = p.teDebe(ahora)
    val leDebes = p.leDebes()
    val tarde = p.cobros.filter { Cobros.atrasado(it, ahora) }.minByOrNull { it.vence }
    // Qué tiene con esta persona: "Spotify", "Compu 3 de 12", "Libreta"
    val que = p.acuerdos.filter { it.activo }.map { a ->
        a.concepto.trim() + if (a.meses != null && a.meses > 1) " ${p.cobros.count { it.acuerdoId == a.id && it.pagado != null }} de ${a.meses}" else ""
    }.distinct() + p.deudas.filter { it.activa }.map { if (it.tarifa != null) "Sesiones" else "Libreta" } + p.grupos.filter { it.activo }.map { it.nombre }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Inicial(p.nombre, 40.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(p.nombre, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (teDebe > 0.005 && leDebes > 0.005) Detalle("Te debe ${dinero(teDebe)} · Le debes ${dinero(leDebes)}")
            if (que.isNotEmpty() || tarde != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (tarde != null) Etiqueta("Atrasado ${haceDias(diasTarde(tarde))}", alerta = true)
                que.take(3).forEach { Etiqueta(it) }
                if (que.size > 3) Etiqueta("+${que.size - 3}")
            }
        }
        if (abs(neto) <= 0.005) Detalle(if (teDebe > 0.005) "A mano" else "Al corriente")
        else Column(horizontalAlignment = Alignment.End) {
            Text(
                dinero(abs(neto)), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                color = if (tarde != null && neto > 0) MaterialTheme.colorScheme.error else if (neto > 0) Ingreso else Color.Unspecified,
            )
            Detalle(if (neto > 0) "te debe" else "le debes")
        }
    }
}

@Composable
private fun Vacia(onMeDebe: () -> Unit, onLeDebo: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 72.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        CirculoIcono(R.drawable.ic_people, 64.dp)
        Text("Todavía no hay nadie", style = MaterialTheme.typography.titleLarge)
        Text(
            "Lleva la cuenta de lo que te deben y lo que debes. No cambia tus movimientos ni lo que llevas gastado.",
            Modifier.padding(horizontal = 16.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BotonPrincipal("Me debe dinero", onMeDebe, Modifier.fillMaxWidth().padding(top = 12.dp), alto = 48.dp)
        BotonBorde("Le debo a alguien", onLeDebo, Modifier.fillMaxWidth().heightIn(min = 48.dp))
    }
}

// ---------- Por confirmar ----------

/** Llegó un depósito: de quién es (uno, o varios a la vez) o "No es esto". */
@Composable
private fun TarjetaDeposito(d: Cobros.Deposito, porId: Map<Long, Acuerdo>, onConfirmar: (List<Cobro>) -> Unit, onNo: () -> Unit) {
    var elegidos by remember(d.t.id, d.candidatos.map { it.id }) { mutableStateOf(if (!d.varios && d.candidatos.size == 1) setOf(d.candidatos[0].id) else if (Cobros.cubreVarios(d.t.monto, d.candidatos)) d.candidatos.map { it.id }.toSet() else emptySet()) }
    // Varias cosas de una sola persona, no varias personas de un cobro.
    val deUno = d.varios && d.candidatos.map { Personas.clave(porId[it.acuerdoId]?.persona.orEmpty()) }.distinct().size == 1
    val seleccion = d.candidatos.filter { it.id in elegidos }
    val primero = d.candidatos.first()
    val a = porId[primero.acuerdoId]
    val uno = d.candidatos.size == 1
    Tarjeta(borde = bordeSuave(), espacio = 12.dp) {
        Encabezado("Depósito detectado", "${d.t.tarjeta} · ${d.t.comercio} · ${corta(d.t.fecha)}", "+${dinero(d.t.monto)}", colorMonto = Ingreso)
        Text(
            when {
                uno -> "¿Es el pago de ${a?.persona} por ${a?.concepto} (${etiquetaCobro(primero, a)})?"
                deUno -> "Puede cubrir varias cosas de ${a?.persona}. Marca cuáles te pagó:"
                d.varios -> "Puede cubrir a varios de ${a?.concepto}. Marca quiénes te pagaron:"
                else -> "¿De quién es?"
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!uno) Column {
            d.candidatos.forEach { c ->
                val suyo = porId[c.acuerdoId]
                Row(
                    Modifier.fillMaxWidth().clickable {
                        elegidos = if (!d.varios) setOf(c.id) else if (c.id in elegidos) elegidos - c.id else elegidos + c.id
                    }.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (d.varios) Checkbox(c.id in elegidos, null) else androidx.compose.material3.RadioButton(c.id in elegidos, null)
                    Text(
                        (if (deUno) suyo?.concepto.orEmpty() else suyo?.persona ?: "—") + if (d.varios && !deUno) "" else (if (deUno) "" else " · ${suyo?.concepto}") + (if (suyo?.meses != null && suyo.meses > 1) " ${c.numero} de ${suyo.meses}" else ""),
                        Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(dinero(c.monto), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (d.varios && seleccion.size >= 2 && !Cobros.cubreVarios(d.t.monto, seleccion)) Detalle(
            "Suman ${dinero(seleccion.sumOf { it.monto })}; el depósito fue de ${dinero(d.t.monto)}.", color = MaterialTheme.colorScheme.error,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonPrincipal(
                if (d.varios && seleccion.size >= 2) if (deUno) "Confirmar ${seleccion.size} pagos" else "Confirmar a ${seleccion.size}" else "Confirmar pago", { onConfirmar(seleccion) }, Modifier.weight(1f),
                habilitado = if (d.varios) Cobros.cubreVarios(d.t.monto, seleccion) else seleccion.size == 1,
            )
            BotonBorde("No es esto", onNo)
        }
    }
}

/** Salió una transferencia que pudo ser un abono a lo que debes. */
@Composable
private fun TarjetaPosibleAbono(d: Deuda, t: Transaccion, anotado: DeudaMov?, onEsEse: () -> Unit, onSi: () -> Unit, onNo: () -> Unit) {
    Tarjeta(borde = bordeSuave(), espacio = 12.dp) {
        Encabezado("Transferencia enviada", "${t.tarjeta} · ${t.comercio} · ${corta(t.fecha)}", dinero(t.monto))
        Text(
            if (anotado == null) "¿Fue un abono a ${d.persona}?"
            else "El ${corta(anotado.fecha)} anotaste un abono a ${d.persona} por lo mismo. ¿Es ese?",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (anotado != null) {
            BotonPrincipal("Es el que ya anoté", onEsEse, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonBorde("Es otro abono", onSi, Modifier.weight(1f))
                BotonBorde("No es esto", onNo, Modifier.weight(1f))
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonPrincipal("Sí, fue abono", onSi, Modifier.weight(1f))
            BotonBorde("No es esto", onNo)
        }
    }
}

@Composable
private fun TarjetaAtrasado(c: Cobro, a: Acuerdo?, onPago: () -> Unit) {
    Tarjeta(color = MaterialTheme.colorScheme.errorContainer, espacio = 12.dp) {
        Encabezado(
            "Atrasado · ${a?.persona ?: "—"}", "${a?.concepto.orEmpty()} · Vencía el ${corta(c.vence)} (hace ${haceDias(diasTarde(c))})", dinero(c.monto),
            colorMonto = MaterialTheme.colorScheme.error, colorDetalle = MaterialTheme.colorScheme.onErrorContainer,
        )
        BotonPrincipal("Ya me pagó", onPago, Modifier.fillMaxWidth())
    }
}

// ---------- Perfil ----------

private fun LazyListScope.perfilDe(
    p: Perfil,
    ahora: Long,
    depositos: List<Cobros.Deposito>,
    abonos: List<Pair<Deuda, Transaccion>>,
    tarjetaDeposito: @Composable (Cobros.Deposito) -> Unit,
    tarjetaAbono: @Composable (Deuda, Transaccion) -> Unit,
    acciones: AccionesPersonas,
    compartido: (Acuerdo) -> Boolean,
    onEncima: (Encima) -> Unit,
    onCobro: (Cobro) -> Unit,
    onConcepto: (Acuerdo) -> Unit,
    onAbrirGrupo: (Long) -> Unit,
) {
    val neto = p.neto(ahora)
    val debidos = p.debidos(ahora)
    item(key = "neto") {
        Tarjeta(espacio = 4.dp) {
            Rotulo(when { neto > 0.005 -> "Te debe en neto"; neto < -0.005 -> "Le debes en neto"; else -> "Están a mano" })
            Text(dinero(abs(neto)), style = MaterialTheme.typography.displaySmall, color = if (neto > 0.005) Ingreso else MaterialTheme.colorScheme.onSurface)
            if (p.cobros.any { Cobros.atrasado(it, ahora) }) Detalle("Tiene pagos atrasados", color = MaterialTheme.colorScheme.error)
            p.siguiente(ahora)?.let { c ->
                Detalle("Siguiente pago: ${dinero(c.monto)} de ${p.acuerdos.firstOrNull { it.id == c.acuerdoId }?.concepto.orEmpty()} el ${corta(c.vence)}")
            }
            if (p.acuerdos.isNotEmpty()) Detalle("Te ha pagado ${dinero(p.pagado())} en total")
            Linea(Modifier.padding(vertical = 10.dp))
            Row {
                Cifra("Te debe", p.teDebe(ahora), Ingreso, Modifier.weight(1f), chica = true)
                Cifra("Le debes", p.leDebes(), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f), chica = true)
            }
            BotonPrincipal("Agregar", { onEncima(Encima.Agregar(p.nombre)) }, Modifier.fillMaxWidth().padding(top = 10.dp), alto = 48.dp)
        }
    }
    if (depositos.isNotEmpty() || abonos.isNotEmpty()) {
        item(key = "confirmar") { Seccion("Por confirmar") }
        items(depositos, key = { "dep${it.t.id}" }) { tarjetaDeposito(it) }
        items(abonos, key = { "abo${it.second.id}" }) { (d, t) -> tarjetaAbono(d, t) }
    }

    // Uno terminado con un pago deshecho también tiene algo pendiente.
    val activos = p.acuerdos.filter { a -> a.activo || p.cobros.any { it.acuerdoId == a.id && it.pagado == null } }
    if (activos.isNotEmpty()) item(key = "te-debe") { Seccion("Te debe", alFinal = dinero(debidos.sumOf { it.monto }), colorFinal = Ingreso) }
    items(activos, key = { "ac${it.id}" }) { a ->
        val suyos = p.cobros.filter { it.acuerdoId == a.id }
        val deben = debidos.filter { it.acuerdoId == a.id }
        // Aún no toca, pero puede pagar antes.
        val proximo = suyos.filter { it.pagado == null }.minByOrNull { it.vence }
        val tarde = deben.firstOrNull { Cobros.atrasado(it, ahora) }
        val pagados = suyos.count { it.pagado != null }
        Tarjeta(onClick = { onEncima(Encima.VerAcuerdo(a.id)) }, espacio = 12.dp) {
            Encabezado(
                a.concepto,
                plan(a, pagados) + when {
                    tarde != null -> "\nAtrasado ${haceDias(diasTarde(tarde))}"
                    a.meses == 1 && proximo != null -> "\nPaga el ${corta(proximo.vence)}"
                    deben.isNotEmpty() -> "\nTocaba el ${corta(deben.first().vence)}"
                    a.meses != null && a.meses > pagados -> "\nLe faltan ${dinero((a.meses - pagados) * a.monto)} en total"
                    else -> ""
                },
                if (deben.isNotEmpty()) dinero(deben.sumOf { it.monto }) else "—",
                if (deben.isEmpty()) "al corriente" else if (deben.size > 1) "${deben.size} meses" else null,
                colorMonto = if (tarde != null) MaterialTheme.colorScheme.error else if (deben.isNotEmpty()) Ingreso else Color.Unspecified,
                colorDetalle = if (tarde != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Debe varios meses: cada uno se marca por separado.
            if (deben.size > 1) deben.forEach { c ->
                Row(Modifier.fillMaxWidth().clickable { onCobro(c) }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(etiquetaCobro(c, a), style = MaterialTheme.typography.bodyMedium)
                        Detalle(dinero(c.monto))
                    }
                    BotonTonal("Ya me pagó", { acciones.marcar(c, System.currentTimeMillis(), null) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (deben.size <= 1 && proximo != null) BotonTonal("Ya me pagó", { acciones.marcar(proximo, System.currentTimeMillis(), null) })
                if (compartido(a)) BotonBorde("Ver cobro", { onConcepto(a) }) else BotonBorde("Editar", { onEncima(Encima.EditarAcuerdo(a)) })
            }
        }
    }

    if (porRecordar(p).isNotEmpty() || p.clave in SmsCobros.personas) {
        item(key = "sms") { Seccion("Recordatorio por SMS") }
        item(key = "sms-tarjeta") { TarjetaSms(p) { onEncima(Encima.Sms(p)) } }
    }

    val saldos = p.deudas.associate { d -> d.id to Deudas.saldo(p.movs.filter { it.deudaId == d.id }) }
    if (p.deudas.isNotEmpty()) item(key = "le-debes") { Seccion("Le debes", alFinal = dinero(saldos.values.sumOf { it.coerceAtLeast(0.0) }), colorFinal = MaterialTheme.colorScheme.onSurface) }
    items(p.deudas.sortedByDescending { it.activa }, key = { "de${it.id}" }) { d ->
        val ultimo = p.movs.filter { it.deudaId == d.id && it.tipo == Deudas.ABONO }.maxByOrNull { it.fecha }
        val saldo = saldos.getValue(d.id)
        Tarjeta(espacio = 12.dp) {
            Encabezado(
                if (d.tarifa != null) "Sesiones" else "Libreta",
                listOfNotNull(
                    d.tarifa?.let { "${dinero(it)} por sesión" + if (d.preguntarSabado) " · te pregunto cada sábado" else "" },
                    when { !d.activa -> "Terminada"; ultimo != null -> "Último abono: ${dinero(ultimo.monto)} el ${corta(ultimo.fecha)}"; else -> "Sin abonos todavía" },
                ).joinToString("\n"),
                if (saldo < -0.005) dinero(-saldo) else dinero(saldo.coerceAtLeast(0.0)), if (saldo < -0.005) "a tu favor" else null, renglonesDetalle = 3,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (d.activa) {
                    BotonPrincipal("Abonar", { onEncima(Encima.Anotar(d, abono = true)) })
                    BotonBorde(if (d.tarifa != null) "Fui a sesión" else "Sumar", { onEncima(Encima.Anotar(d, abono = false)) })
                }
                BotonBorde("Editar", { onEncima(Encima.LeDebo(d = d)) })
            }
        }
    }

    if (p.grupos.isNotEmpty()) item(key = "splits") {
        val total = p.grupos.sumOf { it.conmigo }
        Seccion("En splits", alFinal = if (abs(total) > 0.005) dinero(abs(total)) else null, colorFinal = if (total > 0) Ingreso else MaterialTheme.colorScheme.onSurface)
    }
    items(p.grupos.sortedByDescending { it.activo }, key = { "gr${it.grupoId}" }) { g ->
        Tarjeta(onClick = { onAbrirGrupo(g.grupoId) }) {
            Encabezado(
                g.nombre, if (g.activo) "Split activo" else "Terminado",
                if (abs(g.conmigo) > 0.005) dinero(abs(g.conmigo)) else "—",
                when { g.conmigo > 0.005 -> "te debe"; g.conmigo < -0.005 -> "le debes"; else -> "a mano contigo" },
                colorMonto = if (g.conmigo > 0.005) Ingreso else Color.Unspecified,
            )
        }
    }

    val terminados = p.acuerdos - activos.toSet()
    if (terminados.isNotEmpty()) item(key = "terminados") { Seccion("Cobros terminados") }
    items(terminados, key = { "te${it.id}" }) { a ->
        Row(Modifier.fillMaxWidth().clickable { onEncima(Encima.VerAcuerdo(a.id)) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(a.concepto, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Detalle("Te pagó ${dinero(p.cobros.filter { it.acuerdoId == a.id && it.pagado != null && it.abonoId != Cobros.PERDONADO }.sumOf { it.monto })}")
        }
    }

    val historial = p.historial()
    if (historial.isNotEmpty()) item(key = "historial") { Seccion("Historial") }
    itemsIndexed(historial.take(60)) { i, r ->
        if (i > 0) Linea(Modifier.padding(bottom = 12.dp))
        Row(
            Modifier.fillMaxWidth().clickable { r.mov?.let { onEncima(Encima.Renglon(it)) }; r.cobro?.let(onCobro) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(r.texto, style = MaterialTheme.typography.bodyMedium)
                Detalle(textoDia(diaDe(r.fecha)))
            }
            Text(
                (if (r.recibido) "+" else if (r.mov?.tipo == Deudas.ABONO) "−" else "") + dinero(r.monto),
                style = MaterialTheme.typography.bodyMedium, color = if (r.recibido) Ingreso else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

// ---------- Cobro compartido ----------

private fun LazyListScope.cobroCompartido(
    acuerdos: List<Acuerdo>,
    todos: List<Cobro>,
    ahora: Long,
    depositos: List<Cobros.Deposito>,
    tarjetaDeposito: @Composable (Cobros.Deposito) -> Unit,
    acciones: AccionesPersonas,
    onVer: (Acuerdo) -> Unit,
    onCobro: (Cobro) -> Unit,
    onAgregar: () -> Unit,
) {
    val muestra = acuerdos.first()
    val activos = acuerdos.filter { it.activo }.ifEmpty { acuerdos }
    val cobros = todos.filter { c -> acuerdos.any { it.id == c.acuerdoId } }
    val vencidos = cobros.filter { c -> c.pagado == null && (c.vence <= ahora || muestra.meses == 1) }
    item(key = "resumen") {
        Tarjeta(espacio = 4.dp) {
            Rotulo("Por cobrar")
            Text(
                dinero(vencidos.sumOf { it.monto }), style = MaterialTheme.typography.displaySmall,
                color = if (vencidos.isEmpty()) MaterialTheme.colorScheme.onSurface else Ingreso,
            )
            Detalle(
                "${activos.size} ${if (activos.size == 1) "persona" else "personas"} · " +
                    if (activos.size > 1 && activos.all { it.monto == muestra.monto && it.dia == muestra.dia }) "${dinero(muestra.monto)} cada quien · día ${muestra.dia}"
                    else plan(muestra, cobros.count { it.acuerdoId == muestra.id && it.pagado != null }),
            )
        }
    }
    items(depositos, key = { "dep${it.t.id}" }) { tarjetaDeposito(it) }
    item(key = "integrantes") { Seccion("Integrantes (${acuerdos.size})") }
    items(acuerdos.sortedWith(compareByDescending<Acuerdo> { it.activo }.thenBy { it.persona.lowercase() }), key = { "in${it.id}" }) { a ->
        val suyos = cobros.filter { it.acuerdoId == a.id }
        val pendiente = suyos.filter { it.pagado == null }.minByOrNull { it.vence }
        val ultimo = suyos.filter { it.pagado != null }.maxByOrNull { it.mes }
        val tarde = pendiente != null && Cobros.atrasado(pendiente, ahora)
        val meses = suyos.count { it.pagado == null }
        Tarjeta(onClick = { onVer(a) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(a.persona, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        when {
                            !a.activo -> InsigniaNeutra("Terminado")
                            tarde -> InsigniaAlerta(if (meses > 1) "Atrasado · $meses meses" else "Atrasado")
                            pendiente == null && ultimo != null -> InsigniaBien("Pagado")
                        }
                    }
                    when {
                        pendiente != null -> Detalle(
                            "${dinero(pendiente.monto)} · ${if (pendiente.vence <= ahora) "Tocaba" else "Toca"} el ${corta(pendiente.vence)}",
                            color = if (tarde) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ultimo?.abonoId == Cobros.PERDONADO -> Detalle("Ya no te debe ${etiquetaCobro(ultimo, a)}")
                        ultimo != null -> Detalle("${dinero(ultimo.monto)} · Pagó el ${corta(ultimo.pagado!!)}", color = Ingreso)
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (pendiente != null) BotonTonal("Ya me pagó", { acciones.marcar(pendiente, System.currentTimeMillis(), null) })
                else if (ultimo != null) BotonTexto("Deshacer", { acciones.marcar(ultimo, null, null) })
            }
        }
    }
    item(key = "agregar") { BotonBorde("Agregar a alguien", onAgregar, Modifier.fillMaxWidth()) }

    val pagados = cobros.filter { it.pagado != null }.sortedByDescending { it.pagado }
    if (pagados.isNotEmpty()) item(key = "pagos") { Seccion("Pagos recibidos") }
    items(pagados.take(60), key = { "pg${it.id}" }) { c ->
        val a = acuerdos.firstOrNull { it.id == c.acuerdoId }
        Row(Modifier.fillMaxWidth().clickable { onCobro(c) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${a?.persona ?: "—"} · ${etiquetaCobro(c, a)}", style = MaterialTheme.typography.bodyMedium)
                Detalle(if (c.abonoId == Cobros.PERDONADO) "Ya no te lo debe" else "Pagado el ${corta(c.pagado!!)}")
            }
            Text(dinero(c.monto), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---------- Menú y nombre ----------

/** "¿Qué quieres agregar?": desde el perfil de alguien solo pregunta si te debe o le debes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MenuAgregar(persona: String?, onElegir: (Encima) -> Unit, onNuevoSplit: () -> Unit, onCerrar: () -> Unit) {
    ModalBottomSheet(onCerrar, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            Text(if (persona == null) "¿Qué quieres agregar?" else "Agregar con $persona", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleLarge)
            Opcion("Me debe dinero", "Préstamo, cobro único o mensualidades", R.drawable.ic_south_west, verde = true) { onElegir(Encima.MeDebe(persona)) }
            Opcion("Le debo a alguien", "Deuda fija o algo que se suma por sesión", R.drawable.ic_payments) { onElegir(Encima.LeDebo(persona)) }
            if (persona == null) {
                Opcion("Cobro compartido", "Suscripción o pago fijo entre varias personas", R.drawable.ic_people) { onElegir(Encima.MeDebe(tipo = TipoCobro.CADA_MES)) }
                Opcion("Nuevo split", "Viaje, cena o gastos en grupo", R.drawable.ic_receipt_long, onClick = onNuevoSplit)
            }
        }
    }
}

@Composable
private fun Opcion(titulo: String, detalle: String, icono: Int, verde: Boolean = false, onClick: () -> Unit) = Tarjeta(onClick = onClick, margen = 14.dp) {
    Encabezado(titulo, detalle, antes = {
        if (verde) CirculoIcono(icono, 40.dp, IngresoFondo, Ingreso) else CirculoIcono(icono, 40.dp)
    })
}

@Composable
private fun DialogoNombre(p: Perfil, perfiles: List<Perfil>, onGuardar: (String) -> Unit, onCerrar: () -> Unit) {
    var nombre by remember(p.clave) { mutableStateOf(p.nombre) }
    val otra = perfiles.firstOrNull { it.clave != p.clave && it.clave == Personas.clave(nombre) }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Cambiar nombre") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(nombre, { nombre = it }, Modifier.fillMaxWidth(), singleLine = true)
                Detalle(if (otra != null) "Ya existe ${otra.nombre}: se juntarán en una sola persona." else "Cambia en todos sus cobros, deudas y splits.")
            }
        },
        confirmButton = {
            BotonTexto(if (otra != null) "Juntar" else "Guardar", { onGuardar(otra?.nombre ?: nombre.trim()) }, habilitado = nombre.isNotBlank() && nombre.trim() != p.nombre && Personas.clave(nombre) != Personas.clave(com.misfinanzas.Grupos.YO))
        },
        dismissButton = { BotonTexto("Cancelar", onCerrar) },
    )
}
