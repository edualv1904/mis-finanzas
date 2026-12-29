package com.misfinanzas.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.misfinanzas.Alcanza
import com.misfinanzas.Alcanza.Ajuste
import com.misfinanzas.Alcanza.Extra
import com.misfinanzas.Alcanza.Paso
import com.misfinanzas.Alcanza.Resultado
import com.misfinanzas.Alcanza.corta
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.Metas
import com.misfinanzas.Recibos
import com.misfinanzas.Documentos
import com.misfinanzas.Montos
import com.misfinanzas.Presupuesto
import java.time.LocalDate
import kotlin.math.abs

@Composable
fun PantallaAlcanza(vm: FinanzasViewModel, onVolver: () -> Unit) {
    val ctx = LocalContext.current
    val hoy by vm.hoy.collectAsStateWithLifecycle()
    // Se vuelve a calcular con cualquier cosa que lo cambie.
    val recientes by vm.recientes.collectAsStateWithLifecycle()
    val tarjetas by vm.tarjetasConfig.collectAsStateWithLifecycle()
    val acuerdos by vm.acuerdos.collectAsStateWithLifecycle()
    val cobros by vm.cobros.collectAsStateWithLifecycle()
    val nominas by vm.nominas.collectAsStateWithLifecycle()
    val ajuste = Alcanza.ajuste
    val r by produceState<Resultado?>(null, listOf(hoy, recientes, tarjetas, acuerdos, cobros, ajuste, Alcanza.extras, Presupuesto.plan, Metas.metas, Metas.movs, Recibos.recibos)) { value = vm.alcanza(hoy) }
    var editando by rememberSaveable { mutableStateOf(false) }
    var extra by remember { mutableStateOf<Extra?>(null) }

    ContenidoAlcanza(
        r, ajuste, Alcanza.extras, onVolver = onVolver, onEditar = { editando = true },
        onAgregar = { extra = Extra(System.currentTimeMillis(), "", 0.0, hoy.plusDays(1)) }, onExtra = { extra = it },
    )
    if (editando) FormularioCuenta(
        ajuste, r?.saldo, quincenaNormal(nominas), onCerrar = { editando = false },
        onGuardar = { Alcanza.guardar(ctx, it); editando = false },
    )
    extra?.let { x ->
        FormularioExtra(
            x, hoy, nuevo = Alcanza.extras.none { it.id == x.id }, onCerrar = { extra = null },
            onQuitar = { Alcanza.quitarExtra(ctx, x.id); extra = null }, onGuardar = { Alcanza.guardarExtra(ctx, it); extra = null },
        )
    }
}

@Composable
fun ContenidoAlcanza(
    r: Resultado?,
    ajuste: Ajuste,
    extras: List<Extra>,
    onVolver: () -> Unit,
    onEditar: () -> Unit,
    onAgregar: () -> Unit,
    onExtra: (Extra) -> Unit,
    precioInicial: String = "",
) {
    Scaffold(topBar = { BarraVolver("¿Me alcanza?", onVolver) }) { margen ->
        Column(
            Modifier.padding(margen).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 32.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            if (ajuste.saldo == null) SinSaldo(onEditar)
            else if (r != null) {
                Column {
                    Rotulo("Tengo en la cuenta")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(dinero(r.saldo), style = MaterialTheme.typography.displaySmall)
                        IconButton(onClick = onEditar) { Icon(Icons.Outlined.Edit, "Cambiar lo que tengo") }
                    }
                    Detalle(textoActualizado(r, ajuste))
                }
                Tarjeta(margen = 20.dp, espacio = 4.dp) { Principal(r) }
                SiCompro(r, precioInicial)

                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Lo que viene", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    BotonTexto("+ Agregar", onAgregar)
                }
                Column {
                    if (r.pasos.isEmpty()) Detalle("No veo pagos ni depósitos hasta el ${corta(r.hasta)}.")
                    r.pasos.forEachIndexed { i, p ->
                        if (i > 0) Linea()
                        FilaPaso(p, p.evento.extra?.let { x -> { onExtra(x) } })
                    }
                }
                extras.filter { it.fecha > r.hasta }.forEach { x ->
                    Detalle("${x.nombre} es el ${corta(x.fecha)}: todavía no entra en la cuenta.", Modifier.clickable { onExtra(x) })
                }
                if (r.atrasado > 0) Detalle("No sumé ${dinero(r.atrasado)} que te deben de antes, por si no llegan.")
            }
        }
    }
}

