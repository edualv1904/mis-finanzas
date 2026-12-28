package com.misfinanzas

import com.misfinanzas.Documentos.Pago
import com.misfinanzas.data.Transaccion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Datos inventados. */
class DocumentosTest {
    private fun abono(m: Int, d: Int, monto: Double = 12_000.0, tarjeta: String = Tarjetas.BBVA_DEBITO, tipo: String = Tipos.INGRESO) = Transaccion(
        monto = monto, comercio = "Abono a cuenta", tarjeta = tarjeta, categoria = "Otros", fuente = "bbva", tipo = tipo,
        fecha = LocalDate.of(2030, m, d).atTime(6, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
    )
    private val cortes = mapOf("Azul" to 11, "Verde" to 31)
    private val feb = YearMonth.of(2030, 2)

    @Test fun cadaDepositoEnSuQuincena() {
        val n = Documentos.nominas(listOf(
            abono(3, 1), abono(2, 14), abono(2, 18), abono(1, 31), abono(2, 7),
            abono(2, 15, 9_000.0), abono(2, 15, tarjeta = "Azul"), abono(2, 15, tipo = Tipos.TRANSFERENCIA),
        )).map { Triple(it.mes.monthValue, it.pago, it.fecha.dayOfMonth) }
        assertEquals(listOf(Triple(1, Pago.SEGUNDA, 31), Triple(2, Pago.EXTRA, 7), Triple(2, Pago.PRIMERA, 14), Triple(2, Pago.EXTRA, 18), Triple(2, Pago.SEGUNDA, 1)), n)
    }

    @Test fun listaDelMes() {
        val docs = Documentos.delMes(feb, cortes, Documentos.nominas(listOf(abono(2, 14), abono(2, 18))))
        assertEquals(listOf("Azul", "Verde", Tarjetas.BBVA_DEBITO, "Primera quincena", "Segunda quincena", "Pago extra del día 18"), docs.map { it.nombre })
        assertEquals(docs.size, docs.map { it.clave }.toSet().size)
        assertEquals(LocalDate.of(2030, 2, 13), docs[0].listo)
        assertEquals("corte 31 en febrero", LocalDate.of(2030, 3, 2), docs[1].listo)
        assertNull(docs[4].listo)
    }

    @Test fun pendientesSinPalomitaYNoMuyViejos() {
        val n = Documentos.nominas(listOf(abono(2, 14)))
        val hoy = LocalDate.of(2030, 2, 16)
        val nombres = { hechos: Set<String> -> Documentos.pendientes(hoy, cortes, n, hechos).map { it.clave } }
        assertEquals(listOf("2030-01|estado|Azul", "2030-01|estado|Verde", "2030-01|estado|BBVA Débito", "2030-02|estado|Azul", "2030-02|nomina|PRIMERA"), nombres(emptySet()))
        assertEquals(listOf("2030-02|estado|Azul"), nombres(nombres(emptySet()).toSet() - "2030-02|estado|Azul"))
        assertTrue(Documentos.pendientes(LocalDate.of(2030, 6, 1), emptyMap(), n, emptySet()).none { it.nomina })
    }

    @Test fun elDebitoSaleDespuesDelCorte() {
        val d = Documentos.delMes(feb, cortes, emptyList()).single { it.nombre == Tarjetas.BBVA_DEBITO }
        assertEquals(LocalDate.of(2030, 2, 28), d.listo)
    }

    @Test fun avisaUnaVezElSabadoSiguiente() {
        // El 15 de febrero de 2030 es viernes.
        val n = Documentos.nominas(listOf(abono(2, 15)))
        val s = LocalDate.of(2030, 2, 16)
        assertNull(Documentos.sabadoQueToca(s.minusDays(1).atTime(20, 0), n, null))
        assertNull(Documentos.sabadoQueToca(s.atTime(9, 59), n, null))
        assertEquals(s, Documentos.sabadoQueToca(s.atTime(10, 0), n, null))
        assertEquals(s, Documentos.sabadoQueToca(s.plusDays(2).atTime(23, 0), n, s.minusDays(14)))
        assertNull(Documentos.sabadoQueToca(s.atTime(12, 0), n, s))
        assertNull(Documentos.sabadoQueToca(s.plusDays(3).atTime(8, 0), n, null))
        assertNull(Documentos.sabadoQueToca(s.plusDays(7).atTime(12, 0), n, s))
    }

    @Test fun soloEnlacesSeguros() {
        val bueno = "https://app.ejemplo.com/#/login?e=AbC&redirect=L3Yy%3D%3D"
        assertEquals(bueno, Documentos.enlaceValido("  $bueno\n"))
        for (malo in listOf("", "app.ejemplo.com", "http://app.ejemplo.com", "https://", "javascript:alert(1)", "https://a.com otra cosa")) assertNull(malo, Documentos.enlaceValido(malo))
    }

    @Test fun texto() {
        val docs = Documentos.delMes(feb, cortes, Documentos.nominas(listOf(abono(2, 14))))
        assertEquals("Recibo de nómina: primera quincena. Estados de cuenta: Azul, Verde.", Documentos.texto(listOf(docs[0], docs[1], docs[3])))
        assertEquals("Estado de cuenta: Azul.", Documentos.texto(listOf(docs[0])))
    }
}
