package com.misfinanzas

import com.misfinanzas.Metas.Meta
import com.misfinanzas.Metas.Mov
import com.misfinanzas.data.DeudaMov
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Datos inventados. */
class MetasTest {
    private fun f(m: Int, d: Int, a: Int = 2030) = LocalDate.of(a, m, d)
    private val viaje = Meta(1, "Viaje", 3000.0, 500.0, f(2, 1))
    private fun est(m: Meta = viaje, movs: List<Mov> = emptyList(), hoy: LocalDate = f(3, 14), deuda: List<DeudaMov> = emptyList()) = Metas.estado(m, movs, deuda, hoy)

    @Test fun quincenas() {
        assertEquals(listOf(f(2, 27), f(3, 13), f(3, 13), f(3, 27), f(3, 27)), listOf(f(3, 12), f(3, 13), f(3, 26), f(3, 27), f(4, 1)).map(Metas::quincena))
        assertEquals(f(12, 27, 2029), Metas.quincena(f(1, 5)))
        assertEquals(f(1, 13), Metas.siguiente(f(12, 27, 2029)))
        assertEquals("31 de marzo de 2030 es domingo", f(3, 29), Metas.diaDePago(f(3, 27)))
        assertEquals(f(3, 15), Metas.diaDePago(f(3, 13)))
    }

    @Test fun loQueTocaYCuandoLlega() {
        val e = est()
        assertEquals(500.0, e.pendiente, 0.001)
        // 6 quincenas: 13 mar, 27 mar, 13 abr, 27 abr, 13 may, 27 may.
        assertEquals(YearMonth.of(2030, 5), e.llegada)
        val parte = est(movs = listOf(Mov(1, 1, f(3, 13), 200.0), Mov(2, 1, f(3, 1), 500.0), Mov(3, 2, f(3, 14), 99.0)))
        assertEquals(300.0, parte.pendiente, 0.001)
        assertEquals(700.0, parte.llevas, 0.001)
        val hecho = est(movs = listOf(Mov(1, 1, f(3, 14), 500.0)))
        assertEquals(0.0, hecho.pendiente, 0.001)
        assertEquals("el mismo plazo, ya cumplida la primera", YearMonth.of(2030, 5), hecho.llegada)
        assertNull(e.llegadaCon(0.0))
        val fin = est(movs = listOf(Mov(1, 1, f(3, 1), 2900.0)))
        assertEquals("solo lo que falta", 100.0, fin.pendiente, 0.001)
        assertTrue(est(movs = listOf(Mov(1, 1, f(3, 1), 3000.0))).let { it.completa && it.pendiente == 0.0 })
    }

    @Test fun todaviaNoEmpieza() {
        val e = est(viaje.copy(desde = f(4, 1)))
        assertFalse(e.empezo)
        assertEquals(0.0, e.pendiente, 0.001)
        assertEquals("desde el 27 mar", YearMonth.of(2030, 6), e.llegada)
    }

    @Test fun laDeudaSigueADebo() {
        val m = Meta(9, "Pagarle a Ana", 0.0, 400.0, f(1, 1), deudaId = 5)
        fun x(id: Long, monto: Double, tipo: String, d: LocalDate, deuda: Long = 5) = DeudaMov(id, deuda, Deudas.mediodia(d), monto, tipo)
        val e = est(m, deuda = listOf(x(1, 1000.0, Deudas.CARGO, f(1, 1)), x(2, 300.0, Deudas.ABONO, f(2, 1)), x(3, 100.0, Deudas.ABONO, f(3, 14)), x(4, 800.0, Deudas.ABONO, f(3, 14), 6)))
        assertEquals(1000.0, e.total, 0.001)
        assertEquals(400.0, e.llevas, 0.001)
        assertEquals(300.0, e.pendiente, 0.001)
    }

    @Test fun loQueRestaEnMeAlcanza() {
        fun l(e: Metas.Estado, hasta: LocalDate = f(4, 20)) = Metas.eventos(listOf(e), hasta).map { it.fecha to it.monto }
        assertEquals(listOf(f(3, 15) to -500.0, f(3, 29) to -500.0, f(4, 15) to -500.0), l(est()))
        val movs = listOf(Mov(1, 1, f(3, 14), 2300.0))
        assertEquals("ya cumplió y solo faltan 700", listOf(f(3, 29) to -500.0, f(4, 15) to -200.0), l(est(movs = movs)))
        assertEquals(f(3, 14) to -2300.0, l(est(viaje.copy(enCuenta = true), movs)).first())
        assertEquals(listOf(f(4, 1) to -500.0, f(4, 15) to -500.0), l(est(viaje.copy(desde = f(4, 1)))))
    }

    @Test fun seGuardaCompleta() {
        val m = Meta(7, "Bici | nueva", 100.5, 12.25, f(7, 1), null, true)
        assertEquals(m, Metas.leerMeta(Metas.texto(m)))
        assertEquals(m.copy(deudaId = 3), Metas.leerMeta(Metas.texto(m.copy(deudaId = 3))))
        val x = Mov(1, 7, f(7, 1), -50.0)
        assertEquals(x, Metas.leerMov(Metas.texto(x)))
        assertNull(Metas.leerMeta("roto"))
        assertNull(Metas.leerMov("roto"))
    }

    @Test fun febreroQueTerminaEnDomingo() {
        val pago = f(2, 26, 2027)
        assertEquals(pago, Metas.quincena(pago))
        assertEquals(pago, Metas.siguiente(f(2, 13, 2027)))
        assertEquals(f(3, 13, 2027), Metas.siguiente(pago))
        assertEquals(pago, Metas.quincena(f(3, 5, 2027)))
        val m = viaje.copy(desde = f(2, 15, 2027))
        val primera = Mov(1, 1, f(2, 15, 2027), 500.0)
        assertEquals("llegó la segunda", 500.0, est(m, listOf(primera), pago).pendiente, 0.001)
        assertEquals("no la pide dos veces", 0.0, est(m, listOf(primera, Mov(2, 1, pago, 500.0)), f(2, 27, 2027)).pendiente, 0.001)
        for (mes in 0L until 180) for (q in listOf(13, 28)) {
            val inicio = Metas.quincena(YearMonth.of(2026, 1).plusMonths(mes).atDay(q))
            assertEquals("$inicio", inicio, Metas.quincena(Metas.diaDePago(inicio)))
        }
    }
}
