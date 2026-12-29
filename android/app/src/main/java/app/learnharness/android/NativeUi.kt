package app.learnharness.android

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString as ClipText
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// LearnHarness dark palette (matches web UI screenshots)
// Exact Muse night tokens (MUSE-APP-UI-REFERENCE.md deep extraction)
// Muse tokens: dark night set + light default set (reference doc).
// DESIGN TOKENS (system/light/dark): every surface/text/border/accent comes
// from Palette — no hardcoded colors in screens except subject accents,
// error tint, and logo disc. Light = warm paper (#F7F2E9 bg, #FFFEFA surface,
// #DDD2BE line, #182233 ink, #5B6572 muted, teal #0C7A68, amber #D98E1F).
// Dark = ink-navy (#10151C bg, #1A222D surface, #33404F line, #F2EFE7 ink,
// #A9B3BD muted, teal #3EC6AE, amber #F0B24A). System follows device.
// Radius: buttons/inputs 14, cards 16, groups 18, sheets 24, composer 26.
// Spacing: 4dp grid (4/8/12/16/20/24). Type: Inter 31/22/17/16/15/13/11.
// LearnHarness brand: warm paper, deep ink-navy, teal primary, amber spark.
// Anatomy lessons from Muse (floating actions/composer/tabs), identity ours:
// node-constellation motif, subject accents, warm surfaces, sharp-ish cards.
data class Palette(val bg: Color, val surface: Color, val surface2: Color,
    val ink: Color, val muted: Color, val accent: Color, val bubble: Color,
    val assistant: Color, val dark: Boolean, val line: Color, val warm: Color)
private val DarkPal = Palette(Color(0xFF10151C), Color(0xFF1A222D), Color(0xFF26313F),
    Color(0xFFF2EFE7), Color(0xFFA9B3BD), Color(0xFF3EC6AE), Color(0xFF1D3A35),
    Color(0xFF1A222D), true, Color(0xFF33404F), Color(0xFFF0B24A))
private val LightPal = Palette(Color(0xFFF7F2E9), Color(0xFFFFFEFA), Color(0xFFEEE6D8),
    Color(0xFF182233), Color(0xFF5B6572), Color(0xFF0C7A68), Color(0xFFD9ECE5),
    Color(0xFFFFFEFA), false, Color(0xFFDDD2BE), Color(0xFFD98E1F))
object ThemeState { var palette by mutableStateOf(DarkPal); var mode by mutableStateOf("system") }
private val Bg get() = ThemeState.palette.bg
private val Surface get() = ThemeState.palette.surface
private val Surface2 get() = ThemeState.palette.surface2
private val Ink get() = ThemeState.palette.ink
private val Muted get() = ThemeState.palette.muted
private val Accent get() = ThemeState.palette.accent
private val Bubble get() = ThemeState.palette.bubble
private val AssistantBubble get() = ThemeState.palette.assistant
private val Line get() = ThemeState.palette.line
private val Warm get() = ThemeState.palette.warm
// Subject accents (tasteful dots/bars only): math teal, bio green, amber, violet.
private val SubjectColors = listOf(Color(0xFF0C7A68), Color(0xFF4C9A4C),
    Color(0xFFD98E1F), Color(0xFF7A6BC4), Color(0xFFC45B7A))

@Composable
private fun Logo(size: androidx.compose.ui.unit.Dp) {
    // NEVER R.mipmap.ic_launcher: on API 26+ it resolves to the adaptive-icon
    // XML (AdaptiveIconDrawable), which painterResource rejects with
    // IllegalArgumentException -> launch crash android.6. Foreground is PNG-only.
    // Logo artwork is white-on-transparent: dark backing circle in both themes.
    Box(Modifier.size(size).clip(CircleShape).background(Color(0xFF182233))
        .shadow(2.dp, CircleShape).border(2.dp, Accent, CircleShape),
        contentAlignment = Alignment.Center) {
        Image(painterResource(R.mipmap.ic_launcher_foreground), "LearnHarness",
            Modifier.size(size * 0.82f).clip(CircleShape))
        Box(Modifier.align(Alignment.TopEnd).padding(size * 0.08f)
            .size(size * 0.16f).clip(CircleShape).background(Warm))
    }
}

private val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

@Composable
fun LhTheme(content: @Composable () -> Unit) {
    // Muse type anatomy: 16-17sp body, tight tracking, strong hierarchy.
    val type = Typography(
        headlineMedium = TextStyle(fontFamily = InterFamily, fontSize = 31.sp, lineHeight = 36.sp,
            fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em),
        titleLarge = TextStyle(fontFamily = InterFamily, fontSize = 22.sp, lineHeight = 27.sp,
            fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em),
        titleMedium = TextStyle(fontFamily = InterFamily, fontSize = 17.sp, lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        bodyLarge = TextStyle(fontFamily = InterFamily, fontSize = 16.sp, lineHeight = 22.sp,
            letterSpacing = (-0.005).em),
        bodyMedium = TextStyle(fontFamily = InterFamily, fontSize = 15.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontFamily = InterFamily, fontSize = 13.sp, lineHeight = 17.sp),
        labelLarge = TextStyle(fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = TextStyle(fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontFamily = InterFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 0.08.em),
    )
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        ThemeState.mode = ctx.getSharedPreferences("lh-ui", 0)
            .getString("appearance", "system") ?: "system"
    }
    val systemDark = isSystemInDarkTheme()
    val dark = when (ThemeState.mode) { "dark" -> true; "light" -> false; else -> systemDark }
    val pal = if (dark) DarkPal else LightPal
    SideEffect { ThemeState.palette = pal }
    MaterialTheme(
        colorScheme = (if (dark) darkColorScheme(
            background = Bg, surface = Surface, onBackground = Ink,
            onSurface = Ink, primary = Accent, onPrimary = Color.White,
            surfaceVariant = Surface2, onSurfaceVariant = Muted,
        ) else lightColorScheme(
            background = Bg, surface = Surface, onBackground = Ink,
            onSurface = Ink, primary = Accent, onPrimary = Color.White,
            surfaceVariant = Surface2, onSurfaceVariant = Muted,
        )),
        typography = type,
        content = content,
    )
}

/** Floating circular button (Muse top bar): 48dp, surface, hairline,
 *  shadow, spring press scale (BouncyNode equivalent). */
@Composable
private fun FloatingCircle(icon: androidx.compose.ui.graphics.vector.ImageVector,
                           desc: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f,
        spring(dampingRatio = 0.45f, stiffness = 500f), label = "press")
    Box(
        Modifier.size(44.dp).scale(scale)
            .shadow(2.dp, CircleShape)
            .clip(CircleShape).background(Surface)
            .border(1.dp, Line, CircleShape)
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Ink, modifier = Modifier.size(22.dp)) }
}

/** One primary style app-wide: ink pill. Secondary: light hairline pill. */
@Composable
private fun PrimaryButton(text: String, enabled: Boolean = true,
                          modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg,
            disabledContainerColor = Surface2, disabledContentColor = Muted),
        modifier = modifier.height(48.dp)) { Text(text) }
}
@Composable
private fun SecondaryButton(text: String, enabled: Boolean = true,
                            modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line),
        modifier = modifier.height(48.dp)) { Text(text) }
}

enum class Screen { CHAT, SPACE, GRAPH }
enum class Tab { CHAT, FEED, IDEAS, GOALS }

/** Mic glyph (not in material-icons-core; avoids the extended artifact). */
private val MicIcon: ImageVector = ImageVector.Builder(
    name = "Mic", defaultWidth = 24.dp, defaultHeight = 24.dp,
    viewportWidth = 24f, viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(12f, 14f)
        curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
        verticalLineTo(5f)
        curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
        curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
        verticalLineTo(11f)
        curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
        close()
        moveTo(17.91f, 11f)
        horizontalLineTo(19.91f)
        curveTo(19.91f, 15.08f, 16.73f, 18.44f, 12.73f, 18.87f)
        verticalLineTo(22f)
        horizontalLineTo(11.27f)
        verticalLineTo(18.87f)
        curveTo(7.27f, 18.44f, 4.09f, 15.08f, 4.09f, 11f)
        horizontalLineTo(6.09f)
        curveTo(6.09f, 14.26f, 8.74f, 16.91f, 12f, 16.91f)
        curveTo(15.26f, 16.91f, 17.91f, 14.26f, 17.91f, 11f)
        close()
    }
}.build()


/** Muse tab anatomy: 24dp outline stroke icons, muted unselected / ink selected. */
private fun outlineIcon(name: String, stroke: Float = 1.8f,
    block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = 24f, viewportHeight = 24f).apply {
        path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = stroke,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block)
    }.build()

private val ChatTabIcon = outlineIcon("ChatTab", 1.9f) {
    moveTo(21f, 11.5f); curveTo(21f, 16.2f, 17f, 20f, 12f, 20f)
    curveTo(10.6f, 20f, 9.3f, 19.7f, 8.1f, 19.2f); lineTo(3.5f, 20.5f); lineTo(4.8f, 16.2f)
    curveTo(3.7f, 14.8f, 3f, 13.2f, 3f, 11.5f); curveTo(3f, 6.8f, 7f, 3f, 12f, 3f)
    curveTo(17f, 3f, 21f, 6.8f, 21f, 11.5f); close()
}
private val FeedTabIcon = outlineIcon("FeedTab", 1.9f) {
    moveTo(6f, 3f); horizontalLineTo(18f); curveTo(19.1f, 3f, 20f, 3.9f, 20f, 5f)
    verticalLineTo(19f); curveTo(20f, 20.1f, 19.1f, 21f, 18f, 21f); horizontalLineTo(6f)
    curveTo(4.9f, 21f, 4f, 20.1f, 4f, 19f); verticalLineTo(5f)
    curveTo(4f, 3.9f, 4.9f, 3f, 6f, 3f); close()
    moveTo(8f, 8f); horizontalLineTo(16f); moveTo(8f, 12f); horizontalLineTo(16f)
    moveTo(8f, 16f); horizontalLineTo(12.5f)
}
private val IdeasTabIcon = outlineIcon("IdeasTab", 1.9f) {
    moveTo(9f, 18f); horizontalLineTo(15f); moveTo(10f, 21f); horizontalLineTo(14f)
    moveTo(12f, 3f); curveTo(8.7f, 3f, 6f, 5.7f, 6f, 9f)
    curveTo(6f, 11f, 7f, 12.5f, 8.5f, 13.7f); curveTo(9.2f, 14.3f, 9.5f, 14.9f, 9.5f, 15.8f)
    horizontalLineTo(14.5f); curveTo(14.5f, 14.9f, 14.8f, 14.3f, 15.5f, 13.7f)
    curveTo(17f, 12.5f, 18f, 11f, 18f, 9f); curveTo(18f, 5.7f, 15.3f, 3f, 12f, 3f); close()
}
private val GoalsTabIcon = outlineIcon("GoalsTab", 1.9f) {
    moveTo(7f, 3.5f); horizontalLineTo(17f); curveTo(18.9f, 3.5f, 20.5f, 5.1f, 20.5f, 7f)
    verticalLineTo(17f); curveTo(20.5f, 18.9f, 18.9f, 20.5f, 17f, 20.5f); horizontalLineTo(7f)
    curveTo(5.1f, 20.5f, 3.5f, 18.9f, 3.5f, 17f); verticalLineTo(7f)
    curveTo(3.5f, 5.1f, 5.1f, 3.5f, 7f, 3.5f); close()
    moveTo(8f, 12.5f); lineTo(11f, 15.5f); lineTo(16.5f, 9f)
}

