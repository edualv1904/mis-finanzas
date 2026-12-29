package com.misfinanzas.ui

import android.os.Build
import android.view.WindowManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.misfinanzas.Ajustes

// Piezas comunes del rediseño (Stitch, dic 2026): botones, tarjetas, insignias y formularios. Las
// pantallas se arman con esto para que todas se vean iguales.

// ---------- Botones ----------

private val MargenBoton = PaddingValues(horizontal = 16.dp, vertical = 8.dp)

@Composable
fun BotonPrincipal(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, habilitado: Boolean = true, alto: Dp = 44.dp) =
    Button(onClick, modifier.heightIn(min = alto), enabled = habilitado, shape = MaterialTheme.shapes.small, contentPadding = MargenBoton) {
        Text(texto, textAlign = TextAlign.Center)
    }

/** Gris: la acción de siempre dentro de una tarjeta ("Ya me pagó"). */
@Composable
fun BotonTonal(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, habilitado: Boolean = true) =
    Button(
        onClick, modifier.heightIn(min = 44.dp), enabled = habilitado, shape = MaterialTheme.shapes.small, contentPadding = MargenBoton,
        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer),
    ) { Text(texto, textAlign = TextAlign.Center) }

/** Con borde: la alternativa ("No es esto", "Editar"). */
@Composable
fun BotonBorde(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, habilitado: Boolean = true) =
    OutlinedButton(
        onClick, modifier.heightIn(min = 44.dp), enabled = habilitado, shape = MaterialTheme.shapes.small, contentPadding = MargenBoton,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface),
    ) { Text(texto, textAlign = TextAlign.Center) }

@Composable
fun BotonTexto(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, peligro: Boolean = false, habilitado: Boolean = true) =
    TextButton(
        onClick, modifier.heightIn(min = 44.dp), enabled = habilitado, shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.textButtonColors(contentColor = if (peligro) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
    ) { Text(texto) }

// ---------- Tarjetas ----------

/** Recuadro gris donde va casi todo; con [onClick] se toca completo. */
@Composable
fun Tarjeta(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    borde: BorderStroke? = null,
    margen: Dp = 16.dp,
    espacio: Dp = 0.dp,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    val texto = if (color == MaterialTheme.colorScheme.errorContainer) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
    val forma = MaterialTheme.shapes.medium
    val dentro = @Composable { Column(Modifier.fillMaxWidth().padding(margen), Arrangement.spacedBy(espacio), content = contenido) }
    if (onClick != null) Surface(onClick, modifier.fillMaxWidth(), shape = forma, color = color, contentColor = texto, border = borde) { dentro() }
    else Surface(modifier.fillMaxWidth(), shape = forma, color = color, contentColor = texto, border = borde) { dentro() }
}

@Composable
fun bordeSuave() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

/** Título y detalle a la izquierda, cifra y aclaración a la derecha. */
@Composable
fun Encabezado(
    titulo: String,
    detalle: String? = null,
    monto: String? = null,
    bajoMonto: String? = null,
    colorMonto: Color = Color.Unspecified,
    colorDetalle: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
    renglonesDetalle: Int = 2,
    antes: (@Composable () -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (antes != null) {
            antes()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            detalle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colorDetalle, maxLines = renglonesDetalle, overflow = TextOverflow.Ellipsis) }
        }
        if (monto != null) {
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(monto, style = MaterialTheme.typography.titleMedium, color = colorMonto, maxLines = 1)
                bajoMonto?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

// ---------- Textos ----------

/** Nombre de una sección de la pantalla, con su total a la derecha si lo tiene. */
@Composable
fun Seccion(texto: String, modifier: Modifier = Modifier, alFinal: String? = null, colorFinal: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(texto, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        alFinal?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = colorFinal) }
    }
}

