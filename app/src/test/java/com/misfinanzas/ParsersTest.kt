package com.misfinanzas

import com.misfinanzas.data.Transaccion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Textos con el formato exacto de cada app (comercios, montos y dígitos inventados). */
class ParsersTest {
    private fun assertPago(p: Pago?, comercio: String, monto: Double, tarjeta: String, tipo: String = Tipos.GASTO) {
        requireNotNull(p) { "no se reconoció" }
        assertEquals(comercio, p.comercio)
        assertEquals(monto, p.monto, 0.001)
        assertEquals(tarjeta, p.tarjeta)
        assertEquals(tipo, p.tipo)
    }

    @Test
    fun wallet() {
        assertPago(WalletParser.parse("SUSHI CENTRO", "MXN450.50 con Rappicard ••1234"), "SUSHI CENTRO", 450.50, "Rappicard")
        assertPago(WalletParser.parse("OXXO CENTRO", "MXN120.00 con Nu Mastercard Gold ••5678"), "OXXO CENTRO", 120.0, "Nu")
        assertPago(WalletParser.parse("7 ELEVEN T1234        CEN", "MXN50.00 con BBVA TDC ••4321"), "7 ELEVEN T1234 CEN", 50.0, "BBVA Crédito")
        assertPago(WalletParser.parse("LIVERPOOL", "MXN1,234.50 con Visa ••1111"), "LIVERPOOL", 1234.50, "Visa")
        assertNull(WalletParser.parse("Preparando tu recibo", "Agregaremos la ubicación a tu recibo"))
    }

    @Test
    fun bbva() {
        assertPago(
            BbvaParser.parse("Compra con TDC", "COMPRA TDC EN 7 ELEVEN T1234 \$50.00 03 noviembre 20:34h"),
            "7 ELEVEN T1234", 50.0, "BBVA Crédito",
        )
        assertPago(
            BbvaParser.parse(
                "Aviso de cargo en tu cuenta",
                "Tienes un cargo a tu cuenta *1234 de \$3,000.00. Esta información te ayuda a tener control en tus finanzas. Abre para más detalles. 13 de noviembre de 2026, 07:57 h",
            ),
            "Cargo a cuenta *1234", 3000.0, "BBVA Débito", Tipos.TRANSFERENCIA,
        )
        assertPago(
            BbvaParser.parse(
                "Recibiste un abono en tu cuenta",
                "Tienes un abono a tu cuenta *1234 de \$1,000.00. Esta información te ayuda a tener control en tus finanzas. Abre para más detalles. 05 de noviembre de 2026, 10:21 h",
            ),
            "Abono a cuenta *1234", 1000.0, "BBVA Débito", Tipos.INGRESO,
        )
        assertPago(BbvaParser.parse("BBVA", "Abono a tu cuenta *51234 de \$10,000.00 "), "Abono a cuenta *1234", 10000.0, "BBVA Débito", Tipos.INGRESO)
        assertNull(BbvaParser.parse("Sí a avanzar en tus finanzas 🎉", "¡Enhorabuena por tu incremento de línea en tu TDC BBVA! Y para celebrar, tienes un 13% de descuento disponible."))
        assertNull(BbvaParser.parse("Hasta \$9,000 bonificados 🎉", "Este Buen Fin, compra en línea y recibe de cada tienda hasta el 25% de vuelta."))
    }

    @Test
    fun bbvaDebito() {
        // Pagar la tarjeta de Mercado Pago no es gasto; una compra normal con débito sí.
        assertPago(
            BbvaParser.parse("Compra con TDD", "Compra con TDD 1234 en MERPAGO*TARJETADE \$1,500.00 27 noviembre 09:00h"),
            "MERPAGO*TARJETADE", 1500.0, "BBVA Débito", Tipos.TRANSFERENCIA,
        )
        assertPago(
            BbvaParser.parse("Compra con TDD", "Compra con TDD 1234 en OXXO CENTRO \$30.00 27 noviembre 09:00h"),
            "OXXO CENTRO", 30.0, "BBVA Débito",
        )
        assertPago(
            BbvaParser.parse("Compra con TDC", "Compra con TDC 4321 en MERPAGO*CAFESOL \$400.00 13 diciembre 12:00h"),
            "MERPAGO*CAFESOL", 400.0, "BBVA Crédito",
        )
    }

