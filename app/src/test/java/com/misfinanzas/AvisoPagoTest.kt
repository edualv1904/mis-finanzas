package com.misfinanzas

import com.misfinanzas.EstadosTarjeta.Estado
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AvisoPagoTest {
    private val aclaracion = "solo lo que vio la app, revisa tu banco"

    @Test
    fun usaElMontoDelBancoYNoLoRegistrado() {
        val texto = AvisoPago.texto("Vence hoy", Estado(8000.5, 0.0), registrado = 9000.0)!!
        assertTrue(texto, texto.startsWith("Vence hoy"))
        assertTrue(texto, texto.contains("8,000.50"))
        assertFalse(texto, texto.contains("9,000"))
        assertFalse(texto, texto.contains(aclaracion))
    }

    @Test
    fun restaLoAbonado() {
        val texto = AvisoPago.texto("Vence en 3 días (4)", Estado(5000.0, 1200.5), registrado = 9000.0)!!
        assertTrue(texto, texto.contains("faltan $3,799.50 de $5,000.00"))
    }

    @Test
    fun sinMontoDelBancoMuestraLoRegistradoYLoAclara() {
        val texto = AvisoPago.texto("Vence hoy", null, registrado = 1234.5)!!
        assertTrue(texto, texto.contains("1,234.50"))
        assertTrue(texto, texto.contains(aclaracion))
    }

    /** Que la app no haya visto compras no prueba que no se deba nada. */
    @Test
    fun sinMontoDelBancoNiComprasSigueAvisando() {
        assertTrue(AvisoPago.texto("Vence hoy", null, registrado = 0.0)!!.contains(aclaracion))
    }

    @Test
    fun siYaNoFaltaNadaNoAvisa() {
        assertNull(AvisoPago.texto("Vence hoy", Estado(5000.0, 5000.0), registrado = 9000.0))
        assertNull(AvisoPago.texto("Vence hoy", Estado(5000.0, 6000.0), registrado = 9000.0))
        assertNull(AvisoPago.texto("Vence hoy", Estado(0.0, 0.0), registrado = 9000.0))
        assertNull(AvisoPago.texto("Vence hoy", Estado(0.3, 0.1 + 0.2 - 1e-9), registrado = 9000.0))
    }

    @Test
    fun faltaUnCentavoTodaviaAvisa() {
        assertEquals(0.01, Estado(100.0, 99.99).falta, 1e-6)
        assertTrue(AvisoPago.texto("Vence hoy", Estado(100.0, 99.99), registrado = 0.0)!!.contains("0.01"))
    }

    @Test
    fun avisaUnaVezPorEtapaAunqueSeSalteDias() {
        // La revisión del día 3 no corrió: avisa cuando faltan 2.
        assertTrue(AvisoPago.toca(2, 3, etapaAvisada = 0))
        assertFalse(AvisoPago.toca(1, 3, etapaAvisada = 1))
        assertTrue(AvisoPago.toca(0, 3, etapaAvisada = 1))
        assertFalse(AvisoPago.toca(0, 3, etapaAvisada = 2))
        // Vencida y sin pagar: una vez, hasta 3 días después.
        assertTrue(AvisoPago.toca(-1, 3, etapaAvisada = 2))
        assertFalse(AvisoPago.toca(-2, 3, etapaAvisada = 3))
        assertFalse(AvisoPago.toca(-4, 3, etapaAvisada = 0))
        assertFalse(AvisoPago.toca(4, 3, etapaAvisada = 0))
        assertEquals("Venció ayer (4)", AvisoPago.cuando(-1, 4))
    }

    @Test
    fun rojoCercaOVencida() {
        assertTrue(AvisoPago.urge(0, 3, 100.0))
        assertTrue(AvisoPago.urge(3, 3, 100.0))
        assertFalse(AvisoPago.urge(4, 3, 100.0))
        assertTrue("vencida", AvisoPago.urge(-1, 3, 100.0))
        assertFalse("vencida sin nada que pagar", AvisoPago.urge(-1, 3, 0.0))
    }
}
