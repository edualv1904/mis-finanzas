package com.misfinanzas.ui

import com.misfinanzas.Ajustes
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val mx = Locale("es", "MX")
private val moneda = NumberFormat.getCurrencyInstance(mx)
private val fmtDia = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", mx)
private val fmtDiaCorto = DateTimeFormatter.ofPattern("EEEE d", mx)
private val fmtHora = DateTimeFormatter.ofPattern("HH:mm", mx)
private val fmtMes = DateTimeFormatter.ofPattern("MMMM yyyy", mx)

/** Cantidad en pesos; con "ocultar cantidades" activo sale como "$ ••••" (salvo que se pida [mostrar]). */
fun dinero(monto: Double, mostrar: Boolean = !Ajustes.saldosOcultos): String =
    if (mostrar) moneda.format(monto) else OCULTO

/** El monto de un movimiento; uno en otra moneda dice cuál ("USD 25.00"). */
fun dinero(t: com.misfinanzas.data.Transaccion): String =
    if (t.enPesos) dinero(t.monto) else if (Ajustes.saldosOcultos) OCULTO else "${t.moneda} ${"%,.2f".format(Locale.US, t.monto)}"

/** En Split las cantidades siempre se ven: se enseña a los demás aunque lo tuyo esté oculto. */
fun dineroSplit(monto: Double): String = dinero(monto, mostrar = true)

const val OCULTO = "$ ••••"

private val montoEnTexto = Regex("""\$\s?\d[\d,.]*\d|\$\s?\d""")

/** El texto de un aviso, sin sus cantidades si están ocultas. */
fun sinMontos(texto: String, ocultar: Boolean = Ajustes.saldosOcultos): String =
    if (ocultar) montoEnTexto.replace(texto) { OCULTO } else texto

fun diaDe(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

fun textoDia(d: LocalDate): String = when (d) {
    LocalDate.now() -> "Hoy"
    LocalDate.now().minusDays(1) -> "Ayer"
    else -> d.format(fmtDia).replaceFirstChar { it.uppercase() }
}

/** Sin el mes, cuando ya se ve cuál es: "Hoy", "Ayer" o "Sábado 12". */
fun textoDiaCorto(d: LocalDate, hoy: LocalDate = LocalDate.now()): String = when (d) {
    hoy -> "Hoy"
    hoy.minusDays(1) -> "Ayer"
    else -> d.format(fmtDiaCorto).replaceFirstChar { it.uppercase() }
}

fun hora(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(fmtHora)

fun textoMes(m: YearMonth): String = m.format(fmtMes).replaceFirstChar { it.uppercase() }
