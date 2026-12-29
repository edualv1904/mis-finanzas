package com.misfinanzas

import com.misfinanzas.data.NotificacionCruda
import com.misfinanzas.data.Transaccion

/**
 * Lo que se alcanza a entender de un aviso que ningún parser supo leer, para llenar el formulario.
 * Aquí se vale adivinar (los parsers no pueden): tú lo revisas antes de guardar.
 */
object Borrador {
    private val pesos = Regex("""(?<![\p{L}\d])(US|USD|MXN|MX)?\s?\$\s?([\d,]+(?:\.\d{1,2})?)(?:\s?(USD|d[oó]lares))?|\bMXN\s?([\d,]+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)

    /** "en", "a", "de"… y luego el nombre, hasta donde empieza otra cosa. */
    private const val FIN = """(?=\s+(?:con|por|desde|el|usando|a\s+las|monto|fue|se|de\s+\$)(?!\p{L})|\s*[$\n.,;!]|\s*$)"""
    private val lugares = listOf(
        Regex("""(?:compra(?:ste)?|pag(?:o|aste)|cargo|consumo|retiro|retiraste)(?!\p{L})[^\n]*?\s+en\s+(?!tu(?!\p{L})|la\s+app)([^\n]{2,40}?)$FIN""", RegexOption.IGNORE_CASE),
        Regex("""(?:enviaste|transferiste|transferencia|pagaste|dep[oó]sito)(?!\p{L})[^\n]*?\s+a\s+(?!tu(?!\p{L}))([^\n]{2,40}?)$FIN""", RegexOption.IGNORE_CASE),
        Regex("""(?:recibiste|transferencia|dep[oó]sito|devoluci[oó]n|reembolso)(?!\p{L})[^\n]*?\s+de\s+(?!tu(?!\p{L})|\$|\d)([^\n]{2,40}?)$FIN""", RegexOption.IGNORE_CASE),
    )

    /** Null si no hay ninguno, si hay varios distintos (no se sabe cuál es) o si está en dólares: lo pones tú. */
    fun monto(texto: String): Double? {
        val m = pesos.findAll(texto).toList()
        if (m.any { it.groupValues[1].uppercase().startsWith("US") || it.groupValues[3].isNotEmpty() }) return null
        return m.mapNotNull { it.groupValues[2].ifEmpty { it.groupValues[4] }.replace(",", "").toDoubleOrNull() }
            .filter { it > 0 }.distinct().singleOrNull()
    }

    fun comercio(texto: String): String =
        lugares.firstNotNullOfOrNull { it.find(texto)?.groupValues?.get(1) }?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()

    fun tarjeta(fuente: String, texto: String): String = when (fuente) {
        NuParser.id -> Tarjetas.NU
        RappiParser.id -> Tarjetas.RAPPICARD
        BanamexParser.id -> Tarjetas.BANAMEX
        MercadoPagoParser.id -> Tarjetas.MERCADO_PAGO
        BbvaParser.id -> if (Regex("""\bTDC\b|cr[eé]dito""", RegexOption.IGNORE_CASE).containsMatchIn(texto)) Tarjetas.BBVA_CREDITO else Tarjetas.BBVA_DEBITO
        else -> "Efectivo"
    }

    private val tipos = listOf(
        Tipos.TRANSFERENCIA to Regex("""\b(?:enviaste|transferiste|transferencia\s+(?:enviada|exitosa|realizada))(?!\p{L})""", RegexOption.IGNORE_CASE),
        Tipos.INGRESO to Regex("""\b(?:recibiste|te\s+(?:enviaron|transfirieron|depositaron)|devoluci[oó]n|reembolso|transferencia\s+recibida)(?!\p{L})""", RegexOption.IGNORE_CASE),
        Tipos.GASTO to Regex("""\b(?:compra(?:ste)?|consumo|cargo)(?!\p{L})""", RegexOption.IGNORE_CASE),
    )

    /** Qué parece ser, para resaltar su botón. Null si no lo dice o si dice varias cosas ("devolución de tu compra"). */
    fun tipo(texto: String): String? = tipos.filter { it.second.containsMatchIn(texto) }.singleOrNull()?.first

    /** El monto queda en 0 si no se encontró. */
    fun de(n: NotificacionCruda, tipo: String): Transaccion {
        val fuente = Fuentes.para(n.paquete)
        val todo = "${n.titulo}\n${n.texto}"
        // Si mientras tanto la app aprendió a leerlo, se usa eso.
        val pago = fuente?.parse(n.titulo, n.texto)
        val comercio = pago?.comercio ?: comercio(todo)
        return Transaccion(
            monto = pago?.monto?.takeIf { pago.moneda == "MXN" } ?: monto(todo) ?: 0.0,
            comercio = comercio,
            tarjeta = pago?.tarjeta ?: tarjeta(fuente?.id.orEmpty(), todo),
            fecha = n.fecha,
            categoria = Categorias.adivinar(comercio),
            fuente = fuente?.id ?: "manual",
            claveUnica = clave(n),
            tipo = tipo,
        )
    }

    fun clave(n: NotificacionCruda) = Claves.de(Fuentes.para(n.paquete)?.id ?: n.paquete, sbnKey = "", n.titulo, n.texto, n.fecha)
}
