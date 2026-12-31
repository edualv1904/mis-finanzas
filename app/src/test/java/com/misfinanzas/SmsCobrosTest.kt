package com.misfinanzas

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.misfinanzas.data.Acuerdo
import com.misfinanzas.data.Cobro
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.Transaccion
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Nada se manda de verdad. Personas, teléfonos y CLABE inventados. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SmsCobrosTest {
    private lateinit var app: Application
    private lateinit var db: FinanzasDb
    private val clabe = "012" + "0".repeat(14) + "1"
    private val dia = LocalDate.of(2030, 1, 15)
    private fun ms(d: LocalDate) = Deudas.mediodia(d)

    @Before
    fun abrir() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.POST_NOTIFICATIONS)
        SmsCobros.porAndroid = { _, numero, texto, _ -> assertEquals("+525500000000", numero); mandados += texto }
        db = Room.inMemoryDatabaseBuilder(app, FinanzasDb::class.java).allowMainThreadQueries().build()
        FinanzasDb.usar(db)
        app.getSharedPreferences("sms_cobros", Context.MODE_PRIVATE).edit().clear().commit()
        SmsCobros.cargar(app, deNuevo = true)
        android.provider.Settings.Secure.putString(app.contentResolver, "enabled_notification_listeners", "${app.packageName}/.WalletListener")
        oido(System.currentTimeMillis())
    }

    @After
    fun cerrar() {
        SmsCobros.porAndroid = deVerdad
        db.close()
        FinanzasDb.usar(null)
    }

    private fun oido(cuando: Long) = app.getSharedPreferences("escucha", Context.MODE_PRIVATE).edit().putLong("ultima", cuando).commit()
    private val mandados = mutableListOf<String>()
    private val deVerdad = SmsCobros.porAndroid
    private fun salio(): String? = mandados.also { assertTrue("dos a la vez", it.size <= 1) }.lastOrNull().also { mandados.clear() }
    private suspend fun revisar(d: LocalDate, hora: Int = 11) = SmsCobros.revisar(app, d.atTime(hora, 0))
    private fun config(solo: Boolean = false) = SmsCobros.Config(activo = true, nombre = "Luis", telefono = "55 0000 0000", confirmarSolo = solo)
    private suspend fun debe(monto: Double = 500.25, persona: String = "Lucho"): Cobro {
        val a = db.dao().insertarAcuerdo(Acuerdo(persona = persona, concepto = "Bici", monto = monto, dia = 15, desde = "2030-01", meses = 10))
        db.dao().insertarCobros(listOf(Cobro(acuerdoId = a, mes = "2030-01", numero = 1, monto = monto, vence = ms(dia))))
        return db.dao().cobrosDe(a).single()
    }
    private suspend fun deposito(monto: Double, d: LocalDate): Long =
        db.dao().insertar(Transaccion(monto = monto, comercio = "Abono", tarjeta = Tarjetas.BBVA_DEBITO, fecha = ms(d), categoria = "Otros", fuente = "bbva", tipo = Tipos.INGRESO))

    @Test
    fun clabeYTelefono() {
        assertTrue(SmsCobros.clabeValida(clabe))
        assertFalse("un dígito mal", SmsCobros.clabeValida(clabe.dropLast(1) + "2"))
        assertFalse(SmsCobros.clabeValida("0120"))
        assertEquals("BBVA", SmsCobros.banco(clabe))
        assertEquals(listOf("+525500000000", "+525500000000", "+525500000000", null), listOf("55 0000 0000", "+52 55 0000 0000", "5215500000000", "123").map(SmsCobros::telefono))
    }

    @Test
    fun losMensajesCabenEnUnSms() {
        val a = Acuerdo(1, "Lucho", "Bici", 850.25, 15, "2030-01", 12)
        val c = Cobro(1, 1, "2030-09", 9, 850.25, ms(LocalDate.of(2030, 9, 15)))
        val luis = config()
        val primero = SmsCobros.mensaje(luis, listOf(c to a), LocalDate.of(2030, 9, 15), true, clabe)
        val luego = SmsCobros.mensaje(luis, listOf(c to a), LocalDate.of(2030, 9, 22), false, clabe)
        assertEquals("Hola Luis, te recuerdo los $850.25 de Bici (pago 9 de 12), que tocan hoy. CLABE $clabe (BBVA). Gracias!", primero)
        assertEquals("Hola Luis, siguen pendientes los $850.25 de Bici (pago 9 de 12), del 15 de septiembre. CLABE $clabe (BBVA). Si ya pagaste, avisame. Gracias!", luego)
        for (t in listOf(primero, luego)) assertTrue("${t.length}", t.length <= 160)
        assertFalse(SmsCobros.mensaje(luis.copy(conClabe = false), listOf(c to a), dia, true, clabe).contains("CLABE"))
        assertEquals("Que onda Luis, faltan los $850.25 de Bici (pago 9 de 12), del 15 de septiembre", SmsCobros.mensaje(luis.copy(primero = "Qué onda {nombre}, faltan {cobro} {clabe}", conClabe = false), listOf(c to a), dia, true, clabe).replace("é", "e"))
    }

    @Test
    fun cadaSemanaHastaElTope() = runBlocking {
        val c = debe()
        revisar(dia)
        assertNull("apagado", salio())
        SmsCobros.guardar(app, "lucho", config())
        revisar(dia.minusDays(1))
        assertNull("todavía no toca", salio())
        revisar(dia, hora = 7)
        assertNull("muy temprano", salio())
        oido(System.currentTimeMillis() - 3 * 60 * 60_000L)
        revisar(dia)
        assertNull("lector dormido", salio())
        oido(System.currentTimeMillis())
        revisar(dia)
        assertTrue(salio()!!.contains("que tocan hoy"))
        for (d in listOf(0L, 3L, 6L)) { revisar(dia.plusDays(d)); assertNull("día $d", salio()) }
        for (semana in 1L..3L) { revisar(dia.plusWeeks(semana)); assertTrue(salio()!!.contains("siguen pendientes")) }
        revisar(dia.plusWeeks(4))
        assertNull("ya van 4", salio())
        assertEquals(4, SmsCobros.enviados(app, c.id))
    }

    @Test
    fun seDetieneSiPagaPausaODuda() = runBlocking {
        val c = debe()
        SmsCobros.guardar(app, "lucho", config())
        val dep = deposito(501.0, dia.minusDays(2))
        revisar(dia)
        assertNull("llegó un depósito parecido: primero te pregunta", salio())
        Cobros.descartar(app, dep)
        SmsCobros.pausar(app, "lucho", dia.plusDays(7))
        revisar(dia)
        assertNull("en pausa", salio())
        revisar(dia.plusDays(7))
        assertNotNull(salio())
        Cobros.marcar(app, c, ms(dia.plusDays(8)), null)
        db.dao().cobrosPendientes().forEach { db.dao().marcarCobro(it.id, 1L, null) }
        revisar(dia.plusDays(20))
        assertNull("ya pagó", salio())
    }

    @Test
    fun siNoSalioLoVuelveAIntentar() = runBlocking {
        val c = debe()
        SmsCobros.guardar(app, "lucho", config())
        revisar(dia)
        assertNotNull(salio())
        val i = Intent("sms_enviado").putExtra("clave", "lucho").putExtra("ids", longArrayOf(c.id)).putExtra("antes", -1L)
        SmsCobros.recibir(app, i, salio = false)
        assertEquals(0, SmsCobros.enviados(app, c.id))
        revisar(dia, hora = 13)
        assertNotNull(salio())
        SmsCobros.recibir(app, i, salio = true)
        revisar(dia, hora = 15)
        assertNull("sin mandar dos", salio())
    }

    @Test
    fun confirmaSoloLoExacto() = runBlocking {
        val c = debe()
        SmsCobros.guardar(app, "lucho", config(solo = true).copy(desde = ms(dia.minusDays(5))))
        // Guardar al activar pone "desde" en hoy; aquí las fechas son inventadas.
        SmsCobros.guardar(app, "lucho", SmsCobros.personas.getValue("lucho").copy(desde = ms(dia.minusDays(5))))
        deposito(500.0, dia)
        assertFalse("parecido no basta", SmsCobros.confirmarExactos(app))
        val dep = deposito(500.25, dia)
        assertTrue(SmsCobros.confirmarExactos(app))
        assertEquals(dep, db.dao().cobrosDe(c.acuerdoId).first().abonoId)
        Cobros.marcar(app, c, null, null)
        assertFalse("lo deshiciste: no insiste", SmsCobros.confirmarExactos(app))
    }

    /** Debe la bici y una cena (una sola vez): las dos vencen el mismo día. */
    private suspend fun debeDosCosas(): List<Cobro> {
        val bici = debe()
        val a = db.dao().insertarAcuerdo(Acuerdo(persona = "Lucho", concepto = "Cena", monto = 300.0, dia = 15, desde = "2030-01", meses = 1))
        db.dao().insertarCobros(listOf(Cobro(acuerdoId = a, mes = "2030-01", numero = 1, monto = 300.0, vence = ms(dia))))
        return listOf(bici, db.dao().cobrosDe(a).single())
    }

    @Test
    fun variasCosasVanDesglosadasEnUnMensaje() = runBlocking {
        val (_, cena) = debeDosCosas()
        SmsCobros.guardar(app, "lucho", config())
        revisar(dia)
        assertEquals("Hola Luis, te recuerdo $800.25: Bici $500.25 (pago 1 de 10) y Cena $300.00. Gracias!", salio())
        SmsCobros.guardar(app, "lucho", SmsCobros.personas.getValue("lucho").copy(sin = setOf(cena.acuerdoId)))
        revisar(dia.plusDays(7))
        assertEquals("Hola Luis, siguen pendientes los $500.25 de Bici (pago 1 de 10), del 15 de enero. Si ya pagaste, avisame. Gracias!", salio())
    }

    @Test
    fun variosMesesDeLoMismo() {
        val a = Acuerdo(1, "Lucho", "Bici", 100.0, 15, "2030-01", 12)
        val dos = listOf(1, 2).map { Cobro(it.toLong(), 1, "2030-0$it", it, 100.0, ms(LocalDate.of(2030, it, 15))) to a }
        assertEquals("Hola Luis, siguen pendientes los $200.00 de Bici (pagos 1 y 2 de 12). Si ya pagaste, avisame. Gracias!", SmsCobros.mensaje(config(), dos, dia.plusDays(40), false, null))
    }

    @Test
    fun siPagaElTotalJuntoSeReconoce() = runBlocking {
        val dos = debeDosCosas()
        SmsCobros.guardar(app, "lucho", config())
        val dep = deposito(800.25, dia)
        revisar(dia)
        assertNull("parece que ya pagó todo", salio())
        val porId = db.dao().acuerdosTodos().associateBy { it.id }
        val d = Cobros.depositos(dos, db.dao().ingresosDesde(0), emptySet(), { porId[it.acuerdoId]?.persona }) { porId[it.acuerdoId]?.concepto }.single()
        assertEquals(dos.toSet(), d.candidatos.toSet())
        SmsCobros.guardar(app, "lucho", SmsCobros.personas.getValue("lucho").copy(confirmarSolo = true, desde = 0))
        assertTrue(SmsCobros.confirmarExactos(app))
        dos.forEach { c -> assertEquals(dep, db.dao().cobrosDe(c.acuerdoId).first { it.id == c.id }.abonoId) }
    }

    @Test
    fun siPuedeSerDeOtroPregunta() = runBlocking {
        debe(); debe(persona = "Ana")
        SmsCobros.guardar(app, "lucho", config(solo = true))
        SmsCobros.guardar(app, "lucho", SmsCobros.personas.getValue("lucho").copy(desde = 0))
        deposito(500.25, dia)
        assertFalse(SmsCobros.confirmarExactos(app))
    }

    @Test
    fun cambiarleElNombreConservaElRecordatorio() {
        val c = config().copy(pausa = dia, primero = "Hola {nombre}", sin = setOf(3L, 8L))
        assertEquals(c, SmsCobros.leer(SmsCobros.escribir(c)))
        SmsCobros.guardar(app, "lucho", c)
        SmsCobros.renombrar(app, "lucho", "luis")
        assertEquals(setOf("luis"), SmsCobros.personas.keys)
    }
}