private val MicOutlineIcon = outlineIcon("MicOutline") {
    moveTo(12f, 3f); curveTo(13.7f, 3f, 15f, 4.3f, 15f, 6f); verticalLineTo(11f)
    curveTo(15f, 12.7f, 13.7f, 14f, 12f, 14f); curveTo(10.3f, 14f, 9f, 12.7f, 9f, 11f)
    verticalLineTo(6f); curveTo(9f, 4.3f, 10.3f, 3f, 12f, 3f); close()
    moveTo(5.5f, 11f); curveTo(5.5f, 14.6f, 8.4f, 17.5f, 12f, 17.5f)
    curveTo(15.6f, 17.5f, 18.5f, 14.6f, 18.5f, 11f)
    moveTo(12f, 17.5f); verticalLineTo(21f); moveTo(8.5f, 21f); horizontalLineTo(15.5f)
}
private val FlashcardsIcon = outlineIcon("Flashcards") {
    // stacked cards: back card offset up-right, front card with a text line
    moveTo(9f, 3.5f); horizontalLineTo(19f); curveTo(20.1f, 3.5f, 21f, 4.4f, 21f, 5.5f)
    verticalLineTo(13.5f); curveTo(21f, 14.6f, 20.1f, 15.5f, 19f, 15.5f); horizontalLineTo(17f)
    moveTo(5f, 7f); horizontalLineTo(15f); curveTo(16.1f, 7f, 17f, 7.9f, 17f, 9f)
    verticalLineTo(18.5f); curveTo(17f, 19.6f, 16.1f, 20.5f, 15f, 20.5f); horizontalLineTo(5f)
    curveTo(3.9f, 20.5f, 3f, 19.6f, 3f, 18.5f); verticalLineTo(9f)
    curveTo(3f, 7.9f, 3.9f, 7f, 5f, 7f); close()
    moveTo(6.5f, 12.5f); horizontalLineTo(13.5f)
}
private val DrawingIcon = outlineIcon("Drawing") {
    moveTo(16.5f, 3.5f); lineTo(20.5f, 7.5f); lineTo(8f, 20f); lineTo(3.5f, 20.5f)
    lineTo(4f, 16f); close(); moveTo(14.5f, 5.5f); lineTo(18.5f, 9.5f)
}
private val CodingIcon = outlineIcon("Coding") {
    moveTo(8f, 6f); lineTo(3.5f, 12f); lineTo(8f, 18f)
    moveTo(16f, 6f); lineTo(20.5f, 12f); lineTo(16f, 18f)
}
private val GraphIcon = outlineIcon("Graph", 1.65f) {
    moveTo(9f, 18f); curveTo(9f, 19.65f, 7.65f, 21f, 6f, 21f)
    curveTo(4.35f, 21f, 3f, 19.65f, 3f, 18f)
    curveTo(3f, 16.35f, 4.35f, 15f, 6f, 15f)
    curveTo(7.65f, 15f, 9f, 16.35f, 9f, 18f); close()
    moveTo(21f, 6f); curveTo(21f, 7.65f, 19.65f, 9f, 18f, 9f)
    curveTo(16.35f, 9f, 15f, 7.65f, 15f, 6f)
    curveTo(15f, 4.35f, 16.35f, 3f, 18f, 3f)
    curveTo(19.65f, 3f, 21f, 4.35f, 21f, 6f); close()
    moveTo(21f, 18f); curveTo(21f, 19.65f, 19.65f, 21f, 18f, 21f)
    curveTo(16.35f, 21f, 15f, 19.65f, 15f, 18f)
    curveTo(15f, 16.35f, 16.35f, 15f, 18f, 15f)
    curveTo(19.65f, 15f, 21f, 16.35f, 21f, 18f); close()
    moveTo(8.1f, 15.9f); lineTo(15.9f, 8.1f)
    moveTo(9f, 18f); horizontalLineTo(15f)
}
private val KeyIcon = outlineIcon("Key", 1.65f) {
    // horizontal key: round bow, straight shaft, two teeth down
    moveTo(12f, 12f); curveTo(12f, 14.76f, 9.76f, 17f, 7f, 17f)
    curveTo(4.24f, 17f, 2f, 14.76f, 2f, 12f)
    curveTo(2f, 9.24f, 4.24f, 7f, 7f, 7f)
    curveTo(9.76f, 7f, 12f, 9.24f, 12f, 12f); close()
    moveTo(7f, 12f); curveTo(7f, 12.55f, 6.55f, 13f, 6f, 13f)
    curveTo(5.45f, 13f, 5f, 12.55f, 5f, 12f)
    curveTo(5f, 11.45f, 5.45f, 11f, 6f, 11f)
    curveTo(6.55f, 11f, 7f, 11.45f, 7f, 12f); close()
    moveTo(11.5f, 12f); horizontalLineTo(22f)
    moveTo(16f, 12f); verticalLineTo(17f)
    moveTo(21f, 12f); verticalLineTo(18.5f)
}
private val SettingsIcon = outlineIcon("Settings", 1.55f) {
    // 8-tooth gear outline + hub (not sun rays)
    moveTo(10.07f, 5.27f)
    lineTo(10.24f, 2.97f)
    lineTo(13.76f, 2.97f)
    lineTo(13.93f, 5.27f)
    lineTo(15.39f, 5.88f)
    lineTo(17.14f, 4.37f)
    lineTo(19.63f, 6.86f)
    lineTo(18.12f, 8.61f)
    lineTo(18.73f, 10.07f)
    lineTo(21.03f, 10.24f)
    lineTo(21.03f, 13.76f)
    lineTo(18.73f, 13.93f)
    lineTo(18.12f, 15.39f)
    lineTo(19.63f, 17.14f)
    lineTo(17.14f, 19.63f)
    lineTo(15.39f, 18.12f)
    lineTo(13.93f, 18.73f)
    lineTo(13.76f, 21.03f)
    lineTo(10.24f, 21.03f)
    lineTo(10.07f, 18.73f)
    lineTo(8.61f, 18.12f)
    lineTo(6.86f, 19.63f)
    lineTo(4.37f, 17.14f)
    lineTo(5.88f, 15.39f)
    lineTo(5.27f, 13.93f)
    lineTo(2.97f, 13.76f)
    lineTo(2.97f, 10.24f)
    lineTo(5.27f, 10.07f)
    lineTo(5.88f, 8.61f)
    lineTo(4.37f, 6.86f)
    lineTo(6.86f, 4.37f)
    lineTo(8.61f, 5.88f)
    close()
    moveTo(15f, 12f); curveTo(15f, 13.65f, 13.65f, 15f, 12f, 15f)
    curveTo(10.35f, 15f, 9f, 13.65f, 9f, 12f)
    curveTo(9f, 10.35f, 10.35f, 9f, 12f, 9f)
    curveTo(13.65f, 9f, 15f, 10.35f, 15f, 12f); close()
}
private val AppearanceIcon = outlineIcon("Appearance") {
    moveTo(12f, 21f); curveTo(7f, 21f, 3f, 17f, 3f, 12f)
    curveTo(3f, 7f, 7f, 3f, 12f, 3f); curveTo(17f, 3f, 21f, 7f, 21f, 12f)
    curveTo(21f, 17f, 17f, 21f, 12f, 21f); close(); moveTo(12f, 3f); verticalLineTo(21f)
}
private val ModelIcon = outlineIcon("Model") {
    moveTo(12f, 3f); lineTo(20f, 7.5f); verticalLineTo(16.5f); lineTo(12f, 21f)
    lineTo(4f, 16.5f); verticalLineTo(7.5f); close()
    moveTo(4f, 7.5f); lineTo(12f, 12f); lineTo(20f, 7.5f); moveTo(12f, 12f); verticalLineTo(21f)
}
private val ShareOutlineIcon = outlineIcon("ShareOutline") {
    moveTo(12f, 15f); verticalLineTo(3.5f); moveTo(7.5f, 7.5f); lineTo(12f, 3f); lineTo(16.5f, 7.5f)
    moveTo(5f, 12f); verticalLineTo(19f); curveTo(5f, 20.1f, 5.9f, 21f, 7f, 21f)
    horizontalLineTo(17f); curveTo(18.1f, 21f, 19f, 20.1f, 19f, 19f); verticalLineTo(12f)
}
private val ExitIcon = outlineIcon("Exit") {
    moveTo(9f, 4f); horizontalLineTo(6f); curveTo(4.9f, 4f, 4f, 4.9f, 4f, 6f)
    verticalLineTo(18f); curveTo(4f, 19.1f, 4.9f, 20f, 6f, 20f); horizontalLineTo(9f)
    moveTo(16f, 16f); lineTo(20f, 12f); lineTo(16f, 8f); moveTo(20f, 12f); horizontalLineTo(9f)
}
private val ChevronIcon = outlineIcon("Chevron", 2.1f) {
    moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f)
}
private val MenuOutlineIcon = outlineIcon("MenuOutline", 1.95f) {
    moveTo(4f, 7f); horizontalLineTo(20f); moveTo(4f, 12f); horizontalLineTo(20f)
    moveTo(4f, 17f); horizontalLineTo(20f)
}
private val MoreOutlineIcon = outlineIcon("MoreOutline") {
    moveTo(12f, 5.5f); curveTo(12.8f, 5.5f, 13.5f, 6.2f, 13.5f, 7f)
    curveTo(13.5f, 7.8f, 12.8f, 8.5f, 12f, 8.5f); curveTo(11.2f, 8.5f, 10.5f, 7.8f, 10.5f, 7f)
    curveTo(10.5f, 6.2f, 11.2f, 5.5f, 12f, 5.5f); close()
    moveTo(12f, 10.5f); curveTo(12.8f, 10.5f, 13.5f, 11.2f, 13.5f, 12f)
    curveTo(13.5f, 12.8f, 12.8f, 13.5f, 12f, 13.5f); curveTo(11.2f, 13.5f, 10.5f, 12.8f, 10.5f, 12f)
    curveTo(10.5f, 11.2f, 11.2f, 10.5f, 12f, 10.5f); close()
    moveTo(12f, 15.5f); curveTo(12.8f, 15.5f, 13.5f, 16.2f, 13.5f, 17f)
    curveTo(13.5f, 17.8f, 12.8f, 18.5f, 12f, 18.5f); curveTo(11.2f, 18.5f, 10.5f, 17.8f, 10.5f, 17f)
    curveTo(10.5f, 16.2f, 11.2f, 15.5f, 12f, 15.5f); close()
}
private val PlusOutlineIcon = outlineIcon("PlusOutline", 2f) {
    moveTo(12f, 5f); verticalLineTo(19f); moveTo(5f, 12f); horizontalLineTo(19f)
}
private val SendUpIcon = outlineIcon("SendUp") {
    moveTo(12f, 19f); verticalLineTo(5f); moveTo(5.5f, 11.5f); lineTo(12f, 5f); lineTo(18.5f, 11.5f)
}
private val SearchOutlineIcon = outlineIcon("SearchOutline", 1.95f) {
    moveTo(11f, 19f); curveTo(6.6f, 19f, 3f, 15.4f, 3f, 11f)
    curveTo(3f, 6.6f, 6.6f, 3f, 11f, 3f); curveTo(15.4f, 3f, 19f, 6.6f, 19f, 11f)
    curveTo(19f, 15.4f, 15.4f, 19f, 11f, 19f); close()
    moveTo(16.5f, 16.5f); lineTo(21f, 21f)
}

private val CameraIcon = outlineIcon("Camera", 1.8f) {
    moveTo(4f, 8f); horizontalLineTo(7f); lineTo(9f, 5f); horizontalLineTo(15f)
    lineTo(17f, 8f); horizontalLineTo(20f); curveTo(21.1f, 8f, 22f, 8.9f, 22f, 10f)
    verticalLineTo(18f); curveTo(22f, 19.1f, 21.1f, 20f, 20f, 20f); horizontalLineTo(4f)
    curveTo(2.9f, 20f, 2f, 19.1f, 2f, 18f); verticalLineTo(10f)
    curveTo(2f, 8.9f, 2.9f, 8f, 4f, 8f); close()
    moveTo(15.5f, 13.5f); curveTo(15.5f, 15.4f, 13.9f, 17f, 12f, 17f)
    curveTo(10.1f, 17f, 8.5f, 15.4f, 8.5f, 13.5f); curveTo(8.5f, 11.6f, 10.1f, 10f, 12f, 10f)
    curveTo(13.9f, 10f, 15.5f, 11.6f, 15.5f, 13.5f); close()
}
private val PhotosIcon = outlineIcon("Photos", 1.8f) {
    moveTo(5f, 4f); horizontalLineTo(19f); curveTo(20.1f, 4f, 21f, 4.9f, 21f, 6f)
    verticalLineTo(18f); curveTo(21f, 19.1f, 20.1f, 20f, 19f, 20f); horizontalLineTo(5f)
    curveTo(3.9f, 20f, 3f, 19.1f, 3f, 18f); verticalLineTo(6f)
    curveTo(3f, 4.9f, 3.9f, 4f, 5f, 4f); close()
    moveTo(3f, 16f); lineTo(8.5f, 11f); lineTo(12f, 14.5f); lineTo(15f, 12f); lineTo(21f, 17f)
    moveTo(9f, 9f); curveTo(9f, 9.8f, 8.3f, 10.5f, 7.5f, 10.5f)
    curveTo(6.7f, 10.5f, 6f, 9.8f, 6f, 9f); curveTo(6f, 8.2f, 6.7f, 7.5f, 7.5f, 7.5f)
    curveTo(8.3f, 7.5f, 9f, 8.2f, 9f, 9f); close()
}
private val FilesIcon = outlineIcon("Files", 1.8f) {
    moveTo(7f, 3f); horizontalLineTo(14f); lineTo(19f, 8f); verticalLineTo(19f)
    curveTo(19f, 20.1f, 18.1f, 21f, 17f, 21f); horizontalLineTo(7f)
    curveTo(5.9f, 21f, 5f, 20.1f, 5f, 19f); verticalLineTo(5f)
    curveTo(5f, 3.9f, 5.9f, 3f, 7f, 3f); close()
    moveTo(14f, 3f); verticalLineTo(8f); horizontalLineTo(19f)
}

