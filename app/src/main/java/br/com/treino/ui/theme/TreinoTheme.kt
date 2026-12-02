package br.com.treino.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.treino.R

val RapidGraphite = Color(0xFF0C0D0B)
val RapidLime = Color(0xFFC6F24E)
private val RapidWarmWhite = Color(0xFFF5F6F0)
private val RapidRestBlue = Color(0xFF8BCBFF)
private val RapidRestPanel = Color(0xFF14242E)
private val LimeInk = Color(0xFF142100)
private val LightAccent = Color(0xFF3B6300)

val TreinoLightColors = lightColorScheme(
    primary = LightAccent,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6F6C4),
    onPrimaryContainer = Color(0xFF12140F),
    secondary = Color(0xFF545B50),
    onSecondary = Color(0xFFEFF1EC),
    secondaryContainer = Color(0xFFE6E9E1),
    onSecondaryContainer = Color(0xFF12140F),
    tertiary = Color(0xFF8A5000),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFF0D8),
    onTertiaryContainer = Color(0xFF5A3400),
    background = RapidWarmWhite,
    onBackground = RapidGraphite,
    surface = Color(0xFFFFFFFF),
    onSurface = RapidGraphite,
    surfaceVariant = Color(0xFFF3F5F0),
    onSurfaceVariant = Color(0xFF545B50),
    outline = Color(0xFF767D71),
    outlineVariant = Color(0xFFDDE0D7),
    error = Color(0xFFB42F28),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE4E1),
    onErrorContainer = Color(0xFF7A1912),
    inverseSurface = RapidGraphite,
    inverseOnSurface = RapidWarmWhite,
    surfaceDim = Color(0xFFE6E9E1),
    surfaceBright = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFE6E9E1),
    surfaceContainerHighest = Color(0xFFE6E9E1),
    inversePrimary = RapidLime,
    surfaceTint = Color.Transparent, scrim = Color(0x730C0D0B),
)
val TreinoDarkColors = darkColorScheme(
    primary = RapidLime,
    onPrimary = LimeInk,
    primaryContainer = Color(0xFF1F2B0C),
    onPrimaryContainer = RapidWarmWhite,
    secondary = Color(0xFFABAD9F),
    onSecondary = RapidGraphite,
    secondaryContainer = Color(0xFF282C23),
    onSecondaryContainer = RapidWarmWhite,
    tertiary = Color(0xFFFFBA52),
    onTertiary = Color(0xFF2B1A00),
    tertiaryContainer = Color(0xFF33250E),
    onTertiaryContainer = Color(0xFFFFDCA4),
    background = RapidGraphite,
    onBackground = RapidWarmWhite,
    surface = Color(0xFF1B1E16),
    onSurface = RapidWarmWhite,
    surfaceVariant = Color(0xFF20241A),
    onSurfaceVariant = Color(0xFFABAD9F),
    outline = Color(0xFF808872),
    outlineVariant = Color(0xFF313627),
    error = Color(0xFFFF8576),
    onError = Color(0xFF3A0B06),
    errorContainer = Color(0xFF3B1714),
    onErrorContainer = Color(0xFFFFD4CE),
    inverseSurface = RapidWarmWhite,
    inverseOnSurface = RapidGraphite,
    surfaceDim = RapidGraphite,
    surfaceBright = Color(0xFF282C23),
    surfaceContainerLowest = RapidGraphite,
    surfaceContainerLow = Color(0xFF151810),
    surfaceContainer = Color(0xFF191C14),
    surfaceContainerHigh = Color(0xFF282C23),
    surfaceContainerHighest = Color(0xFF303528),
    inversePrimary = LightAccent,
    surfaceTint = Color.Transparent, scrim = Color(0x99000000),
)

@Immutable
data class TrainingColors(val completed: Color, val completedContainer: Color, val rest: Color, val restContainer: Color,
    val onRestContainer: Color, val attention: Color, val attentionContainer: Color, val field: Color, val focus: Color,
    val disabled: Color)
val TreinoLightTraining = TrainingColors(LightAccent, Color(0xFFE6F6C4), Color(0xFF0B65AB), Color(0xFFDEEEFB), Color(0xFF083B63), Color(0xFF8A5000), Color(0xFFFFF0D8), Color(0xFFF3F5F0), RapidGraphite, Color(0xFFA4AA9F))
val TreinoDarkTraining = TrainingColors(RapidLime, Color(0xFF263315), RapidRestBlue, RapidRestPanel, Color(0xFFCFE8FD), Color(0xFFFFBA52), Color(0xFF33250E), Color(0xFF20241A), RapidWarmWhite, Color(0xFF5C6359))
private val LocalTrainingColors = staticCompositionLocalOf { TreinoLightTraining }
val MaterialTheme.training: TrainingColors @Composable @ReadOnlyComposable get() = LocalTrainingColors.current

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun archivo(weight: Int) = Font(R.font.archivo, weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
val Archivo = FontFamily(*listOf(400, 450, 500, 550, 600, 650, 700, 750, 800).map(::archivo).toTypedArray())
private val PlexMono = FontFamily(Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold))
private fun type(size: Int, line: Int, weight: Int = 400, tracking: Float = 0f) = TextStyle(
    fontFamily = Archivo, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight),
    letterSpacing = tracking.sp)
private fun numberType(size: Int, line: Int, tracking: Float = 0f) =
    type(size, line, 600, tracking).copy(fontFamily = PlexMono)
object TreinoSpace {
    val xxs = 4.dp; val xs = 8.dp; val sm = 12.dp; val md = 16.dp; val lg = 24.dp; val xl = 32.dp; val xxl = 48.dp
    val touch = 48.dp; val primaryAction = 56.dp
}
object TreinoShape {
    val field = RoundedCornerShape(8.dp)
    val action = RoundedCornerShape(12.dp)
    val panel = RoundedCornerShape(20.dp)
}
object TreinoType {
    val number = numberType(22, 28, -.45f)
    val timer = numberType(30, 36, -.6f)
    val largeNumber = numberType(40, 48, -1f)
    val compactNumber = numberType(17, 24, -.25f)
}
val TreinoTypography = Typography(
    displayLarge = TreinoType.largeNumber, displayMedium = TreinoType.timer, displaySmall = TreinoType.timer,
    headlineLarge = type(30, 36, 800, -.8f), headlineMedium = type(26, 32, 800, -.6f), headlineSmall = type(20, 26, 750),
    titleLarge = type(20, 26, 750), titleMedium = type(18, 24, 700), titleSmall = type(16, 24, 650),
    bodyLarge = type(16, 24), bodyMedium = type(14, 20, 450), bodySmall = type(14, 20, 450),
    labelLarge = type(16, 20, 600, .1f), labelMedium = type(13, 18, 550, .2f), labelSmall = type(12, 16, 650, .3f),
)
@Composable
fun TreinoTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTrainingColors provides if (darkTheme) TreinoDarkTraining else TreinoLightTraining) {
        MaterialTheme(colorScheme = if (darkTheme) TreinoDarkColors else TreinoLightColors, typography = TreinoTypography,
            shapes = Shapes(extraSmall = RoundedCornerShape(4.dp), small = TreinoShape.field, medium = TreinoShape.action,
                large = TreinoShape.panel, extraLarge = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)), content = content)
    }
}
