package com.misfinanzas.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.telephony.SmsMessage
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.misfinanzas.Ajustes
import com.misfinanzas.Cobros
import com.misfinanzas.Personas.Perfil
import com.misfinanzas.SmsCobros
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import java.time.LocalDate

/** Lo que se le puede recordar de sus acuerdos activos, primero lo más viejo: lo que no ha pagado o, si va al corriente, lo que sigue. */
internal fun porRecordar(p: Perfil): List<Pair<Cobro, Acuerdo>> {
    val activos = p.acuerdos.filter { it.activo }.associateBy { it.id }
    return activos.values.flatMap { a ->
        val suyos = p.cobros.filter { it.acuerdoId == a.id }
        suyos.filter { it.pagado == null }.ifEmpty { listOfNotNull(Cobros.siguiente(a, suyos)) }.map { it to a }
    }.sortedBy { it.first.vence }
}

/** En el perfil: prender o apagar el recordatorio y ver cómo va. */
@Composable
internal fun TarjetaSms(p: Perfil, onEditar: () -> Unit) {
    val ctx = LocalContext.current
    val c = SmsCobros.personas[p.clave]
    val todos = porRecordar(p)
    val pendientes = todos.filter { it.second.id !in c?.sin.orEmpty() }
    var permiso by remember { mutableStateOf(SmsCobros.hayPermiso(ctx)) }
    // Se pudo dar en el formulario, en otra persona o en los ajustes del teléfono.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permiso = SmsCobros.hayPermiso(ctx) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { si ->
        permiso = si
        if (si) SmsCobros.personas[p.clave]?.let { SmsCobros.guardar(ctx, p.clave, it.copy(activo = true)) }
    }
    Tarjeta(margen = 0.dp) {
        FilaInterruptor("Recordarle por SMS", "El día que toca y cada semana hasta que pague", c?.activo == true, onCambio = { si ->
            when {
                c == null -> onEditar()
                si && !SmsCobros.hayPermiso(ctx) -> pedir.launch(Manifest.permission.SEND_SMS)
                else -> SmsCobros.guardar(ctx, p.clave, c.copy(activo = si))
            }
        }, habilitado = c != null || todos.isNotEmpty())
        if (c != null) {
            Linea(Modifier.padding(horizontal = 16.dp))
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(6.dp)) {
                val hoy = LocalDate.now()
                val enPausa = c.pausa?.let { hoy < it } == true
                if (c.activo) {
                    val dia = SmsCobros.proximo(ctx, p.clave, pendientes.map { it.first }, hoy)
                    Detalle(if (dia == null) "No hay ningún mensaje por mandar" else "Próximo: ${textoDia(dia)}, si no ha pagado" + if (enPausa) " (en pausa)" else "")
                    pendientes.firstOrNull()?.let { Detalle("Mensajes por este pago: ${SmsCobros.enviados(ctx, it.first.id)} de ${SmsCobros.TOPE}") }
                    SmsCobros.ultimo(ctx, p.clave)?.let { Detalle("Último: ${textoDia(it)}") }
                }
                todos.map { it.second }.distinct().filter { it.id in c.sin }.ifEmpty { null }?.let { l -> Detalle("No le cobra: ${l.joinToString(", ") { it.concepto.trim() }}") }
                Detalle("Teléfono: ${c.telefono}")
                if (c.activo && !permiso) {
                    Detalle("Falta el permiso para mandar SMS.", color = MaterialTheme.colorScheme.error)
                    BotonTexto("Abrir permisos", { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) })
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (c.activo) BotonBorde(
                        if (enPausa) "Reanudar" else "Pausar ${SmsCobros.CADA_DIAS} días",
                        { SmsCobros.pausar(ctx, p.clave, if (enPausa) null else hoy.plusDays(SmsCobros.CADA_DIAS)) }, Modifier.weight(1f),
                    )
                    BotonBorde("Editar mensaje", onEditar, Modifier.weight(1f), habilitado = todos.isNotEmpty())
                }
            }
        }
    }
}

