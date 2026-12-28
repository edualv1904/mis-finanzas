package com.misfinanzas

import com.misfinanzas.Bitacora.Area
import com.misfinanzas.Bitacora.Entrada
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BitacoraTest {
    private fun e(hora: Long, texto: String, area: Area = Area.DRIVE, falla: Boolean = false) = Entrada(hora, area, falla, texto)

    @Test fun loRepetidoVaEnUnRenglon() {
        val l = listOf(e(1, "Encontré A"), e(2, "Nada nuevo"), e(3, "Conectado", Area.LECTOR), e(4, "Nada nuevo"), e(5, "Encontré B"), e(6, "Nada nuevo"))
            .fold(emptyList<Entrada>()) { a, x -> Bitacora.agregar(a, x) }
        assertEquals(listOf("Nada nuevo" to 1, "Encontré B" to 1, "Nada nuevo" to 2, "Conectado" to 1, "Encontré A" to 1), l.map { it.texto to it.veces })
        assertEquals(4L, l[2].hora)
        assertEquals(1000, (1..1100).fold(l) { a, i -> Bitacora.agregar(a, e(i.toLong(), "x$i")) }.size)
    }

    @Test fun seGuardaCompleta() {
        val x = Entrada(7, Area.RESPALDO, true, "Falló | algo", 3)
        assertEquals(x, Bitacora.deTexto(Bitacora.aTexto(x)))
        assertNull(Bitacora.deTexto("roto"))
    }

    @Test fun elErrorNoLlevaSuMensaje() {
        val t = Bitacora.tipo(RuntimeException("PAGO DE 500 EN TIENDA", IllegalStateException("cuenta 1234")))
        assertTrue(t, t.startsWith("IllegalStateException en BitacoraTest.kt:"))
        assertFalse(t.contains("1234") || t.contains("TIENDA"))
    }

    @Test fun subeCadaTrescientas() {
        val l = (1..450).fold(emptyList<Entrada>()) { a, i -> Bitacora.agregar(a, e(i.toLong(), "x$i")) }
        assertEquals(450, Bitacora.lote(l, 0).size)
        assertEquals(300, Bitacora.lote(l, 150).size)
        assertTrue(Bitacora.lote(l, 151).isEmpty())
        val t = Bitacora.paraDrive(listOf(Entrada(120_000, Area.DRIVE, true, "B", 2), Entrada(0, Area.APP, false, "A"))).lines()
        assertTrue(t[0].endsWith("App  A") && t[1].endsWith("Drive  FALLA: B (2 veces)"))
    }

    @Test fun soloBorraBitacorasViejas() {
        val hoy = java.time.LocalDate.of(2030, 5, 10)
        assertTrue(Bitacora.vencida("bitacora-2030-03-09.txt", hoy))
        assertFalse(Bitacora.vencida("bitacora-2030-03-10.txt", hoy))
        for (n in listOf("finanzas-2029-01-01.db", "bitacora-2029-01-01.db", "mi bitacora-2029-01-01.txt", "bitacora-2029-13-01.txt")) assertFalse(n, Bitacora.vencida(n, hoy))
    }
}
