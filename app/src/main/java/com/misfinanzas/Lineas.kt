package com.misfinanzas

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.misfinanzas.data.Transaccion
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Cuánto de la línea de crédito de cada tarjeta está ocupado. El límite se escribe a mano al editar la tarjeta
 * y vive en SharedPreferences, como lo de [EstadosTarjeta]. Lo usado es un cálculo: el corte sin pagar, el periodo
 * abierto (menos devoluciones) y todas las mensualidades que faltan, porque el banco aparta la compra completa desde el primer día.
 */
object Lineas {
    private const val ARCHIVO = "lineas"
    private val limites = mutableStateMapOf<String, Double>()
    private var cargado = false

    data class Uso(val usado: Double, val limite: Double) {
        val fraccion get() = usado / limite
        /** Nunca más de 100: lo calculado puede pasarse un poco de lo que dice el banco. */
        val porciento get() = Math.round(fraccion * 100).toInt().coerceIn(0, 100)
        val libre get() = (limite - usado).coerceAtLeast(0.0)
        val lleno get() = usado >= limite - 0.005
    }

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        limites.clear()
        prefs(ctx).all.forEach { (k, v) -> (v as? String)?.toDoubleOrNull()?.takeIf { it > 0 }?.let { limites[k] = it } }
        cargado = true
    }

    fun de(tarjeta: String): Double? = limites[tarjeta]

    /** [limite] null o cero lo quita. */
    fun guardar(ctx: Context, tarjeta: String, limite: Double?) {
        if (limite == null || limite <= 0) {
            limites.remove(tarjeta)
            prefs(ctx).edit().remove(tarjeta).apply()
        } else {
            limites[tarjeta] = limite
            prefs(ctx).edit().putString(tarjeta, limite.toString()).apply()
        }
    }

    /**
     * [porPagar] es lo que falta del último corte (0 si ya lo pagaste). Las mensualidades se toman de [planes], con
     * su monto completo aunque otra persona te pague su parte.
     */
    fun usado(
        tarjeta: String, porPagar: Double, ciclo: Ciclo, movimientos: List<Transaccion>, planes: List<Meses.Plan>,
        zona: ZoneId = ZoneId.systemDefault(),
    ): Double {
        fun dia(t: Transaccion): LocalDate = Instant.ofEpochMilli(t.fecha).atZone(zona).toLocalDate()
        val contado = movimientos.filter { it.tarjeta == tarjeta && it.fuente != Meses.FUENTE && dia(it) in ciclo.periodoActual }
            .sumOf { when (it.tipo) { Tipos.GASTO -> it.pesos; Tipos.INGRESO -> -it.pesos; else -> 0.0 } }
        val faltan = planes.filter { it.tarjeta == tarjeta }.flatMap { it.mensualidades }.filter { dia(it) > ciclo.ultimoCorte }.sumOf { it.pesos }
        return (porPagar + contado + faltan).coerceAtLeast(0.0)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
}
