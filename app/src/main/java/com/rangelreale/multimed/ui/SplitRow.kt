package com.rangelreale.multimed.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * [leading] (a medicine's name) beside [trailing] (its time or status), both centered vertically.
 * [trailing] takes the width it needs, but leaves [leading] room for its longest word (and at
 * least [leadingFraction] of the row), wrapping beyond that. A plain `Row` measures an unweighted
 * child first, so with large fonts a long status left the weighted name a sliver that wrapped one
 * letter per line.
 */
@Composable
fun SplitRow(
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    gap: Dp = 8.dp,
    leadingFraction: Float = 0.4f,
    trailing: @Composable () -> Unit,
) {
    Layout(contents = listOf(leading, trailing), modifier = modifier) { (leadingMeasurables, trailingMeasurables), constraints ->
        val width = constraints.maxWidth
        val gapPx = gap.roundToPx()
        val trailingMax = if (constraints.hasBoundedWidth) {
            // The name's longest word, but never more than the row minus a minimum for the status.
            val leadingMin = (leadingMeasurables.maxOfOrNull { it.minIntrinsicWidth(Constraints.Infinity) } ?: 0)
                .coerceIn((width * leadingFraction).toInt(), (width * (1 - leadingFraction)).toInt())
            (width - leadingMin - gapPx).coerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
        val trailingPlaceables = trailingMeasurables.map { it.measure(Constraints(maxWidth = trailingMax)) }
        val trailingWidth = trailingPlaceables.maxOfOrNull { it.width } ?: 0
        val leadingMax = if (constraints.hasBoundedWidth) (width - trailingWidth - gapPx).coerceAtLeast(0) else Constraints.Infinity
        val leadingPlaceables = leadingMeasurables.map { it.measure(Constraints(maxWidth = leadingMax)) }
        val leadingWidth = leadingPlaceables.maxOfOrNull { it.width } ?: 0
        val height = max(leadingPlaceables.maxOfOrNull { it.height } ?: 0, trailingPlaceables.maxOfOrNull { it.height } ?: 0)
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        val rowWidth = if (constraints.hasBoundedWidth) width else leadingWidth + gapPx + trailingWidth
        layout(rowWidth, height) {
            leadingPlaceables.forEach { it.placeRelative(0, (height - it.height) / 2) }
            trailingPlaceables.forEach { it.placeRelative(rowWidth - it.width, (height - it.height) / 2) }
        }
    }
}
