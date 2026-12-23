package com.misfinanzas

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.TarjetaConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AvisoEstadoTest {
    @Test
    fun reconoceLosAvisos() {
        assertEquals(Tarjetas.NU, AvisoEstado.tarjeta("nu", "Tu estado de cuenta ya está disponible", "La fecha límite de pago es el 10/11."))
        assertEquals(Tarjetas.MERCADO_PAGO, AvisoEstado.tarjeta("mercadopago", "Ya puedes pagar tu tarjeta", "Cortó el resumen de movimientos y vence el  10 de diciembre."))
        assertEquals(Tarjetas.BBVA_CREDITO, AvisoEstado.tarjeta("bbva", "BBVA", "Ya puedes consultar tu estado de cuenta"))
        assertNull("el de débito", AvisoEstado.tarjeta("bbva", "BBVA", "Ya está disponible el estado de cuenta de tu cuenta *1234"))
        assertNull(AvisoEstado.tarjeta("mercadopago", "Tienes un recibo que vence hoy", "Paga ahora $ 90 a LUZ."))
        assertNull(AvisoEstado.tarjeta("nu", "Te sugerimos hacer tu pago antes del martes", "La fecha límite de pago de tu tarjeta Nu es el 10"))
        assertNull(AvisoEstado.tarjeta("rappi", "El tiempo se acaba", "Tu fecha de corte en RappiCard es mañana, difiere"))
    }

    @Test
    fun porFecha() {
        val corte = LocalDate.of(2027, 1, 20)
        assertFalse(AvisoEstado.tocaPorFecha(corte, corte.plusDays(1)))
        assertTrue(AvisoEstado.tocaPorFecha(corte, corte.plusDays(2)))
        assertTrue(AvisoEstado.tocaPorFecha(corte, corte.plusDays(9)))
        assertFalse(AvisoEstado.tocaPorFecha(corte, corte.plusDays(10)))
        val texto = AvisoEstado.texto(LocalDate.of(2027, 2, 9))
        assertTrue(texto, texto.contains("9 de febrero"))
    }

    @Test
    fun unaSolaVezPorCorte() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val db = Room.inMemoryDatabaseBuilder(app, FinanzasDb::class.java).allowMainThreadQueries().build()
        FinanzasDb.usar(db)
        try {
            val avisos = shadowOf(app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            val hoy = LocalDate.now()
            // Nu avisa el mismo día en que corta.
            val t = TarjetaConfig(nombre = Tarjetas.NU, diaCorte = hoy.dayOfMonth, diaLimite = 10, avisarDiasAntes = 3)
            db.dao().guardarTarjeta(t)
            val ms = hoy.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            repeat(2) { AvisoEstado.alRecibir(app, "nu", "Tu estado de cuenta ya está disponible", "", ms) }
            assertEquals(1, avisos.size())
            avisos.setNotificationsEnabled(true)
            (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancelAll()
            AvisoEstado.revisar(app, listOf(t), hoy.plusDays(2))
            assertEquals("ya se avisó de ese corte", 0, avisos.size())
        } finally {
            db.close()
            FinanzasDb.usar(null)
        }
    }
}