/** Rótulo chico en mayúsculas sobre una cifra ("TE DEBEN"). */
@Composable
fun Rotulo(texto: String, modifier: Modifier = Modifier) =
    Text(texto.uppercase(), modifier, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Detalle(texto: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(texto, modifier, style = MaterialTheme.typography.bodySmall, color = color)

// ---------- Insignias y avatares ----------

@Composable
fun Insignia(texto: String, fondo: Color, color: Color) =
    Text(
        texto, Modifier.clip(CircleShape).background(fondo).padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1,
    )

@Composable
fun InsigniaAlerta(texto: String) = Insignia(texto, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)

@Composable
fun InsigniaBien(texto: String) = Insignia(texto, IngresoFondo, IngresoSobreFondo)

@Composable
fun InsigniaNeutra(texto: String) = Insignia(texto, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)

/** Ya vas cerca del límite, pero todavía no te pasas. */
@Composable
fun InsigniaAviso(texto: String) = Insignia(texto, AmbarFondo, AmbarSobreFondo)

/** Etiqueta chica bajo un título ("Tu parte $240", "3 de 12"). */
@Composable
fun Etiqueta(texto: String, alerta: Boolean = false) = Text(
    texto,
    Modifier.clip(RoundedCornerShape(6.dp))
        .background(if (alerta) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer)
        .padding(horizontal = 6.dp, vertical = 2.dp),
    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
    color = if (alerta) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
)

// ---------- Barras ----------

/** Color de una barra con límite, o de su [texto]: ámbar desde el 80 % y rojo al pasarse. */
@Composable
fun colorLimite(fraccion: Double, pasado: Boolean, texto: Boolean = false): Color =
    when { pasado -> Rojo; fraccion >= 0.8 -> if (texto) AmbarTexto else Ambar; else -> MaterialTheme.colorScheme.onSurface }

/** La barra de siempre: seis puntos de alto, sin punto al final. */
@Composable
fun BarraFina(fraccion: Float, color: Color, modifier: Modifier = Modifier) = LinearProgressIndicator(
    progress = { fraccion.coerceIn(0f, 1f) },
    modifier = modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
    color = color, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {},
)

/** Recuadro blanco dentro de una tarjeta gris: rótulo y cifra ("INGRESOS +$28,500"). */
@Composable
fun Cifra(rotulo: String, monto: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) =
    Column(
        modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 10.dp),
        Arrangement.spacedBy(2.dp),
    ) {
        Rotulo(rotulo)
        Text(monto, style = MaterialTheme.typography.titleMedium, color = color, maxLines = 1)
    }

/** Círculo gris con la inicial del nombre. */
@Composable
fun Inicial(nombre: String, tamano: Dp = 44.dp) = Circulo(tamano) {
    Text(nombre.trim().take(1).uppercase(), style = if (tamano < 40.dp) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium)
}

@Composable
fun CirculoIcono(
    @DrawableRes icono: Int,
    tamano: Dp = 44.dp,
    fondo: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    color: Color = MaterialTheme.colorScheme.onSurface,
) = Circulo(tamano, fondo) { Icon(painterResource(icono), null, Modifier.size(20.dp), tint = color) }

@Composable
private fun Circulo(tamano: Dp, fondo: Color = MaterialTheme.colorScheme.surfaceContainerHighest, contenido: @Composable () -> Unit) =
    Box(Modifier.size(tamano).clip(CircleShape).background(fondo), contentAlignment = Alignment.Center) { contenido() }

// ---------- Elegir ----------

/** Dos o tres opciones pegadas, una siempre elegida ("Una vez / Cada mes / Varios meses"). */
@Composable
fun <T> Segmentos(opciones: List<Pair<T, String>>, elegida: T, onElegir: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        opciones.forEach { (valor, texto) ->
            val activa = valor == elegida
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(MaterialTheme.shapes.small)
                    .background(if (activa) (if (Ajustes.modoOscuro) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) else Color.Transparent)
                    .selectable(activa, role = Role.RadioButton) { onElegir(valor) }.padding(horizontal = 6.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    texto, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 1,
                    color = if (activa) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Ficha redondeada que se prende al tocarla. */
@Composable
fun Ficha(texto: String, elegida: Boolean, onClick: () -> Unit, conPalomita: Boolean = false, @DrawableRes icono: Int? = null) {
    val fondo = if (elegida) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val color = if (elegida) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.heightIn(min = 40.dp).clip(CircleShape).background(fondo)
            .border(1.dp, if (elegida) fondo else MaterialTheme.colorScheme.outline, CircleShape)
            .selectable(elegida, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (conPalomita && elegida) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = color)
        else icono?.let { Icon(painterResource(it), null, Modifier.size(16.dp), tint = color) }
        Text(texto, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Fichas(contenido: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { contenido() }

/** Renglón con interruptor; tocar cualquier parte lo cambia. */
@Composable
fun FilaInterruptor(
    titulo: String,
    detalle: String?,
    activo: Boolean,
    onCambio: (Boolean) -> Unit,
    habilitado: Boolean = true,
    modifier: Modifier = Modifier,
    antes: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().clickable(enabled = habilitado, role = Role.Switch) { onCambio(!activo) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        antes?.invoke()
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleSmall)
            detalle?.let { Detalle(it) }
        }
        Switch(activo, onCambio, enabled = habilitado)
    }
}

/** Renglón de una lista de acciones o ajustes, con flecha a la derecha. */
@Composable
fun FilaAccion(
    titulo: String,
    detalle: String? = null,
    @DrawableRes icono: Int? = null,
    peligro: Boolean = false,
    colorDetalle: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    flecha: Boolean = true,
    alFinal: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val color = if (peligro) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icono?.let { Icon(painterResource(it), null, Modifier.size(22.dp), tint = color) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleSmall, color = color)
            detalle?.let { Detalle(it, color = colorDetalle) }
        }
        alFinal?.invoke()
        if (flecha) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Linea(modifier: Modifier = Modifier) = HorizontalDivider(modifier, color = MaterialTheme.colorScheme.outlineVariant)

// ---------- Pantallas ----------

/** Barra de arriba de una pantalla que se abrió desde otra. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarraVolver(titulo: String, onVolver: () -> Unit, acciones: @Composable RowScope.() -> Unit = {}) =
    TopAppBar(
        title = { Text(titulo, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onClick = onVolver) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
        actions = acciones,
    )

/** Dentro de un Dialog con `decorFitsSystemWindows = false`: la ventana ocupa toda la pantalla y se encoge con el teclado. */
@Composable
fun VentanaCompleta() {
    val vista = LocalView.current
    val oscuro = Ajustes.modoOscuro
    SideEffect {
        (vista.parent as? DialogWindowProvider)?.window?.let { w ->
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.setDimAmount(0f)
            // Sin esto Android la recorre debajo de la cámara y de la barra de estado, y el botón de abajo queda cortado.
            if (Build.VERSION.SDK_INT >= 30) w.attributes = w.attributes.apply {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            @Suppress("DEPRECATION")
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            WindowCompat.getInsetsController(w, vista).apply {
                isAppearanceLightStatusBars = !oscuro
                isAppearanceLightNavigationBars = !oscuro
            }
        }
    }
}

/**
 * Formulario a pantalla completa: cerrar arriba, campos que se deslizan y el botón principal siempre a
 * la vista abajo (también con el teclado abierto).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Formulario(
    titulo: String,
    onCerrar: () -> Unit,
    boton: String = "Guardar",
    habilitado: Boolean = true,
    onGuardar: (() -> Unit)?,
    acciones: @Composable RowScope.() -> Unit = {},
    contenido: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onCerrar, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        VentanaCompleta()
        Scaffold(
            Modifier.fillMaxSize(),
            topBar = {
                Column {
                    TopAppBar(
                        title = { Text(titulo, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        navigationIcon = { IconButton(onClick = onCerrar) { Icon(Icons.Default.Close, "Cerrar") } },
                        actions = acciones,
                    )
                    Linea()
                }
            },
            bottomBar = {
                if (onGuardar != null) BotonPrincipal(
                    boton, onGuardar, Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp, 8.dp, 16.dp, 12.dp),
                    habilitado = habilitado, alto = 52.dp,
                )
            },
        ) { margen ->
            Column(
                Modifier.padding(margen).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                Arrangement.spacedBy(20.dp), content = contenido,
            )
        }
    }
}

/** Un campo o grupo de opciones con su nombre arriba. */
@Composable
fun Campo(nombre: String, ayuda: String? = null, contenido: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Text(nombre, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        contenido()
        ayuda?.let { Detalle(it) }
    }
}
