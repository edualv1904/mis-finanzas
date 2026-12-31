package com.misfinanzas

import com.misfinanzas.data.Transaccion
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * Compras a meses sin intereses. La compra original se queda con tipo [Tipos.MSI] (no suma, pero
 * conserva sus claves para que ni la notificación ni el estado de cuenta la vuelvan a meter) y cada
 * mensualidad es un gasto normal con claveUnica "msi|<id de la compra>|<k>", fechado el día de corte en
 * que el banco la cobra (el corte antes del día límite de pago de ese mes).
 */
object Meses {
    const val FUENTE = "msi"

    fun prefijo(idCompra: Long) = "msi|$idCompra|"

    fun idCompra(claveUnica: String?): Long? =
        claveUnica?.takeIf { it.startsWith("msi|") }?.split("|")?.getOrNull(1)?.toLongOrNull()

    /** Reparte en centavos: 2,000.00 / 3 = 666.67 + 666.67 + 666.66. */
    fun montos(total: Double, meses: Int): List<Double> {
        val centavos = Math.round(total * 100)
        val base = centavos / meses
        val sobran = (centavos % meses).toInt()
        return List(meses) { k -> (base + if (k < sobran) 1 else 0) / 100.0 }
    }

    /**
     * Mediodía del día de corte en que el banco cobra cada mensualidad: el corte justo antes del día límite
     * de pago de [primerMes], [primerMes] + 1, etc. Así cada mensualidad cae en el periodo de la tarjeta
     * que la incluye (y en Tarjetas suma a lo que vas a pagar ese mes).
     */
    fun fechas(primerMes: YearMonth, meses: Int, diaCorte: Int, diaLimite: Int, zona: ZoneId = ZoneId.systemDefault()): List<Long> =
        List(meses) { k ->
            val mes = primerMes.plusMonths(k.toLong())
            val limite = mes.atDay(diaLimite.coerceIn(1, mes.lengthOfMonth()))
            val corteMismoMes = mes.atDay(diaCorte.coerceIn(1, mes.lengthOfMonth()))
            val corte = if (corteMismoMes < limite) corteMismoMes else {
                val antes = mes.minusMonths(1)
                antes.atDay(diaCorte.coerceIn(1, antes.lengthOfMonth()))
            }
            corte.atTime(12, 0).atZone(zona).toInstant().toEpochMilli()
        }

    /** El mes en que se paga una mensualidad con esa [fecha]: lo contrario de [fechas]. */
    fun mesDePago(fecha: Long, diaCorte: Int, diaLimite: Int, zona: ZoneId = ZoneId.systemDefault()): YearMonth {
        val dia = Instant.ofEpochMilli(fecha).atZone(zona).toLocalDate()
        return generateSequence(YearMonth.from(dia)) { it.plusMonths(1) }.first { mes ->
            Instant.ofEpochMilli(fechas(mes, 1, diaCorte, diaLimite, zona).single()).atZone(zona).toLocalDate() >= dia
        }
    }

    fun mensualidades(
        compra: Transaccion,
        meses: Int,
        primerMes: YearMonth,
        diaCorte: Int,
        diaLimite: Int,
        zona: ZoneId = ZoneId.systemDefault(),
    ): List<Transaccion> {
        val fechas = fechas(primerMes, meses, diaCorte, diaLimite, zona)
        // Si de la compra solo te toca una parte (p. ej. 0: la paga otro), también se reparte sin perder centavos.
        val partes = compra.miParte?.let { montos(it, meses) }
        return montos(compra.monto, meses).mapIndexed { k, monto ->
            Transaccion(
                monto = monto,
                moneda = compra.moneda,
                comercio = compra.comercio,
                tarjeta = compra.tarjeta,
                fecha = fechas[k],
                categoria = compra.categoria,
                fuente = FUENTE,
                claveUnica = prefijo(compra.id) + (k + 1),
                nota = "${k + 1} de $meses",
                tipo = Tipos.GASTO,
                miParte = partes?.get(k),
            )
        }
    }

    /** Una compra a meses con sus mensualidades en orden. */
    data class Plan(val compra: Transaccion?, val mensualidades: List<Transaccion>) {
        val total get() = compra?.monto ?: mensualidades.sumOf { it.monto }
        val tarjeta get() = compra?.tarjeta ?: mensualidades.first().tarjeta
        val comercio get() = compra?.comercio ?: mensualidades.first().comercio
    }

    /** Agrupa lo que regresa [com.misfinanzas.data.TransaccionDao.observarMeses]. */
    fun agrupar(lista: List<Transaccion>): List<Plan> {
        val compras = lista.filter { it.tipo == Tipos.MSI }.associateBy { it.id }
        val porCompra = lista.filter { it.fuente == FUENTE }.groupBy { idCompra(it.claveUnica) }
        val ids = (compras.keys + porCompra.keys.filterNotNull()).distinct()
        return ids.map { id -> Plan(compras[id], porCompra[id].orEmpty().sortedBy { it.fecha }) }
            .filter { it.mensualidades.isNotEmpty() }
            .sortedBy { it.mensualidades.first().fecha }
    }
}
