package com.misfinanzas

object Categorias {
    const val INTERESES = "Intereses y comisiones"

    /** Compras dentro de apps, juegos y transmisiones en vivo: la que tiene tope mensual (ver [Topes]). */
    const val APPS = "Apps y juegos"

    /** OXXO, 7-Eleven y parecidas: aparte de "Súper" para ver cuánto se va en compras chicas. */
    const val TIENDITAS = "Tienditas"

    val todas = listOf(
        "Comida", "Súper", TIENDITAS, "Transporte", "Gasolina", "Entretenimiento", APPS, "Compras", "Salud", "Servicios",
        // Solo la usan los movimientos cargados de estados de cuenta (intereses, IVA y comisiones).
        INTERESES, "Otros",
    )

    // El orden importa: "OXXO GAS" va a Gasolina antes que OXXO a Tienditas, y "CHOPO ... HEB" a Salud antes que HEB a Súper.
    // Agrega aquí los comercios que uses seguido (en MAYÚSCULAS, separados por |).
    // Apps y juegos va primero: "GOOGLE SUPERCE" no debe caer en Súper ni Google One (Servicios) aquí.
    private val reglas = listOf(
        "Apps y juegos" to Regex("""SUPERCELL|GOOGLE ?SUPERCE|ROBLOX|TIKTOK(?! ?SHOP)|STEAM|PLAYSTATION|XBOX|NINTENDO|GOOGLE PLAY|GOOGLE ?GOOGLE(?!ONE)|^GOOGLE$"""),
        "Gasolina" to Regex("""\bGAS\b|GASOL\b|GASOLIN|PEMEX|SHELL|\bBP\b|\bMOBIL\b|G500|\bARCO\b"""),
        "Tienditas" to Regex("""OXXO|7.?ELEVEN|CIRCLE K"""),
        "Comida" to Regex("""RAPPI|UBER ?EATS|TIM HORTONS|^TH |LITTLE CAES|HELADOS|POSTRERIA|DAIRY QUEEN|MARISCOS|RAMEN|SUSHI|TACO|TAQUER|\bREST|CAFE|COFFEE|CAFFENIO|STARBUCKS|PIZZ|CARLS|CARL'S|FAST FOOD|ENSALAD|CAKE|PASTEL|PANADER|VENDING|BURGER|POLLO|WINGS|KFC|MC ?DONALD|WENDYS|SUBWAY|SNACK|ANTOJITO|BIRRIA|ALIMENTOS|DOMINO|LITTLE CAESAR|TORTAS|COCINA|BAR\b|DELI"""),
        "Salud" to Regex("""CHOPO|FARMACIA|\bFARM\b|\bF AHORRO|SIMILARES|BENAVIDES|DEL AHORRO|(?<!OXXO )SAN PABLO|HOSPITAL|DOCTOR|LABORATORIO"""),
        "Súper" to Regex("""ABARROT|CARNES|WALMART|WAL-MART|SORIANA|CHEDRAUI|COSTCO|SAMS(?!UNG)|SAM'S|\bHEB\b|H-E-B|LA COMER|BODEGA|SUPER(?!CE\b|CELL|BOLETOS)|CITY MARKET|FRESKO|ALSUPER|EXTRA"""),
        "Transporte" to Regex("""UBR|AUTOPISTA|UBER|DIDI|CABIFY|METRO|ESTACIONAMIENTO|PARKING|CASETA|IAVE|\bTAG\b"""),
        "Entretenimiento" to Regex("""CRUNCHYROLL|CINE|CINEPOLIS|CINEMEX|SPOTIFY|NETFLIX|DISNEY|HBO|(?<!OFFICE )(?<!OFFICE)MAX\b|YOUTUBE|TICKETMASTER|SUPERBOLETOS"""),
        "Servicios" to Regex("""PAGO DE SERVICIOS|NATURGY|BUR[OÓ] DE CR|TELCEL|RADIOMOVIL|DIPSA|AT&T|IZZI|TOTALPLAY|TELMEX|MEGACABLE|CFE|COMISION FEDERAL|AGUA(?!CATE)|GOOGLEONE|GOOGLE ONE|ICLOUD|APPLE\.COM"""),
        "Compras" to Regex("""FERRE|MINISO|LIVERPOOL|PALACIO|AMAZON|MERCADO ?LIBRE|SEARS|COPPEL|\bZARA\b|H&M|NIKE|ADIDAS|SUBURBIA|HOME DEPOT|TIKTOK ?SHOP|PERFUMES|TENIS"""),
    )

    /** Pedidos a domicilio (siguen en "Comida"); los cuenta el tope de [Topes.DOMICILIO]. */
    private val domicilio = Regex("""RAPPI|UBER ?EATS|DIDI ?FOOD""")

    fun esDomicilio(comercio: String) = domicilio.containsMatchIn(comercio.uppercase())

    fun adivinar(comercio: String): String {
        val c = comercio.uppercase()
        return reglas.firstOrNull { it.second.containsMatchIn(c) }?.first ?: "Otros"
    }
}
