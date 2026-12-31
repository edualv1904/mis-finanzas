package com.misfinanzas

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.data.NotificacionCruda
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Escucha las notificaciones de Google Wallet y de los bancos para registrar cada pago. */
class WalletListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        Escucha.latido(applicationContext)
        Bitacora.anotar(applicationContext, Bitacora.Area.LECTOR, "Conectado: escuchando notificaciones")
        // Recoge pagos cuya notificación siga visible pero que llegaron mientras no escuchábamos.
        activeNotifications?.forEach(::procesar)
    }

    override fun onListenerDisconnected() {
        Log.w(TAG, "Android desconectó el lector: pidiendo que lo vuelva a conectar")
        Bitacora.anotar(applicationContext, Bitacora.Area.LECTOR, "Android lo desconectó; pedí que lo conecte")
        requestRebind(ComponentName(this, WalletListener::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        Escucha.latido(applicationContext)
        procesar(sbn)
    }

    private fun procesar(sbn: StatusBarNotification) {
        if (!Recoleccion.vigila(sbn.packageName)) return
        val extras = sbn.notification.extras
        val titulo = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val texto = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val fecha = sbn.notification.`when`.takeIf { it > 0 } ?: sbn.postTime
        val fuente = Fuentes.para(sbn.packageName)
        val pago = fuente?.parse(titulo, texto)
        if (fuente == null || pago == null) {
            val destino = Ruido.destino(titulo, texto)
            // Los códigos de seguridad no se guardan. En el log nunca va el texto, el comercio ni el monto.
            if (destino == Ruido.Destino.DESCARTAR) return
            Log.i(TAG, "Notificación de ${sbn.packageName} no reconocida ($destino)")
            if (titulo.isNotBlank() || texto.isNotBlank()) {
                val esEstado = AvisoEstado.reconoce(fuente?.id, titulo, texto)
                val etiqueta = if (esEstado || destino == Ruido.Destino.IGNORAR) "ignorar" else null
                scope.launch {
                    val dao = FinanzasDb.get(applicationContext).dao()
                    dao.guardarCruda(NotificacionCruda(paquete = sbn.packageName, titulo = titulo, texto = texto, fecha = fecha, etiqueta = etiqueta))
                    dao.recortarCrudas()
                    if (etiqueta == null) Bitacora.anotar(applicationContext, Bitacora.Area.MOVIMIENTOS, "No supe leer un aviso de ${fuente?.id ?: sbn.packageName}: quedó por revisar")
                    if (esEstado) AvisoEstado.alRecibir(applicationContext, fuente!!.id, titulo, texto, fecha)
                }
            }
            return
        }
        val clave = Claves.de(fuente.id, sbn.key, titulo, texto, fecha)

        scope.launch {
            val resultado = Registro.registrarPago(applicationContext, pago, fuente.id, fecha, clave)
            Log.i(TAG, "$resultado: aviso de ${fuente.id}")
            if (resultado == Registro.Resultado.NUEVO) {
                Bitacora.anotar(applicationContext, Bitacora.Area.MOVIMIENTOS, "Registré un aviso de ${fuente.id}")
                // Una transferencia que te llega puede ser el pago de alguien que te debe.
                if (pago.tipo == Tipos.INGRESO && !SmsCobros.confirmarExactos(applicationContext)) Cobros.alRecibirAbono(applicationContext, pago.monto)
            }
            // También al juntar dos avisos: si BBVA llegó primero, hasta ahora se sabe que fue una compra.
            if (resultado != Registro.Resultado.REPETIDO) Ubicacion.anotar(applicationContext, clave, fecha)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "WalletListener"
    }
}
