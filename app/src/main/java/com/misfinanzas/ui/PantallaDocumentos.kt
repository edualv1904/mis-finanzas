package com.misfinanzas.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.misfinanzas.Bitacora
import com.misfinanzas.Documentos
import com.misfinanzas.Documentos.Documento
import com.misfinanzas.Documentos.Nomina
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.Recibos
import com.misfinanzas.Recibos.Recibo
import com.google.android.gms.auth.api.identity.Identity
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val fmt = DateTimeFormatter.ofPattern("d 'de' MMMM", Locale("es", "MX"))

@Composable
fun PantallaDocumentos(vm: FinanzasViewModel, onVolver: () -> Unit) {
    val ctx = LocalContext.current
    val hoy by vm.hoy.collectAsStateWithLifecycle()
    val tarjetas by vm.tarjetasConfig.collectAsStateWithLifecycle()
    val nominas by vm.nominas.collectAsStateWithLifecycle()
    var atras by rememberSaveable { mutableStateOf(0) }
    var editando by rememberSaveable { mutableStateOf(false) }
    val mes = YearMonth.from(hoy).minusMonths(atras.toLong())
    val docs = remember(mes, tarjetas, nominas) { Documentos.delMes(mes, tarjetas.associate { it.nombre to it.diaCorte }, nominas) }
    val porClave = remember(Recibos.recibos, nominas) { Recibos.porClave(Recibos.recibos, nominas) }
    var viendo by rememberSaveable { mutableStateOf<String?>(null) }
    fun listo(token: String?) {
        if (token == null) Recibos.ponerError("Google no dio el permiso") else { Recibos.activar(ctx, true); vm.leerDrive(mes, token) }
    }
    val permiso = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        listo(runCatching { Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(r.data).accessToken }.getOrNull())
    }
    fun conectar() = Recibos.pedirPermiso(ctx) { r, _ ->
        val pregunta = r?.pendingIntent
        if (r != null && r.hasResolution() && pregunta != null) permiso.launch(IntentSenderRequest.Builder(pregunta.intentSender).build()) else listo(r?.accessToken)
    }
    LaunchedEffect(mes) { if (Recibos.activo) vm.leerDrive(mes) }
    ContenidoDocumentos(
        mes, docs, Documentos.hechos, hoy,
        onAnterior = { atras += 1 }.takeIf { atras < 12 }, onSiguiente = { atras -= 1 }.takeIf { atras > 0 },
        onMarcar = { d, hecho -> Documentos.marcar(ctx, d, hecho) }, onVolver = onVolver,
        conEnlace = Documentos.enlace != null,
        onAbrir = {
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Documentos.enlace)))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(ctx, "No encontré un navegador para abrirlo", Toast.LENGTH_LONG).show()
            }
        },
        onCambiarEnlace = { editando = true },
        porClave = porClave, nominas = nominas,
        onVer = { viendo = it.id },
        lectura = { LecturaDeDrive(Recibos.activo, Recibos.trabajando, Recibos.error, Recibos.recibos.size, Bitacora.entradas.filter { it.area == Bitacora.Area.DRIVE }) { if (it) conectar() else Recibos.activar(ctx, false) } },
    )
    Recibos.recibos.firstOrNull { it.id == viendo }?.let { r ->
        DetalleRecibo(r, Recibos.depositoDe(r, nominas), Recibos.valesMios, onVales = { Recibos.ponerValesMios(ctx, it) }, onCerrar = { viendo = null })
    }
    if (editando) DialogoEnlace(Documentos.enlace.orEmpty(), onGuardar = { Documentos.guardarEnlace(ctx, it); editando = false }, onCerrar = { editando = false })
}

