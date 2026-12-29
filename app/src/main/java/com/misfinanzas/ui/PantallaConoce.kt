package com.misfinanzas.ui

import androidx.compose.ui.graphics.Color
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.misfinanzas.Alcanza
import com.misfinanzas.Ciclos
import com.misfinanzas.R
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

/** Cómo se agrupan los temas en el índice. */
enum class BloqueConoce(val titulo: String) { DIA("Día a día"), PLANEACION("Planeación"), COMPARTIDOS("Compartidos y papeles") }

/** Los temas de "Conoce la app", en el orden de sus bloques. [ir]: cómo se llama su pantalla real; null = no tiene. */
enum class TemaConoce(val bloque: BloqueConoce, val titulo: String, val resumen: String, val explica: String, @DrawableRes val icono: Int, val ir: String?) {
    GASTOS(BloqueConoce.DIA, "Gastos automáticos", "Se anotan solos cuando pagas", "Toca una compra. La app lee el aviso del banco, la anota y le pone categoría.", R.drawable.ic_bolt, "Inicio"),
    TARJETAS(BloqueConoce.DIA, "Tarjetas", "Cuándo pagar y cuánto llevas de tu línea", "Esta tarjeta corta el 10 y se paga el 30. Mueve el día de la compra y mira cuándo te toca pagarla. Si pones su límite de crédito, también ves cuánto llevas usado.", R.drawable.ic_credit_card, "Tarjetas"),
    WIDGETS(BloqueConoce.DIA, "Widgets", "Tus gastos sin abrir la app", "Así se ve en tu pantalla de inicio. Toca el botón para simular una compra.", R.drawable.ic_home, null),
    PRESUPUESTO(BloqueConoce.PLANEACION, "Presupuesto", "Cuánto te queda por día", "Mueve el control y mira cómo cambia lo que puedes gastar al día. La barra se pone ámbar al 80 % y roja si te pasas.", R.drawable.ic_payments, "Presupuesto"),
    ALCANZA(BloqueConoce.PLANEACION, "¿Me alcanza?", "Antes de comprar algo", "Tienes ${dinero(4000.0, true)}, el 4 pagas ${dinero(2500.0, true)} de tarjeta y el 15 llega tu quincena. Mueve el precio de lo que quieres comprar.", R.drawable.ic_account_balance, "¿Me alcanza?"),
    METAS(BloqueConoce.PLANEACION, "Metas", "Juntar para algo o pagar una deuda", "Quieres juntar ${dinero(12000.0, true)} para un viaje. Mueve cuánto apartas cada quincena.", R.drawable.ic_check_circle, "Metas"),
    SPLITS(BloqueConoce.COMPARTIDOS, "Splits", "Dividir gastos con amigos", "Pagaste una cena de ${dinero(1200.0, true)}. Elige quiénes fueron.", R.drawable.ic_people, "Splits"),
    PERSONAS(BloqueConoce.COMPARTIDOS, "Me deben y Debo", "Quién paga y cuándo", "Marca lo que ya se pagó y mira cómo cambian las cuentas. Un cobro puede empezar este mes o uno que todavía no llega.", R.drawable.ic_swap_horiz, "Personas"),
    DOCUMENTOS(BloqueConoce.COMPARTIDOS, "Estados y recibos", "Lo que falta subir", "Marca lo que ya subiste. El sábado después de tu nómina te recuerdo solo lo que falte.", R.drawable.ic_receipt_long, "Estados y recibos"),
}

private const val ARCHIVO = "conoce"
private const val VISTOS = "vistos"
private fun vistos(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).getStringSet(VISTOS, null).orEmpty().toSet()

/** Recorrido opcional con datos inventados: nada de lo que se toca aquí cambia tus datos. */
@Composable
fun PantallaConoce(onIr: (TemaConoce) -> Unit, onVolver: () -> Unit) {
    val ctx = LocalContext.current
    var ya by remember { mutableStateOf(vistos(ctx)) }
    var abierto by rememberSaveable { mutableStateOf<TemaConoce?>(null) }
    val t = abierto
    if (t == null) {
        IndiceConoce(ya, onAbrir = { abierto = it }, onVolver = onVolver)
        return
    }
    BackHandler { abierto = null }
    LaunchedEffect(t) {
        ya = ya + t.name
        ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).edit().putStringSet(VISTOS, ya).apply()
    }
    LeccionConoce(
        t, onCerrar = { abierto = null }, onIr = { onIr(t) },
        onSiguiente = { abierto = TemaConoce.entries.getOrNull(t.ordinal + 1) },
    )
}

