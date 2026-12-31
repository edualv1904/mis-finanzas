package com.misfinanzas

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import java.time.LocalDate

/**
 * Lo que dice el banco de cada corte: el "pago para no generar intereses" y lo que ya abonaste.
 * La app solo ve compras; el banco suma además saldo arrastrado, mensualidades e intereses, así que
 * este monto, escrito a mano desde la app del banco, es el que manda. Vive en SharedPreferences (no
 * en la base: no es un movimiento) y es estado de Compose para que Tarjetas se redibuje al cambiarlo.
 */
object EstadosTarjeta {
    private const val ARCHIVO = "estados_tarjeta"

    data class Estado(val monto: Double, val abonado: Double) {
        val falta get() = (monto - abonado).coerceAtLeast(0.0)
    }

    private val estados = mutableStateMapOf<String, Estado>()
    private var cargado = false

    fun clave(tarjeta: String, corte: LocalDate) = "$tarjeta|${corte.toEpochDay()}"

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        estados.clear()
        prefs(ctx).all.forEach { (k, v) ->
            val partes = (v as? String)?.split("|") ?: return@forEach
            val monto = partes.getOrNull(0)?.toDoubleOrNull() ?: return@forEach
            estados[k] = Estado(monto, partes.getOrNull(1)?.toDoubleOrNull() ?: 0.0)
        }
        cargado = true
    }

    fun de(tarjeta: String, corte: LocalDate): Estado? = estados[clave(tarjeta, corte)]

    /** [monto] null borra lo guardado para ese corte. */
    fun guardar(ctx: Context, tarjeta: String, corte: LocalDate, monto: Double?, abonado: Double) {
        val k = clave(tarjeta, corte)
        if (monto == null) {
            estados.remove(k)
            prefs(ctx).edit().remove(k).apply()
        } else {
            estados[k] = Estado(monto, abonado)
            prefs(ctx).edit().putString(k, "$monto|$abonado").apply()
        }
    }

    /** Cambió el día de corte: lo guardado por corte (montos y avisos ya dados) pasa al corte equivalente. */
    fun recorrer(ctx: Context, tarjeta: String, mover: (LocalDate) -> LocalDate) {
        for (archivo in listOf(ARCHIVO, "avisos_pago")) {
            val p = ctx.getSharedPreferences(archivo, Context.MODE_PRIVATE)
            val suyos = p.all.filterKeys { it.removePrefix("estado|").startsWith("$tarjeta|") }
            val e = p.edit()
            suyos.keys.forEach { e.remove(it) }
            for ((k, v) in suyos) {
                val corte = k.substringAfterLast('|').toLongOrNull()?.let(LocalDate::ofEpochDay) ?: continue
                val nueva = "${k.substringBeforeLast('|')}|${mover(corte).toEpochDay()}"
                when (v) { is String -> e.putString(nueva, v); is Int -> e.putInt(nueva, v); is Boolean -> e.putBoolean(nueva, v) }
            }
            e.commit()
        }
        cargar(ctx, deNuevo = true)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
}
