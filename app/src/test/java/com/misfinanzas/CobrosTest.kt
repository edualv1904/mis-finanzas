package com.misfinanzas

import com.misfinanzas.data.Transaccion
import com.misfinanzas.data.Cobro
import com.misfinanzas.ui.con
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CobrosTest {
    private val nov = YearMonth.of(2026, 11)

    @Test
    fun compraAMesesQueVaEnLaNueve() {
        // 18 meses; este mes (noviembre) va en la 9 → empezó en marzo.
        val desde = Cobros.primerMes(nov, 9)
        assertEquals(YearMonth.of(2026, 3), desde)
        val meses = Cobros.mesesHasta(desde, 18, nov)
        assertEquals(9, meses.size)
        assertEquals(nov to 9, meses.last())
        // Se detiene en el total aunque pase el tiempo.
        assertEquals(18, Cobros.mesesHasta(desde, 18, YearMonth.of(2028, 1)).size)
    }

    @Test
    fun parejaPagaDosPartesJuntas() {
        val spotify = (1L..4L).map { Cobro(id = it, acuerdoId = it, mes = "2026-11", numero = 1, monto = 39.90, vence = 0) }
        val compu = Cobro(id = 9, acuerdoId = 9, mes = "2026-11", numero = 9, monto = 1000.00, vence = 0)
        val concepto = { c: Cobro -> if (c.acuerdoId == 9L) "Compu" else "Spotify" }
        // $80 = dos partes de Spotify: sale el grupo de Spotify (tú eliges quiénes), no la compu.
        val grupos = Cobros.gruposParaDeposito(80.0, spotify + compu, conceptoDe = concepto)
        assertEquals(listOf(spotify), grupos)
        assertTrue(Cobros.cubreVarios(80.0, spotify.take(2)))
        assertFalse(Cobros.cubreVarios(80.0, spotify.take(3)))
        assertFalse(Cobros.cubreVarios(40.0, spotify.take(1)))  // uno solo no es "varios"
        // $120 = tres; $55 no cuadra con nada.
        assertEquals(1, Cobros.gruposParaDeposito(120.0, spotify, conceptoDe = concepto).size)
        assertTrue(Cobros.gruposParaDeposito(55.0, spotify, conceptoDe = concepto).isEmpty())
    }

    @Test
    fun cadaMesSinFin() {
        assertEquals(1, Cobros.mesesHasta(nov, null, nov).size)
        assertEquals(14, Cobros.mesesHasta(nov, null, YearMonth.of(2027, 12)).size)
        assertTrue(Cobros.mesesHasta(nov, null, YearMonth.of(2026, 10)).isEmpty())
    }

    @Test
    fun unaVez() {
        val hoy = LocalDate.of(2026, 11, 21)
        assertEquals(nov, Cobros.mesDeUnaVez(hoy, 30))
        assertEquals(nov, Cobros.mesDeUnaVez(hoy, 21))
        assertEquals(YearMonth.of(2026, 12), Cobros.mesDeUnaVez(hoy, 5))
    }

    @Test
    fun empiezaEnUnMesFuturo() {
        val febrero = YearMonth.of(2027, 2)
        // Desde hoy no hay nada que cobrar antes de su primer mes; con ese mes ya hay uno.
        assertTrue(Cobros.mesesHasta(febrero, 2, nov).isEmpty())
        assertEquals(listOf(febrero to 1), Cobros.mesesHasta(febrero, 2, febrero))
    }

    @Test
    fun transferenciaQueCoincide() {
        assertTrue(Cobros.coincide(1001.0, 1000.00))
        assertTrue(Cobros.coincide(40.0, 39.90))
        assertFalse(Cobros.coincide(100.0, 39.90))
        assertFalse(Cobros.coincide(1050.0, 1000.00))
    }

    @Test
    fun avisos() {
        val dia = 86_400_000L
        val c = Cobro(acuerdoId = 1, mes = "2026-11", numero = 1, monto = 40.0, vence = 0L)
        assertFalse("en la gracia", Cobros.atrasado(c, 2 * dia))
        assertTrue(Cobros.toca(c, 4 * dia))
        assertFalse("ya avisó hace poco", Cobros.toca(c.copy(ultimoAviso = 4 * dia), 6 * dia))
        assertTrue("repite a la semana", Cobros.toca(c.copy(ultimoAviso = 4 * dia), 11 * dia))
        assertFalse("pagado", Cobros.atrasado(c.copy(pagado = dia), 30 * dia))
    }

    private fun deposito(id: Long, monto: Double, fecha: Long, comercio: String = "Transferencia") =
        Transaccion(id = id, monto = monto, comercio = comercio, tarjeta = "BBVA Débito", fecha = fecha, categoria = "Otros", fuente = "bbva")

    @Test fun depositosPorConfirmar() {
        val dia = 86_400_000L
        val vence = 100 * dia
        fun c(id: Long, monto: Double) = Cobro(id = id, acuerdoId = id, mes = "2026-12", numero = 1, monto = monto, vence = vence)
        val iguales = listOf(c(1, 40.0), c(2, 40.0), c(3, 40.0))
        val concepto = { _: Cobro -> "Spotify" }
        // Un depósito de 40: puede ser de cualquiera de los tres, una sola tarjeta para elegir.
        Cobros.depositos(iguales, listOf(deposito(9, 40.0, vence)), emptySet(), conceptoDe = concepto).single().let {
            assertFalse(it.varios); assertEquals(3, it.candidatos.size)
        }
        // Uno de 80 cubre a dos.
        assertTrue(Cobros.depositos(iguales, listOf(deposito(9, 80.0, vence)), emptySet(), conceptoDe = concepto).single().varios)
        // "No es esto" o ya ligado: no se vuelve a preguntar.
        assertTrue(Cobros.depositos(iguales, listOf(deposito(9, 40.0, vence)), setOf(9L), conceptoDe = concepto).isEmpty())
        // Muy anterior a la fecha de cobro: no es ese pago.
        assertTrue(Cobros.depositos(iguales, listOf(deposito(9, 40.0, vence - 40 * dia)), emptySet(), conceptoDe = concepto).isEmpty())
    }

    @Test
    fun cambiarATodosSoloLoQueMoviste() {
        val ana = com.misfinanzas.data.Acuerdo(1, "Ana", "Plan", 40.0, 4, "2030-01")
        val luis = ana.copy(id = 2, persona = "Luis", monto = 80.0)
        val d = com.misfinanzas.ui.Datos(emptyList(), "Plan", 0.0, 9, null, 1, false, cambiaMonto = false)
        with(com.misfinanzas.ui.Datos(emptyList(), "Plan", 50.0, 4, null, 1, false)) {
            assertEquals(listOf(50.0, 50.0), listOf(ana, luis).map { it.con(this, ana).monto })
        }
        assertEquals(listOf(ana.copy(dia = 9), luis.copy(dia = 9)), listOf(ana, luis).map { it.con(d, ana) })
    }

    @Test fun `al corriente, el siguiente cobro es el del mes que sigue hasta completar el acuerdo`() {
        val a = com.misfinanzas.data.Acuerdo(id = 1, persona = "Ana", concepto = "Bici", monto = 500.0, dia = 31, desde = "2026-11", meses = 3)
        val nov = Cobros.siguiente(a, emptyList())!!
        assertEquals("2026-11" to 1, nov.mes to nov.numero)
        val ene = Cobros.siguiente(a, listOf(nov, nov.copy(mes = "2026-12", numero = 2)))!!
        assertEquals("2027-01" to 3, ene.mes to ene.numero)
        assertEquals(Cobros.vence(java.time.YearMonth.of(2027, 1), 31), ene.vence)
        assertNull(Cobros.siguiente(a, listOf(ene)))
        assertEquals(4, Cobros.siguiente(a.copy(meses = null), listOf(ene))!!.numero)
    }
}