/** Teléfono, CLABE y texto del recordatorio de una persona. Guardar lo activa. */
@Composable
internal fun FormularioSms(p: Perfil, onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    // De cada cosa que debe, lo primero que le falta pagar.
    val cosas = porRecordar(p).distinctBy { it.second.id }
    if (cosas.isEmpty()) return onCerrar()
    val antes = SmsCobros.personas[p.clave]
    // Como lista: así se conserva al girar el teléfono.
    var sin by rememberSaveable { mutableStateOf(antes?.sin.orEmpty().toLongArray()) }
    val elegidas = cosas.filter { it.second.id !in sin }
    val muestra = elegidas.ifEmpty { cosas }
    var nombre by rememberSaveable { mutableStateOf(antes?.nombre ?: p.nombre) }
    var telefono by rememberSaveable { mutableStateOf(antes?.telefono.orEmpty()) }
    var clabe by rememberSaveable { mutableStateOf(SmsCobros.clabe) }
    var conClabe by rememberSaveable { mutableStateOf(antes?.conClabe ?: true) }
    // Con centavos ($850.25) un depósito igual casi seguro es suyo; con un monto cerrado puede ser de cualquiera.
    var solo by rememberSaveable { mutableStateOf(antes?.confirmarSolo ?: cosas.all { it.first.monto % 1.0 > 0.004 }) }
    var textoPrimero by rememberSaveable { mutableStateOf(antes?.primero?.ifBlank { null } ?: SmsCobros.PRIMERO) }
    var textoLuego by rememberSaveable { mutableStateOf(antes?.luego?.ifBlank { null } ?: SmsCobros.LUEGO) }
    var verPrimero by rememberSaveable { mutableStateOf(true) }
    var editando by rememberSaveable { mutableStateOf(false) }
    var prueba by rememberSaveable { mutableStateOf(false) }

    val config = (antes ?: SmsCobros.Config(nombre = nombre, telefono = telefono)).copy(
        activo = true, nombre = nombre.trim(), telefono = telefono.trim(), conClabe = conClabe, confirmarSolo = solo,
        primero = textoPrimero.trim().takeIf { it != SmsCobros.PRIMERO }.orEmpty(), luego = textoLuego.trim().takeIf { it != SmsCobros.LUEGO }.orEmpty(), sin = sin.toSet(),
    )
    val telefonoBien = SmsCobros.telefono(telefono) != null
    val clabeBien = SmsCobros.clabeValida(clabe)
    val listo = elegidas.isNotEmpty() && nombre.isNotBlank() && telefonoBien && (!conClabe || clabeBien)
    fun texto(mostrar: Boolean) = diaDe(muestra.maxOf { it.first.vence }).let { d ->
        SmsCobros.mensaje(config, muestra, if (verPrimero) d else d.plusDays(SmsCobros.CADA_DIAS), verPrimero, clabe, mostrar)
    }
    val guardar = {
        SmsCobros.guardarClabe(ctx, clabe.takeIf { clabeBien } ?: SmsCobros.clabe)
        SmsCobros.guardar(ctx, p.clave, config)
        onCerrar()
    }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { si ->
        // Sin permiso se guarda igual; la tarjeta dice que falta.
        if (!si) Toast.makeText(ctx, "Sin el permiso de SMS no se puede mandar", Toast.LENGTH_LONG).show()
        guardar()
    }
    val contacto = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data?.takeIf { r.resultCode == Activity.RESULT_OK } ?: return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(Phone.NUMBER), null, null, null)?.use { if (it.moveToFirst()) telefono = it.getString(0).orEmpty() }
        }
    }

    Formulario("Recordatorio por SMS", onCerrar, boton = "Guardar y activar", habilitado = listo, onGuardar = {
        if (SmsCobros.hayPermiso(ctx)) guardar() else pedir.launch(Manifest.permission.SEND_SMS)
    }) {
        Campo("Cómo le dices") {
            OutlinedTextField(nombre, { nombre = it }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        }
        Campo("Su teléfono", if (telefono.isNotBlank() && !telefonoBien) "Escribe los 10 dígitos" else null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(telefono, { telefono = it }, Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                BotonBorde("Contactos", {
                    runCatching { contacto.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) }
                        .onFailure { Toast.makeText(ctx, "No pude abrir los contactos", Toast.LENGTH_SHORT).show() }
                })
            }
        }
        Campo(
            "Tu CLABE",
            when {
                clabe.isEmpty() || clabe.length < 18 -> "Son 18 dígitos. Se guarda solo en tu teléfono y tu respaldo"
                !clabeBien -> "Esa CLABE no existe: revisa los dígitos"
                else -> listOfNotNull(SmsCobros.banco(clabe), "Se guarda solo en tu teléfono y tu respaldo").joinToString(" · ")
            },
        ) {
            OutlinedTextField(
                clabe, { t -> clabe = t.filter { it in '0'..'9' }.take(18) }, Modifier.fillMaxWidth(), singleLine = true,
                isError = clabe.length == 18 && !clabeBien, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        Tarjeta(margen = 0.dp) { FilaInterruptor("Incluir la CLABE en el mensaje", null, conClabe, { conClabe = it }) }
        if (cosas.size > 1) Campo("Qué se le cobra") {
            Tarjeta(margen = 0.dp) {
                cosas.forEach { (_, a) ->
                    val si = a.id !in sin
                    Row(
                        Modifier.fillMaxWidth().toggleable(si, role = Role.Checkbox) { sin = if (it) sin.filter { x -> x != a.id }.toLongArray() else sin + a.id }.heightIn(min = 48.dp).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(si, null)
                        Text(a.concepto, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(dinero(a.monto), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Detalle("En cada mensaje solo entra lo que ya tocaba pagar.")
        }
        Campo("Así le llega") {
            Fichas {
                Ficha("Primero", verPrimero, { verPrimero = true })
                Ficha("Si no paga", !verPrimero, { verPrimero = false })
            }
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(texto(!Ajustes.saldosOcultos), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
            val real = texto(true)
            val n = SmsMessage.calculateLength(real, false)[0]
            Detalle("$n SMS · ${real.length} caracteres")
            if (editando) {
                OutlinedTextField(
                    if (verPrimero) textoPrimero else textoLuego, { if (verPrimero) textoPrimero = it else textoLuego = it }, Modifier.fillMaxWidth(),
                    supportingText = { Text("Lo que va entre llaves se llena solo. Déjalo vacío para volver al texto normal.") },
                )
            } else BotonTexto("Cambiar el texto", { editando = true })
        }
        Tarjeta(margen = 0.dp) { FilaInterruptor("Confirmar solo si el depósito es exacto", "Marca el pago sin preguntarte", solo, { solo = it }) }
        BotonBorde("Mandarme una prueba a mí", { prueba = true }, Modifier.fillMaxWidth(), habilitado = nombre.isNotBlank() && (!conClabe || clabeBien))
    }
    if (prueba) DialogoPrueba({ texto(true) }) { prueba = false }
}

@Composable
private fun DialogoPrueba(texto: () -> String, onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    var numero by rememberSaveable { mutableStateOf("") }
    val mandar = {
        val bien = SmsCobros.telefono(numero)?.let { SmsCobros.probar(ctx, it, texto()) } == true
        Toast.makeText(ctx, if (bien) "Mandado: te llega en un momento" else "No pude mandarlo", Toast.LENGTH_LONG).show()
        onCerrar()
    }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { si -> if (si) mandar() else onCerrar() }
    AlertDialog(
        onCerrar, title = { Text("Prueba a tu número") },
        text = { OutlinedTextField(numero, { numero = it }, Modifier.fillMaxWidth(), label = { Text("Tu teléfono") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)) },
        confirmButton = {
            BotonTexto("Mandar", { if (SmsCobros.hayPermiso(ctx)) mandar() else pedir.launch(Manifest.permission.SEND_SMS) }, habilitado = SmsCobros.telefono(numero) != null)
        },
        dismissButton = { BotonTexto("Cancelar", onCerrar) },
    )
}
