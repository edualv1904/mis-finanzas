package com.misfinanzas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Lo que se adivina de un aviso desconocido. Textos inventados. */
class BorradorTest {
    @Test
    fun montos() {
        assertEquals(1234.5, Borrador.monto("Tu pago de $1,234.50 quedó listo")!!, 0.001)
        assertEquals(80.0, Borrador.monto("Pago por MXN 80 aprobado")!!, 0.001)
        assertEquals("repetido en título y texto", 99.0, Borrador.monto("Compra por $99\nPagaste $99.00 en LUNA")!!, 0.001)
        assertNull("no se sabe cuál", Borrador.monto("Pagaste $99. Te quedan $500"))
        assertNull("dólares", Borrador.monto("Compra por US$25.00"))
        assertNull(Borrador.monto("Compra por $25.00 USD"))
        assertNull(Borrador.monto("Tu tarjeta 1234 está lista"))
    }

    @Test
    fun tipoSoloSiEsClaro() {
        assertEquals(Tipos.TRANSFERENCIA, Borrador.tipo("Enviaste $350.00 a ANA SOL"))
        assertEquals(Tipos.INGRESO, Borrador.tipo("Recibiste una transferencia de ANA SOL"))
        assertEquals(Tipos.GASTO, Borrador.tipo("Compra aprobada en CAFE LUNA por $80.00"))
        assertNull("dice dos cosas", Borrador.tipo("Devolución de tu compra en CAFE LUNA"))
        assertNull(Borrador.tipo("Tu tarjeta está lista"))
    }

    @Test
    fun comercios() {
        assertEquals("CAFE LUNA", Borrador.comercio("Compra aprobada en CAFE LUNA por $80.00"))
        assertEquals("CAFE LUNA", Borrador.comercio("Hiciste un pago de $80.00 en CAFE LUNA."))
        assertEquals("ANA SOL", Borrador.comercio("Enviaste $350.00 a ANA SOL desde tu cuenta"))
        assertEquals("ANA SOL", Borrador.comercio("Recibiste una transferencia de ANA SOL por $350.00"))
        assertEquals("", Borrador.comercio("Tienes un cargo en tu cuenta de $80.00"))
        assertEquals("", Borrador.comercio("Hola, qué tal"))
    }

    @Test
    fun tarjetas() {
        assertEquals(Tarjetas.BBVA_CREDITO, Borrador.tarjeta("bbva", "Pago con tu tarjeta de crédito"))
        assertEquals(Tarjetas.BBVA_DEBITO, Borrador.tarjeta("bbva", "Retiro sin tarjeta"))
        assertEquals(Tarjetas.NU, Borrador.tarjeta("nu", ""))
    }
}
