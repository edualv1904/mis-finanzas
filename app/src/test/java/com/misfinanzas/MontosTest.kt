package com.misfinanzas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MontosTest {
    @Test fun `limpia lo que no es numero`() {
        assertEquals("2345.5", Montos.limpiar("$2,345.5"))
        assertEquals("12.34", Montos.limpiar("12.345"))
        assertEquals("1.23", Montos.limpiar("1.2.3"))
        assertEquals("5", Montos.limpiar("05"))
        assertEquals("0.5", Montos.limpiar("0.5"))
        assertEquals("0", Montos.limpiar("00"))
        assertEquals(".5", Montos.limpiar(".5"))
        assertEquals("", Montos.limpiar("abc"))
    }

    @Test fun `centavos al salir y al volver a entrar`() {
        assertEquals("2345.00", Montos.conCentavos("2345"))
        assertEquals("2345.50", Montos.conCentavos("2345.5"))
        assertEquals("0.50", Montos.conCentavos(".5"))
        assertEquals("7.00", Montos.conCentavos("7."))
        assertEquals("", Montos.conCentavos(""))
        assertEquals(".", Montos.conCentavos("."))
        assertEquals("2345", Montos.sinCentavosEnCero("2345.00"))
        assertEquals("2345.50", Montos.sinCentavosEnCero("2345.50"))
    }

    @Test fun `comas solo en los enteros`() {
        assertEquals("", Montos.conComas(""))
        assertEquals("234", Montos.conComas("234"))
        assertEquals("2,345", Montos.conComas("2345"))
        assertEquals("2,345.00", Montos.conComas("2345.00"))
        assertEquals("1,234,567.89", Montos.conComas("1234567.89"))
    }

    /** Si el cursor cae fuera del texto o da saltos hacia atrás, Compose cierra la app. */
    @Test fun `el cursor siempre cae dentro y regresa al mismo lugar`() {
        for (t in listOf("", "1", "123", "1234", "123456", "1234567.89", "2345.", ".5")) {
            val visto = Montos.conComas(t)
            assertEquals(visto.length, Montos.aConComas(t, t.length))
            var previo = -1
            for (i in 0..t.length) {
                val j = Montos.aConComas(t, i)
                assertTrue(j > previo && j in 0..visto.length)
                assertEquals(i, Montos.aLimpio(t, j))
                previo = j
            }
            for (j in 0..visto.length) assertTrue(Montos.aLimpio(t, j) in 0..t.length)
        }
    }
}
