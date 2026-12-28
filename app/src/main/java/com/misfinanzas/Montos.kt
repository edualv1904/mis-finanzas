package com.misfinanzas

import java.util.Locale

/**
 * Cómo se escribe una cantidad: en el estado de la pantalla va limpia ("2345.5") y solo al dibujarla
 * lleva comas ("2,345.5"). Al salir del campo se completa con centavos ("2345.50").
 */
object Montos {
    /** Deja solo dígitos y un punto con dos decimales como máximo (quita "$", comas y ceros de más). */
    fun limpiar(texto: String): String {
        val t = texto.filter { it.isAsciiDigit() || it == '.' }
        val entero = t.substringBefore('.').trimStart('0').ifEmpty { if (t.startsWith('0')) "0" else "" }
        if ('.' !in t) return entero
        return entero + "." + t.substringAfter('.').filter { it != '.' }.take(2)
    }

    /** "2345" → "2345.00". Lo que no es un número (vacío, un punto suelto) se queda igual. */
    fun conCentavos(limpio: String): String =
        limpio.toBigDecimalOrNull()?.let { String.format(Locale.US, "%.2f", it) } ?: limpio

    /** Para llenar un campo: siempre con punto, aunque el teléfono use coma (en español de España "150,00" se leería 15,000). */
    fun paraCampo(x: Double): String = String.format(Locale.US, "%.2f", x)

    /** "2345.00" → "2345", para seguir escribiendo sin tener que borrar los centavos. */
    fun sinCentavosEnCero(limpio: String): String = limpio.removeSuffix(".00")

    /** "2345.5" → "2,345.5". */
    fun conComas(limpio: String): String = buildString {
        val enteros = enteros(limpio)
        limpio.forEachIndexed { i, c ->
            if (comaAntesDe(i, enteros)) append(',')
            append(c)
        }
    }

    /** Dónde queda el cursor en el texto con comas si en el limpio está en [pos]. */
    fun aConComas(limpio: String, pos: Int): Int = pos + (1 until pos).count { comaAntesDe(it, enteros(limpio)) }

    /** Al revés: dónde queda en el limpio si en el texto con comas está en [pos]. */
    fun aLimpio(limpio: String, pos: Int): Int = (limpio.length downTo 0).first { aConComas(limpio, it) <= pos }

    private fun enteros(limpio: String) = limpio.indexOf('.').let { if (it < 0) limpio.length else it }
    private fun comaAntesDe(i: Int, enteros: Int) = i in 1 until enteros && (enteros - i) % 3 == 0
    private fun Char.isAsciiDigit() = this in '0'..'9'
}
