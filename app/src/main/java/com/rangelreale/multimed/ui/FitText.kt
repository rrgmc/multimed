package com.rangelreale.multimed.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified

/**
 * One line of text that shrinks its font (down to [minScale] of the style's size) until it fits
 * the width, instead of wrapping: tab labels such as "Medicines" with a large system font. It is
 * drawn only once it fits, so the larger size never flashes.
 */
@Composable
fun FitText(text: String, modifier: Modifier = Modifier, minScale: Float = 0.5f) {
    val style = LocalTextStyle.current
    var scale by remember(text, style) { mutableFloatStateOf(1f) }
    var ready by remember(text, style) { mutableStateOf(false) }
    val base: TextUnit = style.fontSize
    Text(
        text = text,
        style = if (base.isSpecified) style.copy(fontSize = base * scale) else style,
        maxLines = 1,
        softWrap = false,
        // Ellipsis hides the overflow from didOverflowWidth, so clip until the smallest size.
        overflow = if (scale <= minScale) TextOverflow.Ellipsis else TextOverflow.Clip,
        modifier = modifier.drawWithContent { if (ready) drawContent() },
        onTextLayout = { layout ->
            if (layout.didOverflowWidth && base.isSpecified && scale > minScale) {
                scale = (scale * 0.9f).coerceAtLeast(minScale)
            } else {
                ready = true
            }
        },
    )
}
