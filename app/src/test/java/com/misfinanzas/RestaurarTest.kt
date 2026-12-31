package com.misfinanzas

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Grupo
import com.misfinanzas.data.GrupoGasto
import com.misfinanzas.data.Transaccion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Respaldar, vaciar el teléfono y recuperar lo mismo. Sin Drive. Datos inventados. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RestaurarTest {
    private lateinit var ctx: Context

    @Before
    fun abrir() {
        ctx = ApplicationProvider.getApplicationContext()
        FinanzasDb.usar(null)
    }

    @After
    fun cerrar() {
        FinanzasDb.get(ctx).close()
        FinanzasDb.usar(null)
    }

    private fun mov(i: Int) = Transaccion(monto = i * 10.5, comercio = "TIENDA $i", tarjeta = Tarjetas.NU, fecha = 1_795_000_000_000L + i, categoria = "Otros", fuente = "nu", claveUnica = "nu|$i", lat = if (i == 1) 1.5 else null)
    private fun prefs(n: String) = ctx.getSharedPreferences(n, Context.MODE_PRIVATE)

    @Test
    fun vuelveTodoLoDelRespaldo() = runBlocking {
        val dao = FinanzasDb.get(ctx).dao()
        for (i in 1..30) dao.insertar(mov(i))
        val antes = dao.gastosRango(0, Long.MAX_VALUE)
        val corte = LocalDate.of(2026, 12, 15)
        EstadosTarjeta.guardar(ctx, "Nu", corte, 500.0, 100.0)
        Ajustes.cambiarOrdenTarjetas(ctx, listOf("Nu", "Banamex"))
        Cobros.descartar(ctx, 7L)
        Cobros.descartar(ctx, 9L)
        prefs("respaldo").edit().putString("red_casa", "Casa").putString("splits", "{\"1\":{}}").commit()
        val copia = Respaldo.copiaParaPruebas(ctx, File(ctx.cacheDir, "prueba.db"))

        // Como si fuera una instalación nueva, con un gasto que ya entró.
        antes.forEach { dao.eliminar(it) }
        dao.insertar(mov(99))
        prefs("estados_tarjeta").edit().clear().commit()
        prefs("cobros").edit().clear().commit()
        prefs("respaldo").edit().clear().putString("red_casa", "Otra").commit()
        Ajustes.cambiarOrdenTarjetas(ctx, emptyList())

        val c = Respaldo.prepararArchivo(ctx, copia)
        assertEquals(30, c.movs)
        assertEquals(1, c.movsHoy)
        assertEquals("preparar no toca nada", 1, dao.cuantos())
        Respaldo.restaurar(ctx, token = null)

        assertEquals(antes, dao.gastosRango(0, Long.MAX_VALUE))
        assertEquals(EstadosTarjeta.Estado(500.0, 100.0), EstadosTarjeta.de("Nu", corte))
        assertEquals(listOf("Nu", "Banamex"), Ajustes.ordenTarjetas)
        assertEquals(setOf(7L, 9L), Cobros.descartados(ctx))
        assertEquals("{\"1\":{}}", prefs("respaldo").getString("splits", null))
        assertEquals("el WiFi es de cada instalación", "Otra", prefs("respaldo").getString("red_casa", null))
        // Se puede deshacer con la copia que quedó en el teléfono.
        assertEquals(1, Respaldo.prepararArchivo(ctx, File(ctx.filesDir, "antes-de-restaurar.db")).movs)
        Respaldo.restaurar(ctx, token = null)
        assertEquals(listOf("TIENDA 99"), dao.gastosRango(0, Long.MAX_VALUE).map { it.comercio })
    }

    @Test
    fun rechazaLoQueNoSirve() = runBlocking {
        val f = File(ctx.cacheDir, "malo.db")
        f.writeText("esto no es una base")
        assertTrue(runCatching { Respaldo.prepararArchivo(ctx, f) }.isFailure)
        f.delete()
        FinanzasDb.get(ctx).dao().insertar(mov(1))
        Respaldo.copiaParaPruebas(ctx, f)
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 99 }
        assertTrue(runCatching { Respaldo.prepararArchivo(ctx, f) }.exceptionOrNull()!!.message!!.contains("más nueva"))
        assertEquals(1, FinanzasDb.get(ctx).dao().cuantos())
    }

    @Test
    fun cualesSeQuitan() {
        val semanas = (0..19L).map { "finanzas-${LocalDate.of(2026, 12, 26).minusWeeks(it)}.db" }
        val nombres = semanas + "finanzas-2026-12-26-101500.db" + "finanzas-2026-12-26-091500.db" + "otra-cosa.db"
        val quedan = nombres - Respaldo.sobran(nombres)
        assertTrue("el más nuevo del día" , "finanzas-2026-12-26-101500.db" in quedan)
        assertFalse("finanzas-2026-12-26-091500.db" in quedan)
        assertTrue("lo que no es respaldo no se toca", "otra-cosa.db" in quedan)
        // 8 semanas (llegan al 7 nov) y el último de octubre, septiembre y agosto.
        assertEquals(8 + 3 + 1, quedan.size)
        assertTrue("finanzas-2026-10-31.db" in quedan)
        assertTrue(Respaldo.sospechoso(3, 1380))
        assertFalse(Respaldo.sospechoso(1370, 1380))
        assertFalse(Respaldo.sospechoso(3, null))
    }

    @Test
    fun avisaALos14Dias() {
        val dia = 86_400_000L
        assertFalse(Respaldo.tocaAvisar(ultimo = 0, avisado = 0, ahora = 13 * dia))
        assertTrue(Respaldo.tocaAvisar(ultimo = 0, avisado = 0, ahora = 14 * dia))
        assertFalse(Respaldo.tocaAvisar(ultimo = 0, avisado = 14 * dia, ahora = 20 * dia))
        assertTrue(Respaldo.tocaAvisar(ultimo = 0, avisado = 14 * dia, ahora = 21 * dia))
    }

    /** Un Drive en memoria: id → contenido. */
    private class DriveFalso : Drive("") {
        val archivos = mutableMapOf<String, ByteArray>()
        val papelera = mutableSetOf<String>()
        var sinRed = false
        private var n = 0
        override fun existe(id: String) = true
        override fun crearCarpeta(nombre: String, dentroDe: String?) = "c${++n}"
        override fun subir(nombre: String, carpeta: String, archivo: File, tipo: String, movs: Int?) = "a${++n}".also { archivos[it] = archivo.readBytes() }
        override fun renombrar(id: String, nombre: String) = Unit
        override fun aPapelera(id: String) { papelera += id }
        override fun borrar(id: String) { archivos.remove(id) }
        override fun bajar(id: String, destino: File) {
            if (sinRed) { destino.writeText("a medias"); throw java.io.IOException("se cortó") }
            destino.writeBytes(archivos[id] ?: throw HttpError(404, ""))
        }
    }

    @Test
    fun lasFotosQueNoBajaronNoSeBorranDeDrive() = runBlocking {
        val dao = FinanzasDb.get(ctx).dao()
        val g = dao.insertarGrupo(Grupo(nombre = "Viaje"))
        Grupos.guardarGasto(ctx, GrupoGasto(grupoId = g, fecha = 1L, concepto = "Cena", monto = 90.0, pago = Grupos.YO, tipo = Grupos.GASTO), mapOf(Grupos.YO to 90.0))
        val gasto = dao.grupoGastosTodos().single().id
        val fotos = (1..2).map { File(Tickets.carpetaGrupo(ctx, g).apply { mkdirs() }, "gasto-$gasto-$it.jpg").apply { writeText("foto $it") } }
        val drive = DriveFalso()
        Respaldo.sincronizarSplits(ctx, drive, "raiz")
        val copia = Respaldo.copiaParaPruebas(ctx, File(ctx.cacheDir, "fotos.db"))

        fotos.forEach { it.delete() }
        Respaldo.prepararArchivo(ctx, copia)
        Respaldo.restaurar(ctx, token = null)
        drive.sinRed = true
        Respaldo.sincronizarSplits(ctx, drive, "raiz")
        assertEquals("siguen en Drive", emptySet<String>(), drive.papelera)
        assertFalse("ninguna a medias", fotos.any { it.exists() })

        drive.sinRed = false
        val subidas = drive.archivos.size
        Respaldo.sincronizarSplits(ctx, drive, "raiz")
        assertEquals(listOf("foto 1", "foto 2"), fotos.map { it.readText() })
        assertEquals("no se vuelven a subir", 2, drive.archivos.values.count { String(it).startsWith("foto") })
        assertTrue(drive.archivos.size <= subidas + 1)

        // La que sí quitaste se va, pero a la papelera.
        fotos[1].delete()
        Respaldo.sincronizarSplits(ctx, drive, "raiz")
        assertEquals(1, drive.papelera.size)
    }
}
