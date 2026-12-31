package com.misfinanzas.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.misfinanzas.Ajustes
import com.misfinanzas.Alcanza
import com.misfinanzas.BuildConfig
import com.misfinanzas.Cobros
import com.misfinanzas.Deudas
import com.misfinanzas.Documentos
import com.misfinanzas.FinanzasViewModel
import com.misfinanzas.Personas
import com.misfinanzas.Metas
import com.misfinanzas.Presupuesto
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
    SPLIT("Splits"),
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
    // Aquí y no en Inicio: puedes regresar a cualquier pantalla y todas calculan con la fecha de hoy.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.alVolver() }
    // Desde un aviso o un widget se abre directo en su pestaña de Personas.
    val pestanaPedida = when {
        abrir == Cobros.ABRIR_COBROS || abrir == Deudas.ABRIR_DEBO -> Pestana.PERSONAS
        abrir?.startsWith("split:") == true -> Pestana.SPLIT
        else -> null
    }
    var seccion by rememberSaveable {
        mutableStateOf(
            when {
                pestanaPedida != null -> Seccion.PERSONAS
                abrir == com.misfinanzas.AvisoEstado.ABRIR_TARJETAS -> Seccion.TARJETAS
                abrir == Documentos.ABRIR || abrir == Alcanza.ABRIR || abrir == Metas.ABRIR -> Seccion.MAS
                else -> Seccion.INICIO
            }
        )
    }
    var pestana by rememberSaveable { mutableStateOf(pestanaPedida ?: Pestana.PERSONAS) }
    var verMapa by rememberSaveable { mutableStateOf(false) }
    var verNotificaciones by rememberSaveable { mutableStateOf(false) }
    var verPresupuesto by rememberSaveable { mutableStateOf(abrir == Presupuesto.ABRIR) }
    var verDocumentos by rememberSaveable { mutableStateOf(abrir == Documentos.ABRIR) }
    var verAlcanza by rememberSaveable { mutableStateOf(abrir == Alcanza.ABRIR) }
    var verBitacora by rememberSaveable { mutableStateOf(false) }
    var verMetas by rememberSaveable { mutableStateOf(abrir == Metas.ABRIR) }
    var verConoce by rememberSaveable { mutableStateOf(false) }
    // Sube al tocar la barra: lo que estuviera abierto en la sección se cierra y empieza desde su lista.
    var visita by rememberSaveable { mutableStateOf(0) }
    val cobros by vm.cobros.collectAsStateWithLifecycle()
    val atrasados = cobros.count { Cobros.atrasado(it, System.currentTimeMillis()) }
    val sinRevisar by vm.crudasSinRevisar.collectAsStateWithLifecycle()
    var verRespaldo by rememberSaveable { mutableStateOf(false) }
    var verTope by rememberSaveable { mutableStateOf<String?>(null) }
    // Perfil abierto en Personas (se conserva al ver un split desde él, para regresar).
    var personaAbierta by rememberSaveable { mutableStateOf<String?>(null) }
    // Desde el widget de split se abre directo ese split.
    var grupoAbierto by rememberSaveable { mutableStateOf(abrir?.takeIf { it.startsWith("split:") }?.removePrefix("split:")?.toLongOrNull()) }
    var grupoDesdePersona by rememberSaveable { mutableStateOf(false) }
    // "Nuevo split" desde el botón Agregar de Personas.
    var crearSplit by rememberSaveable { mutableStateOf(false) }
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
    val volverAPersona = {
        grupoDesdePersona = false
        grupoAbierto = null
        pestana = Pestana.PERSONAS
    }
    val irAPestana = { p: Pestana ->
        grupoDesdePersona = false
        crearSplit = false
        personaAbierta = null
        grupoAbierto = null
        pestana = p
    }
    val irA = { s: Seccion ->
        irAPestana(pestana)
        verMapa = false
        verNotificaciones = false
        verPresupuesto = false
        verDocumentos = false
        verAlcanza = false
        verConoce = false
        verMetas = false
        verBitacora = false
        visita++
        seccion = s
    }

    // Ocultar es libre; volver a mostrar pide huella: si le prestaste el teléfono a alguien, no puede verlas.
    val ocultar = { valor: Boolean ->
        if (valor) cambiarOcultos(ctx, scope, true)
        else identificar("Para mostrar las cantidades") { cambiarOcultos(ctx, scope, false) }
    }

    BackHandler(enabled = seccion != Seccion.INICIO || verMapa || verPresupuesto) {
        when {
            verPresupuesto -> verPresupuesto = false
            verDocumentos -> verDocumentos = false
            verAlcanza -> verAlcanza = false
            verConoce -> verConoce = false
            verMetas -> verMetas = false
            verBitacora -> verBitacora = false
            verMapa -> verMapa = false
            verNotificaciones -> verNotificaciones = false
            grupoDesdePersona -> volverAPersona()
            else -> irA(Seccion.INICIO)
        }
    }

    val pestanas: @Composable () -> Unit = {
        TabRow(selectedTabIndex = pestana.ordinal) {
            Pestana.entries.forEach { p -> Tab(pestana == p, { if (pestana != p) irAPestana(p) }, text = { Text(p.titulo) }) }
        }
    }

    Scaffold(
        // Los márgenes del sistema los pone cada pantalla; aquí solo cuenta la barra de abajo.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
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
                if (verPresupuesto) PantallaPresupuesto(vm, onVolver = { verPresupuesto = false })
                else if (verAlcanza) PantallaAlcanza(vm, onVolver = { verAlcanza = false })
                else if (verBitacora) PantallaBitacora(com.misfinanzas.Bitacora.entradas, onVolver = { verBitacora = false })
                else if (verMetas) PantallaMetas(vm, onVolver = { verMetas = false })
                else if (verConoce) PantallaConoce(
                    onIr = { t ->
                        irA(
                            when (t) {
                                TemaConoce.TARJETAS -> Seccion.TARJETAS
                                TemaConoce.SPLITS, TemaConoce.PERSONAS -> Seccion.PERSONAS
                                TemaConoce.PRESUPUESTO, TemaConoce.ALCANZA, TemaConoce.METAS, TemaConoce.DOCUMENTOS -> Seccion.MAS
                                TemaConoce.GASTOS, TemaConoce.WIDGETS -> Seccion.INICIO
                            }
                        )
                        when (t) {
                            TemaConoce.SPLITS -> pestana = Pestana.SPLIT
                            TemaConoce.PERSONAS -> pestana = Pestana.PERSONAS
                            TemaConoce.PRESUPUESTO -> verPresupuesto = true
                            TemaConoce.ALCANZA -> verAlcanza = true
                            TemaConoce.METAS -> verMetas = true
                            TemaConoce.DOCUMENTOS -> verDocumentos = true
                            else -> {}
                        }
                    },
                    onVolver = { verConoce = false },
                )
                else if (verDocumentos) PantallaDocumentos(vm, onVolver = { verDocumentos = false })
                else when (seccion) {
                    Seccion.INICIO ->
                        if (verMapa) PantallaMapa(vm, onVolver = { verMapa = false })
                        else PantallaPrincipal(
                            abrirAjustesNotificaciones,
                            onMapa = if (BuildConfig.HAY_MAPA) ({ verMapa = true }) else null,
                            onTope = { verTope = it.id },
                            onPresupuesto = { verPresupuesto = true },
                            onOcultar = ocultar,
                            vm = vm,
                            grupos = datosGrupos,
                        )
                    Seccion.TARJETAS -> PantallaTarjetas(vm)
                    Seccion.PERSONAS -> when (pestana) {
                        Pestana.PERSONAS -> {
                            val movs by vm.deudaMovs.collectAsStateWithLifecycle()
                            val ingresos by vm.ingresosRecientes.collectAsStateWithLifecycle()
                            val salidas by vm.transferenciasRecientes.collectAsStateWithLifecycle()
                            PantallaPersonas(
                                remember(todosAcuerdos, cobros, todasDeudas, movs, datosGrupos) { Personas.perfiles(todosAcuerdos, cobros, todasDeudas, movs, datosGrupos.porPersona()) },
                                ingresos, salidas, conocidas,
                                acciones = remember {
                                    AccionesPersonas(
                                        crearAcuerdo = { vm.crearAcuerdo(it) },
                                        editarAcuerdo = { vm.editarAcuerdo(it) },
                                        marcar = { c, pagado, abono -> vm.marcarCobro(c, pagado, abono) },
                                        cambiarMonto = { c, m -> vm.cambiarMontoCobro(c, m) },
                                        terminarAcuerdo = { vm.terminarAcuerdo(it) },
                                        reactivarAcuerdo = { vm.reactivarAcuerdo(it) },
                                        borrarAcuerdo = { vm.borrarAcuerdo(it) },
                                        crearDeuda = { p, debes, tarifa, preguntar -> vm.crearDeuda(p, debes, tarifa, preguntar) },
                                        editarDeuda = { vm.editarDeuda(it) },
                                        borrarDeuda = { vm.borrarDeuda(it) },
                                        anotar = { vm.anotarEnDeuda(it) },
                                        editarMov = { vm.editarDeudaMov(it) },
                                        borrarMov = { vm.borrarDeudaMov(it) },
                                        renombrar = { p, n -> vm.renombrarPersona(p, n) },
                                    )
                                },
                                abierta = personaAbierta,
                                onAbrir = { personaAbierta = it },
                                onAbrirGrupo = { grupoAbierto = it; grupoDesdePersona = true; pestana = Pestana.SPLIT },
                                onNuevoSplit = { irAPestana(Pestana.SPLIT); crearSplit = true },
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
                                ingresos = vm.ingresosRecientes.collectAsStateWithLifecycle().value,
                                yaSonCobro = cobros.mapNotNull { it.abonoId }.toSet(),
                                pestanas = pestanas,
                                crear = crearSplit,
                                onCreado = { crearSplit = false },
                                versionTickets = vm.ticketsCambiados.collectAsStateWithLifecycle().value,
                            )
                        }
                    }
                    Seccion.MAS ->
                        if (verNotificaciones) {
                            val crudas by vm.crudas.collectAsStateWithLifecycle()
                            val tarjetas by vm.tarjetas.collectAsStateWithLifecycle()
                            PantallaRecolectadas(
                                crudas, tarjetas, vm::etiquetar, vm::borrarIgnoradas,
                                borrador = vm::borradorDeAviso,
                                onRegistrar = { n, t, cambio -> vm.registrarAviso(n, t, cambio) },
                                buscarIguales = vm::posiblesDuplicados,
                                onYaEsta = { n, tipo -> vm.avisoYaRegistrado(n, tipo) },
                                onVolver = { verNotificaciones = false },
                            )
                        } else PantallaMas(
                            sinRevisar = sinRevisar,
                            puedeBloquear = puedeBloquear,
                            onNotificaciones = { verNotificaciones = true },
                            onPresupuesto = { verPresupuesto = true },
                            onBitacora = { verBitacora = true },
                            onConoce = { verConoce = true },
                            onMetas = { verMetas = true },
                            onAlcanza = { verAlcanza = true },
                            onDocumentos = { verDocumentos = true },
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
