package com.misfinanzas

import com.misfinanzas.Alcanza.Ajuste
import com.misfinanzas.Alcanza.Extra
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import com.misfinanzas.data.TarjetaConfig
import com.misfinanzas.data.Transaccion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Datos inventados. */
class AlcanzaTest {
    private val zona = ZoneId.systemDefault()
    private val hoy = LocalDate.of(2030, 3, 20)
    private fun ms(m: Int, d: Int, h: Int = 12) = LocalDate.of(2030, m, d).atTime(h, 0).atZone(zona).toInstant().toEpochMilli()
    private fun mov(m: Int, d: Int, monto: Double, tarjeta: String = "Azul", tipo: String = Tipos.GASTO, fuente: String = "wallet", parte: Double? = null) =
        Transaccion(monto = monto, comercio = "X", tarjeta = tarjeta, categoria = "Compras", fuente = fuente, tipo = tipo, fecha = ms(m, d), miParte = parte)
    // Corta el 11 y vence el 2: lo cerrado vence el 2 abr y lo actual el 2 may.
    private val azul = TarjetaConfig(nombre = "Azul", diaCorte = 11, diaLimite = 2)
    private fun calc(
        movs: List<Transaccion> = emptyList(), a: Ajuste = Ajuste(1000.0, ms(3, 20, 9), 0.0), extras: List<Extra> = emptyList(), t: List<TarjetaConfig> = listOf(azul),
        ac: List<Acuerdo> = emptyList(), co: List<Cobro> = emptyList(), plan: Presupuesto.Plan? = null, estado: EstadosTarjeta.Estado? = null,
    ) = Alcanza.calcular(a, extras, movs, t, ac, co, plan, { _, c -> estado.takeIf { c == LocalDate.of(2030, 3, 11) } }, hoy, zona)!!
    private fun Alcanza.Resultado.lista() = pasos.map { Triple(it.evento.fecha.toString().drop(5), it.evento.nombre, it.evento.monto) }

    @Test fun tarjetasSegunElBancoOLoRegistrado() {
        val movs = listOf(mov(3, 1, 300.0, parte = 0.0), mov(3, 15, 200.0), mov(4, 11, 50.0, fuente = Meses.FUENTE), mov(4, 13, 999.0))
        assertEquals(listOf(Triple("04-02", "Azul", -300.0), Triple("05-02", "Azul", -250.0)), calc(movs).lista())
        assertEquals(-700.0, calc(movs, estado = EstadosTarjeta.Estado(900.0, 200.0)).pasos[0].evento.monto, 0.001)
        val pagada = azul.copy(pagadoCorte = LocalDate.of(2030, 3, 11).toEpochDay())
        assertEquals(listOf("05-02"), calc(movs, t = listOf(pagada)).lista().map { it.first })
        assertNull(Alcanza.calcular(Ajuste(), emptyList(), movs, listOf(azul), emptyList(), emptyList(), null, { _, _ -> null }, hoy, zona))
    }

    @Test fun quincenasQueFaltan() {
        val nominas = listOf(2 to 15, 2 to 28, 3 to 15).map { (m, d) -> mov(m, d, if (m == 3) 30_000.0 else 12_000.0, Tarjetas.BBVA_DEBITO, Tipos.INGRESO) }
        // El 31 de marzo de 2030 es domingo: cae el viernes 29.
        assertEquals(
            listOf("03-29" to 12_000.0, "04-15" to 12_000.0, "04-30" to 12_000.0),
            calc(nominas, Ajuste(1000.0, ms(3, 20, 9))).pasos.map { it.evento.fecha.toString().drop(5) to it.evento.monto },
        )
        val llego = nominas + mov(3, 28, 12_000.0, Tarjetas.BBVA_DEBITO, Tipos.INGRESO)
        val r = Alcanza.calcular(Ajuste(1000.0, ms(3, 20, 9)), emptyList(), llego, listOf(azul), emptyList(), emptyList(), null, { _, _ -> null }, LocalDate.of(2030, 3, 28), zona)!!
        assertEquals("ya llegó: está en el saldo y no se espera otra", 13_000.0, r.saldo, 0.001)
        assertEquals(listOf("04-15", "04-30"), r.pasos.map { it.evento.fecha.toString().drop(5) })
    }

