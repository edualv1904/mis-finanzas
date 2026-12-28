package com.misfinanzas

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.misfinanzas.Presupuesto.Grupo
import com.misfinanzas.Presupuesto.Plan
import com.misfinanzas.data.Transaccion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Datos inventados. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PresupuestoTest {
    private val zona = ZoneId.systemDefault()
    private val credito = setOf("Azul", "Verde")
    private val d3 = LocalDate.of(2030, 3, 3)
    private val plan = Plan(d3, LocalDate.of(2030, 3, 20), false, 5000.0, mapOf("super" to 2000.0, "apps" to 200.0))

    private fun g(
        monto: Double, categoria: String = "Súper", dia: LocalDate = d3, comercio: String = "TIENDA LUNA", tarjeta: String = "Azul",
        miParte: Double? = null, tipo: String = Tipos.GASTO, fuente: String = "nu", moneda: String = "MXN", hora: Int = 12,
    ) = Transaccion(monto = monto, moneda = moneda, comercio = comercio, tarjeta = tarjeta, fecha = dia.atTime(hora, 0).atZone(zona).toInstant().toEpochMilli(),
        categoria = categoria, fuente = fuente, tipo = tipo, miParte = miParte)

    @Test fun soloCuentaComprasNuevasDeCreditoYMiParte() {
        val r = Presupuesto.resumen(plan, listOf(
            g(100.0), g(300.0, miParte = 100.0),
            g(999.0, tarjeta = "Débito"), g(999.0, fuente = Meses.FUENTE), g(999.0, Categorias.INTERESES),
            g(999.0, tipo = Tipos.INGRESO), g(999.0, tipo = Tipos.MSI), g(25.0, moneda = "USD"),
        ), credito, d3)
        assertEquals(200.0, r.total.gastado, 0.001)
        assertEquals(4800.0, r.total.quedan, 0.001)
        assertEquals(1800.0, r.grupos.getValue(Grupo.SUPER).quedan, 0.001)
    }

    @Test fun incluyeElPrimerYElUltimoDiaCompletos() {
        val r = Presupuesto.resumen(plan, listOf(
            g(1.0, dia = d3.minusDays(1), hora = 23), g(10.0, hora = 0), g(100.0, dia = plan.hasta, hora = 23), g(1000.0, dia = plan.hasta.plusDays(1), hora = 0),
        ), credito, plan.hasta)
        assertEquals(110.0, r.total.gastado, 0.001)
    }

    @Test fun gruposPorCategoriaYSuscripcionesEnFijos() {
        assertEquals(Grupo.FIJOS, Presupuesto.grupoDe(g(1.0, "Entretenimiento", comercio = "PAYPAL SPOTIFY")))
        assertEquals(Grupo.FIJOS, Presupuesto.grupoDe(g(1.0, "Compras", comercio = "STRIPE AMAZONPRIMESUB")))
        assertEquals(Grupo.COMPRAS, Presupuesto.grupoDe(g(1.0, "Compras", comercio = "AMAZON")))
        assertEquals(Grupo.COMPRAS, Presupuesto.grupoDe(g(1.0, "Entretenimiento", comercio = "CINE SOL")))
        assertEquals(Grupo.TRANSPORTE, Presupuesto.grupoDe(g(1.0, "Gasolina")))
        assertEquals(Grupo.COMPRAS, Presupuesto.grupoDe(g(1.0, "Otros")))
    }

    @Test fun cuantoPorDia() {
        val gastos = listOf(g(2150.0))
        val r = Presupuesto.resumen(plan, gastos, credito, LocalDate.of(2030, 3, 11))
        assertEquals(10, r.diasQuedan)
        assertEquals(285.0, r.porDia, 0.001)
        val ultimo = Presupuesto.resumen(plan, gastos, credito, plan.hasta)
        assertEquals(1, ultimo.diasQuedan)
        assertFalse(ultimo.terminado)
        val despues = Presupuesto.resumen(plan, gastos, credito, plan.hasta.plusDays(1))
        assertTrue(despues.terminado)
        assertEquals(0.0, despues.porDia, 0.001)
        val antes = Presupuesto.resumen(plan, emptyList(), credito, d3.minusDays(5))
        assertTrue(antes.porEmpezar)
        assertEquals(18, antes.diasQuedan)
        assertEquals(0f, antes.tiempo)
        // Pasado: nada por día, nunca negativo.
        assertEquals(0.0, Presupuesto.resumen(plan, listOf(g(6000.0)), credito, d3).porDia, 0.001)
    }

    @Test fun periodoQueSeRepite() {
        val p = plan.copy(desde = LocalDate.of(2030, 1, 16), repetir = true)
        fun de(m: Int, d: Int) = Presupuesto.periodo(p, LocalDate.of(2030, m, d)).let { it.desde to it.hasta }
        val enero = LocalDate.of(2030, 1, 16) to LocalDate.of(2030, 2, 15)
        assertEquals(enero, de(1, 2))
        assertEquals(enero, de(2, 15))
        assertEquals(LocalDate.of(2030, 2, 16) to LocalDate.of(2030, 3, 15), de(2, 16))
    }

    @Test fun repetirDesdeUn31NoDejaHuecosNiSeRecorre() {
        val p = plan.copy(desde = LocalDate.of(2030, 1, 31), repetir = true)
        var dia = p.desde
        var anterior = Presupuesto.periodo(p, dia)
        while (dia < LocalDate.of(2031, 2, 10)) {
            val x = Presupuesto.periodo(p, dia)
            assertTrue("$dia en $x", dia in x.desde..x.hasta)
            if (x != anterior) assertEquals(anterior.hasta.plusDays(1), x.desde)
            anterior = x
            dia = dia.plusDays(1)
        }
        assertEquals(LocalDate.of(2030, 3, 31), Presupuesto.periodo(p, LocalDate.of(2030, 4, 1)).desde)
    }

    @Test fun cadaNivelSeAvisaUnaVez() {
        fun r(apps: Double, super_: Double = 0.0) = Presupuesto.resumen(plan, listOf(g(apps, Categorias.APPS), g(super_)), credito, d3)
        assertNull(Presupuesto.aviso(r(100.0), Grupo.APPS, emptyMap()))
        val a80 = Presupuesto.aviso(r(160.0), Grupo.APPS, emptyMap())!!
        assertEquals(mapOf("apps" to 80), a80.niveles)
        assertNull(Presupuesto.aviso(r(190.0), Grupo.APPS, a80.niveles))
        // Gastar justo el límite no es pasarse.
        assertNull(Presupuesto.aviso(r(200.0), Grupo.APPS, a80.niveles))
        val pasado = Presupuesto.aviso(r(250.0), Grupo.APPS, a80.niveles)!!
        assertTrue(pasado.texto, "$50.00 arriba" in pasado.texto)
        assertNull(Presupuesto.aviso(r(300.0), Grupo.APPS, pasado.niveles))
        // Total y grupo a la vez: un aviso, el del total, y los dos quedan avisados.
        val ambos = Presupuesto.aviso(r(250.0, 5000.0), Grupo.APPS, emptyMap())!!
        assertEquals("Te pasaste de tu presupuesto", ambos.titulo)
        assertEquals(mapOf("total" to 100, "apps" to 100), ambos.niveles)
    }

    @Test fun grupoSinLimiteNoAvisa() =
        assertNull(Presupuesto.aviso(Presupuesto.resumen(plan, listOf(g(900.0, "Comida")), credito, d3), Grupo.COMIDA, emptyMap()))

    @Test fun seGuardaYSeVuelveALeer() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Presupuesto.guardar(ctx, plan)
        Presupuesto.cargar(ctx, deNuevo = true)
        assertEquals(plan, Presupuesto.plan)
        assertNotNull(Presupuesto.plan)
        Presupuesto.guardar(ctx, null)
        Presupuesto.cargar(ctx, deNuevo = true)
        assertNull(Presupuesto.plan)
    }
}