/** Brand empty state: node-constellation illustration + action, never bare text. */
@Composable
private fun EmptyState(title: String, body: String, action: String? = null,
                       onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(96.dp)) {
            val pts = listOf(Offset(0.22f, 0.68f), Offset(0.45f, 0.38f),
                Offset(0.72f, 0.55f), Offset(0.58f, 0.8f), Offset(0.84f, 0.26f))
                .map { Offset(it.x * size.width, it.y * size.height) }
            listOf(0 to 1, 1 to 2, 2 to 3, 1 to 4, 2 to 4).forEach { (a, b) ->
                drawLine(Line, pts[a], pts[b], strokeWidth = 2.5f, cap = StrokeCap.Round)
            }
            pts.forEachIndexed { i, pt ->
                drawCircle(if (i == 1) Warm else Accent, radius = if (i == 1) 11f else 8f, center = pt)
                drawCircle(Bg, radius = if (i == 1) 4f else 3f, center = pt)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(title, color = Ink, style = MaterialTheme.typography.titleMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(body, color = Muted, style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, start = 24.dp, end = 24.dp))
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            PrimaryButton(action) { onAction() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeApp(onRetryServer: () -> Unit, onShareLogs: () -> Unit, onExit: () -> Unit,
              onExportData: () -> Unit = {}, onImportData: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Starting…") }
    var sessions by remember { mutableStateOf<List<Session>>(emptyList()) }
    var current by remember { mutableStateOf<Session?>(null) }
    var messages by remember { mutableStateOf<List<Msg>>(emptyList()) }
    var streaming by remember { mutableStateOf<Msg?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var screen by remember { mutableStateOf(Screen.CHAT) }
    var tab by remember { mutableStateOf(Tab.CHAT) }
    var spaceName by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    var showProviders by remember { mutableStateOf(false) }
    var modelLabel by remember { mutableStateOf<String?>(null) }
    // null = unknown yet; false = no model configured -> mock lesson
    // intercept (owner: mock stays until he says remove it).
    var modelConfigured by remember { mutableStateOf<Boolean?>(null) }
    var coverage by remember { mutableStateOf<Float?>(null) }
    var sendJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val drawer = rememberDrawerState(DrawerValue.Closed)

    suspend fun refreshSessions() {
        runCatching { withContext(Dispatchers.IO) { parseSessions(Api.get("/api/chats")) } }
            .onSuccess { sessions = it }
            .onFailure { AppLog.log("sessions fail ${it.message}") }
    }

    suspend fun refreshModelConfigured(): Boolean {
        val ok = runCatching {
            withContext(Dispatchers.IO) {
                (Api.get("/api/models").optJSONArray("models")?.length() ?: 0) > 0
            }
        }.getOrElse { false }
        modelConfigured = ok
        AppLog.log("modelConfigured=$ok")
        return ok
    }

    suspend fun openSession(s: Session) {
        current = s; streaming = null; error = null; screen = Screen.CHAT
        modelLabel = s.modelId
        runCatching {
            withContext(Dispatchers.IO) {
                val root = Api.get("/api/chats/${s.id}")
                val cov = root.optJSONObject("coverage")
                val frac = cov?.let {
                    when {
                        it.has("ratio") -> it.optDouble("ratio").toFloat()
                        it.has("percent") -> (it.optDouble("percent") / 100).toFloat()
                        it.optInt("total") > 0 ->
                            it.optInt("covered").toFloat() / it.optInt("total")
                        else -> null
                    }
                }
                parseHistory(root) to frac
            }
        }.onSuccess { (msgs, frac) -> messages = msgs; coverage = frac }
            .onFailure { error = "Couldn't load session: ${it.message}" }
    }

    var composerText by remember { mutableStateOf("") }
    // Poll server state CONTINUOUSLY: if Bun dies after READY (SIGILL on
    // translated emulator), fall back to boot/error screen instead of a
    // dead home screen with connection-refused sheets.
    LaunchedEffect(Unit) {
        while (true) {
            status = ServerState.message.ifEmpty { "Starting…" }
            val isReady = ServerState.phase == ServerState.Phase.READY &&
                ServerState.port > 0
            if (preview) { /* UI-first: mock states render without engine */ }
            else if (isReady && !ready) {
                ready = true
                refreshModelConfigured()
                refreshSessions()
                if (current == null) sessions.firstOrNull()?.let { openSession(it) }
            } else if (!isReady && ready && !preview) {
                ready = false
                AppLog.log("server left READY phase=${ServerState.phase}; boot screen")
            }
            delay(400)
        }
    }

    // Mock lesson turn: streamed thinking -> figure -> prediction card.
    // Runs when preview mode OR no model is configured; never hits the
    // real /api/chat (which 503s models_not_configured with no model).
    suspend fun mockTurn() {
        streaming = Msg("assistant", "", thinking = "Planning the next step…")
        delay(700)
        streaming = Msg("assistant",
            "Mock lesson — predict first, commit to an answer before I explain.",
            thinking = "Prediction before explanation (OG teaching method).",
            tools = listOf(ToolCard("figure", "{\"kind\":\"dot-grid\"}")))
        delay(700)
        streaming = Msg("assistant",
            "Mock lesson — predict first, commit to an answer before I explain.",
            thinking = "Prediction before explanation (OG teaching method).",
            tools = listOf(ToolCard("figure", "{\"kind\":\"dot-grid\"}")),
            question = QuestionCard(
                "What must (-4)·(-5) equal?",
                listOf("-20", "+20", "0", "It is undefined"), 1,
                "Distributivity forces +20: (-4)·(5+(-5))=0, so (-4)·5 + (-4)·(-5) = 0."))
        delay(400)
        streaming?.let { messages = messages + it }
        streaming = null; sending = false
    }

    fun send(text: String, attachments: List<Attach> = emptyList()) {
        if (sending || (text.isBlank() && attachments.isEmpty())) return
        sending = true; error = null
        val shown = buildString {
            append(text)
            attachments.forEach { append("\n[attached: ${it.name}]") }
        }.trim()
        messages = messages + Msg("user", shown)
        sendJob = scope.launch {
            val configured = when {
                preview -> false
                modelConfigured != null -> modelConfigured!!
                else -> refreshModelConfigured()
            }
            if (!configured) { mockTurn(); return@launch }
            val chat = current
            if (chat == null) {
                messages = messages + Msg("error",
                    "No session open — start a new lesson from the drawer first.")
                sending = false; return@launch
            }
            var attempts = 0
            var streamError: String? = null
            while (true) {
                val input = JSONObject().put("type", "text").put("text",
                    buildString {
                        append(text)
                        attachments.filter { it.text.isNotBlank() }.forEach {
                            append("\n\n--- ${it.name} ---\n"); append(it.text) }
                    })
                val imgs = attachments.filter { it.base64.isNotBlank() }
                if (imgs.isNotEmpty()) input.put("images", org.json.JSONArray(
                    imgs.map { JSONObject().put("type", "image")
                        .put("data", it.base64).put("mimeType", it.mime) }))
                val code = withContext(Dispatchers.IO) {
                    Api.streamInput(chat.id, input) { ev ->
                        when (ev.optString("type")) {
                            "message_update", "message_start", "message_end" -> {
                                val m = ev.optJSONObject("message")
                                if (m != null && m.optString("role") == "assistant") {
                                    parseMessage(m)?.let { streaming = it }
                                }
                            }
                            "error" -> streamError =
                                ev.optString("errorText", "Turn failed")
                        }
                    }
                }
                if (code == 409 && attempts++ < 30) { delay(2000); continue }
                if (code == 503) {
                    // No model configured server-side: fall back to the
                    // mock lesson instead of a dead error (owner order).
                    modelConfigured = false
                    streaming = null
                    mockTurn(); return@launch
                }
                if (code != 200 || streamError != null) {
                    // Never silent: visible error bubble, local messages
                    // kept (no reconcile overwrite on failure).
                    streaming?.let { messages = messages + it }
                    streaming = null
                    messages = messages + Msg("error",
                        streamError ?: "Send failed (HTTP $code). " +
                            "Check Providers in the drawer, then try again.")
                    sending = false; return@launch
                }
                break
            }
            streaming?.let { messages = messages + it }
            streaming = null; sending = false
            // Reconcile with server record (tool results, titles, coverage)
            openSession(chat); refreshSessions()
        }
    }

    fun stopGenerating() {
        val chat = current
        if (chat != null && modelConfigured == true) scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { Api.send("/api/activity/abort", "POST",
                    JSONObject().put("kind", "turn").put("id", chat.id)) }
            }
        }
        sendJob?.cancel()
        streaming?.let { messages = messages + it }
        streaming = null; sending = false
    }

    fun answerQuestion(q: QuestionCard, picked: Int) {
        val chat = current
        if (q.toolCallId.isBlank() || chat == null || preview ||
            modelConfigured != true) {
            // Mock lesson answer (owner: mock stays until he says remove).
            messages = messages + Msg("user", q.options.getOrElse(picked) { "" }) +
                Msg("assistant",
                    if (picked == q.correct) "Exactly. ${q.explanation}"
                    else "Not quite. ${q.explanation}")
            return
        }
        sending = true
        val answer = JSONObject()
            .put("kind", q.kind).put("tool", q.tool)
            .put("questionText", q.prompt)
            .put("options", org.json.JSONArray(q.options.mapIndexed { i, label ->
                JSONObject().put("index", i).put("label", label) }))
            .put("dontKnow", false)
            .put("answers", org.json.JSONArray(listOf(
                JSONObject().put("index", picked)
                    .put("label", q.options.getOrElse(picked) { "" }))))
            .put("text", q.options.getOrElse(picked) { "" })
        sendJob = scope.launch {
            val code = withContext(Dispatchers.IO) {
                Api.streamAnswer(chat.id, q.toolCallId, answer) { ev ->
                    val m = ev.optJSONObject("message")
                    if (m != null && m.optString("role") == "assistant")
                        parseMessage(m)?.let { streaming = it }
                }
            }
            streaming?.let { messages = messages + it }
            streaming = null; sending = false
            if (code == 200) { openSession(chat); refreshSessions() }
            else messages = messages + Msg("error",
                "Answer didn't reach the lesson (HTTP $code). Try again.")
        }
    }

    BackHandler(enabled = showModels || showProviders || showSettings ||
        drawer.isOpen || screen != Screen.CHAT) {
        when {
            showModels -> showModels = false
            showProviders -> showProviders = false
            showSettings -> showSettings = false
            drawer.isOpen -> scope.launch { drawer.close() }
            screen != Screen.CHAT -> screen = Screen.CHAT
        }
    }
    if (!ready) {
        Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp)) {
                Logo(84.dp)
                Spacer(Modifier.height(20.dp))
                Text("LearnHarness", color = Ink,
                    style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(10.dp))
                if (ServerState.phase == ServerState.Phase.ERROR) {
                    Text("Server couldn't start", color = Ink,
                        style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(status, color = Muted,
                        style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = onRetryServer, shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(50.dp).fillMaxWidth(0.7f)) {
                        Text("Retry")
                    }
                } else {
                    CircularProgressIndicator(color = Accent, strokeWidth = 3.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(status, color = Muted,
                        style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(16.dp))
                OutlinedButton(
                    onClick = {
                        preview = true; ready = true
                        sessions = mockSessions(); current = sessions.first()
                        messages = mockMessages(); modelLabel = "gemini-flash"
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(50.dp).fillMaxWidth(0.7f),
                ) { Text("Preview lessons", color = Ink) }
                Spacer(Modifier.height(8.dp))
                Row {
                    TextButton(onClick = onShareLogs) { Text("Share logs", color = Muted) }
                    TextButton(onClick = onExit) { Text("Exit", color = Muted) }
                }
            }
        }
        return
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Bg,
                drawerShape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
                modifier = Modifier.fillMaxWidth(0.81f).widthIn(max = 331.dp)) {
                DrawerContent(
                    sessions = sessions,
                    currentId = current?.id,
                    onPick = { scope.launch { drawer.close() }; scope.launch { openSession(it) } },
                    onNew = { kind ->
                        scope.launch {
                            drawer.close()
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    Api.send("/api/chats", "POST",
                                        JSONObject().put("title", "").put("kind", kind)).second
                                }
                            }.onSuccess { refreshSessions()
                                sessions.firstOrNull { s -> s.id == it.optString("id") }
                                    ?.let { s -> openSession(s) }
                            }.onFailure { error = "New session failed: ${it.message}" }
                        }
                    },
                    onProviders = { scope.launch { drawer.close() }; showProviders = true },
                    onWeb = {
                        scope.launch { drawer.close() }; showSettings = true
                    },
                    onHome = { scope.launch { drawer.close() }
                        screen = Screen.CHAT; tab = Tab.CHAT },
                    onRename = { sess, title -> scope.launch {
                        withContext(Dispatchers.IO) { runCatching {
                            Api.send("/api/chats/${sess.id}", "PUT",
                                JSONObject().put("title", title)) } }
                        refreshSessions()
                        if (current?.id == sess.id)
                            current = current?.copy(title = title)
                    } },
                    onDelete = { sess, purge -> scope.launch {
                        withContext(Dispatchers.IO) { runCatching {
                            Api.send("/api/chats/${sess.id}?mode=" +
                                if (purge) "purge" else "preserve",
                                "DELETE", JSONObject()) } }
                        if (current?.id == sess.id) {
                            current = null; messages = emptyList() }
                        refreshSessions()
                    } },
                    onSpace = { path ->
                        scope.launch { drawer.close() }
                        if (path == "graph") screen = Screen.GRAPH
                        else { spaceName = path; screen = Screen.SPACE }
                    },
                )
            }
        },
    ) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                if (screen == Screen.CHAT) Row(
                    Modifier.fillMaxWidth().background(Bg).navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    listOf(
                        Tab.CHAT to ChatTabIcon,
                        Tab.FEED to FeedTabIcon,
                        Tab.IDEAS to IdeasTabIcon,
                        Tab.GOALS to GoalsTabIcon,
                    ).forEach { (t, icon) ->
                        Column(Modifier.width(56.dp).clip(RoundedCornerShape(14.dp))
                            .clickable { tab = t }.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, t.name,
                                tint = if (tab == t) Accent else Muted,
                                modifier = Modifier.size(23.dp))
                            Text(t.name.lowercase().replaceFirstChar { it.uppercase() },
                                color = if (tab == t) Accent else Muted, fontSize = 10.sp,
                                fontWeight = if (tab == t) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            },
            topBar = {
                // Muse anatomy: no app-bar background; floating circles +
                // centered avatar/title chip overlapping the stream.
                Box(
                    Modifier.fillMaxWidth().statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    FloatingCircle(MenuOutlineIcon, "Sessions") {
                        scope.launch { drawer.open() }
                    }
                    Column(
                        Modifier.align(Alignment.TopCenter),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.shadow(2.dp, CircleShape)
                            .clickable { screen = Screen.CHAT; tab = Tab.CHAT }) {
                            Logo(40.dp) }
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.shadow(1.dp, RoundedCornerShape(14.dp))
                            .clip(RoundedCornerShape(14.dp)).background(Surface)
                            .clickable {
                                if (screen != Screen.CHAT) screen = Screen.CHAT
                                else scope.launch { drawer.open() }
                            }
                            .padding(horizontal = 12.dp, vertical = 3.dp)) {
                            Text(
                                if (screen == Screen.GRAPH) "Knowledge graph"
                                else if (screen == Screen.SPACE) spaceName
                                else if (tab != Tab.CHAT) tab.name.lowercase()
                                    .replaceFirstChar { it.uppercase() }
                                else current?.title?.takeIf { it.isNotBlank() }
                                    ?: "LearnHarness",
                                color = Ink, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.widthIn(max = 180.dp),
                            )
                        }
                    }
                    Row(Modifier.align(Alignment.TopEnd),
                        verticalAlignment = Alignment.CenterVertically) {
                        var menu by remember { mutableStateOf(false) }
                        FloatingCircle(MoreOutlineIcon, "More") { menu = true }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false },
                            containerColor = Surface,
                            shape = RoundedCornerShape(16.dp)) {
                            DropdownMenuItem(
                                text = { Text("Providers / API keys", color = Ink) },
                                leadingIcon = { Icon(KeyIcon, null, tint = Accent,
                                    modifier = Modifier.size(21.dp)) },
                                onClick = { menu = false; showProviders = true })
                            DropdownMenuItem(
                                text = { Text("Knowledge graph", color = Ink) },
                                leadingIcon = { Icon(GraphIcon, null, tint = Accent,
                                    modifier = Modifier.size(21.dp)) },
                                onClick = { menu = false; screen = Screen.GRAPH })
                            DropdownMenuItem(
                                text = { Text("Settings", color = Ink) },
                                leadingIcon = { Icon(SettingsIcon, null, tint = Accent,
                                    modifier = Modifier.size(21.dp)) },
                                onClick = { menu = false; showSettings = true })
                            DropdownMenuItem(
                                text = { Text("Share logs", color = Ink) },
                                leadingIcon = { Icon(ShareOutlineIcon, null, tint = Muted,
                                    modifier = Modifier.size(21.dp)) },
                                onClick = { menu = false; onShareLogs() })
                            DropdownMenuItem(
                                text = { Text("Exit", color = Ink) },
                                leadingIcon = { Icon(ExitIcon, null, tint = Muted,
                                    modifier = Modifier.size(21.dp)) },
                                onClick = { menu = false; onExit() })
                        }
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (screen == Screen.GRAPH) {
                    GraphScreen()
                } else if (screen == Screen.SPACE) {
                    SpaceScreen(spaceName,
                        onStart = { composerText = it; screen = Screen.CHAT; tab = Tab.CHAT })
                } else if (tab != Tab.CHAT) {
                    TabScreen(tab, sessions,
                        onTopic = { composerText = it; tab = Tab.CHAT })
                } else {
                    Column(Modifier.fillMaxSize()) {
                        current?.let { sess ->
                            val frac = coverage ?: if (sess.messageCount > 0)
                                (messages.size / 20f).coerceIn(0.05f, 1f) else null
                            if (frac != null) Column(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)) {
                                Text(buildString {
                                    append(sess.kind.replaceFirstChar { it.uppercase() })
                                    if (sess.phase.isNotBlank()) append(" · ${sess.phase}")
                                    append(" · ${messages.size} messages")
                                }, color = Muted, fontSize = 12.sp)
                                LinearProgressIndicator(
                                    progress = { frac.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(5.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = Accent, trackColor = Surface2)
                            }
                        }
                        ChatStream(
                            messages = messages, streaming = streaming,
                            sending = sending, modifier = Modifier.weight(1f),
                            onSuggestion = { composerText = it },
                            onAnswer = { q, picked -> answerQuestion(q, picked) },
                            onRetry = { text -> send(text) },
                        )
                        error?.let {
                            Text(it, color = Color(0xFFFF8A80),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                fontSize = 13.sp)
                        }
                        Composer(
                            enabled = !sending && (current != null || preview || modelConfigured == false),
                            sending = sending,
                            text = composerText,
                            onTextChange = { composerText = it },
                            onSend = { text, atts -> send(text, atts); composerText = "" },
                            onStop = { stopGenerating() },
                        )
                    }
                }
            }
        }
    }

    if (showModels) {
        ModelSheet(
            onDismiss = { showModels = false },
            onPick = { provider, id ->
                showModels = false; modelLabel = id; modelConfigured = true
                val chat = current
                if (chat != null) scope.launch {
                    withContext(Dispatchers.IO) {
                        Api.send("/api/chats/${chat.id}/settings", "PUT",
                            JSONObject().put("model",
                                JSONObject().put("provider", provider).put("id", id)))
                    }
                }
            },
        )
    }
    if (showProviders) ProviderSheet(onDismiss = {
        showProviders = false; scope.launch { refreshModelConfigured() }
    })
    if (showSettings) SettingsSheet(
        onDismiss = { showSettings = false },
        onProviders = { showSettings = false; showProviders = true },
        onModels = { showSettings = false; showModels = true },
        modelLabel = modelLabel,
        onShareLogs = onShareLogs, onExit = onExit,
        onGraph = { showSettings = false; screen = Screen.GRAPH },
        onCatalog = { showSettings = false; spaceName = "Plugin catalog";
            screen = Screen.SPACE },
        onExportData = onExportData, onImportData = onImportData)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun DrawerContent(
    sessions: List<Session>, currentId: String?,
    onPick: (Session) -> Unit, onNew: (String) -> Unit,
    onProviders: () -> Unit, onWeb: (String) -> Unit,
    onSpace: (String) -> Unit = {},
    onHome: () -> Unit = {},
    onRename: (Session, String) -> Unit = { _, _ -> },
    onDelete: (Session, Boolean) -> Unit = { _, _ -> },
) {
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("teach") }
    var menuFor by remember { mutableStateOf<Session?>(null) }
    var renameFor by remember { mutableStateOf<Session?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteFor by remember { mutableStateOf<Session?>(null) }
    Column(Modifier.fillMaxHeight().statusBarsPadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Surface).border(1.dp, Line, RoundedCornerShape(16.dp))
                .clickable { onHome() }.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Logo(44.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("LearnHarness", color = Ink,
                    style = MaterialTheme.typography.titleLarge)
                Text("On-device tutor", color = Muted,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(16.dp))
        TextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("Search", color = Muted) },
            leadingIcon = { Icon(SearchOutlineIcon, null, tint = Muted, modifier = Modifier.size(22.dp)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Surface, unfocusedContainerColor = Surface,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                focusedTextColor = Ink, unfocusedTextColor = Ink),
        )
        Spacer(Modifier.height(14.dp))
        // Segmented TEACH/PRACTICE + New, grouped card anatomy
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Surface).border(1.dp, Line, RoundedCornerShape(18.dp)).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            listOf("teach" to "Teach", "practice" to "Practice").forEach { (k, label) ->
                Box(Modifier.weight(1f).height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (kind == k) Surface2 else Color.Transparent)
                    .clickable { kind = k },
                    contentAlignment = Alignment.Center) {
                    Text(label, color = if (kind == k) Ink else Muted,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(onClick = { onNew(kind) }, shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg),
            modifier = Modifier.fillMaxWidth().height(46.dp)) {
            Icon(PlusOutlineIcon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp)); Text("New lesson")
        }
        Spacer(Modifier.height(18.dp))
        val filtered = sessions.filter {
            query.isBlank() || it.title.contains(query, ignoreCase = true)
        }
        if (filtered.isNotEmpty()) Text("SESSIONS", color = Muted,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        else EmptyState("No lessons yet",
            "Start one above — it will live here with its graph.",
            action = "New lesson") { onNew(kind) }
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            items(filtered, key = { it.id }) { s ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (s.id == currentId) Surface else Color.Transparent)
                        .border(1.dp, if (s.id == currentId) Line else Color.Transparent, RoundedCornerShape(16.dp))
                        .combinedClickable(onClick = { onPick(s) },
                            onLongClick = { menuFor = s })
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (s.kind == "practice") DrawingIcon else ChatTabIcon,
                        null, tint = if (s.id == currentId) Accent else Muted,
                        modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title.ifBlank { "Untitled lesson" }, color = Ink,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge)
                        Text(
                            buildString {
                                append(s.kind.replaceFirstChar { it.uppercase() })
                                if (s.pendingQuestion) append(" · question waiting")
                                if (s.busy) append(" · running")
                            },
                            color = Muted, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (s.busy) CircularProgressIndicator(
                        Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("SPACES", color = Muted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Surface).border(1.dp, Line, RoundedCornerShape(18.dp)).padding(vertical = 6.dp)) {
            listOf(
                Triple(FlashcardsIcon, "Flashcards", "Flashcards"),
                Triple(DrawingIcon, "Drawing pad", "Drawing pad"),
                Triple(CodingIcon, "Coding questions", "Coding questions"),
                Triple(GraphIcon, "Knowledge graph", "graph"),
                Triple(FeedTabIcon, "Session notes", "Session notes"),
                Triple(CodingIcon, "Rich code blocks", "Rich code blocks"),
                Triple(PlusOutlineIcon, "Plugin catalog", "Plugin catalog"),
            ).forEachIndexed { i, (icon, label, path) ->
                Row(Modifier.fillMaxWidth().height(52.dp).clickable { onSpace(path) }
                    .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(SubjectColors[i % SubjectColors.size].copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center) {
                        Icon(icon, null, tint = SubjectColors[i % SubjectColors.size],
                            modifier = Modifier.size(21.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(label, color = Ink, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f))
                    Icon(ChevronIcon, null, tint = Muted, modifier = Modifier.size(20.dp))
                }
                if (i < 6) HorizontalDivider(color = Line,
                    modifier = Modifier.padding(start = 64.dp, end = 16.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("CONNECTORS", color = Muted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Surface).border(1.dp, Line, RoundedCornerShape(18.dp)).padding(vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp).clickable { onProviders() }
                .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(KeyIcon, null, tint = Muted, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Providers / API keys", color = Ink,
                        style = MaterialTheme.typography.bodyLarge)
                    Text("Model connectors for lessons", color = Muted,
                        style = MaterialTheme.typography.bodySmall)
                }
                Icon(ChevronIcon, null, tint = Muted, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        // Profile footer card (Muse drawer bottom)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Surface).border(1.dp, Line, RoundedCornerShape(18.dp)).padding(vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().height(56.dp).clickable { onWeb("/") }
                .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(SettingsIcon, null, tint = Muted, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(14.dp))
                Text("Settings", color = Ink,
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(ChevronIcon, null, tint = Muted, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
    menuFor?.let { sess ->
        AlertDialog(onDismissRequest = { menuFor = null },
            title = { Text(sess.title.ifBlank { "Untitled lesson" }) },
            text = { Text("Rename or delete this session.") },
            confirmButton = { TextButton(onClick = {
                renameText = sess.title; renameFor = sess; menuFor = null
            }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = {
                deleteFor = sess; menuFor = null
            }) { Text("Delete", color = Color(0xFFD32F2F)) } })
    }
    renameFor?.let { sess ->
        AlertDialog(onDismissRequest = { renameFor = null },
            title = { Text("Rename session") },
            text = { OutlinedTextField(renameText, { renameText = it },
                singleLine = true, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(
                enabled = renameText.isNotBlank(),
                onClick = { onRename(sess, renameText.trim()); renameFor = null }
            ) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renameFor = null }) {
                Text("Cancel") } })
    }
    deleteFor?.let { sess ->
        AlertDialog(onDismissRequest = { deleteFor = null },
            title = { Text("Delete session?") },
            text = { Text("Keep graph keeps what you learned in the knowledge " +
                "graph. Delete everything also removes its graph contributions.") },
            confirmButton = { TextButton(onClick = {
                onDelete(sess, false); deleteFor = null
            }) { Text("Delete, keep graph") } },
            dismissButton = { Row {
                TextButton(onClick = { onDelete(sess, true); deleteFor = null }) {
                    Text("Delete everything", color = Color(0xFFD32F2F)) }
                TextButton(onClick = { deleteFor = null }) { Text("Cancel") }
            } })
    }
}

@Composable
private fun ChatStream(messages: List<Msg>, streaming: Msg?, sending: Boolean,
                       modifier: Modifier, onSuggestion: (String) -> Unit = {},
                       onAnswer: (QuestionCard, Int) -> Unit = { _, _ -> },
                       onRetry: (String) -> Unit = {}) {
    val state = rememberLazyListState()
    val all = if (streaming != null) messages + streaming else messages
    LaunchedEffect(all.size, streaming?.text?.length) {
        if (all.isNotEmpty()) state.animateScrollToItem(all.size - 1)
    }
    if (all.isEmpty()) {
        Column(
            modifier.fillMaxSize().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(0.55f))
            // Brand motif: three linked nodes above the focal question.
            Canvas(Modifier.size(width = 72.dp, height = 28.dp)) {
                val a = Offset(size.width * 0.18f, size.height * 0.72f)
                val b = Offset(size.width * 0.5f, size.height * 0.28f)
                val c = Offset(size.width * 0.82f, size.height * 0.68f)
                drawLine(Line, a, b, strokeWidth = 3f, cap = StrokeCap.Round)
                drawLine(Line, b, c, strokeWidth = 3f, cap = StrokeCap.Round)
                drawCircle(Accent, 8f, a); drawCircle(Warm, 10f, b)
                drawCircle(SubjectColors[3], 8f, c)
            }
            Spacer(Modifier.height(16.dp))
            Text("What do you want\nto learn?", color = Ink,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("Pick a topic — I'll teach it step by step.",
                color = Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(28.dp))
            listOf(
                Triple("MATH", "Teach me how negative numbers work", 0),
                Triple("BIOLOGY", "Explain photosynthesis simply", 1),
                Triple("PRACTICE", "Quiz me on fractions", 2),
                Triple("COMPUTING", "How does the internet work?", 3),
            ).forEach { (subject, topic, ci) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Surface)
                    .border(1.dp, Line, RoundedCornerShape(16.dp))
                    .clickable { onSuggestion(topic) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape)
                        .background(SubjectColors[ci]))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(subject, color = SubjectColors[ci], fontSize = 10.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 0.1.em)
                        Text(topic, color = Ink,
                            style = MaterialTheme.typography.bodyLarge)
                    }
                    Icon(ChevronIcon, null, tint = Muted,
                        modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Your knowledge graph grows with every lesson.",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
        }
        return
    }
    LazyColumn(
        state = state, modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(all) { i, m ->
            val groupStart = i == 0 || all[i - 1].role != m.role
            Box(Modifier.padding(top = if (groupStart && i > 0) 10.dp else 0.dp)) {
                MessageRow(m, onAnswer, onRetry)
            }
        }
        if (sending && streaming == null) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp)); Text("Thinking…", color = Muted)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun MessageRow(m: Msg, onAnswer: (QuestionCard, Int) -> Unit = { _, _ -> },
                       onRetry: (String) -> Unit = {}) {
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    if (menu) AlertDialog(onDismissRequest = { menu = false },
        title = { Text("Message") },
        text = { Text(m.text.take(240).ifBlank { "(card)" }) },
        confirmButton = { TextButton(onClick = {
            clipboard.setText(ClipText(m.text)); menu = false
        }) { Text("Copy") } },
        dismissButton = { Row {
            if (m.role == "user") TextButton(onClick = {
                menu = false; onRetry(m.text.substringBefore("\n[attached:"))
            }) { Text("Retry") }
            TextButton(onClick = { menu = false }) { Text("Close") }
        } })
    if (m.role == "error") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
            Column(
                Modifier.fillMaxWidth(0.88f).clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFFF8A80).copy(alpha = 0.18f))
                    .border(0.5.dp, Color(0xFFFF8A80).copy(alpha = 0.5f),
                        RoundedCornerShape(21.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("Couldn't send", color = Color(0xFFD32F2F), fontSize = 12.sp,
                    fontWeight = FontWeight.Bold)
                Text(m.text, color = Ink, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
        return
    }
    if (m.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier.fillMaxWidth(0.85f)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp,
                        bottomStart = 20.dp, bottomEnd = 6.dp))
                    .background(Bubble)
                    .combinedClickable(onClick = {}, onLongClick = { menu = true })
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) { Text(m.text, color = Ink, style = MaterialTheme.typography.bodyLarge) }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
    Column(
        Modifier.fillMaxWidth(0.96f)
            .combinedClickable(onClick = {}, onLongClick = { menu = true })
            .padding(start = 2.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
    ) {
        if (m.thinking.isNotBlank()) {
            var open by remember { mutableStateOf(false) }
            Text(
                if (open) m.thinking else "Thinking ▸", color = Muted, fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                modifier = Modifier.clickable { open = !open }.padding(bottom = 6.dp),
            )
        }
        if (m.text.isNotBlank()) Markdown(m.text)
        m.tools.forEach { t ->
            Spacer(Modifier.height(8.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp)) {
                    val isFigure = t.imageData.isNotBlank() ||
                        listOf("figure", "visual", "demo", "draw")
                            .any { t.name.contains(it, ignoreCase = true) }
                    Text(if (isFigure) "FIGURE" else t.name.replace('_', ' ').uppercase(),
                        color = Warm, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    if (isFigure) FigureView(t)
                    else if (t.args.isNotBlank()) {
                        val pretty = remember(t.args) { formatToolArgs(t.args) }
                        Text(pretty, color = Muted, fontSize = 13.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
        m.question?.let { q ->
            var picked by remember(q.prompt) { mutableStateOf<Int?>(null) }
            Spacer(Modifier.height(10.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("PREDICT FIRST", color = Warm, fontSize = 11.sp,
                        fontWeight = FontWeight.Bold)
                    Text(q.prompt, color = Ink,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp))
                    q.options.forEachIndexed { i, opt ->
                        val state = when {
                            picked == null -> Surface2
                            i == q.correct -> Accent.copy(alpha = 0.25f)
                            i == picked -> Color(0xFFFF8A80).copy(alpha = 0.3f)
                            else -> Surface2
                        }
                        Box(Modifier.fillMaxWidth().padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(14.dp)).background(state)
                            .clickable(enabled = picked == null) {
                                picked = i; onAnswer(q, i)
                            }.padding(horizontal = 14.dp, vertical = 11.dp)) {
                            Text(opt, color = Ink,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    picked?.let {
                        Text(if (it == q.correct) "Correct — ${q.explanation}"
                             else "Not quite — ${q.explanation}",
                            color = Muted, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
    }
}

/** Tool args as readable key: value lines, never raw JSON. */
private fun formatToolArgs(args: String): String {
    val obj = runCatching { JSONObject(args) }.getOrNull() ?: return args.take(800)
    if (obj.length() == 0) return ""
    return obj.keys().asSequence().take(12).joinToString("\n") { k ->
        val v = obj.opt(k)
        val shown = when (v) {
            is org.json.JSONArray -> "${v.length()} items"
            is JSONObject -> v.keys().asSequence().joinToString(", ")
            else -> v.toString().take(240)
        }
        "${k.replace('_', ' ')}: $shown"
    }
}

/** Figure card: real image (base64) or inline SVG shapes from tool args. */
@Composable
private fun FigureView(t: ToolCard) {
    val bmp = remember(t.imageData) {
        if (t.imageData.isBlank()) null else runCatching {
            val bytes = Base64.decode(t.imageData, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }
    val svg = remember(t.args) {
        runCatching { JSONObject(t.args) }.getOrNull()?.let { o ->
            listOf("svg", "markup", "html").firstNotNullOfOrNull {
                o.optString(it).takeIf { v -> v.contains("<svg") } }
        } ?: t.args.takeIf { it.contains("<svg") }
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 300.dp)
        .clip(RoundedCornerShape(12.dp)).background(Surface2)
        .padding(8.dp), contentAlignment = Alignment.Center) {
        when {
            bmp != null -> Image(bmp.asImageBitmap(), "Figure",
                modifier = Modifier.fillMaxWidth())
            svg != null -> SvgView(svg)
            else -> {
                // Mock/sample figure: draw the dot grid it describes.
                Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                    val cols = 8; val rows = 5
                    for (r in 0 until rows) for (c in 0 until cols) {
                        drawCircle(
                            if (r < 3 && c < 4) Accent else Muted.copy(alpha = 0.35f),
                            radius = 7f,
                            center = Offset(size.width * (c + 1) / (cols + 1),
                                size.height * (r + 1) / (rows + 1)))
                    }
                }
            }
        }
    }
}

/** Minimal SVG renderer: rect/circle/line/polyline/polygon/path M-L-C-Z/text. */
@Composable
private fun SvgView(svg: String) {
    val ink = Ink; val accent = Accent
    Canvas(Modifier.fillMaxWidth().height(220.dp)) {
        fun num(tag: String, attr: String): Float =
            Regex("""$attr\s*=\s*"([-\d.]+)"""").find(tag)
                ?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
        val vb = Regex("""viewBox\s*=\s*"([\d.\s-]+)"""").find(svg)
            ?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))
            ?.mapNotNull { it.toFloatOrNull() }
        val vw = vb?.getOrNull(2)?.takeIf { it > 0 } ?: 400f
        val vh = vb?.getOrNull(3)?.takeIf { it > 0 } ?: 300f
        val sc = kotlin.math.min(size.width / vw, size.height / vh)
        fun x(v: Float) = v * sc
        fun y(v: Float) = v * sc
        Regex("""<(rect|circle|line|polyline|polygon|path)\b[^>]*>""")
            .findAll(svg).forEach { m ->
                val tag = m.value
                val fill = tag.contains("fill=\"none\"").not()
                when (m.groupValues[1]) {
                    "rect" -> drawRect(if (fill) accent.copy(alpha = 0.5f) else ink,
                        topLeft = Offset(x(num(tag, "x")), y(num(tag, "y"))),
                        size = androidx.compose.ui.geometry.Size(
                            x(num(tag, "width")), y(num(tag, "height"))),
                        style = if (fill) androidx.compose.ui.graphics.drawscope.Fill
                            else Stroke(2f))
                    "circle" -> drawCircle(if (fill) accent else ink,
                        radius = x(num(tag, "r")).coerceAtLeast(2f),
                        center = Offset(x(num(tag, "cx")), y(num(tag, "cy"))),
                        style = if (fill) androidx.compose.ui.graphics.drawscope.Fill
                            else Stroke(2f))
                    "line" -> drawLine(ink,
                        Offset(x(num(tag, "x1")), y(num(tag, "y1"))),
                        Offset(x(num(tag, "x2")), y(num(tag, "y2"))),
                        strokeWidth = 2f, cap = StrokeCap.Round)
                    "polyline", "polygon" -> {
                        val pts = Regex("""points\s*=\s*"([^"]+)"""").find(tag)
                            ?.groupValues?.get(1)?.trim()?.split(Regex("[\\s,]+"))
                            ?.mapNotNull { it.toFloatOrNull() } ?: emptyList()
                        for (i in 0 until pts.size - 3 step 2)
                            drawLine(accent, Offset(x(pts[i]), y(pts[i + 1])),
                                Offset(x(pts[i + 2]), y(pts[i + 3])),
                                strokeWidth = 2.5f, cap = StrokeCap.Round)
                    }
                    "path" -> {
                        val d = Regex("""\bd\s*=\s*"([^"]+)"""").find(tag)
                            ?.groupValues?.get(1) ?: ""
                        val nums = Regex("""-?\d+\.?\d*""").findAll(d)
                            .map { it.value.toFloat() }.toList()
                        for (i in 0 until nums.size - 3 step 2)
                            drawLine(ink, Offset(x(nums[i]), y(nums[i + 1])),
                                Offset(x(nums[i + 2]), y(nums[i + 3])),
                                strokeWidth = 2f, cap = StrokeCap.Round)
                    }
                }
            }
    }
}

/** Lightweight markdown: headings, bold/italic/inline-code, code fences, lists. */
@Composable
private fun Markdown(text: String) {
    // Pre-parse into (kind, content) blocks so no composable calls hide in lambdas.
    val blocks = remember(text) {
        val out = mutableListOf<Pair<String, String>>()
        var inCode = false
        val code = StringBuilder()
        for (line in text.lines()) {
            when {
                line.startsWith("```") -> {
                    if (inCode) { out.add("code" to code.toString().trimEnd()); code.clear() }
                    inCode = !inCode
                }
                inCode -> code.appendLine(line)
                line.startsWith("### ") -> out.add("h3" to line.drop(4))
                line.startsWith("## ") -> out.add("h2" to line.drop(3))
                line.startsWith("# ") -> out.add("h1" to line.drop(2))
                line.isBlank() -> out.add("gap" to "")
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") ->
                    out.add("li" to line.trimStart().drop(2))
                else -> out.add("p" to line)
            }
        }
        if (inCode && code.isNotEmpty()) out.add("code" to code.toString().trimEnd())
        out
    }
    Column {
        for ((kind, content) in blocks) {
            when (kind) {
                "code" -> { CodeBlock(content); Spacer(Modifier.height(6.dp)) }
                "h1" -> MdLine(content, 20.sp, FontWeight.Bold)
                "h2" -> MdLine(content, 18.sp, FontWeight.Bold)
                "h3" -> MdLine(content, 16.sp, FontWeight.Bold)
                "gap" -> Spacer(Modifier.height(6.dp))
                "li" -> Row { Text("•  ", color = Muted); MdLine(content, 15.sp) }
                else -> MdLine(content, 15.sp)
            }
        }
    }
}

@Composable
private fun CodeBlock(text: String) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Surface2)
            .horizontalScroll(rememberScrollState()).padding(12.dp),
    ) {
        Text(text, color = Ink, fontSize = 13.sp,
            fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
    }
}

@Composable
private fun MdLine(text: String, size: androidx.compose.ui.unit.TextUnit,
                   weight: FontWeight = FontWeight.Normal) {
    Text(inlineMd(text), color = Ink, fontSize = size, fontWeight = weight, lineHeight = 22.sp)
}

private fun inlineMd(s: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < s.length) {
        when {
            s.startsWith("**", i) -> {
                val end = s.indexOf("**", i + 2)
                if (end > i) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(s.substring(i + 2, end))
                    }; i = end + 2
                } else { append(s[i]); i++ }
            }
            s[i] == '`' -> {
                val end = s.indexOf('`', i + 1)
                if (end > i) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace,
                        background = Surface2)) { append(s.substring(i + 1, end)) }
                    i = end + 1
                } else { append(s[i]); i++ }
            }
            s[i] == '*' || s[i] == '_' -> {
                val end = s.indexOf(s[i], i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(s.substring(i + 1, end))
                    }; i = end + 1
                } else { append(s[i]); i++ }
            }
            else -> { append(s[i]); i++ }
        }
    }
}

data class Attach(val name: String, val mime: String,
                  val base64: String = "", val text: String = "")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Composer(enabled: Boolean, sending: Boolean = false, text: String,
                     onTextChange: (String) -> Unit,
                     onSend: (String, List<Attach>) -> Unit,
                     onStop: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var attachMenu by remember { mutableStateOf(false) }
    var attachments by remember { mutableStateOf<List<Attach>>(emptyList()) }
    var listening by remember { mutableStateOf(false) }
    var micNote by remember { mutableStateOf<String?>(null) }

    fun addUri(uri: Uri, fallbackName: String) {
        scope.launch {
            val a = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
                    val bytes = ctx.contentResolver.openInputStream(uri)?.readBytes()
                        ?: ByteArray(0)
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: fallbackName
                    when {
                        mime.startsWith("image/") -> Attach(name, mime,
                            base64 = Base64.encodeToString(bytes, Base64.NO_WRAP))
                        bytes.size <= 200_000 -> Attach(name, mime,
                            text = bytes.toString(Charsets.UTF_8))
                        else -> Attach(name, mime,
                            text = "(file too large to inline: ${bytes.size} bytes)")
                    }
                }.getOrNull()
            }
            if (a != null) attachments = attachments + a
            else micNote = "Couldn't read that file."
        }
    }
    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) addUri(uri, "photo.jpg") }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addUri(uri, "file") }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
            attachments = attachments + Attach("camera.jpg", "image/jpeg",
                base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        }
    }
    fun startDictation() {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            micNote = "Dictation isn't available on this device."; return
        }
        val rec = SpeechRecognizer.createSpeechRecognizer(ctx)
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { listening = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false }
            override fun onError(e: Int) {
                listening = false
                micNote = if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                    "Microphone permission needed for dictation."
                    else "Dictation stopped — try again."
                rec.destroy()
            }
            override fun onResults(r: Bundle?) {
                listening = false
                val said = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (said.isNotBlank())
                    onTextChange(if (text.isBlank()) said else "$text $said")
                rec.destroy()
            }
            override fun onPartialResults(r: Bundle?) {
                val said = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (said.isNotBlank()) onTextChange(said)
            }
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        rec.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        })
    }
    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startDictation()
        else micNote = "Microphone permission needed for dictation."
    }

    Column(
        Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        micNote?.let { Text(it, color = Muted, fontSize = 12.sp,
            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)) }
        if (attachments.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            attachments.forEach { a ->
                Row(Modifier.clip(RoundedCornerShape(16.dp)).background(Surface2)
                    .clickable { attachments = attachments - a }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(a.name.take(28), color = Ink, fontSize = 12.sp)
                    Spacer(Modifier.width(6.dp))
                    Text("×", color = Muted, fontSize = 14.sp)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).shadow(1.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp))
                .background(Surface).border(1.dp, Line, RoundedCornerShape(26.dp)).padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconButton(onClick = { attachMenu = true }, modifier = Modifier.size(44.dp)) {
                Icon(PlusOutlineIcon, "Attach", tint = Muted)
            }
            TextField(
                value = text, onValueChange = onTextChange,
                placeholder = { Text(if (listening) "Listening…" else "Message",
                    color = Muted, style = MaterialTheme.typography.bodyLarge) },
                textStyle = MaterialTheme.typography.bodyLarge,
                enabled = enabled, maxLines = 6, modifier = Modifier.weight(1f),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                    focusedTextColor = Ink, unfocusedTextColor = Ink,
                ),
            )
            when {
                sending -> IconButton(onClick = onStop, modifier = Modifier.size(44.dp)) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Ink),
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.size(12.dp).clip(RoundedCornerShape(2.dp))
                            .background(Bg))
                    }
                }
                text.isBlank() && attachments.isEmpty() -> IconButton(
                    onClick = {
                        if (androidx.core.content.ContextCompat.checkSelfPermission(
                                ctx, Manifest.permission.RECORD_AUDIO) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED)
                            startDictation()
                        else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }, modifier = Modifier.size(44.dp)) {
                    Icon(MicOutlineIcon, "Dictate",
                        tint = if (listening) Accent else Muted)
                }
                else -> IconButton(
                    onClick = {
                        onSend(text.trim(), attachments); attachments = emptyList()
                    },
                    enabled = enabled, modifier = Modifier.size(44.dp),
                ) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Accent),
                        contentAlignment = Alignment.Center) {
                        Icon(SendUpIcon, "Send", tint = Color.White,
                            modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
    if (attachMenu) {
        ModalBottomSheet(onDismissRequest = { attachMenu = false },
            containerColor = Bg,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text("Attach", color = Ink,
                    style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                listOf(
                    Triple(CameraIcon, "Camera", "Take a photo for the lesson"),
                    Triple(PhotosIcon, "Photos", "Pick an image from your library"),
                    Triple(FilesIcon, "Files", "Add a document or text file"),
                ).forEachIndexed { i, (icon, label, sub) ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(Surface).border(1.dp, Line, RoundedCornerShape(16.dp))
                        .clickable {
                            attachMenu = false
                            when (i) {
                                0 -> cameraLauncher.launch(null)
                                1 -> photoLauncher.launch(
                                    androidx.activity.result.PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly))
                                else -> fileLauncher.launch(arrayOf("*/*"))
                            }
                        }.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).clip(CircleShape)
                            .background(SubjectColors[i].copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center) {
                            Icon(icon, label, tint = SubjectColors[i],
                                modifier = Modifier.size(23.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(label, color = Ink,
                                style = MaterialTheme.typography.titleMedium)
                            Text(sub, color = Muted,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(ChevronIcon, null, tint = Muted,
                            modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    var models by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var slot by remember { mutableStateOf("session") }
    var note by remember { mutableStateOf<String?>(null) }
    var slots by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) {
                val m = Api.get("/api/settings").optJSONObject("settings")
                    ?.optJSONObject("models")
                listOf("strong", "cheap", "vision").mapNotNull { k ->
                    m?.optJSONObject(k)?.optString("id")?.takeIf { it.isNotBlank() }
                        ?.let { k to it }
                }.toMap()
            }
        }.onSuccess { slots = it }
        runCatching {
            withContext(Dispatchers.IO) {
                val arr = Api.get("/api/models").optJSONArray("models")
                (0 until (arr?.length() ?: 0)).map { i ->
                    val o = arr!!.getJSONObject(i)
                    Triple(o.optString("provider"), o.optString("id"), o.optString("name"))
                }
            }
        }.onSuccess { models = it }
            .onFailure { note = "Couldn't load models — server offline." }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Bg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        Column(Modifier.padding(horizontal = 16.dp).fillMaxHeight(0.78f)) {
            Text("Model", color = Ink, style = MaterialTheme.typography.titleLarge)
            Text("Pick for this session, or set a Strong / Cheap / Vision slot.",
                color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 6.dp))
            // Filled slot cards; sample seed when nothing configured so the
            // design can be judged filled (labeled, never saved).
            val sampleSlots = models.isEmpty() && slots.isEmpty()
            val shownSlots = if (sampleSlots) mapOf(
                "session" to "gemini-2.5-flash", "strong" to "claude-sonnet-4.5",
                "cheap" to "gpt-5-mini", "vision" to "gemini-2.5-pro")
                else slots + ("session" to (models.firstOrNull()?.second ?: "—"))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 8.dp)) {
                listOf("session" to "Session", "strong" to "Strong",
                    "cheap" to "Cheap", "vision" to "Vision")
                    .forEachIndexed { i, (k, label) ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(Surface).border(1.dp,
                            if (slot == k) Accent else Line, RoundedCornerShape(16.dp))
                        .clickable { slot = k }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                            .background(SubjectColors[i].copy(alpha = 0.13f)),
                            contentAlignment = Alignment.Center) {
                            Icon(ModelIcon, label, tint = SubjectColors[i],
                                modifier = Modifier.size(21.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(label, color = Ink,
                                style = MaterialTheme.typography.titleMedium)
                            Text(shownSlots[k] ?: "Not set", color = Muted,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (sampleSlots) Box(Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Warm.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)) {
                            Text("sample", color = Warm, fontSize = 11.sp,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (sampleSlots) Text(
                "Sample slots — add a provider key to use real models.",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Surface).padding(4.dp)) {
                listOf("session" to "Session", "strong" to "Strong",
                    "cheap" to "Cheap", "vision" to "Vision").forEach { (k, label) ->
                    Box(Modifier.weight(1f).height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(if (slot == k) Surface2 else Color.Transparent)
                        .clickable { slot = k },
                        contentAlignment = Alignment.Center) {
                        Text(label, color = if (slot == k) Ink else Muted,
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            note?.let { Text(it, color = Muted,
                modifier = Modifier.padding(vertical = 8.dp)) }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(query, { query = it }, singleLine = true,
                placeholder = { Text("Search models", color = Muted) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
            if (models.isEmpty()) EmptyState("No real models yet",
                "The slots above are samples. Add a provider API key and your models appear here.")
            LazyColumn {
                items(models.filter {
                    query.isBlank() || it.second.contains(query, true) ||
                        it.third.contains(query, true) || it.first.contains(query, true)
                }) { (provider, id, name) ->
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            if (slot == "session") onPick(provider, id)
                            else scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val cur = Api.get("/api/settings")
                                            .optJSONObject("settings")
                                            ?.optJSONObject("models") ?: JSONObject()
                                        cur.put(slot, JSONObject()
                                            .put("provider", provider).put("id", id))
                                        Api.send("/api/settings/models", "PUT", cur).first == 200
                                    }.getOrDefault(false)
                                }
                                note = if (ok) "${slot.replaceFirstChar { it.uppercase() }} slot set to $id."
                                    else "Couldn't save the $slot slot."
                                if (ok && slot == "strong") onPick(provider, id)
                            }
                        }.padding(vertical = 12.dp),
                    ) {
                        Text(name.ifBlank { id }, color = Ink, fontSize = 15.sp)
                        Text("$provider · $id", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderSheet(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var providers by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }
    var key by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var customKey by remember { mutableStateOf("") }
    var manualModels by remember { mutableStateOf("") }
    var discovered by remember { mutableStateOf<List<String>>(emptyList()) }
    var msg by remember { mutableStateOf<String?>(null) }
    var savedKeys by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var oauthNote by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    suspend fun loadProviders() {
        runCatching {
            withContext(Dispatchers.IO) {
                val root = Api.get("/api/keys")
                val arr = root.optJSONArray("providers")
                val provs = (0 until (arr?.length() ?: 0)).map { i ->
                    val o = arr!!.getJSONObject(i)
                    o.optString("label", o.optString("id")) to o.optString("envVar")
                }
                val keys = root.optJSONArray("keys")
                val saved = mutableMapOf<String, String>()
                for (i in 0 until (keys?.length() ?: 0)) {
                    val o = keys!!.getJSONObject(i)
                    val id = o.optString("id", o.optString("envVar"))
                    val masked = o.optString("masked", o.optString("preview"))
                    if (o.optBoolean("present") || masked.isNotBlank())
                        saved[id] = masked.ifBlank { "saved" }
                }
                provs to saved
            }
        }.onSuccess { (provs, saved) -> providers = provs; savedKeys = saved }
            .onFailure { msg = "Couldn't load providers — server offline." }
    }
    LaunchedEffect(Unit) { loadProviders() }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Bg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        Column(
            Modifier.padding(horizontal = 16.dp).fillMaxHeight(0.88f)
                .verticalScroll(rememberScrollState()),
        ) {
            Text("Set up your models", color = Ink, style = MaterialTheme.typography.titleLarge)
            Text("Choose a provider and paste its API key.", color = Muted,
                modifier = Modifier.padding(vertical = 6.dp))
            OutlinedTextField(query, { query = it }, singleLine = true,
                placeholder = { Text("Search providers…", color = Muted) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
            Spacer(Modifier.height(16.dp))
            // Custom OpenAI-compatible endpoint (OG /api/custom-provider:
            // GET etag -> POST {baseUrl,authMode,key,manualModels} If-Match;
            // server discovers GET <base>/models).
            Text("Custom endpoint", color = Ink,
                style = MaterialTheme.typography.titleMedium)
            Text("Your OpenAI-compatible server address. Key optional.",
                color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 4.dp))
            OutlinedTextField(baseUrl, { baseUrl = it }, singleLine = true,
                label = { Text("Base URL") },
                placeholder = { Text("https://…/v1", color = Muted) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(customKey, { customKey = it }, singleLine = true,
                label = { Text("API key (optional)") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(manualModels, { manualModels = it }, singleLine = true,
                label = { Text("Manual model IDs (comma-separated, optional)") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                scope.launch {
                    msg = "Discovering models…"
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val (_, etag) = Api.getEtag("/api/custom-provider")
                            val body = JSONObject()
                                .put("baseUrl", baseUrl.trim())
                                .put("authMode", if (customKey.isBlank()) "keyless" else "apiKey")
                            if (customKey.isNotBlank()) body.put("key", customKey.trim())
                            val manual = manualModels.split(",")
                                .map { it.trim() }.filter { it.isNotEmpty() }
                            if (manual.isNotEmpty())
                                body.put("manualModels", org.json.JSONArray(manual))
                            Api.send("/api/custom-provider", "POST", body,
                                if (etag != null) mapOf("If-Match" to etag) else emptyMap())
                        }
                    }
                    result.onSuccess { (code, body) ->
                        if (code == 200) {
                            val arr = body.optJSONArray("models")
                            discovered = (0 until (arr?.length() ?: 0)).map { i ->
                                val o = arr!!.optJSONObject(i)
                                o?.optString("id") ?: arr.optString(i)
                            }
                            msg = "Connected — ${discovered.size} models. Pick one in Settings → Model."
                            customKey = ""
                        } else msg = body.optString("error", "Connect failed (HTTP $code)")
                    }.onFailure { msg = "Preview/offline — endpoint not saved (${it.message})" }
                }
            }, enabled = baseUrl.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg),
                shape = RoundedCornerShape(14.dp)) {
                Text("Discover models & save")
            }
            discovered.take(12).forEach { modelId ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .clickable {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    val cur = Api.get("/api/settings")
                                        .optJSONObject("settings")
                                        ?.optJSONObject("models") ?: JSONObject()
                                    cur.put("strong", JSONObject()
                                        .put("provider", "custom").put("id", modelId))
                                    Api.send("/api/settings/models", "PUT", cur).first == 200
                                }.getOrDefault(false)
                            }
                            msg = if (ok) "Strong slot set to $modelId."
                                else "Couldn't set $modelId as Strong — pick it in Settings → Model."
                        }
                    }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(modelId, color = Ink, fontSize = 13.sp,
                        modifier = Modifier.weight(1f))
                    Text("Use as Strong", color = Accent, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Built-in providers", color = Ink,
                style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            providers.filter { query.isBlank() || it.first.contains(query, true) }
                .take(60).forEachIndexed { idx, p ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, if (selected == p) Accent else Line,
                                RoundedCornerShape(16.dp))
                            .clickable { selected = p }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp))
                            .background(SubjectColors[idx % SubjectColors.size]
                                .copy(alpha = 0.13f)),
                            contentAlignment = Alignment.Center) {
                            Text(p.first.take(1).uppercase(),
                                color = SubjectColors[idx % SubjectColors.size],
                                fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.first, color = Ink, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(Surface2)
                                    .padding(horizontal = 8.dp, vertical = 2.dp)) {
                                    Text(p.second, color = Muted, fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 180.dp))
                                }
                                savedKeys[p.second]?.let {
                                    Spacer(Modifier.width(6.dp))
                                    Text("Key saved", color = Accent, fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Icon(ChevronIcon, null, tint = Muted,
                            modifier = Modifier.size(18.dp))
                    }
                }
            selected?.let { p ->
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    key, { key = it }, singleLine = true,
                    label = { Text("${p.first} API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        scope.launch {
                            val (code, body) = withContext(Dispatchers.IO) {
                                Api.send("/api/keys/${p.second}", "PUT",
                                    JSONObject().put("value", key.trim()))
                            }
                            msg = if (code == 200) "Saved. Pick a model in Settings → Model."
                                  else body.optString("error", "Save failed (HTTP $code)")
                            if (code == 200) { key = ""; loadProviders() }
                        }
                    },
                    enabled = key.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Save key") }
                if (savedKeys.containsKey(p.second)) {
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Remove saved key",
                        modifier = Modifier.fillMaxWidth()) {
                        scope.launch {
                            val code = withContext(Dispatchers.IO) {
                                Api.send("/api/keys/${p.second}", "DELETE",
                                    JSONObject()).first
                            }
                            msg = if (code == 200) "Key removed."
                                else "Couldn't remove key (HTTP $code)."
                            loadProviders()
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Subscription sign-in", color = Ink,
                style = MaterialTheme.typography.titleMedium)
            Text("ChatGPT, Copilot and xAI sign in through your browser.",
                color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 4.dp))
            listOf(Triple("chatgpt", "ChatGPT", "OpenAI subscription"),
                Triple("copilot", "Copilot", "GitHub subscription"),
                Triple("xai", "xAI", "Grok subscription"))
                .forEachIndexed { idx, (pid, label, sub) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Surface)
                    .border(1.dp, Line, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp))
                        .background(SubjectColors[idx].copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center) {
                        Text(label.take(1), color = SubjectColors[idx],
                            fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(label, color = Ink,
                            style = MaterialTheme.typography.titleMedium)
                        Text(sub, color = Muted,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Box(Modifier.width(96.dp).height(40.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Ink)
                        .clickable {
                        scope.launch {
                            oauthNote = "Starting $label sign-in…"
                            val result = withContext(Dispatchers.IO) {
                                runCatching {
                                    Api.send("/api/subscriptions", "POST",
                                        JSONObject().put("providerId", pid)
                                            .put("op", "login"),
                                        mapOf("x-learnharness-subscriptions" to "1"))
                                }
                            }
                            result.onSuccess { (code, body) ->
                                val url = listOf("url", "authUrl", "browserUrl")
                                    .firstNotNullOfOrNull {
                                        body.optString(it).takeIf { v -> v.startsWith("http") } }
                                when {
                                    url != null -> {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                            Uri.parse(url)))
                                        oauthNote = "Finish $label sign-in in your browser, then reopen Providers."
                                    }
                                    code == 200 -> oauthNote =
                                        "$label sign-in started — check your browser."
                                    else -> oauthNote = body.optString("error",
                                        "$label sign-in isn't available here yet (HTTP $code).")
                                }
                            }.onFailure {
                                oauthNote = "$label sign-in isn't available here yet."
                            }
                        }
                        }, contentAlignment = Alignment.Center) {
                        Text("Connect", color = Bg, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            oauthNote?.let { Text(it, color = Muted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 6.dp)) }
            msg?.let { Text(it, color = Accent, modifier = Modifier.padding(vertical = 10.dp)) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TabScreen(tab: Tab, sessions: List<Session>, onTopic: (String) -> Unit) {
    var graphCount by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) {
                Api.get("/api/graph").optJSONArray("nodes")?.length()
            }
        }.onSuccess { graphCount = it }
    }
    val title = when (tab) { Tab.FEED -> "Feed"; Tab.IDEAS -> "Ideas";
        Tab.GOALS -> "Goals"; Tab.CHAT -> "" }
    val sub = when (tab) {
        Tab.FEED -> "Daily lessons picked for you"
        Tab.IDEAS -> "Things worth learning next"
        Tab.GOALS -> "What you're working toward"
        Tab.CHAT -> "" }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, color = Ink, style = MaterialTheme.typography.headlineMedium)
        Text(sub, color = Muted, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        if (sessions.isEmpty()) Text("Sample topics — your lessons replace these.",
            color = Muted, style = MaterialTheme.typography.bodySmall)
        else if (tab == Tab.FEED) Text("From your ${sessions.size} sessions",
            color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        when (tab) {
            Tab.FEED -> (if (sessions.isNotEmpty())
                sessions.take(6).map { it.title.ifBlank { "Untitled lesson" } to
                    it.kind.replaceFirstChar { c -> c.uppercase() } }
            else listOf(
                "Negative numbers, finally" to "5 min · Teach",
                "Photosynthesis in plain words" to "7 min · Teach",
                "Fractions quiz" to "10 questions · Practice",
                "How the internet works" to "6 min · Teach",
            )).forEach { (t, meta) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Surface).border(1.dp, Line, RoundedCornerShape(16.dp))
                    .clickable { onTopic("Teach me: $t") }
                    .padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape)
                            .background(SubjectColors[t.length % SubjectColors.size]))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t, color = Ink, style = MaterialTheme.typography.titleMedium)
                            Text(meta, color = Muted, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                        Icon(ChevronIcon, null, tint = Muted,
                            modifier = Modifier.size(18.dp))
                    }
                }
            }
            Tab.IDEAS -> (if (sessions.isNotEmpty()) listOf(
                "Continue: ${sessions.first().title.ifBlank { "your last lesson" }}" to
                    "Pick up where you left off",
                "Map your knowledge graph" to
                    "${graphCount ?: 0} concepts so far — see how topics connect",
                "Practice what you taught" to
                    "${sessions.count { it.kind == "teach" }} teach · " +
                    "${sessions.count { it.kind == "practice" }} practice sessions",
                "Flashcards from your lessons" to "Spaced repetition space",
            ) else listOf(
                "Build a tiny calculator" to "Sample · coding questions space",
                "Map your knowledge graph" to "Sample · see how topics connect",
                "Flashcard deck: sign rules" to "Sample · spaced repetition",
                "Draw the water cycle" to "Sample · drawing pad space",
            )).forEach { (t, meta) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Surface).border(1.dp, Line, RoundedCornerShape(16.dp))
                    .clickable { onTopic("Help me start: $t") }
                    .padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape)
                            .background(SubjectColors[t.length % SubjectColors.size]))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t, color = Ink, style = MaterialTheme.typography.titleMedium)
                            Text(meta, color = Muted, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                        Icon(ChevronIcon, null, tint = Muted,
                            modifier = Modifier.size(18.dp))
                    }
                }
            }
            Tab.GOALS -> {
                (if (sessions.isNotEmpty()) listOf(
                    "Lessons started" to
                        (sessions.size / 10f).coerceIn(0.05f, 1f),
                    "Practice balance" to
                        (sessions.count { it.kind == "practice" } /
                            sessions.size.toFloat()).coerceIn(0.05f, 1f),
                    "Knowledge graph" to
                        ((graphCount ?: 0) / 30f).coerceIn(0.05f, 1f),
                ) else listOf(
                    "Master signed arithmetic" to 0.7f,
                    "Biology basics" to 0.35f,
                    "Fractions fluency" to 0.5f,
                )).forEach { (t, frac) ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)
                        .clip(RoundedCornerShape(16.dp)).background(Surface).border(1.dp, Line, RoundedCornerShape(16.dp))
                        .clickable { onTopic("Help me progress on: $t") }
                        .padding(horizontal = 18.dp, vertical = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t, color = Ink,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f))
                            Text(if (sessions.isEmpty()) "sample" else "${(frac * 100).toInt()}%", color = Warm,
                                style = MaterialTheme.typography.labelLarge)
                        }
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(progress = { frac },
                            modifier = Modifier.fillMaxWidth().height(7.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = SubjectColors[t.length % SubjectColors.size],
                            trackColor = Surface2)
                    }
                }
                Text("${sessions.size} sessions so far · keep the streak going",
                    color = Muted, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 14.dp, start = 4.dp))
            }
            Tab.CHAT -> {}
        }
        Spacer(Modifier.height(24.dp))
    }
}