    @Test
    fun ruido() {
        fun destino(titulo: String, texto: String) = Ruido.destino(titulo, texto)
        assertEquals(Ruido.Destino.DESCARTAR, destino("RappiCard:", "Para validar tu compra ingresa el código: 123456"))
        listOf(
            "123456 es tu código de verificación", "Tu clave dinámica es 123456", "Código: 123 456", "Tu registro fue exitoso. Código 123456",
            "Tu código para autorizar la compra por \$500.00 en LUNA es 123456", "Recibiste un código: 1234", "Tu CVV dinámico es 123",
            "Ingresa 123456 para continuar", "Tu NIP temporal es 1234",
        ).forEach { assertEquals(it, Ruido.Destino.DESCARTAR, destino("Banco", it)) }
        listOf(
            "Compra aprobada por \$500.00. Código de autorización 123456", "Enviaste \$200.00. Clave de rastreo 12345678",
            "Recibiste una transferencia SPEI de \$300.00, referencia 1234567",
        ).forEach { assertEquals(it, Ruido.Destino.REVISAR, destino("Banco", it)) }
        listOf(
            "Recibimos tu pago por \$1,200.00" to "¡Muchas gracias! Con tu pago a tiempo mantienes un buen historial.",
            "Recibiste un abono en tu tarjeta" to "Tienes un abono a tu tarjeta *4321 de \$1,300.00. Esta información te ayuda.",
            "RappiCard" to "Tu pago de \$1,400.00 a tu Rappicard fue exitoso 🎉.",
            "Pagaste \$ 1,500.00 a tu tarjeta de crédito" to "¡Cubriste el total y liberaste límite!",
            "Notificacion" to "Deposito SPEI 123456 COSTCO BANAMEX 123 monto \$1,600.00 el 27/11/26 09:00:00 AM. Auto. 123456",
            "Compra rechazada por \$100.00" to "Rechazamos una compra en COMERCIO EJEMPLO con tu tarjeta con terminación 5678.",
            "McDonald's con 63% OFF" to "Pide 2 McMuffin Salchicha + Café por solo \$69.",
            "💙 Más tranquilidad para tus planes" to "Tu préstamo BBVA podría ayudarte a pagar menos intereses.",
        ).forEach { (t, x) -> assertEquals(t, Ruido.Destino.IGNORAR, destino(t, x)) }
        // Lo que parezca un movimiento, o no se sepa qué es, se queda para revisar.
        listOf(
            "Pagaste \$250 en CFE" to "Ganaste 5% de cashback",
            "Transferencia enviada" to "Enviaste \$300.00 a Ana",
            "Compra con tarjeta" to "Compra por \$99.00 con 10% de descuento",
            "Tienes un recibo que vence hoy" to "Paga ahora \$ 500 a Telcel.",
        ).forEach { (t, x) -> assertEquals(t, Ruido.Destino.REVISAR, destino(t, x)) }
    }

    @Test
    fun mercadoPago() {
        assertPago(
            MercadoPagoParser.parse("Compra por \$ 1,500 fue aprobada", "Ve los detalles de tu compra en CHOPO 1234 HEB CENTRO aquí."),
            "CHOPO 1234 HEB CENTRO", 1500.0, "Mercado Pago",
        )
        assertPago(MercadoPagoParser.parse("MERPAGO*TELCEL te devolvió \$25", "Para más detalles, entra aquí."), "MERPAGO*TELCEL", 25.0, "Mercado Pago", Tipos.INGRESO)
        assertNull(MercadoPagoParser.parse("¡No te olvides de tus \$ 10,000!💸", "Recuerda que tú eliges en cuántos meses quieres pagar"))
        assertNull(MercadoPagoParser.parse("Llegó un recibo que vence el 22 de noviembre", "Ya puedes programar o hacer tu pago de \$ 300 a Telcel."))
    }

