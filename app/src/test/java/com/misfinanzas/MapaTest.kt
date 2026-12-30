package com.misfinanzas

import com.misfinanzas.data.Transaccion
import com.misfinanzas.ui.diasConCompras
import com.misfinanzas.ui.semanasDe
import com.misfinanzas.ui.textoDiaCorto
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class MapaTest {
    private fun compra(dia: LocalDate, hora: Int) = Transaccion(
        monto = 10.0, moneda = "MXN", comercio = "CAFE LUNA", tarjeta = "Nu", categoria = "Comida", fuente = "nu", claveUnica = null,
        fecha = dia.atTime(hora, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
    )

    @Test
    fun cuentaLasComprasDeCadaDia() {
        val d12 = LocalDate.of(2026, 12, 12)
        val d14 = LocalDate.of(2026, 12, 14)
        assertEquals(mapOf(d14 to 1, d12 to 2), diasConCompras(listOf(compra(d12, 0), compra(d14, 9), compra(d12, 23))))
    }

    @Test
    fun elCalendarioEmpiezaEnLunes() {
        val diciembre = semanasDe(YearMonth.of(2026, 12)) // el 1 cae en martes
        assertEquals(listOf(null, 1, 2, 3, 4, 5, 6), diciembre.first().map { it?.dayOfMonth })
        assertEquals(listOf(28, 29, 30, 31, null, null, null), diciembre.last().map { it?.dayOfMonth })
        assertEquals(4, semanasDe(YearMonth.of(2027, 2)).size) // 28 días desde un lunes
    }

    @Test
    fun nombreCortoDelDia() {
        val hoy = LocalDate.of(2026, 12, 14)
        assertEquals("Hoy", textoDiaCorto(hoy, hoy))
        assertEquals("Ayer", textoDiaCorto(hoy.minusDays(1), hoy))
        assertEquals("Sábado 12", textoDiaCorto(hoy.minusDays(2), hoy))
    }
}