@Composable
private fun SpaceScreen(name: String, onStart: (String) -> Unit) {
    // Plugin spaces native (NO WEBVIEW). Plugin data via /api/plugins list
    // where it exists; seeded content labeled sample until lessons fill it.
    var pluginNote by remember(name) { mutableStateOf(when (name) {
        "Flashcards" -> "Sample deck — lessons replace these cards."
        "Drawing pad" -> "Sketch freely — strokes live only on this screen."
        "Coding questions" -> "Sample problems — mock checker until plugin data lands."
        "Session notes" -> "Notes saved on this device."
        "Rich code blocks" -> "Code from lessons, highlighted and copyable."
        "Plugin catalog" -> "Browse community plugins."
        else -> "Interactive learning space."
    }) }
    LaunchedEffect(name) {
        if (name == "Flashcards") runCatching {
            withContext(Dispatchers.IO) { Api.get("/api/plugins") }
        }.onSuccess { pluginNote = "Plugin connected · sample deck until lessons generate cards." }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(name, color = Ink, style = MaterialTheme.typography.headlineMedium)
        Text(pluginNote, color = Muted, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
        Spacer(Modifier.height(12.dp))
        when (name) {
            "Flashcards" -> FlashcardsSpace()
            "Drawing pad" -> DrawingSpace()
            "Coding questions" -> CodingSpace()
            "Session notes" -> NotesSpace()
            "Rich code blocks" -> RichCodeSpace()
            "Plugin catalog" -> CatalogSpace()
            else -> Text("Interactive learning space.", color = Muted)
        }
        Spacer(Modifier.height(20.dp))
        SecondaryButton("Start in chat", modifier = Modifier.fillMaxWidth()) {
            onStart("Start a $name session") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun FlashcardsSpace() {
    val deck = listOf(
        "(-3) · (-2) = ?" to "+6 — distributivity forces it",
        "(-4) · 5 = ?" to "-20",
        "What does a leaf need for photosynthesis?" to "Light, water, CO2",
        "3/4 + 1/4 = ?" to "1",
    )
    var i by remember { mutableStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf(0) }
    Box(Modifier.fillMaxWidth().height(264.dp).shadow(1.dp, RoundedCornerShape(20.dp))
        .clip(RoundedCornerShape(16.dp)).background(Surface).border(1.dp, Line, RoundedCornerShape(16.dp))
        .border(1.dp, Line, RoundedCornerShape(16.dp))
        .clickable { flipped = !flipped }.padding(20.dp),
        contentAlignment = Alignment.Center) {
        Text(if (flipped) deck[i].second else deck[i].first, color = Ink,
            style = MaterialTheme.typography.titleLarge,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
    Text("Card ${i + 1}/${deck.size} · tap to flip · known $known",
        color = Muted, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 10.dp))
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = { flipped = false; i = (i + 1) % deck.size },
            modifier = Modifier.weight(1f).height(50.dp),
            shape = RoundedCornerShape(14.dp)) { Text("Again", color = Ink) }
        PrimaryButton("Got it", modifier = Modifier.weight(1f)) {
            known++; flipped = false; i = (i + 1) % deck.size }
    }
}

@Composable
private fun DrawingSpace() {
    var strokes by remember { mutableStateOf<List<List<Offset>>>(emptyList()) }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    Box(Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(16.dp))
        .background(Surface).border(1.dp, Line, RoundedCornerShape(16.dp))) {
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { current = listOf(it) },
                onDrag = { change, _ -> current = current + change.position },
                onDragEnd = { if (current.size > 1) strokes = strokes + listOf(current); current = emptyList() },
            )
        }) {
            (strokes + listOf(current)).forEach { line ->
                for (j in 1 until line.size)
                    drawLine(Ink, line[j - 1], line[j], strokeWidth = 5f,
                        cap = StrokeCap.Round)
            }
        }
        if (strokes.isEmpty() && current.isEmpty())
            Text("Sketch here — diagrams, working, doodles", color = Muted,
                modifier = Modifier.align(Alignment.Center))
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = { strokes = strokes.dropLast(1) },
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.weight(1f).height(50.dp),
            shape = RoundedCornerShape(14.dp)) { Text("Undo", color = Ink) }
        OutlinedButton(onClick = { strokes = emptyList() },
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.weight(1f).height(50.dp),
            shape = RoundedCornerShape(14.dp)) { Text("Clear", color = Ink) }
    }
}