    @Test
    fun nu() {
        assertPago(
            NuParser.parse("Compra aprobada por \$200.00", "Compraste en CARLS JR CENTRO con tu tarjeta con terminación 5678 por \$200.00."),
            "CARLS JR CENTRO", 200.0, "Nu",
        )
        assertPago(
            NuParser.parse("Devolución por \$100.00", "Recibiste una devolución de RECARGAS CENTRO a tu tarjeta con terminación 1234 por \$100.00."),
            "RECARGAS CENTRO", 100.0, "Nu", Tipos.INGRESO,
        )
        assertNull(NuParser.parse("Con \$200 puedes tener más crédito", "Empieza a ahorrar en una Cajita, aumenta tu línea de crédito y gana más poder de compra."))
    }

    @Test
    fun rappi() {
        assertPago(RappiParser.parse("Realizaste una compra 🤑", "Pagaste \$50.00 en Oxxo con tu RappiCard digital."), "Oxxo", 50.0, "Rappicard")
        assertPago(
            RappiParser.parse("Se realizó una compra 🤑", "COMERCIO EJEMPLO usó \$300.00 para pre-autorizar una compra con tu RappiCard digital."),
            "COMERCIO EJEMPLO", 300.0, "Rappicard",
        )
        assertNull(RappiParser.parse("KFC 6 tiras \$229", "Pide ya"))
    }

    @Test
    fun banamex() {
        assertPago(
            BanamexParser.parse("Notificacion", "Retiro/Compra TAQUERIA CENTRO  SN COSTCO BANAMEX123 monto \$100.00 el 07/11/26 08:41:24 PM. Auto. 123456"),
            "TAQUERIA CENTRO SN", 100.0, "Banamex",
        )
        assertPago(
            BanamexParser.parse("Notificacion", "Retiro/Compra COSTCO CENTRO    GEN COSTCO BANAMEX123 monto \$800.50 el 08/11/26 07:37:45 PM. Auto. 654321"),
            "COSTCO CENTRO GEN", 800.50, "Banamex",
        )
    }

    @Test
    fun fuentesPorPaquete() {
        assertEquals(WalletParser, Fuentes.para("com.google.android.apps.walletnfcrel"))
        assertEquals(BbvaParser, Fuentes.para("com.bancomer.mbanking"))
        assertEquals(MercadoPagoParser, Fuentes.para("com.mercadopago.wallet"))
        assertEquals(NuParser, Fuentes.para("com.nu.production"))
        assertEquals(RappiParser, Fuentes.para("com.grability.rappi"))
        assertEquals(BanamexParser, Fuentes.para("com.citibanamex.banamexmobile"))
        assertNull(Fuentes.para("com.whatsapp"))
    }

    @Test
    fun clavesDeBancoLlevanLaHora() {
        // Dos recargas iguales de Mercado Pago en días distintos traen el mismo texto: deben ser dos llaves.
        val t = "Compra por \$ 25 fue aprobada"
        val x = "Ve los detalles de tu compra en MERPAGO*TELCEL aquí."
        val a = Claves.de("mercadopago", "k", t, x, 1_000_000L)
        val b = Claves.de("mercadopago", "k", t, x, 2_000_000L)
        assertNotEquals(a, b)
        assertEquals("mercadopago|$t|$x|1000000", a)
        // La parte sin hora es la llave vieja, con la que se reconocen los movimientos anteriores.
        assertEquals(Claves.de("mercadopago", "k", t, x), a.substringBeforeLast('|'))
        // Wallet no cambia: solo su key.
        assertEquals("wallet|k", Claves.de("wallet", "k", t, x, 1_000_000L))
    }

    @Test
    fun clavesWalletIgnoranActualizaciones() {
        // La misma notificación de Wallet, antes y después de que le cambie el nombre al comercio.
        val a = "wallet|0|com.google.android.apps.walletnfcrel|1001|-100000000|10000|1790000000000|PIZZERIA CENTR|MXN300.00 con Rappicard ••1234"
        val b = "wallet|0|com.google.android.apps.walletnfcrel|1001|-100000000|10000|1790000300000|Pizzeria Centro|MXN300.00 con Rappicard ••1234"
        assertEquals(Claves.migrar(a), Claves.migrar(b))
        assertEquals("wallet|0|com.google.android.apps.walletnfcrel|1001|-100000000|10000", Claves.migrar(a))
        assertEquals(Claves.migrar(a), Claves.de("wallet", "0|com.google.android.apps.walletnfcrel|1001|-100000000|10000", "x", "y"))
        // Los bancos se distinguen por el texto.
        assertEquals(
            "bbva|Compra con TDC|COMPRA TDC EN X \$1.00",
            Claves.migrar("bbva|0|com.bancomer.mbanking|1|tag|10|123|Compra con TDC|COMPRA TDC EN X \$1.00"),
        )
    }

