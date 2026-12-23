package com.misfinanzas

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** Fechas de ejemplo, vistas el 13 de noviembre de 2026. */
class CiclosTest {
    private val hoy = LocalDate.of(2026, 11, 13)
    private fun d(mes: Int, dia: Int, anio: Int = 2026) = LocalDate.of(anio, mes, dia)

    @Test
    fun yaCorto() {
        val c = Ciclos.para(diaCorte = 10, diaLimite = 1, hoy)
        assertEquals(d(10, 10), c.corteAnterior)
        assertEquals(d(11, 10), c.ultimoCorte)
        assertEquals(d(12, 1), c.limitePago)
        assertEquals(d(12, 10), c.proximoCorte)
        assertEquals(d(1, 1, 2027), c.limiteProximo)
        assertEquals(d(10, 11)..d(11, 10), c.periodoCerrado)
    }

    @Test
    fun limiteEnElMismoMes() {
        val c = Ciclos.para(diaCorte = 18, diaLimite = 28, hoy)
        assertEquals(d(10, 18), c.ultimoCorte)
        assertEquals(d(10, 28), c.limitePago)
        assertEquals(d(11, 18), c.proximoCorte)
        assertEquals(d(11, 28), c.limiteProximo)
        assertEquals(d(10, 19)..d(11, 18), c.periodoActual)
    }

    @Test
    fun variasTarjetas() {
        Ciclos.para(20, 10, hoy).let {
            assertEquals(d(11, 20), it.proximoCorte)
            assertEquals(d(12, 10), it.limiteProximo)
        }
        Ciclos.para(25, 5, hoy).let {
            assertEquals(d(11, 25), it.proximoCorte)
            assertEquals(d(12, 5), it.limiteProximo)
        }
        Ciclos.para(19, 9, hoy).let {
            assertEquals(d(11, 19), it.proximoCorte)
            assertEquals(d(12, 9), it.limiteProximo)
        }
    }

    @Test
    fun elDiaDeCorteElPeriodoSigueAbierto() {
        val c = Ciclos.para(diaCorte = 13, diaLimite = 3, hoy)
        assertEquals(d(10, 13), c.ultimoCorte)
        assertEquals(d(11, 13), c.proximoCorte)
    }

    @Test
    fun corteEl31EnMesesCortos() {
        val c = Ciclos.para(diaCorte = 31, diaLimite = 20, d(2, 15, 2027))
        assertEquals(d(1, 31, 2027), c.ultimoCorte)
        assertEquals(d(2, 28, 2027), c.proximoCorte)
        assertEquals(d(2, 20, 2027), c.limitePago)
    }

    @Test
    fun haceCortesRetrocedeUnPeriodoPorPaso() {
        val hoy = d(12, 2)
        // Tarjeta que corta el 20 y se paga el 10: hoy el periodo abierto es 21 nov – 20 dic.
        val ahora = Ciclos.haceCortes(20, 10, hoy, 0)
        assertEquals(d(11, 21)..d(12, 20), ahora.periodoActual)
        val antes = Ciclos.haceCortes(20, 10, hoy, 1)
        assertEquals(d(10, 21)..d(11, 20), antes.periodoActual)
        assertEquals(d(9, 21)..d(10, 20), antes.periodoCerrado)
        assertEquals(d(12, 10), antes.limiteProximo)
        assertEquals(d(8, 21)..d(9, 20), Ciclos.haceCortes(20, 10, hoy, 2).periodoCerrado)
    }
}
