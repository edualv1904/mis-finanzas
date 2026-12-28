package com.misfinanzas

import com.misfinanzas.data.Deuda
import com.misfinanzas.data.Transaccion
import com.misfinanzas.data.DeudaMov
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DeudasTest {
    private fun mov(monto: Double, tipo: String) = DeudaMov(deudaId = 1, fecha = 0, monto = monto, tipo = tipo)

    @Test
    fun saldoEsCargosMenosAbonos() {
        // Debías $2,000, fuiste a dos sesiones (una a $300 y otra ya a $500) y abonaste $1,000.
        val movs = listOf(mov(2000.0, Deudas.CARGO), mov(300.0, Deudas.CARGO), mov(500.0, Deudas.CARGO), mov(1000.0, Deudas.ABONO))
        assertEquals(1800.0, Deudas.saldo(movs), 0.001)
        assertEquals(0.0, Deudas.saldo(emptyList()), 0.001)
    }

    @Test
    fun viernesYSabadoDeLaSemana() {
        val domingo = LocalDate.of(2026, 11, 22)
        assertEquals(LocalDate.of(2026, 11, 16), Deudas.inicioSemana(domingo))
        assertEquals(LocalDate.of(2026, 11, 20), Deudas.diaDeSesion(domingo, viernes = true))
        assertEquals(LocalDate.of(2026, 11, 21), Deudas.diaDeSesion(domingo, viernes = false))
    }

    @Test
    fun preguntaElSabadoEnLaTardeOElDomingo() {
        val semana = LocalDate.of(2026, 11, 16).toEpochDay()
        assertFalse(Deudas.tocaPreguntar(LocalDateTime.of(2026, 11, 20, 20, 0), null, false))      // viernes
        assertFalse(Deudas.tocaPreguntar(LocalDateTime.of(2026, 11, 21, 10, 0), null, false))      // sábado temprano
        assertTrue(Deudas.tocaPreguntar(LocalDateTime.of(2026, 11, 21, 18, 30), null, false))      // sábado tarde
        assertTrue(Deudas.tocaPreguntar(LocalDateTime.of(2026, 11, 22, 9, 0), null, false))        // domingo
        assertFalse(Deudas.tocaPreguntar(LocalDateTime.of(2026, 11, 22, 9, 0), semana, false))     // ya contestó
        assertFalse(Deudas.tocaPreguntar(LocalDateTime.of(2026, 11, 21, 19, 0), null, true))       // ya anotó sesión
        // La semana siguiente vuelve a preguntar.
        assertTrue(Deudas.tocaPreguntar(LocalDateTime.of(2026, 11, 28, 19, 0), semana, false))
    }

    private fun deposito(id: Long, monto: Double, fecha: Long, comercio: String = "Transferencia") =
        Transaccion(id = id, monto = monto, comercio = comercio, tarjeta = "BBVA Débito", fecha = fecha, categoria = "Otros", fuente = "bbva")

    @Test fun posiblesAbonos() {
        val d = Deuda(id = 1, persona = "Raúl Díaz", creada = 1_000_000_000L)
        val t = listOf(deposito(1, 500.0, 1_000_000_100L), deposito(2, 5_000.0, 1_000_000_100L), deposito(3, 200.0, 1L))
        assertEquals(listOf(1L), Deudas.posiblesAbonos(d, 1_000.0, t, emptySet()).map { it.id })
        assertTrue(Deudas.posiblesAbonos(d, 1_000.0, t, setOf(1L)).isEmpty())
        assertTrue(Deudas.posiblesAbonos(d, 0.0, t, emptySet()).isEmpty())
        val entro = t[0].copy(tipo = Tipos.TRANSFERENCIA, claveUnica = "bbva|BBVA|Abono a tu cuenta *1234 de $500.00|1")
        assertTrue(Deudas.posiblesAbonos(d, 1_000.0, listOf(entro), emptySet()).isEmpty())
    }

    @Test fun mencionaALaPersona() {
        assertTrue(Deudas.mencionaA("Raúl Díaz", deposito(1, 500.0, 0, "Transferencia a RAUL D LOPEZ")))
        assertFalse(Deudas.mencionaA("Ana", deposito(1, 500.0, 0, "Transferencia a MARIANA")))
    }

    /** Contestar el lunes 23 anota la sesión de la semana del 16, que es la de la pregunta. */
    @Test fun laRespuestaEsDeLaSemanaDeLaPregunta() {
        val semana = LocalDate.of(2026, 11, 16)
        listOf(LocalDateTime.of(2026, 11, 21, 19, 0), LocalDateTime.of(2026, 11, 22, 9, 0), LocalDateTime.of(2026, 11, 23, 9, 0), LocalDateTime.of(2026, 11, 28, 10, 0))
            .forEach { assertEquals("$it", semana, Deudas.semanaDePregunta(it)) }
        assertEquals(LocalDate.of(2026, 11, 20), Deudas.diaDeSesion(Deudas.semanaDePregunta(LocalDateTime.of(2026, 11, 23, 9, 0)), viernes = true))
    }

    @Test fun elAbonoQueYaAnotaste() {
        val dia = 86_400_000L
        val d = Deuda(id = 1, persona = "Ana")
        val t = deposito(9, 400.0, 10 * dia)
        val a = DeudaMov(id = 5, deudaId = 1, fecha = 9 * dia, monto = 400.0, tipo = Deudas.ABONO)
        assertEquals(5L, Deudas.yaAnotado(d, t, listOf(a))?.id)
        listOf(a.copy(transaccionId = 3), a.copy(monto = 401.0), a.copy(fecha = 1 * dia), a.copy(tipo = Deudas.CARGO), a.copy(deudaId = 2))
            .forEach { assertEquals(null, Deudas.yaAnotado(d, t, listOf(it))) }
    }
}