    @Test
    fun gemelas() {
        assertTrue(Gemelas.mismoBanco("Visa", "BBVA Débito"))
        assertTrue(Gemelas.mismoBanco("BBVA Crédito", "BBVA Débito"))
        assertFalse(Gemelas.mismoBanco("Nu", "BBVA Crédito"))
        assertFalse(Gemelas.mismoBanco("Rappicard", "Nu"))
        assertEquals("BBVA Débito", Gemelas.mejorTarjeta("Visa", "BBVA Débito"))
        assertEquals("Rappicard", Gemelas.mejorTarjeta("Rappicard", "Rappicard"))
        assertEquals(Tipos.GASTO, Gemelas.mejorTipo(Tipos.TRANSFERENCIA, Tipos.GASTO))
        assertEquals(Tipos.INGRESO, Gemelas.mejorTipo(Tipos.INGRESO, Tipos.INGRESO))
    }

    /** Wallet y el banco casi nunca escriben igual el nombre del comercio. */
    @Test
    fun mismoComercio() {
        listOf(
            "OXXO CENTRO MTZ" to "Oxxo",
            "PASTELERIA LUNA" to "REST PASTELERIALUNA",
            "H-E-B" to "HEB",
            "7 ELEVEN T1234" to "7 Eleven",
            "CLINICA EJEMPLO DE" to "CLINICA EJEMPLO DE MEXICO",
            "CARLS JR CENTRO I" to "Carls Jr",
            "WUZIPAY*TACOS LUNA" to "WUZIPAY TACOS LUNA",
            "HEB CENTRO" to "H-E-B",
        ).forEach { (a, b) -> assertTrue("$a ≈ $b", Gemelas.mismoComercio(a, b)) }
        listOf(
            "OXXO CENTRO" to "7 Eleven",
            "REST CAFE SOL" to "REST PASTELERIALUNA",
            "CLIP MX*REST LUNA" to "CLIP MX*GAS SERVICIO T",
            "CAFFENIO" to "Starbucks",
        ).forEach { (a, b) -> assertFalse("$a ≠ $b", Gemelas.mismoComercio(a, b)) }
    }

    @Test
    fun gemelasConRetraso() {
        val hora = 3_600_000L
        val bbva = Transaccion(
            monto = 2000.00, comercio = "CLINICA EJEMPLO DE", tarjeta = Tarjetas.BBVA_CREDITO,
            fecha = 0L, categoria = "Otros", fuente = "bbva",
        )
        // Wallet avisó 12 h (y hasta un día) después: es la misma compra.
        assertTrue(Gemelas.sonGemelas(bbva, "BBVA TDC", "CLINICA EJEMPLO DE MEXICO", 12 * hora))
        assertTrue(Gemelas.sonGemelas(bbva, "BBVA TDC", "Clinica Ejemplo", 30 * hora))
        // Mismo monto, otro comercio, horas después: son dos compras.
        assertFalse(Gemelas.sonGemelas(bbva, "BBVA TDC", "Liverpool", 3 * hora))
        // Casi al mismo tiempo basta con monto y banco (Wallet a veces pone otro nombre).
        assertTrue(Gemelas.sonGemelas(bbva, "BBVA TDC", "Liverpool", 5 * 60_000L))
        assertTrue(Gemelas.VENTANA_MS < 49 * hora)
    }

