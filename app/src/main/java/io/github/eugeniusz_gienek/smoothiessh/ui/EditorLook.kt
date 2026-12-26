package io.github.eugeniusz_gienek.smoothiessh.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.eugeniusz_gienek.smoothiessh.Colors
import io.github.eugeniusz_gienek.smoothiessh.Font
import io.github.eugeniusz_gienek.smoothiessh.Hue
import io.github.eugeniusz_gienek.smoothiessh.R
import io.github.eugeniusz_gienek.smoothiessh.Settings
import io.github.eugeniusz_gienek.smoothiessh.Syntax
import kotlin.math.roundToInt

/** Those of a terminal, for a text */
fun Colors.ink(text: Int = this.text, background: Int = this.background, pale: Int = palette[8], accent: Int = palette[12]) = Ink(
    text, background, pale, accent,
    Hue.entries.map {
        when (it) {
            Hue.COMMENT -> palette[8]
            Hue.STRING -> palette[2]
            Hue.NUMBER -> palette[6]
            Hue.WORD -> palette[5]
            Hue.NAME -> palette[12]
            Hue.HEAD -> palette[3]
        }
    },
)

/** The colours of the editor right now: its own, or those that go with the app */
@Composable
fun ink(settings: Settings): Ink {
    val own = settings.editorColors
    if (own != null) return remember(own) { own.ink() }
    val scheme = MaterialTheme.colorScheme
    val dark = isDark()
    val base = settings.look.retro ?: if (dark) Colors.SMOOTHIE else Colors.PAPER
    return remember(scheme, base) { base.ink(scheme.onBackground.toArgb(), scheme.background.toArgb(), scheme.onSurfaceVariant.toArgb(), scheme.primary.toArgb()) }
}

private const val SAMPLE = "# nginx\nserver {\n    listen 80;\n    root \"/srv/www\";\n}"

/** In the editor itself, to see at once how it looks */
@Composable
fun EditorLook(settings: Settings) = Column(Modifier.verticalScroll(rememberScrollState())) { EditorSettings(settings) }

/** How the editor looks */
@Composable
fun ColumnScope.EditorSettings(settings: Settings) {
    val context = LocalContext.current
    val ink = ink(settings)
    val family = remember(settings.editorFont) { FontFamily(settings.editorFont.typeface(context)) }
    val parts = remember { Syntax.of("nginx.conf", SAMPLE)!!.read(SAMPLE) }
    Text(
        buildAnnotatedString {
            var from = 0
            if (settings.editorHues) {
                for (i in parts.indices step 3) {
                    append(SAMPLE.substring(from, parts[i]))
                    withStyle(SpanStyle(Color(ink.hues[parts[i + 2]]))) { append(SAMPLE.substring(parts[i], parts[i + 1])) }
                    from = parts[i + 1]
                }
            }
            append(SAMPLE.substring(from))
        },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(Color(ink.background)).padding(16.dp),
        color = Color(ink.text), fontFamily = family, fontSize = settings.editorSize.sp, lineHeight = (settings.editorSize * 1.35f).sp, softWrap = false,
    )
    Pick(stringResource(R.string.editor_colors), listOf(null) + Colors.entries, settings.editorColors, { stringResource(it?.label ?: R.string.editor_colors_app) }) { settings.editorColors = it }
    Pick(stringResource(R.string.editor_font), Font.entries, settings.editorFont, { font -> font.title ?: stringResource(font.label) }) { settings.editorFont = it }
    val size = stringResource(R.string.editor_size)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(size, style = MaterialTheme.typography.bodyLarge)
        Text(settings.editorSize.let { if (it % 1 == 0f) it.toInt().toString() else it.toString() }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
    Slider(
        settings.editorSize, { settings.editorSize = it.roundToInt().toFloat() }, Modifier.padding(horizontal = 20.dp).semantics { contentDescription = size },
        valueRange = Settings.SMALLEST..Settings.BIGGEST, steps = (Settings.BIGGEST - Settings.SMALLEST).toInt() - 1,
    )
    OnOff(stringResource(R.string.editor_hues), stringResource(R.string.editor_hues_more), settings.editorHues) { settings.editorHues = it }
    OnOff(stringResource(R.string.editor_numbers), stringResource(R.string.editor_numbers_more), settings.editorNumbers) { settings.editorNumbers = it }
    OnOff(stringResource(R.string.editor_wrap), stringResource(R.string.editor_wrap_more), settings.editorWrap) { settings.editorWrap = it }
}