@Composable
fun IndiceConoce(vistos: Set<String>, onAbrir: (TemaConoce) -> Unit, onVolver: () -> Unit) {
    val total = TemaConoce.entries.size
    val van = TemaConoce.entries.count { it.name in vistos }
    Scaffold(topBar = { BarraVolver("Conoce la app", onVolver) }) { margen ->
        Column(Modifier.padding(margen).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 32.dp)) {
            Text("Toca lo que quieras probar. Los datos son de ejemplo.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avance(van.toFloat() / total, Modifier.weight(1f))
                Detalle("$van de $total vistos")
            }
            BloqueConoce.entries.forEach { bloque ->
                Rotulo(bloque.titulo, Modifier.padding(top = 12.dp, bottom = 8.dp))
                Tarjeta(margen = 0.dp) {
                    TemaConoce.entries.filter { it.bloque == bloque }.forEachIndexed { i, t ->
                        if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
                        Row(
                            Modifier.fillMaxWidth().clickable { onAbrir(t) }.padding(16.dp, 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CirculoIcono(t.icono, 40.dp)
                            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                                Text(t.titulo, style = MaterialTheme.typography.titleSmall)
                                Detalle(t.resumen)
                            }
                            if (t.name in vistos) Icon(Icons.Default.Check, "Visto")
                            else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeccionConoce(t: TemaConoce, onCerrar: () -> Unit, onIr: () -> Unit, onSiguiente: () -> Unit) {
    val ultima = t.ordinal == TemaConoce.entries.lastIndex
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = onCerrar) { Icon(Icons.Default.Close, "Cerrar") } },
                actions = { Detalle("${t.ordinal + 1} de ${TemaConoce.entries.size}", Modifier.padding(end = 16.dp)) },
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                BotonPrincipal(if (ultima) "Terminar" else "Siguiente", onSiguiente, Modifier.fillMaxWidth(), alto = 52.dp)
                t.ir?.let { BotonTexto("Ir a $it", onIr) }
            }
        },
    ) { margen ->
        // Cada tema empieza de cero.
        key(t) {
            Column(
                Modifier.padding(margen).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 16.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                Text(t.titulo, style = MaterialTheme.typography.headlineMedium)
                Text(t.explica, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (t) {
                    TemaConoce.GASTOS -> Gastos()
                    TemaConoce.TARJETAS -> DiaDeCompra()
                    TemaConoce.PRESUPUESTO -> GastoDiario()
                    TemaConoce.ALCANZA -> Precio()
                    TemaConoce.METAS -> Viaje()
                    TemaConoce.SPLITS -> Cena()
                    TemaConoce.PERSONAS -> Cuentas()
                    TemaConoce.DOCUMENTOS -> Papeles()
                    TemaConoce.WIDGETS -> Widgets()
                }
                Detalle("Ejemplo: no cambia tus datos")
            }
        }
    }
}

// ---------- Piezas ----------

private fun d(x: Double) = dinero(x, mostrar = true)

@Composable
private fun Avance(fraccion: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) = BarraFina(fraccion, color, modifier)

/** Control deslizante que salta de [paso] en [paso]. */
@Composable
private fun Control(texto: String, nombre: String, valor: Int, rango: IntRange, paso: Int, onCambio: (Int) -> Unit) = Column {
    Text(texto, style = MaterialTheme.typography.titleMedium)
    Slider(
        valor.toFloat(), { onCambio((it / paso).roundToInt() * paso) }, Modifier.semantics { contentDescription = nombre },
        valueRange = rango.first.toFloat()..rango.last.toFloat(),
    )
}

@Composable
private fun Marcable(titulo: String, detalle: String, marcado: Boolean, onCambio: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(marcado, role = Role.Checkbox, onValueChange = onCambio).heightIn(min = 56.dp).padding(16.dp, 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Text(titulo, style = MaterialTheme.typography.titleSmall)
        Detalle(detalle)
    }
    Checkbox(marcado, null)
}

private fun Set<Int>.con(i: Int, esta: Boolean) = if (esta) this + i else this - i

// ---------- Temas ----------

private class Compra(val boton: String, val comercio: String, val monto: Double, val categoria: String, @DrawableRes val icono: Int)
private val compras = listOf(
    Compra("Tacos", "Taquería El Ejemplo", 140.0, "Comida", R.drawable.ic_restaurant),
    Compra("Gasolina", "Gasolinera Norte", 500.0, "Gasolina", R.drawable.ic_local_gas_station),
    Compra("Despensa", "Súper del Barrio", 820.0, "Súper", R.drawable.ic_shopping_cart),
)

@Composable
private fun Gastos() {
    var hechas by remember { mutableStateOf(emptyList<Int>()) }
    Fichas { compras.forEachIndexed { i, c -> Ficha("Pagar ${c.boton.lowercase()}", i in hechas, { hechas = if (i in hechas) hechas - i else listOf(i) + hechas }) } }
    hechas.firstOrNull()?.let { i ->
        Tarjeta(espacio = 2.dp) {
            Detalle("Aviso del banco")
            Text("Compra por ${d(compras[i].monto)} en ${compras[i].comercio}", style = MaterialTheme.typography.bodyMedium)
        }
    }
    Seccion("Gastado este mes", alFinal = d(hechas.sumOf { compras[it].monto }))
    if (hechas.isEmpty()) Detalle("Todavía nada. Toca una compra de arriba.")
    else Column {
        hechas.forEachIndexed { n, i ->
            val c = compras[i]
            if (n > 0) Linea()
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CirculoIcono(c.icono, 40.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(c.comercio, style = MaterialTheme.typography.titleSmall)
                    Detalle(c.categoria)
                }
                Text(d(c.monto), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

private val MES = YearMonth.of(2027, 3)

@Composable
private fun DiaDeCompra() {
    var dia by remember { mutableStateOf(8) }
    val compra = MES.atDay(dia)
    val pago = Ciclos.para(10, 30, compra).limiteProximo
    Tarjeta(margen = 20.dp, espacio = 4.dp) {
        Rotulo("La pagas el")
        Text(Alcanza.corta(pago), style = MaterialTheme.typography.displaySmall)
        Detalle("Tienes ${Ciclos.diasEntre(compra, pago)} días para juntar el dinero")
    }
    Control("Compras el ${Alcanza.corta(compra)}", "Día de la compra", dia, 1..31, 1) { dia = it }
    Detalle(if (dia <= 10) "Antes del corte: entra en el pago que sigue." else "Después del corte: se va hasta el otro mes.")
}

@Composable
private fun GastoDiario() {
    val total = 3000
    var gastado by remember { mutableStateOf(1200) }
    val quedan = total - gastado
    Tarjeta(margen = 20.dp, espacio = 8.dp) {
        Text(
            if (quedan < 0) "Te pasaste por ${d(-quedan.toDouble())}" else "Te quedan ${d(quedan.toDouble())}", style = MaterialTheme.typography.titleLarge,
            color = if (quedan < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Avance(gastado.toFloat() / total, color = colorLimite(gastado.toDouble() / total, quedan < 0))
        Detalle(if (quedan > 0) "Puedes gastar ${d(quedan / 10.0)} al día · quedan 10 días" else "Ya no queda para gastar · quedan 10 días")
    }
    Control("Gastaste ${d(gastado.toDouble())}", "Cuánto gastaste", gastado, 0..3600, 100) { gastado = it }
    if (gastado >= total * 0.8) Detalle(if (quedan < 0) "Aquí te aviso que te pasaste." else "Aquí te aviso que ya usaste el 80 %.")
}

@Composable
private fun Precio() {
    var precio by remember { mutableStateOf(800) }
    val base = remember {
        val hoy = LocalDate.of(2027, 3, 1)
        Alcanza.Resultado(
            hoy, 4000.0, 0,
            listOf(Alcanza.Evento(hoy.plusDays(3), "Tarjeta", -2500.0), Alcanza.Evento(hoy.plusDays(14), "Quincena", 5000.0)),
            hoy.plusDays(14), hoy.plusMonths(1), 0.0,
        )
    }
    val con = base.conCompra(precio.toDouble(), 1)
    val falla = con.falla
    Tarjeta(margen = 20.dp, espacio = 4.dp) {
        Text(
            if (falla == null) "Sí completas" else "Mejor espera", style = MaterialTheme.typography.titleLarge,
            color = if (falla == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
        )
        Detalle(
            if (falla == null) "Después de pagar tu tarjeta te quedarían ${d(con.bajo.second)}, y el 15 llega tu quincena."
            else "El ${Alcanza.corta(falla.evento.fecha)} te faltarían ${d(-falla.queda)} para tu tarjeta. Espera a que llegue tu quincena.",
        )
    }
    Control("Cuesta ${d(precio.toDouble())}", "Precio de la compra", precio, 0..4000, 100) { precio = it }
}

@Composable
private fun Viaje() {
    var monto by remember { mutableStateOf(500) }
    val quincenas = (12000 + monto - 1) / monto
    Tarjeta(margen = 20.dp, espacio = 4.dp) {
        Rotulo("Llegas en")
        Text(if (quincenas <= 2) "1 mes" else "${(quincenas + 1) / 2} meses", style = MaterialTheme.typography.displaySmall)
        Detalle("Son $quincenas quincenas")
    }
    Control("Apartas ${d(monto.toDouble())} por quincena", "Cuánto apartas", monto, 100..3000, 100) { monto = it }
    Detalle("El día que llega tu nómina te recuerdo cuánto apartar.")
}

private val amigos = listOf("Ana", "Luis", "Mariana")

@Composable
private fun Cena() {
    var van by remember { mutableStateOf(setOf(0, 1)) }
    val cada = 1200.0 / (van.size + 1)
    Fichas { amigos.forEachIndexed { i, a -> Ficha(a, i in van, { van = van.con(i, i !in van) }, conPalomita = true) } }
    Tarjeta(margen = 20.dp, espacio = 4.dp) {
        Rotulo("Cada quien")
        Text(d(cada), style = MaterialTheme.typography.displaySmall)
        Detalle(if (van.isEmpty()) "Fuiste solo tú: toda la cuenta es tuya." else "Solo esto suma en tus gastos, aunque tú pagaste todo.")
    }
    if (van.isNotEmpty()) Column {
        van.sorted().forEachIndexed { n, i ->
            if (n > 0) Linea()
            Row(Modifier.padding(vertical = 12.dp)) {
                Text("${amigos[i]} te debe", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(d(cada), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@Composable
private fun Cuentas() {
    var pagado by remember { mutableStateOf(emptySet<Int>()) }
    fun falta(i: Int, monto: Double) = if (i in pagado) 0.0 else monto
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tarjeta(Modifier.weight(1f), espacio = 4.dp) { Rotulo("Me deben"); Text(d(falta(0, 300.0) + falta(1, 150.0)), style = MaterialTheme.typography.titleLarge) }
        Tarjeta(Modifier.weight(1f), espacio = 4.dp) { Rotulo("Debo"); Text(d(falta(2, 500.0)), style = MaterialTheme.typography.titleLarge) }
    }
    Tarjeta(margen = 0.dp) {
        listOf("Ana te paga ${d(300.0)}" to "Internet, cada mes", "Luis te paga ${d(150.0)}" to "Boletos, una vez", "Le pagas ${d(500.0)} a Mariana" to "Préstamo").forEachIndexed { i, (a, b) ->
            if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
            Marcable(a, b, i in pagado) { pagado = pagado.con(i, it) }
        }
    }
    Detalle("Cuando te cae un depósito parecido, la app te pregunta si es el pago de alguien.")
}

@Composable
private fun Papeles() {
    var listos by remember { mutableStateOf(setOf(0)) }
    val nombres = listOf("Tarjeta Azul", "Tarjeta Naranja", "Recibo de nómina")
    Tarjeta(margen = 0.dp) {
        nombres.forEachIndexed { i, n ->
            if (i > 0) Linea(Modifier.padding(horizontal = 16.dp))
            Marcable(n, if (i in listos) "Listo" else "Falta subirlo", i in listos) { listos = listos.con(i, it) }
        }
    }
    val faltan = nombres.filterIndexed { i, _ -> i !in listos }
    Tarjeta(espacio = 2.dp) {
        Detalle("El sábado")
        Text(if (faltan.isEmpty()) "No te molesto: ya está todo." else "Te faltan: ${faltan.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Widgets() {
    var veces by remember { mutableStateOf(0) }
    Tarjeta(margen = 20.dp, espacio = 4.dp) {
        Rotulo("Gastado esta semana")
        Text(d(640.0 + veces * 85), style = MaterialTheme.typography.displaySmall)
        Detalle("Hoy ${d(veces * 85.0)}")
    }
    BotonBorde("Comprar un café de ${d(85.0)}", { veces++ }, Modifier.fillMaxWidth())
    Detalle("Para ponerlo: deja presionado un espacio vacío de tu pantalla de inicio, toca Widgets y busca Mis Finanzas. También hay uno para tus splits.")
}
