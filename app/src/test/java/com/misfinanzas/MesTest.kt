package com.misfinanzas

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class MesTest {
    private val dic = YearMonth.of(2026, 12)
    private val ene = YearMonth.of(2027, 1)

    @Test
    fun inicioPasaAlMesNuevo() {
        assertEquals(ene, mesAlVolver(viendo = dic, antes = dic, hoy = ene))
        assertEquals("mismo mes", dic, mesAlVolver(viendo = dic, antes = dic, hoy = dic))
        assertEquals("veías otro a propósito", dic.minusMonths(2), mesAlVolver(viendo = dic.minusMonths(2), antes = dic, hoy = ene))
    }
}
