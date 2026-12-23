package com.misfinanzas.ui

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.misfinanzas.Ajustes

// Colores del modo claro. Fuera de este archivo solo los usan los widgets (siempre blancos) y lo que va
// sobre un color fijo; las pantallas toman los de MaterialTheme, que cambian con el modo oscuro.
/** Texto y botones principales: casi negro sobre blanco. */
val Tinta = Color(0xFF111418)
val TintaSuave = Color(0xFF6B7280)
/** Fondo de tarjetas y recuadros sobre el blanco. */
val Niebla = Color(0xFFF4F5F7)
val IngresoClaro = Color(0xFF1E8E5A)

/** El único color con significado: dinero que entra. */
val Ingreso: Color get() = if (Ajustes.modoOscuro) Color(0xFF4CC38A) else IngresoClaro

/** Un color fijo (categoría, tarjeta) aclarado en modo oscuro para que se distinga del fondo. */
fun Color.legible(): Color = when {
    !Ajustes.modoOscuro -> this
    luminance() < 0.08f -> lerp(this, Color.White, 0.5f)
    luminance() < 0.3f -> lerp(this, Color.White, 0.3f)
    else -> this
}

// Claro u oscuro lo decides en Más, sin importar el modo del sistema ni el fondo de pantalla.
private val Claros = lightColorScheme(
    primary = Tinta,
    onPrimary = Color.White,
    primaryContainer = Tinta,
    onPrimaryContainer = Color.White,
    secondary = Tinta,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6E8EC),
    onSecondaryContainer = Tinta,
    tertiary = Tinta,
    onTertiary = Color.White,
    background = Color.White,
    onBackground = Tinta,
    surface = Color.White,
    onSurface = Tinta,
    // Distinto de Niebla a propósito: si coinciden, Material pinta el texto de las tarjetas en gris.
    surfaceVariant = Color(0xFFECEEF1),
    onSurfaceVariant = TintaSuave,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Niebla,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Niebla,
    outline = Color(0xFFC9CED6),
    outlineVariant = Color(0xFFE5E7EB),
    error = Color(0xFFC62F3B),
    onError = Color.White,
    errorContainer = Color(0xFFFDECEC),
    onErrorContainer = Color(0xFF7A1620),
)

private val Papel = Color(0xFFECEEF1)
private val Carbon = Color(0xFF111418)
private val CarbonAlto = Color(0xFF1C2127)

private val Oscuros = darkColorScheme(
    primary = Papel,
    onPrimary = Tinta,
    primaryContainer = Papel,
    onPrimaryContainer = Tinta,
    secondary = Papel,
    onSecondary = Tinta,
    secondaryContainer = Color(0xFF343B45),
    onSecondaryContainer = Papel,
    tertiary = Papel,
    onTertiary = Tinta,
    background = Carbon,
    onBackground = Papel,
    surface = Carbon,
    onSurface = Papel,
    surfaceVariant = Color(0xFF2A3038),
    onSurfaceVariant = Color(0xFFA3ABB8),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Carbon,
    surfaceContainerLow = Carbon,
    surfaceContainer = CarbonAlto,
    surfaceContainerHigh = CarbonAlto,
    surfaceContainerHighest = CarbonAlto,
    outline = Color(0xFF4A525E),
    outlineVariant = Color(0xFF2F363F),
    error = Color(0xFFFF7B84),
    onError = Color(0xFF3B0509),
    errorContainer = Color(0xFF4A1A1F),
    onErrorContainer = Color(0xFFFFDADC),
)

// Cifras de ancho fijo para que los montos queden alineados en las listas.
private fun TextStyle.cifras() = copy(fontFeatureSettings = "tnum")

private val Tipografia = Typography().run {
    copy(
        displaySmall = displaySmall.cifras(),
        headlineSmall = headlineSmall.cifras(),
        titleLarge = titleLarge.cifras(),
        titleMedium = titleMedium.cifras(),
        titleSmall = titleSmall.cifras(),
        bodyLarge = bodyLarge.cifras(),
        bodyMedium = bodyMedium.cifras(),
        bodySmall = bodySmall.cifras(),
        labelLarge = labelLarge.cifras(),
        labelMedium = labelMedium.cifras(),
        labelSmall = labelSmall.cifras(),
    )
}

private val Formas = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun Tema(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (Ajustes.modoOscuro) Oscuros else Claros, typography = Tipografia, shapes = Formas, content = content)
}

/** Iconos de la barra de estado y de navegación: oscuros sobre blanco, claros en modo oscuro. */
fun ComponentActivity.barrasDelSistema() {
    val t = android.graphics.Color.TRANSPARENT
    val estilo = if (Ajustes.modoOscuro) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)
    enableEdgeToEdge(statusBarStyle = estilo, navigationBarStyle = estilo)
}
