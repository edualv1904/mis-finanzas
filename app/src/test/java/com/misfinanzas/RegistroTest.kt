package com.misfinanzas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.misfinanzas.data.CategoriaComercio
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Grupo
import com.misfinanzas.data.GrupoGasto
import com.misfinanzas.data.GrupoMiembro
import com.misfinanzas.data.NotificacionCruda
import com.misfinanzas.data.TarjetaConfig
import com.misfinanzas.data.Transaccion
import com.misfinanzas.data.TransaccionDao
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** Lo que escribe en la base, con Room en memoria. Datos inventados. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RegistroTest {
    private lateinit var ctx: Context
    private lateinit var db: FinanzasDb
    private lateinit var dao: TransaccionDao
    private val t0 = 1_795_000_000_000L
    private val hora = 3_600_000L

    @Before
    fun abrir() {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, FinanzasDb::class.java).build()
        FinanzasDb.usar(db)
        dao = db.dao()
    }

    @After
    fun cerrar() {
        FinanzasDb.usar(null)
        db.close()
    }

    private suspend fun todas() = dao.gastosRango(0, Long.MAX_VALUE) + dao.observarMovs()
    private suspend fun TransaccionDao.observarMovs(): List<Transaccion> =
        (1L..200L).mapNotNull { porId(it) }.filter { it.tipo != Tipos.GASTO }
    private suspend fun gastado() = dao.sumaGastos(0, Long.MAX_VALUE)
    private suspend fun pago(p: Pago, fuente: String, fecha: Long, clave: String) = Registro.registrarPago(ctx, p, fuente, fecha, clave)
    private suspend fun compra(monto: Double, comercio: String = "TIENDA LUNA", tarjeta: String = Tarjetas.NU, tipo: String = Tipos.GASTO, clave: String? = null, nota: String = ""): Transaccion {
        val id = dao.insertar(Transaccion(monto = monto, comercio = comercio, tarjeta = tarjeta, fecha = t0, categoria = "Otros", fuente = "nu", claveUnica = clave, tipo = tipo, nota = nota))
        return dao.porId(id)!!
    }

    private suspend fun split(t: Transaccion, partes: Map<String, Double>): Long {
        val g = dao.insertarGrupo(Grupo(nombre = "Viaje"))
        dao.insertarMiembros(partes.keys.filter { it != Grupos.YO }.map { GrupoMiembro(grupoId = g, persona = it) })
        Grupos.guardarGasto(ctx, GrupoGasto(grupoId = g, fecha = t0, concepto = "Cena", monto = t.monto, pago = Grupos.YO, tipo = Grupos.GASTO, transaccionId = t.id), partes)
        return g
    }

    private fun importar(json: String) = File(ctx.filesDir, "importar.json").writeText(json)

    @Test
    fun loEliminadoNoRegresa() = runBlocking {
        for ((fuente, clave) in listOf("nu" to "nu|a|b|1", "wallet" to "wallet|k1")) {
            val p = Pago("TIENDA LUNA", 50.0, Tarjetas.NU)
            assertEquals(Registro.Resultado.NUEVO, pago(p, fuente, t0, clave))
            Registro.eliminar(ctx, dao.porClave(clave)!!)
            assertEquals(Registro.Resultado.REPETIDO, pago(p, fuente, t0, clave))
        }
        assertEquals(0.0, gastado(), 0.001)
    }

    /** Los de "por revisar" se vuelven a leer en cada arranque, y los primeros tienen la llave sin hora. */
    @Test
    fun loEliminadoConLlaveViejaNoRegresa() = runBlocking {
        val texto = "LUNA usó $50.00 para pre-autorizar una compra con tu RappiCard digital."
        dao.guardarCruda(NotificacionCruda(paquete = "com.grability.rappi", titulo = "Compra", texto = texto, fecha = t0, etiqueta = "gasto"))
        val id = dao.insertar(Transaccion(monto = 50.0, comercio = "LUNA", tarjeta = Tarjetas.RAPPICARD, fecha = t0, categoria = "Otros", fuente = "rappi", claveUnica = "rappi|Compra|$texto"))
        Registro.eliminar(ctx, dao.porId(id)!!)
        assertEquals(0, Registro.importarCrudasEtiquetadas(ctx))
        assertEquals(0.0, gastado(), 0.001)
    }

    @Test
    fun elCargoSinNombreTomaElDeWallet() = runBlocking {
        pago(Pago("Cargo a cuenta *1234", 80.0, Tarjetas.BBVA_DEBITO, Tipos.TRANSFERENCIA), "bbva", t0, "bbva|c|1")
        pago(Pago("PIZZERIA LUNA", 80.0, Tarjetas.BBVA_DEBITO), "wallet", t0 + 5_000, "wallet|k")
        val t = todas().single()
        assertEquals("PIZZERIA LUNA", t.comercio)
        assertEquals("Comida", t.categoria)
        assertEquals(Tipos.GASTO, t.tipo)
    }

    @Test
    fun noSonGemelas() = runBlocking {
        pago(Pago("Abono a cuenta *1234", 500.0, Tarjetas.BBVA_DEBITO, Tipos.INGRESO), "bbva", t0, "bbva|a|1")
        pago(Pago("TIENDA LUNA", 500.0, Tarjetas.BBVA_DEBITO), "wallet", t0 + 60_000, "wallet|1")
        assertEquals(2, todas().size)
        pago(Pago("CAFE MEXICO", 100.0, Tarjetas.NU), "nu", t0, "nu|1|1")
        pago(Pago("FARMACIA MEXICO", 100.0, Tarjetas.NU), "wallet", t0 + 26 * hora, "wallet|2")
        assertEquals(4, todas().size)
        pago(Pago("TIENDA SOL", 50.0, Tarjetas.NU, moneda = "USD"), "wallet", t0, "wallet|3")
        pago(Pago("PAN", 50.0, Tarjetas.NU), "nu", t0 + 5_000, "nu|2|2")
        assertEquals(6, todas().size)
    }

    @Test
    fun mismoComercioEscritoDistintoSigueSiendoUno() = runBlocking {
        pago(Pago("PASTELERIA LUNA", 100.0, Tarjetas.RAPPICARD), "rappi", t0, "rappi|1|1")
        assertEquals(Registro.Resultado.FUSIONADO, pago(Pago("REST PASTELERIALUNA", 100.0, Tarjetas.RAPPICARD), "wallet", t0 + 26 * hora, "wallet|1"))
    }

    @Test
    fun variasDeWalletPorRevisarEntranTodasUnaVez() = runBlocking {
        for (i in 1..3) dao.guardarCruda(NotificacionCruda(paquete = "com.google.android.apps.walletnfcrel", titulo = "Tienda $i", texto = "MXN${i}0.00 con Nu", fecha = t0 + i * hora, etiqueta = "gasto"))
        assertEquals(3, Registro.importarCrudasEtiquetadas(ctx))
        assertEquals(0, Registro.importarCrudasEtiquetadas(ctx))
    }

    @Test
    fun compraAMesesSiempreCuadra() = runBlocking {
        val c = compra(3000.0)
        split(c, mapOf(Grupos.YO to 1000.0, "Ana" to 1000.0, "Luis" to 1000.0))
        Registro.pasarAMeses(ctx, dao.porId(c.id)!!, 3, YearMonth.of(2027, 1))
        assertEquals(1000.0, gastado(), 0.001) // antes: 999.99
        // Guardarla como "Gasto" no la cuenta doble.
        Registro.guardar(ctx, dao.porId(c.id)!!.copy(tipo = Tipos.GASTO), false)
        assertEquals(Tipos.MSI, dao.porId(c.id)!!.tipo)
        assertEquals(1000.0, gastado(), 0.001)
        // Cambia el monto: mensualidades, split y tu parte lo siguen.
        Registro.guardar(ctx, dao.porId(c.id)!!.copy(monto = 3300.0), false)
        assertEquals(3300.0, dao.mensualidadesDe(Meses.prefijo(c.id)).sumOf { it.monto }, 0.001)
        assertEquals(1100.0, gastado(), 0.001)
        // Se borra del split: otra vez es todo tuyo.
        Grupos.borrarGasto(ctx, dao.gastoDeMovimiento(c.id)!!)
        assertEquals(3300.0, gastado(), 0.001)
        Registro.eliminar(ctx, dao.porId(c.id)!!)
        assertEquals(0.0, gastado(), 0.001)
    }

    @Test
    fun elSplitSigueAlMovimiento() = runBlocking {
        val c = compra(900.0)
        split(c, mapOf(Grupos.YO to 300.0, "Ana" to 200.0, "Luis" to 400.0))
        Registro.guardar(ctx, c.copy(monto = 1000.0), false) // c trae miParte vieja (null): no debe pisar la buena
        val g = dao.gastoDeMovimiento(c.id)!!
        assertEquals(1000.0, g.monto, 0.001)
        assertEquals(1000.0, dao.partesDe(g.id).sumOf { it.monto }, 0.001)
        assertEquals(333.33, gastado(), 0.001)
        Registro.eliminar(ctx, dao.porId(c.id)!!)
        assertNull(dao.grupoGastoPorId(g.id)!!.transaccionId)
    }

    @Test
    fun duplicadoConservaLoAgregado() = runBlocking {
        val quitar = compra(900.0, nota = "Cena", clave = "nu|1")
        split(quitar, mapOf(Grupos.YO to 300.0, "Ana" to 600.0))
        dao.ponerUbicacion(quitar.id, 1.0, 2.0, "Calle 1")
        val conservar = compra(900.0, clave = "nu|2")
        Registro.marcarDuplicado(ctx, dao.porId(quitar.id)!!, conservar)
        val t = todas().single()
        assertEquals(conservar.id, t.id)
        assertEquals(300.0, t.miParte!!, 0.001)
        assertEquals("Cena", t.nota)
        assertEquals("Calle 1", t.lugar)
        assertEquals(conservar.id, dao.gruposGastosUnico().transaccionId)
    }

    private suspend fun TransaccionDao.gruposGastosUnico() = grupoGastosTodos().single()

    @Test
    fun juntarDosDelMismoSplit() = runBlocking {
        split(compra(900.0), mapOf(Grupos.YO to 300.0, "Ana" to 200.0, "Anita" to 400.0))
        Personas.renombrar(ctx, Personas.Perfil("Anita", emptyList(), emptyList(), emptyList(), emptyList()), "Ana")
        assertEquals(listOf("Ana"), dao.miembrosTodos().map { it.persona })
        assertEquals(mapOf(Grupos.YO to 300.0, "Ana" to 600.0), dao.partesTodas().associate { it.persona to it.monto })
    }

    @Test
    fun archivoRotoSeAparta() = runBlocking {
        importar("{\"nuevos\": [{}]}")
        assertEquals(0, Registro.importarArchivo(ctx))
        assertFalse(File(ctx.filesDir, "importar.json").exists())
        assertTrue(File(ctx.filesDir, "importar.error.json").exists())
        importar("{\"tarjetas\": []}")
        assertEquals(0, Registro.importarArchivo(ctx))
        assertFalse(File(ctx.filesDir, "importar.json").exists())
    }

    @Test
    fun elEstadoLigaDevolucionesYAjustaMontos() = runBlocking {
        val c = compra(2100.0, "CURSO LUNA", clave = "nu|c")
        val rappi = compra(120.0, "JUEGO SOL", clave = "nu|j")
        val json = """{"nuevos":[{"monto":1900.0,"moneda":"MXN","comercio":"Reembolso CURSO LUNA","tarjeta":"Nu","fecha":$t0,
            "categoria":"Otros","fuente":"estado","clave":"estado|x","tipo":"ingreso"}],
            "devoluciones":[{"compra":${c.id},"devolucionClave":"estado|x"}],"ajustarMonto":[{"id":${rappi.id},"monto":119.5}]}"""
        repeat(2) { importar(json); Registro.importarArchivo(ctx) } // cargarlo dos veces no resta dos veces
        assertEquals(200.0 + 119.5, gastado(), 0.001)
        assertEquals(2100.0, dao.porId(c.id)!!.monto, 0.001)
        assertEquals(Tipos.TRANSFERENCIA, dao.porClave("estado|x")!!.tipo)
    }

    @Test
    fun elArchivoCambiaLaCategoriaRecordada() = runBlocking {
        dao.guardarCategoria(CategoriaComercio("TIENDA LUNA", "Compras"))
        importar("""{"comercios":[{"comercio":"TIENDA LUNA","categoria":"Tienditas"}]}""")
        Registro.importarArchivo(ctx)
        assertEquals("Tienditas", dao.categoriaDe("TIENDA LUNA"))
    }

    @Test
    fun losDolaresNoSumanHastaSaberLosPesos() = runBlocking {
        val usd = Pago("LIBRO LUNA", 50.0, Tarjetas.RAPPICARD, moneda = "USD")
        val mxn = Pago("LIBRO LUNA", 910.0, Tarjetas.RAPPICARD)
        Registro.registrarPago(ctx, usd, "wallet", t0, "wallet|a")
        assertEquals(0.0, gastado(), 0.001)
        // Otra compra de 50 pesos no es la misma.
        assertEquals(Registro.Resultado.NUEVO, Registro.registrarPago(ctx, Pago("CAFE SOL", 50.0, Tarjetas.RAPPICARD), "rappi", t0 + 1000, "rappi|b"))
        assertEquals(Registro.Resultado.FUSIONADO, Registro.registrarPago(ctx, mxn, "rappi", t0 + 2000, "rappi|c"))
        assertEquals(960.0, gastado(), 0.001)
        assertEquals(2, dao.cuantos())
        // En el orden contrario también se queda con los pesos.
        Registro.registrarPago(ctx, mxn, "rappi", t0 + 9_000_000_000, "rappi|d")
        assertEquals(Registro.Resultado.FUSIONADO, Registro.registrarPago(ctx, usd, "wallet", t0 + 9_000_001_000, "wallet|e"))
        assertEquals(1870.0, dao.gastosRango(0, Long.MAX_VALUE).sumOf { it.mio }, 0.001)
    }

    @Test
    fun elEstadoPoneLosPesosDeUnoEnDolares() = runBlocking {
        Registro.registrarPago(ctx, Pago("LIBRO LUNA", 50.0, Tarjetas.NU, moneda = "USD"), "wallet", t0, "wallet|a")
        importar("""{"ajustarMonto":[{"id":${dao.porClave("wallet|a")!!.id},"monto":910.0}]}""")
        Registro.importarArchivo(ctx)
        assertEquals(910.0, gastado(), 0.001)
    }

    @Test
    fun unAvisoPorRevisarSeGuardaUnaSolaVez() = runBlocking {
        dao.guardarCruda(NotificacionCruda(paquete = "com.nu.production", titulo = "Listo", texto = "Enviaste $350.00 a LUNA SOL desde tu cuenta", fecha = t0))
        val n = dao.crudasTodas().single()
        val b = Registro.borrador(ctx, n, Tipos.GASTO)
        assertEquals(0L, b.id)
        assertEquals("LUNA SOL", b.comercio)
        assertEquals(350.0, b.monto, 0.001)
        assertEquals("abrir el formulario no guarda nada", null, dao.crudasTodas().single().etiqueta)
        Registro.registrarAviso(ctx, n, b.copy(monto = 340.0), recordarCategoria = false)
        assertEquals("gasto", dao.crudasTodas().single().etiqueta)
        assertEquals(340.0, gastado(), 0.001)
        // Cuando la app aprenda a leerlo, no lo duplica.
        assertEquals(Registro.Resultado.REPETIDO, Registro.registrarPago(ctx, Pago("LUNA SOL", 350.0, Tarjetas.NU), "nu", t0, Borrador.clave(n)))
        // Deshacer y marcarlo otra vez abre el mismo movimiento.
        dao.etiquetarCruda(n.id, null)
        val otra = Registro.borrador(ctx, n, Tipos.TRANSFERENCIA)
        assertEquals(340.0, otra.monto, 0.001)
        Registro.registrarAviso(ctx, n, otra, recordarCategoria = false)
        assertEquals(0.0, gastado(), 0.001)
        assertEquals(1, dao.cuantos())
    }

    @Test
    fun unAvisoDeAlgoQueYaEstabaNoSeRegistra() = runBlocking {
        compra(350.0, "LUNA")
        dao.guardarCruda(NotificacionCruda(paquete = "com.nu.production", titulo = "Listo", texto = "Enviaste $350.00 a LUNA SOL", fecha = t0))
        val n = dao.crudasTodas().single()
        assertEquals(1, Registro.posiblesDuplicados(ctx, Registro.borrador(ctx, n, Tipos.GASTO)).size)
        Registro.avisoYaRegistrado(ctx, n, Tipos.GASTO)
        assertEquals(Registro.Resultado.REPETIDO, Registro.registrarPago(ctx, Pago("LUNA SOL", 350.0, Tarjetas.NU), "nu", t0, Borrador.clave(n)))
        assertEquals(350.0, gastado(), 0.001)
    }

    @Test
    fun cambiaCategoriasYaAprobadas() = runBlocking {
        val c = compra(80.0, "TIENDA LUNA")
        importar("""{"categorias":[{"id":${c.id},"categoria":"Salud"}]}""")
        Registro.importarArchivo(ctx)
        assertEquals(c.copy(categoria = "Salud"), dao.porId(c.id))
        importar("""{"categorias":[{"id":${c.id},"categoria":"Inventada"}]}""")
        Registro.importarArchivo(ctx)
        assertEquals("Salud", dao.porId(c.id)!!.categoria)
    }

    @Test
    fun ligarUnGastoDeSplitCapturadoAMano() = runBlocking {
        val c = compra(1500.14)
        val g = dao.insertarGrupo(Grupo(nombre = "Viaje"))
        Grupos.guardarGasto(ctx, GrupoGasto(grupoId = g, fecha = t0, concepto = "Súper", monto = 1500.15, pago = Grupos.YO, tipo = Grupos.GASTO), mapOf(Grupos.YO to 750.08, "Ana" to 750.07))
        importar("""{"ligarSplit":[{"gasto":${dao.gruposGastosUnico().id},"movimiento":${c.id}}]}""")
        Registro.importarArchivo(ctx)
        assertEquals(750.07, gastado(), 0.001)
        assertEquals(1500.14, dao.gruposGastosUnico().monto, 0.001)
    }

    @Test
    fun unaCompraAMesesNoSeCuentaDobleConElSegundoAviso() = runBlocking {
        pago(Pago("TIENDA LUNA", 12_000.0, Tarjetas.NU), "nu", t0, "nu|a|1")
        Registro.pasarAMeses(ctx, todas().single(), 12, YearMonth.of(2027, 1))
        assertEquals(Registro.Resultado.FUSIONADO, pago(Pago("TIENDA LUNA", 12_000.0, Tarjetas.NU), "wallet", t0 + 3 * hora, "wallet|k"))
        assertEquals(Tipos.MSI, dao.porClave("nu|a|1")!!.tipo)
        assertEquals(12_000.0, gastado(), 0.001)
    }

    private suspend fun acuerdo(meses: Int?, desde: YearMonth, pagados: Int, activo: Boolean = true, monto: Double = 40.0): Acuerdo {
        val id = dao.insertarAcuerdo(Acuerdo(persona = "Ana", concepto = "Plan", monto = monto, dia = 1, desde = desde.toString(), meses = meses, activo = activo))
        dao.insertarCobros((0 until pagados).map { k -> Cobro(acuerdoId = id, mes = desde.plusMonths(k.toLong()).toString(), numero = k + 1, monto = monto, vence = t0, pagado = t0) })
        return dao.acuerdosTodos().first { it.id == id }
    }
    private suspend fun elAcuerdo(id: Long) = dao.acuerdosTodos().first { it.id == id }

    @Test
    fun editarUnCobroTerminadoNoLoReabre() = runBlocking {
        val a = acuerdo(null, YearMonth.now().minusMonths(6), 3, activo = false)
        Cobros.editar(ctx, a.copy(monto = 45.0))
        assertFalse(elAcuerdo(a.id).activo)
        assertEquals(3, dao.cobrosDe(a.id).size)
        // El que se cerró solo porque ya estaba pagado sí se reabre si le agregas meses.
        val b = acuerdo(1, YearMonth.now().minusMonths(1), 1, activo = false)
        Cobros.editar(ctx, b.copy(meses = 2))
        assertTrue(elAcuerdo(b.id).activo)
        assertEquals(1, dao.cobrosDe(b.id).count { it.pagado == null })
    }

    @Test
    fun corregirElNombreNoPisaUnPagoParcial() = runBlocking {
        val a = acuerdo(1, YearMonth.now(), 0, monto = 1_000.0)
        Cobros.generar(ctx)
        dao.cambiarMontoCobro(dao.cobrosDe(a.id).single().id, 600.0)
        Cobros.editar(ctx, a.copy(concepto = "Cena"))
        assertEquals(600.0, dao.cobrosDe(a.id).single().monto, 0.001)
        Cobros.editar(ctx, elAcuerdo(a.id).copy(monto = 1_200.0))
        assertEquals(1_200.0, dao.cobrosDe(a.id).single().monto, 0.001)
    }

    @Test
    fun deshacerUnPagoSoloReabreSiSeCerroPagado() = runBlocking {
        val a = acuerdo(null, YearMonth.now().minusMonths(6), 1, activo = false)
        Cobros.marcar(ctx, dao.cobrosDe(a.id).single(), null, null)
        assertFalse(elAcuerdo(a.id).activo)
        assertEquals(1, dao.cobrosDe(a.id).count { it.pagado == null })
        val b = acuerdo(1, YearMonth.now(), 1, activo = false)
        Cobros.marcar(ctx, dao.cobrosDe(b.id).single(), null, null)
        assertTrue(elAcuerdo(b.id).activo)
        Cobros.marcar(ctx, dao.cobrosDe(b.id).single(), t0, null)
        assertFalse(elAcuerdo(b.id).activo)
    }

    @Test
    fun reactivarNoCobraLosMesesParados() = runBlocking {
        val a = acuerdo(null, YearMonth.now().minusMonths(6), 2, activo = false)
        Cobros.reactivar(ctx, a)
        assertEquals(listOf(YearMonth.now().toString()), dao.cobrosDe(a.id).filter { it.pagado == null }.map { it.mes })
        val b = acuerdo(4, YearMonth.now().minusMonths(3), 1, activo = false)
        Cobros.reactivar(ctx, b)
        assertEquals(3, dao.cobrosDe(b.id).count { it.pagado == null })
    }

    @Test
    fun elPagoDeUnSplitNoEsIngreso() = runBlocking {
        val g = split(compra(1_000.0), mapOf(Grupos.YO to 500.0, "Ana" to 500.0))
        pago(Pago("Abono a cuenta *1234", 500.0, Tarjetas.BBVA_DEBITO, Tipos.INGRESO), "bbva", t0, "bbva|BBVA|Abono a tu cuenta *1234 de $500.00|1")
        suspend fun dep() = dao.porClave("bbva|BBVA|Abono a tu cuenta *1234 de $500.00|1")!!
        assertEquals(listOf(dep().id), Grupos.depositosDe(499.5, t0, dao.ingresosDesde(0)).map { it.id })
        assertTrue(Grupos.depositosDe(499.5, t0, dao.ingresosDesde(0), setOf(dep().id)).isEmpty())
        val p = GrupoGasto(grupoId = g, fecha = t0, concepto = "Pago", monto = 500.0, pago = "Ana", tipo = Grupos.PAGO, transaccionId = dep().id)
        suspend fun guardado() = dao.grupoGastosTodos().single { it.tipo == Grupos.PAGO }
        Grupos.guardarGasto(ctx, p, mapOf(Grupos.YO to 500.0))
        assertEquals(Tipos.TRANSFERENCIA, dep().tipo)
        assertTrue(dep().entro)
        assertNull(dep().miParte)
        // Corregir el depósito no cambia lo anotado en el split.
        Registro.guardar(ctx, dep().copy(monto = 510.0), false)
        assertEquals(500.0, guardado().monto, 0.001)
        // Quitar la liga, o borrar el pago, lo regresa a ingreso.
        Grupos.guardarGasto(ctx, guardado().copy(transaccionId = null), mapOf(Grupos.YO to 500.0))
        assertEquals(Tipos.INGRESO, dep().tipo)
        Grupos.guardarGasto(ctx, guardado().copy(transaccionId = dep().id), mapOf(Grupos.YO to 500.0))
        Grupos.borrarGasto(ctx, guardado())
        assertEquals(Tipos.INGRESO, dep().tipo)
        assertEquals(500.0, gastado(), 0.001)
    }

    @Test
    fun faltaElLugarSoloDeUnaCompraReciente() {
        val t = Transaccion(monto = 80.0, comercio = "PIZZERIA LUNA", tarjeta = Tarjetas.BBVA_DEBITO, fecha = t0, categoria = "Comida", fuente = "bbva")
        assertTrue(Ubicacion.faltaLugar(t, t0 + 60_000))
        assertFalse("el segundo aviso llegó horas después", Ubicacion.faltaLugar(t, t0 + 3 * hora))
        assertFalse(Ubicacion.faltaLugar(t.copy(lat = 1.0, lon = 1.0), t0))
        assertFalse(Ubicacion.faltaLugar(t.copy(tipo = Tipos.TRANSFERENCIA), t0))
    }

    @Test
    fun losMontosDeUnAvisoSeTapan() {
        assertEquals("Compra por $ •••• en LUNA, $ ••••.", com.misfinanzas.ui.sinMontos("Compra por \$1,250.00 en LUNA, \$ 5.", true))
        assertEquals("Compra por \$5", com.misfinanzas.ui.sinMontos("Compra por \$5", false))
    }

    @Test
    fun elTopeSeRevisaAunqueBbvaAviseAntes() = runBlocking {
        val ahora = System.currentTimeMillis()
        val topes = ctx.getSharedPreferences("topes", Context.MODE_PRIVATE)
        pago(Pago("Cargo a cuenta *1234", 1_500.0, Tarjetas.BBVA_DEBITO, Tipos.TRANSFERENCIA), "bbva", ahora, "bbva|c|1")
        assertEquals(0, topes.getInt("nivel_domicilio", 0))
        pago(Pago("RAPPI LUNA", 1_500.0, Tarjetas.BBVA_DEBITO), "wallet", ahora + 5_000, "wallet|k")
        assertEquals(100, topes.getInt("nivel_domicilio", 0))
    }

    @Test
    fun duplicadoSigueSiendoGasto() = runBlocking {
        for (seVaLaCompra in listOf(true, false)) {
            val cargo = compra(300.0, "${BbvaParser.CARGO} *1234", Tarjetas.BBVA_DEBITO, Tipos.TRANSFERENCIA)
            val pizza = compra(300.0, "PIZZERIA LUNA", Tarjetas.BBVA_DEBITO)
            if (seVaLaCompra) Registro.marcarDuplicado(ctx, pizza, cargo) else Registro.marcarDuplicado(ctx, cargo, pizza)
            val queda = todas().single()
            assertEquals("PIZZERIA LUNA", queda.comercio)
            assertEquals(300.0, gastado(), 0.001)
            dao.eliminar(queda)
        }
        // Un depósito nunca se vuelve gasto.
        val abono = compra(300.0, "Ana", Tarjetas.BBVA_DEBITO, Tipos.INGRESO)
        Registro.marcarDuplicado(ctx, compra(300.0), abono)
        assertEquals(Tipos.INGRESO, todas().single().tipo)
    }

    private fun dia(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
    private suspend fun aMeses(): Transaccion {
        dao.guardarTarjeta(TarjetaConfig(nombre = Tarjetas.NU, diaCorte = 20, diaLimite = 10))
        dao.guardarTarjeta(TarjetaConfig(nombre = Tarjetas.BANAMEX, diaCorte = 5, diaLimite = 25))
        val c = compra(3000.0)
        Registro.pasarAMeses(ctx, c, 3, YearMonth.of(2030, 2))
        return dao.porId(c.id)!!
    }
    private suspend fun cuotas(c: Transaccion) = dao.mensualidadesDe(Meses.prefijo(c.id)).map { it.tarjeta to dia(it.fecha) }

    @Test
    fun otraTarjetaSeLlevaLasMensualidades() = runBlocking {
        val c = aMeses()
        assertEquals(listOf("2030-01-20", "2030-02-20", "2030-03-20"), cuotas(c).map { it.second })
        Registro.guardar(ctx, c.copy(tarjeta = Tarjetas.BANAMEX), recordarCategoria = false)
        assertEquals("se pagan en los mismos meses", listOf("2030-02-05", "2030-03-05", "2030-04-05").map { Tarjetas.BANAMEX to it }, cuotas(c))
        Registro.guardar(ctx, dao.porId(c.id)!!.copy(tarjeta = Tarjetas.NU), recordarCategoria = false)
        assertEquals(listOf("2030-01-20", "2030-02-20", "2030-03-20").map { Tarjetas.NU to it }, cuotas(c))
        assertEquals(3000.0, gastado(), 0.001)
    }

    @Test
    fun otroDiaDeCorteSeLlevaLoGuardado() = runBlocking {
        val c = aMeses()
        fun f(m: Int, d: Int) = LocalDate.of(2030, m, d)
        val hoy = f(2, 25)
        val nu = dao.tarjetasConfig().first { it.nombre == Tarjetas.NU }.copy(pagadoCorte = f(2, 20).toEpochDay())
        dao.guardarTarjeta(nu)
        EstadosTarjeta.guardar(ctx, Tarjetas.NU, f(2, 20), 1000.0, 0.0)
        Registro.guardarTarjeta(ctx, nu.copy(diaCorte = 18), hoy)
        assertEquals("la ya pagada se queda", listOf("2030-01-20", "2030-02-18", "2030-03-18"), cuotas(c).map { it.second })
        val nueva = dao.tarjetasConfig().first { it.nombre == Tarjetas.NU }
        assertEquals(f(2, 18).toEpochDay(), nueva.pagadoCorte)
        assertEquals(1000.0, EstadosTarjeta.de(Tarjetas.NU, f(2, 18))!!.monto, 0.001)
        assertNull(EstadosTarjeta.de(Tarjetas.NU, f(2, 20)))
        Registro.guardarTarjeta(ctx, nueva.copy(diaCorte = 20), hoy)
        assertEquals(listOf("2030-01-20", "2030-02-20", "2030-03-20"), cuotas(c).map { it.second })
        assertEquals(f(2, 20).toEpochDay(), dao.tarjetasConfig().first { it.nombre == Tarjetas.NU }.pagadoCorte)
        // El corte pasa a un día que todavía no llega: el que sale como último ya se había pagado.
        Registro.guardarTarjeta(ctx, nu.copy(diaCorte = 27), hoy)
        assertEquals(f(1, 27).toEpochDay(), dao.tarjetasConfig().first { it.nombre == Tarjetas.NU }.pagadoCorte)
    }
}
