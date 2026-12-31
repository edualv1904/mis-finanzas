package com.misfinanzas

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.misfinanzas.ui.App
import com.misfinanzas.ui.PantallaBloqueo
import com.misfinanzas.ui.Tema
import com.misfinanzas.ui.barrasDelSistema

class MainActivity : ComponentActivity() {

    /** Mientras sea true no se dibuja nada de la app, solo la pantalla de bloqueo. */
    private var bloqueada by mutableStateOf(false)
    private var autenticando = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ajustes.cargar(applicationContext)
        Respaldo.cargar(applicationContext)
        Bitacora.cargar(applicationContext)
        Presupuesto.cargar(applicationContext)
        Documentos.cargar(applicationContext)
        Recibos.cargar(applicationContext)
        Alcanza.cargar(applicationContext)
        Metas.cargar(applicationContext)
        barrasDelSistema()
        // Girar la pantalla recrea la actividad: no debe volver a pedir la huella.
        bloqueada = debeBloquear() && !desbloqueada
        // Lo que etiquetaste en "Notificaciones" y ya sabemos leer pasa a tus movimientos.
        lifecycleScope.launch(Dispatchers.IO) {
            Registro.importarArchivo(applicationContext)
            Topes.reclasificarUnaVez(applicationContext)
            Registro.depurarCrudasUnaVez(applicationContext)
            Registro.importarCrudasEtiquetadas(applicationContext)
            Ubicacion.completarDirecciones(applicationContext)
            Registro.limpiarIgnoradas(applicationContext)
            // Por si el widget se quedó en "cargando" (p. ej. después de instalar una versión nueva).
            Registro.refrescarWidgets(applicationContext)
        }
        RecordatorioPagoWorker.programar(applicationContext)
        Respaldo.programar(applicationContext)
        Cobros.programar(applicationContext)
        SmsCobros.cargar(applicationContext)
        Deudas.programar(applicationContext)
        Escucha.programar(applicationContext)
        setContent {
            // Al cambiar el modo oscuro en Más, las barras del sistema cambian con la app.
            LaunchedEffect(Ajustes.modoOscuro) { barrasDelSistema() }
            Tema {
                if (bloqueada) {
                    PantallaBloqueo(onDesbloquear = ::desbloquear)
                } else {
                    App(
                        abrirAjustesNotificaciones = {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        puedeBloquear = puedeBloquear(),
                        identificar = ::pedirIdentidad,
                        abrir = intent?.getStringExtra(Cobros.EXTRA_ABRIR),
                    )
                    // Un aviso abre su pantalla una sola vez, no cada vez que desbloqueas.
                    LaunchedEffect(Unit) { intent?.removeExtra(Cobros.EXTRA_ABRIR) }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Si saliste un rato de la app, al volver hay que identificarse otra vez.
        if (!bloqueada && salida != 0L && SystemClock.elapsedRealtime() - salida > GRACIA_MS && debeBloquear()) {
            bloqueada = true
            desbloqueada = false
        }
        // Ya se tomó en cuenta: girar la pantalla o el PIN de una acción no deben contar otra vez esa salida.
        salida = 0L
        if (bloqueada) desbloquear()
    }

    override fun onResume() {
        super.onResume()
        // Si el lector de notificaciones se quedó callado (Android lo desconecta a veces), se reconecta.
        Escucha.asegurar(applicationContext)
        // Que la vista previa de "recientes" no enseñe tus cantidades.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!Ajustes.pedirHuella)
    }

    override fun onStop() {
        super.onStop()
        // La pantalla del PIN es otra actividad: no cuenta como haber salido.
        if (!autenticando && !isChangingConfigurations) salida = SystemClock.elapsedRealtime()
    }

    private fun puedeBloquear(): Boolean =
        Build.VERSION.SDK_INT >= 28 && getSystemService(KeyguardManager::class.java).isDeviceSecure

    private fun debeBloquear() = Ajustes.pedirHuella && puedeBloquear()

    private fun desbloquear() = pedirIdentidad("Confirma que eres tú") {
        bloqueada = false
        desbloqueada = true
    }

    /**
     * Pide huella, rostro o PIN y, solo si acierta, hace [alAcertar]. Sirve para abrir la app y para lo
     * que no debe poder hacer alguien más con tu teléfono en la mano. Sin bloqueo de pantalla no hay
     * con qué pedirlo: se hace directo.
     */
    private fun pedirIdentidad(motivo: String, alAcertar: () -> Unit) {
        if (autenticando) return
        if (!puedeBloquear()) { alAcertar(); return }
        autenticando = true
        val b = BiometricPrompt.Builder(this)
            .setTitle("Mis Finanzas")
            .setSubtitle(motivo)
        when {
            Build.VERSION.SDK_INT >= 30 -> b.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
            Build.VERSION.SDK_INT >= 29 -> @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
            else -> b.setNegativeButton("Cancelar", mainExecutor) { _, _ -> autenticando = false }
        }
        b.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                autenticando = false
                alAcertar()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Cancelado o demasiados intentos: no se hace nada (bloqueada, queda el botón para reintentar).
                autenticando = false
                // Saliste con el aviso de huella abierto: onStop no lo contó como salida.
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) salida = SystemClock.elapsedRealtime()
            }
        })
    }

    private companion object {
        /** Salir menos de esto (contestar un mensaje, copiar algo) no vuelve a pedir la huella. */
        const val GRACIA_MS = 60_000L
        /** Vive con el proceso: si Android cierra la app, al abrirla se pide de nuevo. */
        var salida = 0L
        var desbloqueada = false
    }
}