@Composable
fun ContenidoDocumentos(
    mes: YearMonth,
    docs: List<Documento>,
    hechos: Set<String>,
    hoy: LocalDate,
    onAnterior: (() -> Unit)?,
    onSiguiente: (() -> Unit)?,
    onMarcar: (Documento, Boolean) -> Unit,
    onVolver: () -> Unit,
    conEnlace: Boolean,
    onAbrir: () -> Unit,
    onCambiarEnlace: () -> Unit,
    porClave: Map<String, Recibo> = emptyMap(),
    nominas: List<Nomina> = emptyList(),
    onVer: (Recibo) -> Unit = {},
    lectura: @Composable () -> Unit = {},
) {
    Scaffold(topBar = { BarraVolver("Estados y recibos", onVolver) }) { margen ->
        Column(
            Modifier.padding(margen).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 4.dp, 16.dp, 32.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onAnterior?.invoke() }, enabled = onAnterior != null) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior") }
                Text(textoMes(mes), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                IconButton(onClick = { onSiguiente?.invoke() }, enabled = onSiguiente != null) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente") }
            }
            val (recibos, estados) = docs.partition { it.nomina }
            val todosHechos = hechos + porClave.keys
            val van = docs.count { it.clave in todosHechos }
            Tarjeta(espacio = 8.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (docs.isNotEmpty() && van == docs.size) "Mes completo" else "$van de ${docs.size} listos", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (docs.isNotEmpty()) Detalle("${van * 100 / docs.size} %")
                }
                BarraFina(if (docs.isEmpty()) 0f else van.toFloat() / docs.size, if (docs.isNotEmpty() && van == docs.size) Ingreso else MaterialTheme.colorScheme.onSurface)
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotonPrincipal("Abrir portal de nómina", if (conEnlace) onAbrir else onCambiarEnlace, Modifier.weight(1f))
                    if (conEnlace) BotonTexto("Cambiar enlace", onCambiarEnlace)
                }
            }
            Lista("Estados de cuenta", estados, hechos, hoy, onMarcar)
            Lista("Recibos de nómina", recibos, hechos + porClave.keys, hoy, onMarcar, porClave, nominas, onVer)
            lectura()
            Detalle(if (Recibos.activo) "El sábado después de tu nómina te recuerdo lo que falte." else "Marca cada uno cuando lo subas a Drive. El sábado después de tu nómina te recuerdo los que falten.", Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Lista(titulo: String, docs: List<Documento>, hechos: Set<String>, hoy: LocalDate, onMarcar: (Documento, Boolean) -> Unit,
    porClave: Map<String, Recibo> = emptyMap(), nominas: List<Nomina> = emptyList(), onVer: (Recibo) -> Unit = {},
) {
    Seccion(titulo, alFinal = "${docs.count { it.clave in hechos }} de ${docs.size}")
    Tarjeta(margen = 0.dp) {
        docs.forEachIndexed { i, d ->
            val hecho = d.clave in hechos
            val recibo = porClave[d.clave]
            if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
            Row(
                Modifier.fillMaxWidth().then(
                    if (recibo != null) Modifier.clickable(onClickLabel = "Ver recibo") { onVer(recibo) }
                    else Modifier.toggleable(hecho, role = Role.Checkbox) { onMarcar(d, it) },
                ).heightIn(min = 56.dp).padding(16.dp, 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(d.nombre, style = MaterialTheme.typography.titleSmall)
                    Detalle(recibo?.let { comparacion(it, Recibos.depositoDe(it, nominas)) } ?: estado(d, hecho, hoy))
                }
                Checkbox(hecho, null)
            }
        }
    }
}

private fun estado(d: Documento, hecho: Boolean, hoy: LocalDate) = when {
    hecho -> "Listo"
    d.listo == null -> "Aún no llega"
    d.nomina -> "Llegó el ${d.listo.format(fmt)} · falta subirlo"
    d.disponible(hoy) -> "Ya debería estar · falta subirlo"
    else -> "Sale cerca del ${d.listo.format(fmt)}"
}

@Composable
fun DialogoEnlace(actual: String, onGuardar: (String) -> Unit, onCerrar: () -> Unit) {
    var texto by rememberSaveable { mutableStateOf(actual) }
    val valido = Documentos.enlaceValido(texto) != null
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Enlace del portal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Detalle("Pega el enlace con el que entras a tus recibos. Solo se pide una vez.")
                OutlinedTextField(
                    texto, { texto = it }, Modifier.fillMaxWidth(), label = { Text("Enlace") }, maxLines = 4,
                    isError = texto.isNotBlank() && !valido,
                    supportingText = { if (texto.isNotBlank() && !valido) Text("Debe empezar con https://") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
        },
        confirmButton = { BotonTexto("Guardar", { onGuardar(texto) }, habilitado = valido) },
        dismissButton = { BotonTexto("Cancelar", onCerrar) },
    )
}

private fun comparacion(r: Recibo, n: Nomina?) = when {
    n == null -> "Leído de Drive"
    Recibos.cuadra(r, n) -> "Leído · cuadra con tu depósito"
    else -> "No cuadra: te llegaron ${dinero(abs(n.monto - r.deposito))} ${if (n.monto < r.deposito) "menos" else "más"}"
}

@Composable
fun LecturaDeDrive(activo: Boolean, trabajando: Boolean, error: String?, cuantos: Int, bitacora: List<Bitacora.Entrada> = emptyList(), onCambio: (Boolean) -> Unit) {
    var viendo by rememberSaveable { mutableStateOf(false) }
    Tarjeta(margen = 0.dp) {
        FilaInterruptor(
            "Revisar mi Drive",
            when {
                trabajando -> "Buscando…"
                error != null -> error
                activo -> "Marco solo lo que subas · $cuantos recibos leídos"
                else -> "Pongo las palomitas y reviso que tu nómina cuadre"
            },
            activo, onCambio,
        )
    }
    if (activo && error != null && !trabajando) BotonTexto("Volver a conectar", { onCambio(true) })
    if (bitacora.isNotEmpty()) BotonTexto("Ver qué ha hecho", { viendo = true })
    if (viendo) AlertDialog(
        onDismissRequest = { viendo = false },
        title = { Text("Lo que he hecho") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                bitacora.forEachIndexed { i, e -> if (i > 0) Linea(); RenglonBitacora(e) }
            }
        },
        confirmButton = { BotonTexto("Cerrar", { viendo = false }) },
    )
}