    @Test fun elSaldoSigueLosMovimientosDeLaCuenta() {
        val r = calc(listOf(
            mov(3, 20, 100.0, Tarjetas.BBVA_DEBITO, Tipos.TRANSFERENCIA), mov(3, 20, 500.0, Tarjetas.BBVA_DEBITO, Tipos.INGRESO),
            mov(3, 20, 70.0, Tarjetas.BBVA_DEBITO, fuente = "estado"), mov(3, 19, 80.0, Tarjetas.BBVA_DEBITO), mov(3, 20, 90.0),
        ))
        assertEquals(1400.0, r.saldo, 0.001)
        assertEquals(2, r.vistos)
    }

    @Test fun loQueTePagan() {
        fun a(id: Long, p: String, dia: Int, c: String = "Plan", meses: Int? = null) = Acuerdo(id, p, c, 100.0, dia, "2030-02", meses)
        fun c(id: Long, mes: String, n: Int, dia: Int, pagado: Long? = null) = Cobro(acuerdoId = id, mes = mes, numero = n, monto = 100.0, vence = ms(mes.takeLast(2).toInt(), dia), pagado = pagado)
        val r = calc(
            ac = listOf(a(1, "Ana", 25), a(2, "Luis", 25), a(3, "Jorge", 28, "Compu", 2)),
            co = listOf(c(1, "2030-02", 1, 25), c(1, "2030-03", 2, 25), c(2, "2030-03", 2, 25, pagado = 1L), c(3, "2030-03", 2, 28)),
        )
        assertEquals(listOf(Triple("03-25", "Ana te paga", 100.0), Triple("03-28", "Jorge te paga", 100.0), Triple("04-25", "Te pagan Plan", 200.0)), r.lista())
        assertEquals(100.0, r.atrasado, 0.001)
    }

    @Test fun presupuestoYOtrosGastos() {
        val plan = Presupuesto.Plan(LocalDate.of(2030, 3, 18), LocalDate.of(2030, 4, 5), false, 500.0, emptyMap())
        val r = calc(listOf(mov(3, 19, 200.0)), plan = plan)
        assertEquals("gastado más lo que falta es el presupuesto completo", -500.0, r.pasos.sumOf { it.evento.monto }, 0.001)
        val otros = calc(a = Ajuste(10_000.0, ms(3, 20, 9), 0.0, otrosMes = 3650.0))
        // $120 al día por 44 días (20 mar – 2 may), apartado al empezar cada tramo.
        assertEquals(listOf("03-20", "03-29", "04-15", "04-30"), otros.lista().map { it.first })
        assertEquals(10_000.0 - 44 * 120.0, otros.alFinal, 0.01)
    }

    @Test fun puntoMasBajoYCompra() {
        val x = listOf(Extra(1, "Renta", -900.0, LocalDate.of(2030, 3, 25)), Extra(2, "Bono", 2000.0, LocalDate.of(2030, 3, 25)), Extra(3, "Lejos", -9e6, LocalDate.of(2031, 1, 1)))
        val r = calc(extras = x)
        assertTrue(r.alcanza)
        assertEquals("sale antes que entra", LocalDate.of(2030, 3, 25) to 100.0, r.bajo)
        assertEquals(2100.0, r.alFinal, 0.001)
        val contado = r.conCompra(300.0, 1)
        assertFalse(contado.alcanza)
        assertEquals(-200.0, contado.falla!!.queda, 0.001)
        assertEquals("Renta", contado.falla!!.evento.nombre)
        val meses = r.conCompra(300.0, 3)
        assertTrue(meses.alcanza)
        assertEquals("solo la mensualidad de este periodo", 2000.0, meses.alFinal, 0.001)
        assertEquals(hoy to 1000.0, calc().bajo)
    }

