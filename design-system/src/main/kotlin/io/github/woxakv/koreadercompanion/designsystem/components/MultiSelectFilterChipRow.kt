package io.github.woxakv.koreadercompanion.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import io.github.woxakv.koreadercompanion.designsystem.theme.EinkColors

/**
 * Multi-select sibling of [FilterChipRow]: same black-invert-on-selected,
 * bottom-ruled, ripple-free visual language, but any number of chips can be
 * on at once, so the selection model is a `Set` plus a toggle callback
 * rather than a single value plus a setter.
 *
 * Unlike [FilterChipRow]'s fixed handful of options, these rows are filled
 * from user data (every book that has logged vocabulary, every installed
 * dictionary's language), so the chips wrap onto further lines instead of
 * running off the right edge.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> MultiSelectFilterChipRow(
    options: List<Pair<T, String>>,
    selected: Set<T>,
    onToggle: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier
            .drawBehind {
                val strokeWidth = 1.dp.toPx()
                drawLine(
                    color = EinkColors.Outline,
                    start = Offset(0f, size.height - strokeWidth / 2),
                    end = Offset(size.width, size.height - strokeWidth / 2),
                    strokeWidth = strokeWidth,
                )
            }
            .padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value in selected
            Box(
                modifier = Modifier
                    .border(1.dp, EinkColors.OnBackground)
                    .background(if (isSelected) EinkColors.OnBackground else EinkColors.Background)
                    .clickable { onToggle(value) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isSelected) EinkColors.Background else EinkColors.OnBackground,
                )
            }
        }
    }
}
