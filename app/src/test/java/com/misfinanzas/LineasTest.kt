package com.misfinanzas

import com.misfinanzas.data.Transaccion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LineasTest {
    private val zona = ZoneId.of("America/Mexico_City")
    private val ciclo = Ciclos.para(10, 30, LocalDate.of(2026, 12, 28))
    private var id = 1L

    private fun mov(dia: LocalDate, monto: Double, tipo: String = Tipos.GASTO, fuente: String = "wallet", tarjeta: String = "Tarjeta A", miParte: Double? = null) =
        Transaccion(
            id = id++, comercio = "X", monto = monto, moneda = "MXN", tarjeta = tarjeta, categoria = "Otros", tipo = tipo, fuente = fuente,
            fecha = dia.atTime(12, 0).atZone(zona).toInstant().toEpochMilli(), claveUnica = "k$id", miParte = miParte,
        )

    private fun usado(porPagar: Double, movs: List<Transaccion>, planes: List<Meses.Plan> = emptyList()) =
        Lineas.usado("Tarjeta A", porPagar, ciclo, movs, planes, zona)

    @Test
    fun corteMasPeriodoAbierto() {
        val movs = listOf(
            mov(LocalDate.of(2026, 12, 10), 999.0),  // ya está en el corte
            mov(LocalDate.of(2026, 12, 11), 100.0, miParte = 10.0),  // cuenta completa
            mov(LocalDate.of(2026, 12, 20), 30.0, tipo = Tipos.INGRESO),  // devolución
            mov(LocalDate.of(2026, 12, 20), 500.0, tipo = Tipos.TRANSFERENCIA),
            mov(LocalDate.of(2026, 12, 20), 700.0, tarjeta = "Tarjeta B"),
        )
        assertEquals(1070.0, usado(1000.0, movs), 0.001)
        assertEquals(70.0, usado(0.0, movs), 0.001)
    }

    @Test
    fun mensualidadesQueFaltanUnaSolaVez() {
        val cuotas = (0L..3L).map { mov(LocalDate.of(2026, 12, 10).plusMonths(it), 250.0, fuente = Meses.FUENTE) }
        val compra = mov(LocalDate.of(2026, 11, 20), 1000.0, tipo = Tipos.MSI)
        // La del 10 dic ya la cobró el corte; la de enero viene también en los movimientos y no se repite.
        assertEquals(750.0, usado(0.0, cuotas + compra, listOf(Meses.Plan(compra, cuotas))), 0.001)
    }

    @Test
    fun porcentajeTopado() {
        assertEquals(100, Lineas.Uso(20_350.0, 20_000.0).porciento)
        assertEquals(0.0, Lineas.Uso(20_350.0, 20_000.0).libre, 0.0)
        assertTrue(Lineas.Uso(20_350.0, 20_000.0).lleno)
        assertEquals(26, Lineas.Uso(2_600.0, 10_000.0).porciento)
        assertFalse(Lineas.Uso(2_600.0, 10_000.0).lleno)
    }
}