@Composable
private fun CodingSpace() {
    val problems = listOf(
        "Sum 1..n" to "Write solve(n) returning 1+2+…+n.",
        "Sign rule" to "Write mul(a,b) without using * for negatives.",
        "FizzBuzz" to "Print 1..15, Fizz/Buzz rules.",
    )
    var picked by remember { mutableStateOf(0) }
    var code by remember { mutableStateOf("fun solve(n: Int): Int {\n    // your code\n    return 0\n}") }
    var result by remember { mutableStateOf<String?>(null) }
    problems.forEachIndexed { i, (t, d) ->
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (i == picked) Surface2 else Surface)
            .clickable { picked = i; result = null }
            .padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(t, color = Ink, style = MaterialTheme.typography.titleMedium)
            Text(d, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(code, { code = it }, modifier = Modifier.fillMaxWidth()
        .heightIn(min = 160.dp), textStyle = TextStyle(
        fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Ink),
        shape = RoundedCornerShape(16.dp))
    Spacer(Modifier.height(10.dp))
    Button(onClick = {
        result = if (code.contains("n * (n + 1) / 2") || code.contains("sum"))
            "✓ Check passed (sample runner — real checking lands with plugin data)."
        else "Not yet: expected solve(10)=55. Hint: n·(n+1)/2."
    }, modifier = Modifier.fillMaxWidth().height(50.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg),
        shape = RoundedCornerShape(14.dp)) { Text("Run check") }
    result?.let { Text(it, color = Accent,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 10.dp)) }
}