    @Test
    fun categorias() {
        val esperadas = mapOf(
            "SUSHI CENTRO" to "Comida",
            "TAQUERIA CENTRO" to "Comida",
            "PIZZERIA CENTRO" to "Comida",
            "CARLS JR CENTRO" to "Comida",
            "STARBUCKS COFFEE" to "Comida",
            "CLIP MX*GAS SERVICIO T" to "Gasolina",
            "OXXO CENTRO" to "Tienditas",
            "7 ELEVEN T1234" to "Tienditas",
            "CHOPO 1234 HEB CENTRO" to "Salud",
            "FARMACIA GUADALAJARA" to "Salud",
            "F AHORRO SUC 12" to "Salud",
            "RADIOMOVIL DIPSA S.A. DE C.V." to "Servicios",
            "PAYPAL SPOTIFY P D" to "Entretenimiento",
            // Nombres tal como vienen en los estados de cuenta.
            "RAPPI" to "Comida",
            "DLO*SERV UBER EATS" to "Comida",
            "DLO*UBER" to "Transporte",
            "PAYPAL *UBRPAGOSMEX" to "Transporte",
            "TH CENTRO" to "Comida",
            "PAYPAL *GOOGLE SUPERCE" to "Apps y juegos",
            "PAY PAL GOOGLE ROBLOX" to "Apps y juegos",
            "PAY PAL*GOOGLE GOOGLE" to "Apps y juegos",
            "PAYPAL*GOOGLESUPERCELL" to "Apps y juegos",
            "PAYPAL GOOGLEGOOGLEONE" to "Servicios",
            "Google YouTubePremium" to "Entretenimiento",
            "SUPERCENTER CENTRO" to "Súper",
            "PAYPAL *TIKTOK SHOP" to "Compras",
            "GASOL SERVICIO CENTRO" to "Gasolina",
            "AUTOPISTA CENTRO" to "Transporte",
            "SUPERBOLETOSMEX COM" to "Entretenimiento",
            "OXXO GAS" to "Gasolina",
            "CAFE AEROGAS" to "Comida",
            "7ELEVEN T1234" to "Tienditas",
            "SERV ARCO CENTRO" to "Gasolina",
            "CLIP MX*REST LUNA" to "Comida",
            "MC DONALD S CENTRO" to "Comida",
            "Mercado Pago (comercio no especificado)" to "Otros",
            "COMERCIO DESCONOCIDO" to "Otros",
        )
        esperadas.forEach { (comercio, cat) -> assertEquals(comercio, cat, Categorias.adivinar(comercio)) }
    }

    @Test
    fun codigosQueParecenMovimientos() {
        listOf(
            "Tu clave para autorizar la transferencia es 123456", "Usa la clave 482913 para confirmar tu transferencia SPEI de \$2,000.00",
            "Tu contraseña de un solo uso para tu compra por \$350.00 es 903211", "Ingresa 556677 para autorizar tu retiro sin tarjeta",
            "Tu PIN de retiro es 4821", "123456 es tu clave para autorizar el cargo", "Tu código de autorización es 123456 para tu compra por \$500.00",
        ).forEach { assertEquals(it, Ruido.Destino.DESCARTAR, Ruido.destino("Banco", it)) }
        listOf(
            "Cargo por \$1,500.00 en LUNA. Código de autorización 123456", "Retiro de \$500.00 en cajero. Código de autorización: 123456",
            "Transferencia SPEI de \$1500 con clave de rastreo 12345678", "Retiro de \$500.00 con tu tarjeta 1234 y NIP",
            "Depósito SPEI por \$300.00. Clave de rastreo: 87654321",
        ).forEach { assertEquals(it, Ruido.Destino.REVISAR, Ruido.destino("Banco", it)) }
    }

    @Test
    fun palabrasQueCaianEnOtraCategoria() {
        mapOf(
            "SAMSUNG STORE" to "Otros", "T-MOBILE" to "Otros", "EL AGUACATE" to "Otros", "OXXO SAN PABLO" to "Tienditas", "OFFICE MAX" to "Otros", "TALLER ZARAGOZA" to "Otros",
            "SAMS CLUB" to "Súper", "MOBIL 123" to "Gasolina", "AGUA Y DRENAJE" to "Servicios", "FARMACIA SAN PABLO" to "Salud", "ZARA CENTRO" to "Compras", "HBO MAX" to "Entretenimiento",
            "COMISION FEDERAL DE ELECTRICIDAD" to "Servicios",
        ).forEach { (c, esperada) -> assertEquals(c, esperada, Categorias.adivinar(c)) }
    }

    @Test
    fun elCampoDeMontoNoDependeDelIdioma() {
        val antes = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("es", "ES"))
            assertEquals("150.00", Montos.paraCampo(150.0))
        } finally { java.util.Locale.setDefault(antes) }
    }
}