private fun textoActualizado(r: Resultado, a: Ajuste): String {
    val dia = diaDe(a.momento)
    val cuando = when (dia) { r.hoy -> "hoy"; r.hoy.minusDays(1) -> "ayer"; else -> "el ${corta(dia)}" }
    return "Lo escribiste $cuando" + when (r.vistos) { 0 -> ""; 1 -> " · más 1 movimiento que vi"; else -> " · más ${r.vistos} movimientos que vi" }
}

@Composable
private fun SinSaldo(onEditar: () -> Unit) = Tarjeta(margen = 20.dp, espacio = 8.dp) {
    Text("Antes de gastar, revisa", style = MaterialTheme.typography.titleLarge)
    Text(
        "Escribe cuánto tienes en la cuenta. Le sumo tus quincenas y lo que te pagan, le resto tus tarjetas y te digo si completas.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    BotonPrincipal("Poner cuánto tengo", onEditar, Modifier.fillMaxWidth().padding(top = 8.dp), alto = 52.dp)
}

@Composable
private fun Principal(r: Resultado) {
    val falla = r.falla
    val (dia, monto) = r.bajo
    Rotulo(if (r.alFinal < -0.005) "Después de pagar todo te faltan" else "Después de pagar todo te quedan")
    Text(
        dinero(abs(r.alFinal)), style = MaterialTheme.typography.displaySmall,
        color = if (r.alFinal < -0.005) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
    Text(
        if (falla != null) "El ${corta(falla.evento.fecha)} te faltarían ${dinero(-falla.queda)} para ${falla.evento.nombre}."
        else "Sí te alcanza hasta el ${corta(r.hasta)}. Tu punto más bajo es de ${dinero(monto)} " + if (dia == r.hoy) "hoy." else "el ${corta(dia)}.",
        style = MaterialTheme.typography.bodyMedium,
        color = if (falla != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun FilaPaso(p: Paso, onClick: (() -> Unit)?) {
    val e = p.evento
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClickLabel = "Editar", onClick = onClick) else Modifier).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Detalle(corta(e.fecha), Modifier.width(52.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(e.nombre, style = MaterialTheme.typography.titleSmall)
            (e.detalle ?: if (e.extra != null) "Lo agregaste tú" else null)?.let { Detalle(it) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                (if (e.monto > 0) "+" else "−") + dinero(abs(e.monto)), style = MaterialTheme.typography.titleSmall,
                color = if (e.monto > 0) Ingreso else MaterialTheme.colorScheme.onSurface,
            )
            val falta = p.queda < -0.005
            Detalle(
                (if (falta) "faltan " else "quedan ") + dinero(abs(p.queda)),
                color = if (falta) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val PLAZOS = listOf(3, 6, 9, 12, 18)

@Composable
private fun SiCompro(r: Resultado, precioInicial: String) {
    var precio by rememberSaveable { mutableStateOf(precioInicial) }
    var aMeses by rememberSaveable { mutableStateOf(false) }
    var plazo by rememberSaveable { mutableStateOf(3) }
    Seccion("Si hago una compra")
    CampoMonto(precio, { precio = it }, Modifier.fillMaxWidth(), etiqueta = "Precio")
    Segmentos(listOf(false to "De contado", true to "A meses"), aMeses, { aMeses = it })
    if (aMeses) Fichas { PLAZOS.forEach { n -> Ficha("$n meses", plazo == n, { plazo = n }) } }
    val monto = precio.toDoubleOrNull()?.takeIf { it > 0 } ?: return
    val con = remember(r, monto, aMeses, plazo) { r.conCompra(monto, if (aMeses) plazo else 1) }
    val falla = con.falla
    val texto = when {
        !r.alcanza -> "Mejor espera: ya sin esta compra no completas."
        falla != null -> "Mejor espera: el ${corta(falla.evento.fecha)} te faltarían ${dinero(-falla.queda)}."
        else -> "Sí completas. En tu punto más bajo te quedarían ${dinero(con.bajo.second)}" + if (con.bajo.first == r.hoy) " hoy." else " el ${corta(con.bajo.first)}."
    }
    val mal = !con.alcanza
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = if (mal) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (mal) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
            Text(texto, style = MaterialTheme.typography.titleSmall)
            if (aMeses) Text(
                "Pagarías ${dinero(monto / plazo)} al mes, $plazo meses, sin contar intereses. Aquí solo reviso hasta el ${corta(r.hasta)}.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ---------- Formularios ----------

private fun texto(x: Double?) = x?.takeIf { it != 0.0 }?.let { Montos.conCentavos(java.math.BigDecimal.valueOf(it).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()) } ?: ""

@Composable
fun FormularioCuenta(actual: Ajuste, saldoHoy: Double?, quincenaNormal: String?, onCerrar: () -> Unit, onGuardar: (Ajuste) -> Unit) {
    val antes = texto((saldoHoy ?: actual.saldo)?.coerceAtLeast(0.0))
    var saldo by rememberSaveable { mutableStateOf(antes) }
    var quincena by rememberSaveable { mutableStateOf(texto(actual.quincena)) }
    var otros by rememberSaveable { mutableStateOf(texto(actual.otrosMes)) }
    val s = saldo.toDoubleOrNull()
    val q = if (quincena.isBlank()) null else quincena.toDoubleOrNull()
    val o = if (otros.isBlank()) 0.0 else otros.toDoubleOrNull()
    Formulario(
        "Mi cuenta", onCerrar, habilitado = s != null && o != null && (quincena.isBlank() || q != null),
        onGuardar = {
            // Si el saldo no se tocó, sigue contando desde cuando lo escribiste.
            val igual = actual.saldo != null && s == antes.toDoubleOrNull()
            onGuardar(Ajuste(if (igual) actual.saldo else s, if (igual) actual.momento else System.currentTimeMillis(), q, o!!))
        },
    ) {
        Campo("Tengo en la cuenta", ayuda = "El saldo que ves en tu banco. Los movimientos que me avise el banco los sumo y resto yo.") {
            CampoMonto(saldo, { saldo = it }, Modifier.fillMaxWidth(), grande = true)
        }
        Campo("Cada quincena me llegan", ayuda = quincenaNormal?.let { "Déjalo vacío para usar $it" }) {
            CampoMonto(quincena, { quincena = it }, Modifier.fillMaxWidth())
        }
        Campo("Otros gastos de la cuenta, al mes", ayuda = "Transferencias, retiros y lo que pagas con débito. No incluyas tus tarjetas de crédito.") {
            CampoMonto(otros, { otros = it }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun FormularioExtra(actual: Extra, hoy: LocalDate, nuevo: Boolean, onCerrar: () -> Unit, onQuitar: () -> Unit, onGuardar: (Extra) -> Unit) {
    var nombre by rememberSaveable { mutableStateOf(actual.nombre) }
    var entra by rememberSaveable { mutableStateOf(actual.monto > 0) }
    var monto by rememberSaveable { mutableStateOf(texto(abs(actual.monto))) }
    var fecha by rememberSaveable { mutableStateOf(actual.fecha) }
    var eligiendo by remember { mutableStateOf(false) }
    val m = monto.toDoubleOrNull()?.takeIf { it > 0 }
    Formulario(
        if (nuevo) "Agregar algo que viene" else "Editar", onCerrar, habilitado = nombre.isNotBlank() && m != null && fecha >= hoy,
        onGuardar = { onGuardar(actual.copy(nombre = nombre.trim(), monto = if (entra) m!! else -m!!, fecha = fecha)) },
    ) {
        Segmentos(listOf(false to "Voy a pagar", true to "Me van a dar"), entra, { entra = it })
        Campo("Qué es") {
            OutlinedTextField(
                nombre, { nombre = it.replace("\n", " ") }, Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        }
        Campo("Cuánto") { CampoMonto(monto, { monto = it }, Modifier.fillMaxWidth(), grande = true) }
        Campo("Cuándo", ayuda = if (fecha < hoy) "Elige de hoy en adelante" else null) { BotonBorde("El ${corta(fecha)}", { eligiendo = true }, Modifier.fillMaxWidth()) }
        if (!nuevo) BotonTexto("Quitar", onQuitar, peligro = true)
    }
    if (eligiendo) ElegirFecha(fecha, onCerrar = { eligiendo = false }) { fecha = it; eligiendo = false }
}

/** Lo que se usa si no escribes la quincena: tus recibos o, si no hay, los últimos depósitos. */
private fun quincenaNormal(nominas: List<Documentos.Nomina>): String? {
    val (primera, segunda) = Documentos.Pago.entries.take(2).map { Recibos.normal(Recibos.recibos, it) ?: Alcanza.quincenaVista(nominas) ?: return null }
    return if (kotlin.math.abs(primera - segunda) < 0.005) "${dinero(primera)}, lo normal de las últimas" else "lo normal: ${dinero(primera)} la primera del mes y ${dinero(segunda)} la segunda"
}