@Composable
private fun RichCodeSpace() {
    val clipboard = LocalClipboardManager.current
    val samples = listOf(
        "kotlin" to "fun solve(n: Int): Int =\n    n * (n + 1) / 2",
        "python" to "def sign_rule(a, b):\n    return abs(a * b) if (a < 0) == (b < 0) else -abs(a * b)",
    )
    Text("Sample blocks — lesson code lands here with syntax highlighting.",
        color = Muted, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(10.dp))
    samples.forEach { (lang, code) ->
        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp)).background(Surface)
            .padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(lang, color = Accent, fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { clipboard.setText(ClipText(code)) }) {
                    Text("Copy") }
            }
            CodeBlock(code)
        }
    }
}

@Composable
private fun CatalogSpace() {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var note by remember { mutableStateOf("Loading catalog…") }
    suspend fun load() {
        runCatching {
            withContext(Dispatchers.IO) {
                val root = Api.get("/api/plugin-catalog")
                val arr = root.optJSONArray("plugins") ?: root.optJSONArray("items")
                    ?: root.optJSONArray("listings")
                (0 until (arr?.length() ?: 0)).map { arr!!.getJSONObject(it) }
            }
        }.onSuccess {
            items = it
            note = if (it.isEmpty()) "No community plugins listed yet."
                else "${it.size} plugins available."
        }.onFailure { e ->
            note = when {
                e.message?.contains("409") == true ->
                    "Community plugins are off. Turn them on in the desktop app, then retry."
                e.message?.contains("503") == true ->
                    "The catalog feed is unreachable right now. Your installed plugins still work."
                else -> "Couldn't load the catalog. Check the server, then retry."
            }
        }
    }
    LaunchedEffect(Unit) { load() }
    if (items.isEmpty()) {
        EmptyState("Plugin catalog", note, action = "Retry") {
            scope.launch { load() }
        }
    } else {
        Text(note, color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
    }
    items.forEach { o ->
        val id = o.optString("id")
        val name = o.optString("name", id)
        val desc = o.optString("description", o.optString("summary"))
        val sha = o.optString("sha256",
            o.optJSONObject("release")?.optString("sha256") ?: "")
        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .clip(RoundedCornerShape(16.dp)).background(Surface)
            .padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(name, color = Ink, style = MaterialTheme.typography.titleMedium)
            if (desc.isNotBlank()) Text(desc, color = Muted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp))
            if (id.isNotBlank() && sha.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                PrimaryButton("Install") {
                    scope.launch {
                        val code = withContext(Dispatchers.IO) {
                            runCatching { Api.send("/api/plugin-catalog/$id", "POST",
                                JSONObject().put("sha256", sha)
                                    .put("action", "Install")).first }
                                .getOrDefault(0)
                        }
                        note = if (code == 200) "Installed $name."
                            else "Couldn't install $name (HTTP $code)."
                        load()
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesSpace() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var note by remember {
        mutableStateOf(ctx.getSharedPreferences("lh-notes", 0)
            .getString("session-note", "") ?: "")
    }
    OutlinedTextField(note, {
        note = it
        ctx.getSharedPreferences("lh-notes", 0).edit()
            .putString("session-note", it).apply()
    }, placeholder = { Text("Notes from your lessons…", color = Muted) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp),
        shape = RoundedCornerShape(16.dp))
    Text("Saved on this device.", color = Muted,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 8.dp))
}

// ---- Knowledge Graph (Spaces): Canvas, seeded force-ish layout ----
data class GNode(val id: String, val label: String, val statement: String = "")
data class GEdge(val a: String, val b: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GraphScreen() {
    var nodes by remember { mutableStateOf<List<GNode>>(emptyList()) }
    var edges by remember { mutableStateOf<List<GEdge>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<GNode?>(null) }
    var scale by remember { mutableStateOf(1f) }
    var seedSample by remember { mutableStateOf(false) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) {
                val root = Api.get("/api/graph")
                val na = root.optJSONArray("nodes")
                val ns = (0 until (na?.length() ?: 0)).map { i ->
                    val o = na!!.getJSONObject(i)
                    GNode(o.optString("id", "$i"),
                        o.optString("name", o.optString("label", "node")),
                        o.optString("statement"))
                }
                val ea = root.optJSONArray("edges")
                val es = (0 until (ea?.length() ?: 0)).map { i ->
                    val o = ea!!.getJSONObject(i)
                    GEdge(o.optString("from", o.optString("source")),
                          o.optString("to", o.optString("target")))
                }
                ns to es
            }
        }.onSuccess { (ns, es) ->
            if (ns.isNotEmpty()) { nodes = ns.take(120); edges = es }
        }
        if (nodes.isEmpty()) { // offline/mock seed
            seedSample = true
            nodes = listOf("Numbers", "Negatives", "Distributivity", "Fractions",
                "Photosynthesis", "Energy", "Internet", "Packets", "Algebra")
                .map { GNode(it, it) }
            edges = listOf(GEdge("Numbers", "Negatives"),
                GEdge("Negatives", "Distributivity"), GEdge("Numbers", "Fractions"),
                GEdge("Fractions", "Algebra"), GEdge("Distributivity", "Algebra"),
                GEdge("Photosynthesis", "Energy"), GEdge("Internet", "Packets"),
                GEdge("Energy", "Numbers"))
        }
    }
    // Force layout replicating OG d3-force semantics (src/core/layout.ts
    // createGraphSimulation): link springs (degree-scaled), many-body
    // repulsion, center gravity; bounded tick loop, deterministic seed.
    val pos = remember(nodes, edges) {
        val deg = mutableMapOf<String, Int>()
        edges.forEach { deg[it.a] = (deg[it.a] ?: 0) + 1; deg[it.b] = (deg[it.b] ?: 0) + 1 }
        val px = FloatArray(nodes.size); val py = FloatArray(nodes.size)
        val vx = FloatArray(nodes.size); val vy = FloatArray(nodes.size)
        nodes.forEachIndexed { i, _ ->
            val ang = i * 2.39996; val r = 90f + 70f * kotlin.math.sqrt(i.toFloat())
            px[i] = (r * kotlin.math.cos(ang)).toFloat()
            py[i] = (r * kotlin.math.sin(ang)).toFloat()
        }
        val idx = nodes.mapIndexed { i, n -> n.id to i }.toMap()
        repeat(140) { tick ->
            val alpha = 1f - tick / 140f
            for (i in nodes.indices) for (j in nodes.indices) if (i != j) {
                var dx = px[i] - px[j]; var dy = py[i] - py[j]
                var d2 = dx * dx + dy * dy; if (d2 < 100f) { d2 = 100f }
                val f = 9000f / d2 * alpha
                val d = kotlin.math.sqrt(d2); vx[i] += dx / d * f; vy[i] += dy / d * f
            }
            edges.forEach { e ->
                val i = idx[e.a] ?: return@forEach; val j = idx[e.b] ?: return@forEach
                val rest = if (e.a.startsWith("arg_") || e.b.startsWith("arg_")) 85f else 175f
                var dx = px[j] - px[i]; var dy = py[j] - py[i]
                val d = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                val k = (d - rest) / d * 0.08f * alpha /
                    kotlin.math.min(deg[e.a] ?: 1, deg[e.b] ?: 1).coerceAtLeast(1)
                vx[i] += dx * k; vy[i] += dy * k; vx[j] -= dx * k; vy[j] -= dy * k
            }
            for (i in nodes.indices) {
                vx[i] += -px[i] * 0.006f * alpha; vy[i] += -py[i] * 0.006f * alpha
                vx[i] *= 0.6f; vy[i] *= 0.6f; px[i] += vx[i]; py[i] += vy[i]
            }
        }
        nodes.mapIndexed { i, n -> n.id to Offset(px[i], py[i]) }.toMap() to deg
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Knowledge graph", color = Ink,
            style = MaterialTheme.typography.headlineMedium)
        Text("${nodes.size} concepts · ${edges.size} connections · pinch to zoom, tap a node" +
            if (seedSample) " · sample until lessons build yours" else "",
            color = Muted, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 2.dp))
        TextField(value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search concepts", color = Muted) },
            leadingIcon = { Icon(SearchOutlineIcon, null, tint = Muted, modifier = Modifier.size(22.dp)) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Surface, unfocusedContainerColor = Surface,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                errorIndicatorColor = Color.Transparent,
                focusedTextColor = Ink, unfocusedTextColor = Ink))
        val state = rememberTransformableState { zoom, pan, _ ->
            scale = (scale * zoom).coerceIn(0.3f, 4f); offset += pan
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(420.dp).clip(RoundedCornerShape(18.dp))
            .background(Surface).border(1.dp, Line, RoundedCornerShape(18.dp))) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val viewW = with(density) { maxWidth.toPx() }
            val viewH = with(density) { maxHeight.toPx() }
            val pts = pos.first.values
            val minX = pts.minOfOrNull { it.x } ?: 0f; val maxX = pts.maxOfOrNull { it.x } ?: 1f
            val minY = pts.minOfOrNull { it.y } ?: 0f; val maxY = pts.maxOfOrNull { it.y } ?: 1f
            val fit = if (pts.isEmpty()) 1f else kotlin.math.min(
                viewW / ((maxX - minX) + 160f), viewH / ((maxY - minY) + 160f))
                .coerceIn(0.2f, 3f)
            val eff = scale * fit
            val mid = Offset((minX + maxX) / 2f, (minY + maxY) / 2f)
            Canvas(Modifier.fillMaxSize()
                .transformable(state)
                .pointerInput(nodes, eff, offset, mid) {
                    detectTapGestures { tap ->
                        val c = Offset(size.width / 2f, size.height / 2f)
                        selected = nodes.minByOrNull { n ->
                            val p = pos.first[n.id] ?: Offset.Zero
                            val sp = c + offset + (p - mid) * eff
                            (sp - tap).getDistance()
                        }?.takeIf { n ->
                            val p = pos.first[n.id] ?: Offset.Zero
                            (c + offset + (p - mid) * eff - tap).getDistance() < 64f
                        }
                    }
                }) {
                val c = Offset(size.width / 2f, size.height / 2f)
                fun sp(id: String) = c + offset + ((pos.first[id] ?: Offset.Zero) - mid) * eff
                edges.forEach { e ->
                    val a = sp(e.a); val b = sp(e.b)
                    drawLine(Muted.copy(alpha = 0.45f), a, b,
                        strokeWidth = 2f * eff)
                    val d = b - a; val len = d.getDistance().coerceAtLeast(1f)
                    val u = d / len; val tip = b - u * 18f * eff
                    val perp = Offset(-u.y, u.x) * 6f * eff
                    drawLine(Muted.copy(alpha = 0.7f), tip, tip - u * 12f * eff + perp,
                        strokeWidth = 2f * eff)
                    drawLine(Muted.copy(alpha = 0.7f), tip, tip - u * 12f * eff - perp,
                        strokeWidth = 2f * eff)
                }
                nodes.forEach { n ->
                    val hit = query.isNotBlank() &&
                        n.label.contains(query, ignoreCase = true)
                    val r = (if (n.id.startsWith("arg_")) 5f else 8f + 2.5f * (pos.second[n.id] ?: 0)) * eff
                    val deg = pos.second[n.id] ?: 0
                    val nodeColor = when {
                        hit || selected?.id == n.id -> Warm
                        deg >= 3 -> Accent
                        deg == 2 -> SubjectColors[3]
                        else -> SubjectColors[1]
                    }
                    drawCircle(nodeColor.copy(alpha = 0.16f),
                        radius = r * 1.7f, center = sp(n.id))
                    drawCircle(Surface, radius = r, center = sp(n.id))
                    drawCircle(nodeColor, radius = r, center = sp(n.id),
                        style = Stroke(width = 2.5f * eff))
                    drawCircle(nodeColor, radius = r * 0.32f, center = sp(n.id))
                }
            }
            // Labels offset below node radius; iterative collision relax so
            // neighbouring labels never overlap (screen space, label w~est).
            val labelPos = remember(nodes, eff, offset, mid, viewW, viewH, density) {
                val xs = FloatArray(nodes.size); val ys = FloatArray(nodes.size)
                nodes.forEachIndexed { i, n ->
                    val p = pos.first[n.id] ?: Offset.Zero
                    val r = (if (n.id.startsWith("arg_")) 5f
                        else 8f + 2.5f * (pos.second[n.id] ?: 0)) * eff
                    xs[i] = offset.x + (p.x - mid.x) * eff
                    ys[i] = offset.y + (p.y - mid.y) * eff + r + 14f * eff
                }
                // Label text is sp: convert to px or widths are ~2.6x
                // underestimated and long labels overlap (v11 bug).
                val fs = (12f * eff).coerceIn(11f, 15f) * density.density
                repeat(160) {
                    for (i in nodes.indices) for (j in i + 1 until nodes.size) {
                        val wi = nodes[i].label.length * fs * 0.58f
                        val wj = nodes[j].label.length * fs * 0.58f
                        val dx = xs[j] - xs[i]; val dy = ys[j] - ys[i]
                        val needX = (wi + wj) / 2f + 8f; val needY = fs * 1.5f
                        if (kotlin.math.abs(dx) < needX && kotlin.math.abs(dy) < needY) {
                            val pushY = (needY - kotlin.math.abs(dy)) / 2f + 1f
                            val pushX = (needX - kotlin.math.abs(dx)) / 4f + 1f
                            if (dy >= 0) { ys[j] += pushY; ys[i] -= pushY }
                            else { ys[j] -= pushY; ys[i] += pushY }
                            if (dx >= 0) { xs[j] += pushX; xs[i] -= pushX }
                            else { xs[j] -= pushX; xs[i] += pushX }
                        }
                    }
                }
                // Keep labels inside the card and off node circles.
                nodes.forEachIndexed { i, n ->
                    val w = n.label.length * fs * 0.58f
                    xs[i] = xs[i].coerceIn(-viewW / 2f + w / 2f + 6f,
                        viewW / 2f - w / 2f - 6f)
                    ys[i] = ys[i].coerceIn(-viewH / 2f + fs, viewH / 2f - fs / 2f)
                }
                nodes.mapIndexed { i, n -> n.id to Offset(xs[i], ys[i]) }.toMap()
            }
            nodes.forEach { n ->
                val lp = labelPos[n.id] ?: Offset.Zero
                Text(n.label, color = Ink, fontSize = (12f * eff).coerceIn(11f, 15f).sp,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.Center)
                        .graphicsLayer {
                            translationX = lp.x; translationY = lp.y
                        })
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    selected?.let { n ->
        val conns = edges.flatMap {
            when (n.id) { it.a -> listOf(it.b); it.b -> listOf(it.a); else -> emptyList() }
        }.map { id -> nodes.firstOrNull { it.id == id }?.label ?: id }
        ModalBottomSheet(onDismissRequest = { selected = null }, containerColor = Bg,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(n.label, color = Ink, style = MaterialTheme.typography.titleLarge)
                if (n.statement.isNotBlank()) Text(n.statement, color = Ink,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp))
                if (conns.isEmpty()) Text("No connections yet", color = Muted,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp))
                else {
                    Text("Connects to", color = Muted,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                    conns.forEach { label ->
                        Box(Modifier.fillMaxWidth().padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(14.dp)).background(Surface2)
                            .clickable {
                                nodes.firstOrNull { it.label == label }
                                    ?.let { selected = it }
                            }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(label, color = Ink,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ---- UI-first mock seed (owner: UI before engine) ----
private fun mockSessions() = listOf(
    Session("m1", "Negative numbers, finally", "teach", "", false, true, "gemini-flash"),
    Session("m2", "Photosynthesis in plain words", "teach", "", false, false, "gemini-flash"),
    Session("m3", "Fractions quiz", "practice", "", true, false, null),
    Session("m4", "How the internet works", "teach", "", false, false, null),
)

private fun mockMessages() = listOf(
    Msg("user", "why is -3 times -2 positive? it feels made up"),
    Msg("assistant",
        "It is forced, not made up. Watch distributivity do the forcing:\n\n" +
        "- Inside first: **(-3) · (2 + (-2)) = (-3) · 0 = 0**\n" +
        "- Distributing: **(-6) + (-3)·(-2)** must also equal 0\n\n" +
        "So `(-3)·(-2)` has exactly one value that keeps the laws true: **+6**.",
        thinking = "Start from the distributive law the learner already trusts.",
        tools = listOf(ToolCard("figure", "{\"kind\":\"dot-grid\",\"a\":-3,\"b\":-2}"))),
    Msg("assistant", "Your turn: what must (-4)·(-5) equal, and which law forces it?"),
    Msg("user", "+20, distributivity"),
    Msg("assistant", "Exactly. You just derived the sign rule instead of memorizing it."),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(onDismiss: () -> Unit, onProviders: () -> Unit,
                          onModels: () -> Unit = {}, modelLabel: String? = null,
                          onShareLogs: () -> Unit, onExit: () -> Unit,
                          onGraph: () -> Unit = {},
                          onCatalog: () -> Unit = {},
                          onExportData: () -> Unit = {},
                          onImportData: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var thinking by remember { mutableStateOf("default") }
    var dictation by remember { mutableStateOf("device") }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showAppearance by remember { mutableStateOf(false) }
    val settingsCtx = LocalContext.current
    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) { Api.get("/api/settings") }
        }.onSuccess { root ->
            val st = root.optJSONObject("settings")
            thinking = st?.optJSONObject("chat")?.optString("thinkingLevel")
                ?.takeIf { it.isNotBlank() } ?: "default"
            dictation = st?.optJSONObject("dictation")?.optString("engine")
                ?.takeIf { it.isNotBlank() } ?: "device"
        }
    }
    fun cycleSection(section: String, key: String, values: List<String>,
                     current: String, apply: (String) -> Unit) {
        val next = values[(values.indexOf(current) + 1).mod(values.size)]
        apply(next)
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val cur = Api.get("/api/settings").optJSONObject("settings")
                        ?.optJSONObject(section) ?: JSONObject()
                    if (next == "default" || next == "device") cur.remove(key)
                    else cur.put(key, next)
                    Api.send("/api/settings/$section", "PUT", cur)
                }
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Bg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        Column(Modifier.padding(horizontal = 16.dp).fillMaxHeight(0.78f)
            .verticalScroll(rememberScrollState())) {
            Text("Settings", color = Ink, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            @Composable
            fun group(title: String, accent: Color,
                      rows: List<Triple<androidx.compose.ui.graphics.vector.ImageVector, String, () -> Unit>>) {
                // Section identity: node dot + label, rows as separated cards
                // with tinted icon containers and value pills (brand boundary
                // language shared with drawer/attach/spaces).
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 2.dp, bottom = 8.dp)) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(8.dp))
                    Text(title.uppercase(), color = accent, fontSize = 11.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 0.1.em)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f).height(1.dp).background(Line))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEachIndexed { i, (icon, label, act) ->
                        val c = SubjectColors[(i + title.length) % SubjectColors.size]
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(Surface).border(1.dp, Line, RoundedCornerShape(16.dp))
                            .clickable { act() }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp))
                                .background(c.copy(alpha = 0.13f)),
                                contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = c, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(label.substringBefore("\n"), color = Ink,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f))
                            label.substringAfter("\n", "").takeIf { it.isNotBlank() }
                                ?.let { v ->
                                    Box(Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(Surface2)
                                        .border(1.dp, Line, RoundedCornerShape(999.dp))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)) {
                                        Text(v, color = Muted, fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 130.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                            Icon(ChevronIcon, null, tint = Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            group("Models & look", Accent, listOf(
                Triple(KeyIcon, "Providers / API keys", onProviders),
                Triple(ModelIcon, "Model\n${modelLabel ?: "Not chosen yet"}", onModels),
                Triple(AppearanceIcon, "Appearance\n${ThemeState.mode.replaceFirstChar { it.uppercase() }}", {
                    showAppearance = true
                }),
            ))
            group("Lesson engine", Warm, listOf(
                Triple(IdeasTabIcon, "Thinking level\n${when (thinking) { "default" -> "Balanced (default)"; "xhigh" -> "Extra high"; else -> thinking.replaceFirstChar { it.uppercase() } }}", {
                    cycleSection("chat", "thinkingLevel",
                        listOf("default", "low", "medium", "high", "xhigh"),
                        thinking) { thinking = it }
                }),
                Triple(MicOutlineIcon, "Dictation\n${when (dictation) { "device" -> "On this device"; "local" -> "Local model"; else -> dictation.replaceFirstChar { it.uppercase() } }}", {
                    cycleSection("dictation", "engine",
                        listOf("device", "deepgram", "groq", "custom", "local"),
                        dictation) { dictation = it }
                }),
                Triple(FeedTabIcon, "Background workers", {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) {
                            runCatching {
                                val root = Api.get("/api/jobs")
                                val arr = root.optJSONArray("jobs")
                                if (arr == null || arr.length() == 0)
                                    "No background jobs running."
                                else (0 until arr.length()).joinToString("\n") { i ->
                                    val o = arr.getJSONObject(i)
                                    "· ${o.optString("kind", "job")} — " +
                                        o.optString("status", "running")
                                }
                            }.getOrElse { "Couldn't load workers — server offline." }
                        }
                        info = "Background workers" to text
                    }
                }),
                Triple(PlusOutlineIcon, "Plugin catalog", onCatalog),
            ))
            group("Your data", SubjectColors[3], listOf(
                Triple(GraphIcon, "Knowledge graph", onGraph),
                Triple(ShareOutlineIcon, "Export data\nSave a backup zip", onExportData),
                Triple(FilesIcon, "Import data\nRestore from a backup zip", onImportData),
            ))
            group("App", SubjectColors[4], listOf(
                Triple(ShareOutlineIcon, "Share logs", onShareLogs),
                Triple(ExitIcon, "Exit LearnHarness", onExit),
            ))
            group("About", SubjectColors[1], listOf(
                Triple(ShareOutlineIcon, "Check for updates", {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) {
                            runCatching {
                                val c = java.net.URL(
                                    "https://api.github.com/repos/bayy420-999/learnharness/releases?per_page=1")
                                    .openConnection(java.net.Proxy.NO_PROXY)
                                        as java.net.HttpURLConnection
                                c.setRequestProperty("Accept", "application/vnd.github+json")
                                val arr = org.json.JSONArray(
                                    c.inputStream.bufferedReader().readText())
                                val tag = arr.optJSONObject(0)?.optString("tag_name")
                                "Latest release: ${tag ?: "unknown"}. " +
                                    "You're on 0.9.3-android.14."
                            }.getOrElse { "Couldn't check — you're on 0.9.3-android.14." }
                        }
                        info = "Updates" to text
                    }
                }),
                Triple(FeedTabIcon, "About & licenses", {
                    info = "About" to "LearnHarness 0.9.3-android.14\n" +
                        "Native Android fork of amosblomqvist/learnharness (AGPL-3.0).\n" +
                        "On-device server runs with Bun. Inter font under SIL OFL 1.1 " +
                        "(license in the repo). External CLI providers (Claude Code / " +
                        "Antigravity) aren't available on Android."
                }),
            ))
            if (showAppearance) {
                AlertDialog(onDismissRequest = { showAppearance = false },
                    containerColor = Surface,
                    title = { Text("Appearance", color = Ink) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                Triple("system", "System", "Follow your device"),
                                Triple("light", "Light", "Warm paper"),
                                Triple("dark", "Dark", "Ink navy"),
                            ).forEach { (mode, label, sub) ->
                                val pal = when (mode) {
                                    "light" -> LightPal; "dark" -> DarkPal
                                    else -> ThemeState.palette }
                                Row(Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(pal.bg)
                                    .border(if (ThemeState.mode == mode) 2.dp else 1.dp,
                                        if (ThemeState.mode == mode) Accent else pal.line,
                                        RoundedCornerShape(16.dp))
                                    .clickable {
                                        ThemeState.mode = mode
                                        settingsCtx.getSharedPreferences("lh-ui", 0)
                                            .edit().putString("appearance", mode).apply()
                                        showAppearance = false
                                    }.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(34.dp).clip(CircleShape)
                                        .background(pal.surface)
                                        .border(1.dp, pal.line, CircleShape),
                                        contentAlignment = Alignment.Center) {
                                        Box(Modifier.size(12.dp).clip(CircleShape)
                                            .background(pal.accent))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(label, color = pal.ink,
                                            style = MaterialTheme.typography.titleMedium)
                                        Text(sub, color = pal.muted,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (ThemeState.mode == mode)
                                        Text("✓", color = Accent,
                                            fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(
                        onClick = { showAppearance = false }) { Text("Close") } })
            }
            info?.let { (title, body) ->
                AlertDialog(onDismissRequest = { info = null },
                    title = { Text(title) }, text = { Text(body) },
                    confirmButton = { TextButton(onClick = { info = null }) {
                        Text("Close") } })
            }
            Text("LearnHarness 0.9.3-android.14 · on-device server",
                color = Muted, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 4.dp, bottom = 24.dp))
        }
    }
}
