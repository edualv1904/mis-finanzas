package com.misfinanzas

import com.misfinanzas.data.Transaccion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopesTest {
    private fun gasto(comercio: String, monto: Double, categoria: String = Categorias.adivinar(comercio), miParte: Double? = null, tipo: String = Tipos.GASTO) =
        Transaccion(monto = monto, moneda = "MXN", comercio = comercio, tarjeta = "Nu", fecha = 0L, categoria = categoria,
            fuente = "nu", claveUnica = null, nota = "", tipo = tipo, miParte = miParte)

    @Test
    fun nivelSegunElTope() {
        assertEquals(0, Topes.nivel(799.99, 1000.0))
        assertEquals(80, Topes.nivel(800.0, 1000.0))
        assertEquals(100, Topes.nivel(1000.0, 1000.0))
        assertEquals(0, Topes.nivel(5000.0, 0.0))
    }

    @Test
    fun el80SoloAvisaUnaVezYPasadoElTopeCadaCompra() {
        val t = Topes.APPS
        assertNull(Topes.aviso(t, 500.0, 1000.0, 0, "Roblox", 130.0))
        assertEquals(80, Topes.aviso(t, 850.0, 1000.0, 0, "Roblox", 130.0)?.nivel)
        assertNull(Topes.aviso(t, 900.0, 1000.0, 80, "Roblox", 50.0))
        val pasado = Topes.aviso(t, 1130.0, 1000.0, 100, "Roblox", 130.0)
        assertNotNull(pasado)
        assertTrue(pasado!!.texto.contains("130.00"))
    }

    @Test
    fun totalesPorTope() {
        val mes = listOf(
            gasto("Roblox", 200.0),
            gasto("PAYPAL*GOOGLESUPERCELL", 100.0),
            gasto("Rappi", 300.0),
            gasto("DLO*UBER EATS", 250.0, miParte = 125.0),
            gasto("DLO*UBER", 200.0),
            gasto("HEB", 900.0),
            gasto("Rappi", 80.0, tipo = Tipos.INGRESO),
        )
        assertEquals(300.0, Topes.total(Topes.APPS, mes), 0.001)
        assertEquals(425.0, Topes.total(Topes.DOMICILIO, mes), 0.001)
    }

    @Test
    fun domicilioNoIncluyeViajes() {
        assertTrue(Categorias.esDomicilio("DLO*SERV UBER EATS"))
        assertTrue(Categorias.esDomicilio("RAPPI"))
        assertFalse(Categorias.esDomicilio("PAYPAL *UBRPAGOSMEX"))
        assertFalse(Categorias.esDomicilio("DLO DIDI RIDES MX"))
    }
}