@Composable
fun DetalleRecibo(r: Recibo, deposito: Nomina?, valesMios: Int, onVales: (Int) -> Unit, onCerrar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (r.esExtra) r.nombreExtra.ifBlank { "Pago extra" } else if (r.quincena == Documentos.Pago.PRIMERA) "Primera quincena" else "Segunda quincena") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Detalle("Pagado el ${r.pago.format(fmt)}")
                if (r.sueldo > 0) Renglon("Sueldo", r.sueldo)
                if (r.extras > 0) Renglon(r.nombreExtra.ifBlank { "Extra" }, r.extras)
                if (r.isr > 0) Renglon("ISR", -r.isr)
                if (r.imss > 0) Renglon("IMSS", -r.imss)
                if (r.otras > 0) Renglon("Otros descuentos", -r.otras)
                Linea()
                Renglon("Debe llegar a tu cuenta", r.deposito, fuerte = true)
                if (deposito != null) Renglon("Te llegaron", deposito.monto, fuerte = true)
                else Detalle("No tengo ese depósito en la app.")
                if (r.vales > 0) {
                    Linea()
                    Renglon("Vales de despensa", r.vales)
                    Renglon("Para ti ($valesMios %)", r.vales * valesMios / 100)
                    Slider(
                        valesMios.toFloat(), { onVales((it / 5).roundToInt() * 5) },
                        Modifier.semantics { contentDescription = "Cuánto de los vales usas tú" }, valueRange = 0f..100f,
                    )
                    Detalle("Van en su tarjeta: no cuentan como dinero de tu cuenta.")
                }
            }
        },
        confirmButton = { BotonTexto("Cerrar", onCerrar) },
    )
}

@Composable
private fun Renglon(nombre: String, monto: Double, fuerte: Boolean = false) {
    val estilo = if (fuerte) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Text(nombre, Modifier.weight(1f), style = estilo)
        Text((if (monto < 0) "−" else "") + dinero(abs(monto)), style = estilo)
    }
}
