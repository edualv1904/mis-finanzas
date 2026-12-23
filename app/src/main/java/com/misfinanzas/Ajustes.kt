package com.misfinanzas

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Preferencias del usuario (no van en la base: no son movimientos).
 * Son estado de Compose, así que cualquier pantalla o el widget que las lea se redibuja al cambiarlas.
 */
object Ajustes {
    private const val ARCHIVO = "ajustes"
    private const val PEDIR_HUELLA = "pedir_huella"
    private const val OCULTAR_SALDOS = "ocultar_saldos"
    private const val MODO_OSCURO = "modo_oscuro"
    private const val SIN_AVISO_UBICACION = "sin_aviso_ubicacion"

    private const val ORDEN_TARJETAS = "orden_tarjetas"

    private var cargado = false

    /** Pedir huella, rostro o PIN al abrir la app. Activado de fábrica. */
    var pedirHuella by mutableStateOf(true)
        private set

    /** Cambia todas las cantidades por "$ ••••" para poder enseñar la app. */
    var saldosOcultos by mutableStateOf(false)
        private set

    /** Fondo oscuro en toda la app (los widgets se quedan blancos). No sigue al del teléfono: se elige en Más. */
    var modoOscuro by mutableStateOf(false)
        private set

    /** Dijiste "Ahora no" al aviso de ubicación. */
    var sinAvisoUbicacion by mutableStateOf(false)
        private set

    /** Tope mensual de cada [Topes.Tope] por id; 0 = sin alerta. */
    var topes by mutableStateOf(emptyMap<String, Double>())
        private set

    /** Nombres de las tarjetas en el orden en que las quieres ver; vacío = alfabético. */
    var ordenTarjetas by mutableStateOf(emptyList<String>())
        private set

    /** [deNuevo]: volver a leer lo guardado (al restaurar un respaldo). */
    @Synchronized
    fun cargar(ctx: Context, deNuevo: Boolean = false) {
        if (cargado && !deNuevo) return
        val p = ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
        pedirHuella = p.getBoolean(PEDIR_HUELLA, true)
        saldosOcultos = p.getBoolean(OCULTAR_SALDOS, false)
        modoOscuro = p.getBoolean(MODO_OSCURO, false)
        sinAvisoUbicacion = p.getBoolean(SIN_AVISO_UBICACION, false)
        topes = Topes.todos.associate { t -> t.id to (p.getString("tope_${t.id}", null)?.toDoubleOrNull() ?: t.inicial) }
        ordenTarjetas = p.getString(ORDEN_TARJETAS, null).orEmpty().split("\n").filter { it.isNotEmpty() }
        cargado = true
    }

    fun cambiarPedirHuella(ctx: Context, valor: Boolean) {
        pedirHuella = valor
        ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).edit().putBoolean(PEDIR_HUELLA, valor).apply()
    }

    fun cambiarSaldosOcultos(ctx: Context, valor: Boolean) {
        saldosOcultos = valor
        ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).edit().putBoolean(OCULTAR_SALDOS, valor).apply()
    }

    fun cambiarModoOscuro(ctx: Context, valor: Boolean) {
        modoOscuro = valor
        ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).edit().putBoolean(MODO_OSCURO, valor).apply()
    }

    fun ocultarAvisoUbicacion(ctx: Context) {
        sinAvisoUbicacion = true
        ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).edit().putBoolean(SIN_AVISO_UBICACION, true).apply()
    }

    fun cambiarOrdenTarjetas(ctx: Context, nombres: List<String>) {
        ordenTarjetas = nombres
        ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).edit().putString(ORDEN_TARJETAS, nombres.joinToString("\n")).apply()
    }

    /** [lista] en el orden que elegiste; lo que no has acomodado (una tarjeta nueva) va al final, como venía. */
    fun <T> enOrden(lista: List<T>, orden: List<String>, nombre: (T) -> String): List<T> =
        lista.sortedBy { orden.indexOf(nombre(it)).let { i -> if (i < 0) Int.MAX_VALUE else i } }

    fun tope(t: Topes.Tope): Double = topes[t.id] ?: t.inicial

    fun cambiarTope(ctx: Context, t: Topes.Tope, valor: Double) {
        val v = valor.coerceAtLeast(0.0)
        topes = topes + (t.id to v)
        ctx.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE).edit().putString("tope_${t.id}", v.toString()).apply()
    }
}
