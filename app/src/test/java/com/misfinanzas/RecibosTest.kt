package com.misfinanzas

import com.misfinanzas.Documentos.Nomina
import com.misfinanzas.Documentos.Pago
import com.misfinanzas.Recibos.Recibo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Recibos inventados con la forma del CFDI 4.0 de nómina 1.2. */
class RecibosTest {
    private fun f(m: Int, d: Int) = LocalDate.of(2030, m, d)
    private fun xml(tipo: String = "N", total: String = "11500.50", percepciones: String = SUELDO + VALES, extra: String = "") = """<?xml version="1.0" encoding="UTF-8"?>$extra
        <cfdi:Comprobante xmlns:cfdi="http://www.sat.gob.mx/cfd/4" xmlns:n="http://www.sat.gob.mx/nomina12" xmlns:t="http://www.sat.gob.mx/TimbreFiscalDigital" TipoDeComprobante="$tipo" Total="$total">
        <cfdi:Emisor Nombre="EMPRESA"/><cfdi:Complemento><n:Receptor Antigüedad="P10W"/>
        <n:Nomina FechaPago="2030-03-28" FechaInicialPago="2030-03-16" FechaFinalPago="2030-03-31"><n:Percepciones>$percepciones</n:Percepciones>
        <n:Deducciones><n:Deduccion TipoDeduccion="001" Concepto="IMSS" Importe="100.00"/><n:Deduccion TipoDeduccion="002" Concepto="ISR" Importe="399.50"/></n:Deducciones></n:Nomina>
        <t:TimbreFiscalDigital UUID="abc-1"/></cfdi:Complemento></cfdi:Comprobante>""".toByteArray()

    private fun rec(pago: LocalDate, fin: LocalDate, neto: Double, vales: Double = 0.0, sueldo: Double = 12_000.0, extras: Double = 0.0, id: String = "$pago") =
        Recibo(id, id, pago, fin, sueldo, extras, vales, 0.0, 0.0, 0.0, neto, "Aguinaldo")

    @Test fun leeElXml() {
        val r = Recibos.leer("x", xml())!!
        assertEquals(listOf(10_000.0, 2_000.0, 399.5, 100.0, 0.0), listOf(r.sueldo, r.vales, r.isr, r.imss, r.extras))
        assertEquals("sin los vales", 9_500.5, r.deposito, 0.001)
        assertEquals(YearMonth.of(2030, 3) to Pago.SEGUNDA, r.mes to r.quincena)
        assertEquals("ABC-1", r.uuid)
        val a = Recibos.leer("x", xml(percepciones = """<n:Percepcion TipoPercepcion="002" Concepto="Aguinaldo" ImporteGravado="8000" ImporteExento="1000"/>"""))!!
        assertTrue(a.esExtra && a.extras == 9_000.0 && a.nombreExtra == "Aguinaldo")
    }

    @Test fun loQueNoEsReciboSeIgnora() {
        assertNull(Recibos.leer("x", xml(tipo = "I")))
        assertNull(Recibos.leer("x", "hola".toByteArray()))
        assertNull(Recibos.leer("x", "<a/>".toByteArray()))
        assertNull("nada de entidades externas", Recibos.leer("x", xml(extra = "<!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/hosts\">]>")))
    }

    @Test fun comparaConElDeposito() {
        val m = YearMonth.of(2030, 3)
        val dep = listOf(Nomina(m, Pago.EXTRA, f(3, 8), 20_000.0), Nomina(m, Pago.PRIMERA, f(3, 15), 12_000.0), Nomina(m, Pago.SEGUNDA, f(3, 27), 9_500.5))
        val bien = Recibos.leer("x", xml())!!
        assertTrue(Recibos.cuadra(bien, Recibos.depositoDe(bien, dep)!!))
        val mal = rec(f(3, 15), f(3, 15), 12_300.0)
        assertFalse(Recibos.cuadra(mal, Recibos.depositoDe(mal, dep)!!))
        val aguinaldo = rec(f(3, 8), f(3, 15), 20_000.0, sueldo = 0.0, extras = 25_000.0)
        val lejos = rec(f(2, 14), f(2, 15), 12_000.0)
        assertNull(Recibos.depositoDe(lejos, dep))
        assertEquals(setOf("2030-03|nomina|SEGUNDA", "2030-03|nomina|PRIMERA", "2030-03|nomina|2030-03-08", "2030-02|nomina|PRIMERA"), Recibos.porClave(listOf(bien, mal, aguinaldo, lejos), dep).keys)
        assertEquals("El recibo del 15 mar dice \$12,300.00 y te llegaron \$12,000.00.", Recibos.diferencias(listOf(bien, mal, aguinaldo, lejos), dep, f(3, 29)))
        assertNull(Recibos.diferencias(listOf(bien, aguinaldo), dep, f(3, 29)))
        assertNull("ya es viejo", Recibos.diferencias(listOf(mal), dep, f(6, 1)))
    }

    @Test fun loNormalDeCadaMitad() {
        val l = listOf(
            rec(f(1, 15), f(1, 15), 100.0), rec(f(2, 15), f(2, 15), 102.0), rec(f(3, 15), f(3, 15), 900.0, extras = 800.0),
            rec(f(4, 2), f(4, 15), 5_000.0, sueldo = 0.0, extras = 6_000.0), rec(f(1, 31), f(1, 31), 140.0, vales = 50.0),
        )
        assertEquals(100.0, Recibos.normal(l, Pago.PRIMERA)!!, 0.001)
        assertEquals(90.0, Recibos.normal(l, Pago.SEGUNDA)!!, 0.001)
        assertNull(Recibos.normal(emptyList(), Pago.PRIMERA))
    }

    @Test fun buscaElEstadoPorSuCorte() {
        val q = Recibos.busqueda(Tarjetas.BBVA_CREDITO, f(3, 1), listOf("a", "b"))
        assertTrue(q.startsWith("('a' in parents or 'b' in parents) and trashed = false"))
        assertTrue(q.contains("fullText contains '\"al 01 mar 2030\"'") && q.contains("al 27 feb 2030") && q.contains("al 03 mar 2030"))
        assertTrue(q.contains("createdTime > '2030-02-27T") && !q.contains("createdTime <"))
        assertTrue(Recibos.busqueda(Tarjetas.BBVA_DEBITO, f(3, 25), listOf("a")).contains("\"al 25/03/2030\""))
        val sep = Recibos.busqueda(Tarjetas.RAPPICARD, f(9, 10), listOf("a"))
        assertTrue(sep.contains("\"al 10 sept 2030\"") && sep.contains("\"al 10 sep 2030\"") && sep.contains("\"corte 10 sept 2030\""))
        val m = Recibos.busqueda(Tarjetas.MERCADO_PAGO, f(1, 20), listOf("a"))
        assertTrue(m.contains("\"diciembre 20 enero\"") && m.contains("createdTime < '2030-12-20T"))
    }

    @Test fun seGuardaCompleto() {
        val r = rec(f(3, 28), f(3, 31), 11_500.5, 2_000.0)
        assertEquals(r, Recibos.deTexto(Recibos.aTexto(r)))
        assertNull(Recibos.deTexto("roto"))
    }

    private companion object {
        const val SUELDO = """<n:Percepcion TipoPercepcion="001" Concepto="Sueldo" ImporteGravado="10000.00" ImporteExento="0"/>"""
        const val VALES = """<n:Percepcion TipoPercepcion="029" Concepto="Vales" ImporteGravado="0.00" ImporteExento="2000.00"/>"""
    }
}
