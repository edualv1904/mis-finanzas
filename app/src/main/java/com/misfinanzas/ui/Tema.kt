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
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.misfinanzas.Ajustes
import com.misfinanzas.R

// Colores del modo claro. Fuera de este archivo solo los usan los widgets (siempre blancos) y lo que va
// sobre un color fijo; las pantallas toman los de MaterialTheme, que cambian con el modo oscuro.
/** Texto y botones principales: casi negro sobre blanco. */
val Tinta = Color(0xFF111418)
val TintaSuave = Color(0xFF5D6470)
/** Fondo de tarjetas y recuadros sobre el blanco. */
val Niebla = Color(0xFFF4F5F7)
val IngresoClaro = Color(0xFF146C43)

/** El único color con significado: dinero que entra. */
val Ingreso: Color get() = if (Ajustes.modoOscuro) Color(0xFF4CC38A) else IngresoClaro

/** Fondo y texto de una insignia o icono de dinero a favor. */
val IngresoFondo: Color get() = if (Ajustes.modoOscuro) Color(0xFF16382A) else Color(0xFFE6F4EC)
val IngresoSobreFondo: Color get() = if (Ajustes.modoOscuro) Color(0xFFB5E8CE) else Color(0xFF0B462B)

/** Aviso antes de pasarse: del 80 % en adelante. Pasarse ya es rojo. */
val Ambar: Color get() = if (Ajustes.modoOscuro) Color(0xFFF0B84A) else Color(0xFFAD6C12)
/** El mismo aviso en letra chica, que necesita más contraste que una barra. */
val AmbarTexto: Color get() = if (Ajustes.modoOscuro) Color(0xFFF0B84A) else Color(0xFF8A560E)

/** Rojo de las barras: en oscuro, el del tema es casi rosa y junto al ámbar no se distinguía. */
val Rojo: Color get() = if (Ajustes.modoOscuro) Color(0xFFFF7A6E) else Color(0xFFBA1A1A)

val AmbarFondo: Color get() = if (Ajustes.modoOscuro) Color(0xFF3F2F10) else Color(0xFFFEF3C7)
val AmbarSobreFondo: Color get() = if (Ajustes.modoOscuro) Color(0xFFFBE3AE) else Color(0xFF7A4A0A)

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
    primaryContainer = Color(0xFF191C20),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF5E5E60),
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
    surfaceContainerLow = Color(0xFFF8F9FA),
    surfaceContainer = Niebla,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE5E7EB),
    outline = Color(0xFFC9CED6),
    outlineVariant = Color(0xFFE5E7EB),
    error = Color(0xFFBA1A1A),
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
    secondary = Color(0xFFC7C6C8),
    onSecondary = Color(0xFF1C2127),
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
    surfaceContainerLow = Color(0xFF181C21),
    surfaceContainer = CarbonAlto,
    surfaceContainerHigh = Color(0xFF262C34),
    surfaceContainerHighest = Color(0xFF2F363F),
    outline = Color(0xFF4A525E),
    outlineVariant = Color(0xFF2F363F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF4A1A1F),
    onErrorContainer = Color(0xFFFFDADC),
)

@OptIn(ExperimentalTextApi::class)
private fun letra(archivo: Int, peso: FontWeight) =
    Font(archivo, peso, variationSettings = FontVariation.Settings(FontVariation.weight(peso.weight)))

/** Títulos y montos grandes. */
private val Titulares = FontFamily(letra(R.font.wix_madefor_display, FontWeight.Bold))

/** Listas, etiquetas y botones. */
private val Cuerpo = FontFamily(
    letra(R.font.instrument_sans, FontWeight.Normal), letra(R.font.instrument_sans, FontWeight.Medium),
    letra(R.font.instrument_sans, FontWeight.SemiBold), letra(R.font.instrument_sans, FontWeight.Bold),
)

// Cifras de ancho fijo ("tnum") para que los montos queden alineados en las listas.
private fun estilo(familia: FontFamily, peso: FontWeight, tamano: Int, renglon: Int, espacio: Double = 0.0) = TextStyle(
    fontFamily = familia, fontWeight = peso, fontSize = tamano.sp, lineHeight = renglon.sp,
    letterSpacing = espacio.sp, fontFeatureSettings = "tnum",
)

private val Tipografia = Typography(
    displayLarge = estilo(Titulares, FontWeight.Bold, 40, 46, -0.5),
    displayMedium = estilo(Titulares, FontWeight.Bold, 34, 40, -0.3),
    displaySmall = estilo(Titulares, FontWeight.Bold, 32, 38, -0.4),
    headlineLarge = estilo(Titulares, FontWeight.Bold, 34, 40, -0.3),
    headlineMedium = estilo(Titulares, FontWeight.Bold, 26, 32, -0.25),
    headlineSmall = estilo(Titulares, FontWeight.Bold, 22, 28, -0.15),
    titleLarge = estilo(Titulares, FontWeight.Bold, 20, 26),
    titleMedium = estilo(Cuerpo, FontWeight.SemiBold, 16, 22),
    titleSmall = estilo(Cuerpo, FontWeight.SemiBold, 14, 20),
    bodyLarge = estilo(Cuerpo, FontWeight.Normal, 16, 24),
    bodyMedium = estilo(Cuerpo, FontWeight.Normal, 14, 20),
    bodySmall = estilo(Cuerpo, FontWeight.Normal, 12, 16, 0.1),
    labelLarge = estilo(Cuerpo, FontWeight.SemiBold, 14, 18, 0.1),
    labelMedium = estilo(Cuerpo, FontWeight.SemiBold, 12, 16, 0.3),
    labelSmall = estilo(Cuerpo, FontWeight.SemiBold, 12, 14, 0.4),
)

private val Formas = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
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
