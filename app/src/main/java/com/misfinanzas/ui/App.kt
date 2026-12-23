package com.misfinanzas.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.misfinanzas.Ajustes
import com.misfinanzas.BuildConfig
import com.misfinanzas.Cobros
import com.misfinanzas.Deudas
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.Personas
import com.misfinanzas.R
import com.misfinanzas.Topes
import com.misfinanzas.widget.FinanzasWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Las cuatro de la barra de abajo. */
private enum class Seccion(val titulo: String, @DrawableRes val icono: Int) {
    INICIO("Inicio", R.drawable.ic_home),
    TARJETAS("Tarjetas", R.drawable.ic_credit_card),
    PERSONAS("Personas", R.drawable.ic_people),
    MAS("Más", R.drawable.ic_menu),
}

/** Lo que hay dentro de Personas, como pestañas. */
private enum class Pestana(val titulo: String) {
    PERSONAS("Personas"),
    SPLIT("Split"),
    ME_DEBEN("Me deben"),
    DEBO("Debo"),
}

/** Contenedor con la barra de abajo para moverse entre las secciones de la app. */
@Composable
fun App(
    abrirAjustesNotificaciones: () -> Unit,
    puedeBloquear: Boolean,
    /** Pide huella, rostro o PIN y solo si acierta hace lo segundo. */
    identificar: (motivo: String, alAcertar: () -> Unit) -> Unit,
    abrir: String? = null,
    vm: FinanzasViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Desde un aviso o un widget se abre directo en su pestaña de Personas.
    val pestanaPedida = when {
        abrir == Cobros.ABRIR_COBROS -> Pestana.ME_DEBEN
        abrir == Deudas.ABRIR_DEBO -> Pestana.DEBO
        abrir?.startsWith("split:") == true -> Pestana.SPLIT
        else -> null
    }
    var seccion by rememberSaveable { mutableStateOf(if (pestanaPedida != null) Seccion.PERSONAS else Seccion.INICIO) }
    var pestana by rememberSaveable { mutableStateOf(pestanaPedida ?: Pestana.PERSONAS) }
    var verMapa by rememberSaveable { mutableStateOf(false) }
    var verNotificaciones by rememberSaveable { mutableStateOf(false) }
    // Sube al tocar la barra: lo que estuviera abierto en la sección se cierra y empieza desde su lista.
    var visita by rememberSaveable { mutableStateOf(0) }
    val cobros by vm.cobros.collectAsStateWithLifecycle()
    val atrasados = cobros.count { Cobros.atrasado(it, System.currentTimeMillis()) }
    val sinRevisar by vm.crudasSinRevisar.collectAsStateWithLifecycle()
    var verRespaldo by rememberSaveable { mutableStateOf(false) }
    var verTope by rememberSaveable { mutableStateOf<String?>(null) }
    // Perfil abierto en Personas, y lo que se abrió desde él en Me deben / Debo (para regresar al perfil).
    var personaAbierta by rememberSaveable { mutableStateOf<String?>(null) }
    var conceptoDesdePersona by rememberSaveable { mutableStateOf<String?>(null) }
    var deudaDesdePersona by rememberSaveable { mutableStateOf<Long?>(null) }
    // Desde el widget de split se abre directo ese split.
    var grupoAbierto by rememberSaveable { mutableStateOf(abrir?.takeIf { it.startsWith("split:") }?.removePrefix("split:")?.toLongOrNull()) }
    var grupoDesdePersona by rememberSaveable { mutableStateOf(false) }
    val grupos by vm.grupos.collectAsStateWithLifecycle()
    val miembros by vm.miembros.collectAsStateWithLifecycle()
    val grupoGastos by vm.grupoGastos.collectAsStateWithLifecycle()
    val grupoPartes by vm.grupoPartes.collectAsStateWithLifecycle()
    val datosGrupos = remember(grupos, miembros, grupoGastos, grupoPartes) { DatosGrupos(grupos, miembros, grupoGastos, grupoPartes) }
    val todosAcuerdos by vm.acuerdos.collectAsStateWithLifecycle()
    val todasDeudas by vm.deudas.collectAsStateWithLifecycle()
    // La gente que ya conoces (Me deben, Debo, Grupos), para elegirla de una lista y no escribirla distinto.
    val conocidas = remember(todosAcuerdos, todasDeudas, miembros) {
        (todosAcuerdos.map { it.persona } + todasDeudas.map { it.persona } + miembros.map { it.persona })
            .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { Personas.clave(it) }
    }
    val olvidarPersona = {
        conceptoDesdePersona = null
        deudaDesdePersona = null
        grupoDesdePersona = false
    }
    val volverAPersona = {
        olvidarPersona()
        pestana = Pestana.PERSONAS
    }
    val irAPestana = { p: Pestana ->
        olvidarPersona()
        personaAbierta = null
        grupoAbierto = null
        pestana = p
    }
    val irA = { s: Seccion ->
        irAPestana(pestana)
        verMapa = false
        verNotificaciones = false
        visita++
        seccion = s
    }

    // Ocultar es libre; volver a mostrar pide huella: si le prestaste el teléfono a alguien, no puede verlas.
    val ocultar = { valor: Boolean ->
        if (valor) cambiarOcultos(ctx, scope, true)
        else identificar("Para mostrar las cantidades") { cambiarOcultos(ctx, scope, false) }
    }

    BackHandler(enabled = seccion != Seccion.INICIO || verMapa) {
        when {
            verMapa -> verMapa = false
            verNotificaciones -> verNotificaciones = false
            conceptoDesdePersona != null || deudaDesdePersona != null || grupoDesdePersona -> volverAPersona()
            else -> irA(Seccion.INICIO)
        }
    }

    val pestanas: @Composable () -> Unit = {
        // Cada pestaña mide lo que su texto; si no caben, se deslizan.
        ScrollableTabRow(selectedTabIndex = pestana.ordinal, edgePadding = 0.dp) {
            Pestana.entries.forEach { p ->
                Tab(pestana == p, { if (pestana != p) irAPestana(p) }, text = {
                    // El número va al lado: encima taparía el nombre.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.titulo, maxLines = 1, softWrap = false)
                        if (p == Pestana.ME_DEBEN && atrasados > 0) Badge { Text("$atrasados") }
                    }
                })
            }
        }
    }

    Scaffold(
        // Los márgenes del sistema los pone cada pantalla; aquí solo cuenta la barra de abajo.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            NavigationBar {
                Seccion.entries.forEach { s ->
                    NavigationBarItem(
                        selected = seccion == s,
                        onClick = { irA(s) },
                        icon = {
                            BadgedBox(badge = {
                                // Rojo solo para lo atrasado; lo que falta revisar no es una alerta.
                                if (s == Seccion.PERSONAS && atrasados > 0) Badge { Text("$atrasados") }
                                if (s == Seccion.MAS && sinRevisar > 0) Badge(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary,
                                ) { Text("$sinRevisar") }
                            }) { Icon(painterResource(s.icono), contentDescription = null) }
                        },
                        label = { Text(s.titulo) },
                    )
                }
            }
        },
    ) { margen ->
        Box(Modifier.padding(margen).consumeWindowInsets(margen)) {
            key(visita) {
                when (seccion) {
                    Seccion.INICIO ->
                        if (verMapa) PantallaMapa(vm, onVolver = { verMapa = false })
                        else PantallaPrincipal(
                            abrirAjustesNotificaciones,
                            onMapa = if (BuildConfig.HAY_MAPA) ({ verMapa = true }) else null,
                            onTope = { verTope = it.id },
                            onOcultar = ocultar,
                            vm = vm,
                            grupos = datosGrupos,
                        )
                    Seccion.TARJETAS -> PantallaTarjetas(vm)
                    Seccion.PERSONAS -> when (pestana) {
                        Pestana.PERSONAS -> {
                            val acuerdos by vm.acuerdos.collectAsStateWithLifecycle()
                            val deudas by vm.deudas.collectAsStateWithLifecycle()
                            val movs by vm.deudaMovs.collectAsStateWithLifecycle()
                            PantallaPersonas(
                                remember(acuerdos, cobros, deudas, movs, datosGrupos) { Personas.perfiles(acuerdos, cobros, deudas, movs, datosGrupos.porPersona()) },
                                abierta = personaAbierta,
                                onAbrir = { personaAbierta = it },
                                onAbrirConcepto = { conceptoDesdePersona = it; pestana = Pestana.ME_DEBEN },
                                onAbrirDeuda = { deudaDesdePersona = it; pestana = Pestana.DEBO },
                                onAbrirGrupo = { grupoAbierto = it; grupoDesdePersona = true; pestana = Pestana.SPLIT },
                                onRenombrar = vm::renombrarPersona,
                                pestanas = pestanas,
                            )
                        }
                        Pestana.SPLIT -> {
                            PantallaGrupos(
                                datosGrupos, conocidas,
                                abierto = grupoAbierto,
                                onAbrir = { id -> if (id == null && grupoDesdePersona) volverAPersona() else grupoAbierto = id },
                                onCrear = vm::crearGrupo,
                                onEditar = vm::editarGrupo,
                                onBorrar = vm::borrarGrupo,
                                onGuardarGasto = vm::guardarGrupoGasto,
                                onBorrarGasto = vm::borrarGrupoGasto,
                                pestanas = pestanas,
                                versionTickets = vm.ticketsCambiados.collectAsStateWithLifecycle().value,
                            )
                        }
                        Pestana.ME_DEBEN -> {
                            val acuerdos by vm.acuerdos.collectAsStateWithLifecycle()
                            val ingresos by vm.ingresosRecientes.collectAsStateWithLifecycle()
                            PantallaCobros(
                                acuerdos, cobros, ingresos,
                                onCrear = vm::crearAcuerdo,
                                onEditar = vm::editarAcuerdo,
                                onMarcar = vm::marcarCobro,
                                onCambiarMonto = vm::cambiarMontoCobro,
                                onTerminar = vm::terminarAcuerdo,
                                onBorrar = vm::borrarAcuerdo,
                                pestanas = pestanas,
                                inicial = conceptoDesdePersona,
                                conocidas = conocidas,
                                onVolver = if (conceptoDesdePersona != null) volverAPersona else null,
                            )
                        }
                        Pestana.DEBO -> {
                            val deudas by vm.deudas.collectAsStateWithLifecycle()
                            val movs by vm.deudaMovs.collectAsStateWithLifecycle()
                            val salidas by vm.transferenciasRecientes.collectAsStateWithLifecycle()
                            PantallaDebo(
                                deudas, movs, salidas,
                                onCrear = vm::crearDeuda,
                                onEditar = vm::editarDeuda,
                                onBorrar = vm::borrarDeuda,
                                onAnotar = vm::anotarEnDeuda,
                                onEditarMov = vm::editarDeudaMov,
                                onBorrarMov = vm::borrarDeudaMov,
                                pestanas = pestanas,
                                inicial = deudaDesdePersona,
                                conocidas = conocidas,
                                onVolver = if (deudaDesdePersona != null) volverAPersona else null,
                            )
                        }
                    }
                    Seccion.MAS ->
                        if (verNotificaciones) {
                            val crudas by vm.crudas.collectAsStateWithLifecycle()
                            PantallaRecolectadas(crudas, vm::etiquetar, vm::borrarIgnoradas, onVolver = { verNotificaciones = false })
                        } else PantallaMas(
                            sinRevisar = sinRevisar,
                            puedeBloquear = puedeBloquear,
                            onNotificaciones = { verNotificaciones = true },
                            onTope = { verTope = it.id },
                            // Encenderla es libre; apagarla no, o cualquiera con tu teléfono desbloqueado podría hacerlo.
                            onHuella = { activa ->
                                if (activa) Ajustes.cambiarPedirHuella(ctx, true)
                                else identificar("Para dejar de pedir huella al abrir") { Ajustes.cambiarPedirHuella(ctx, false) }
                            },
                            onOcultar = ocultar,
                            onOscuro = { Ajustes.cambiarModoOscuro(ctx, it) },
                            onRespaldo = { verRespaldo = true },
                        )
                }
            }
        }
    }
    if (verRespaldo) DialogoRespaldo(onCerrar = { verRespaldo = false })
    Topes.todos.firstOrNull { it.id == verTope }?.let { DialogoTope(it, onCerrar = { verTope = null }) }
}

/** Cambia "ocultar cantidades" en la app y también en el widget de la pantalla de inicio. */
private fun cambiarOcultos(ctx: Context, scope: CoroutineScope, valor: Boolean) {
    Ajustes.cambiarSaldosOcultos(ctx, valor)
    scope.launch { FinanzasWidget().updateAll(ctx.applicationContext) }
}