    @Test fun extrasSeGuardanCompletos() {
        val x = Extra(7, "Cena | fin de mes", -12.5, hoy)
        assertEquals(x, Alcanza.leer(Alcanza.escribir(x)))
        assertNull(Alcanza.leer("roto"))
    }

    @Test fun unDepositoMarcadoComoTransferenciaSuma() {
        val aviso = "bbva|BBVA|Abono a tu cuenta *1234 de \$5,000.00|1"
        val dep = mov(3, 20, 5_000.0, Tarjetas.BBVA_DEBITO, Tipos.TRANSFERENCIA).copy(claveUnica = aviso)
        assertEquals(6_000.0, calc(listOf(dep)).saldo, 0.001)
        assertEquals(6_000.0, calc(listOf(dep.copy(claveUnica = "wallet|k", claveVinculada = aviso))).saldo, 0.001)
    }

    @Test fun elMismoAvisoNoSeRepiteCadaDia() {
        fun e(d: LocalDate, n: String = "Azul") = Alcanza.Evento(d, n, -1.0)
        val manana = hoy.plusDays(1)
        assertEquals(Alcanza.claveAviso(e(hoy), hoy), Alcanza.claveAviso(e(manana), manana))
        assertFalse(Alcanza.claveAviso(e(hoy), hoy) == Alcanza.claveAviso(e(hoy, "Otro"), hoy))
        assertEquals(Alcanza.claveAviso(e(manana), hoy), Alcanza.claveAviso(e(manana), hoy.minusDays(3)))
        assertFalse(Alcanza.claveAviso(e(manana), hoy) == Alcanza.claveAviso(e(manana.plusDays(1)), hoy))
    }

    @Test fun loQueTePaganAntesNoCuentaDosVeces() {
        fun a(id: Long, p: String, monto: Double = 2000.0, c: String = "Cena") = Acuerdo(id, p, c, monto, 25, "2030-03", 1)
        fun c(id: Long, monto: Double = 2000.0) = Cobro(id = id, acuerdoId = id, mes = "2030-03", numero = 1, monto = monto, vence = ms(3, 25))
        fun dep(id: Long, monto: Double, dia: Int = 20) = mov(3, dia, monto, Tarjetas.BBVA_DEBITO, Tipos.INGRESO).copy(id = id)
        val uno = listOf(a(1, "Ana")) to listOf(c(1))
        assertEquals(3000.0, calc(ac = uno.first, co = uno.second).alFinal, 0.001)
        assertEquals("llegó después de escribir el saldo", 3000.0, calc(listOf(dep(5, 2000.0)), ac = uno.first, co = uno.second).alFinal, 0.001)
        assertEquals("ya venía en el saldo", 1000.0, calc(listOf(dep(5, 2000.0, 18)), ac = uno.first, co = uno.second).alFinal, 0.001)
        // Dos deben lo mismo y solo pagó uno.
        assertEquals(5000.0, calc(listOf(dep(5, 2000.0)), ac = listOf(a(1, "Ana"), a(2, "Luis")), co = listOf(c(1), c(2))).alFinal, 0.001)
        // Un depósito por los dos.
        assertEquals(5000.0, calc(listOf(dep(5, 4000.0)), ac = listOf(a(1, "Ana"), a(2, "Luis")), co = listOf(c(1), c(2))).alFinal, 0.001)
        val r = Alcanza.calcular(Ajuste(1000.0, ms(3, 20, 9), 0.0), emptyList(), listOf(dep(5, 2000.0)), listOf(azul), uno.first, uno.second, null, { _, _ -> null }, hoy, zona, noSonPago = setOf(5L))!!
        assertEquals("dijiste que no es ese pago", 5000.0, r.alFinal, 0.001)
    }
}
