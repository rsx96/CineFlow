package com.cineflow.app.ui.player

import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import com.cineflow.app.R
import com.cineflow.app.playback.subtitle.SubtitleAppearance
import com.cineflow.app.ui.theme.CineFlowAccent
import kotlin.math.roundToInt

/**
 * Dedicated appearance screen. It edits the same authoritative state used by playback, so the
 * preview and the active player cannot diverge. Existing subtitle selection and timing are untouched.
 */
@SuppressLint("UnsafeOptInUsageError")
@OptIn(UnstableApi::class)
@Composable
internal fun SubtitleCustomizationScreen(
    appearance: SubtitleAppearance,
    onAppearanceChange: (SubtitleAppearance) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.subtitle_customize_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = CineFlowAccent,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.subtitle_customize_close))
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.subtitle_customize_preview), color = CineFlowAccent)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(Color(0xFF101010)),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = @OptIn(UnstableApi::class) { context -> SubtitleView(context) },
                    update = { view -> SubtitleStyling.applyPreview(view, appearance) },
                )
            }

            Spacer(Modifier.height(16.dp))
            SliderRow(
                label = stringResource(R.string.subtitle_customize_font_size),
                valueText = "${appearance.fontSizePercent}%",
                value = appearance.fontSizePercent.toFloat(),
                range = SubtitleAppearance.FONT_MIN_PERCENT.toFloat()..SubtitleAppearance.FONT_MAX_PERCENT.toFloat(),
                steps = 14,
            ) { onAppearanceChange(appearance.withFontSize(it.roundToInt())) }

            Spacer(Modifier.height(8.dp))
            ColorRow(
                label = stringResource(R.string.subtitle_customize_text_color),
                colors = SubtitleAppearance.TEXT_COLOR_PRESETS,
                selected = appearance.textColorArgb,
            ) { onAppearanceChange(appearance.withTextColor(it)) }

            Spacer(Modifier.height(8.dp))
            ColorRow(
                label = stringResource(R.string.subtitle_customize_background),
                colors = SubtitleAppearance.BACKGROUND_COLOR_PRESETS,
                selected = appearance.backgroundColorArgb,
            ) { onAppearanceChange(appearance.withBackgroundColor(it)) }

            Spacer(Modifier.height(8.dp))
            SliderRow(
                label = stringResource(R.string.subtitle_customize_background_opacity),
                valueText = "${appearance.backgroundOpacityPercent}%",
                value = appearance.backgroundOpacityPercent.toFloat(),
                range = SubtitleAppearance.OPACITY_MIN_PERCENT.toFloat()..SubtitleAppearance.OPACITY_MAX_PERCENT.toFloat(),
                steps = 9,
            ) { onAppearanceChange(appearance.withBackgroundOpacity(it.roundToInt())) }

            Spacer(Modifier.height(8.dp))
            SliderRow(
                label = stringResource(R.string.subtitle_customize_position),
                valueText = "${appearance.verticalPositionPercent}%",
                value = appearance.verticalPositionPercent.toFloat(),
                range = SubtitleAppearance.POSITION_MIN_PERCENT.toFloat()..SubtitleAppearance.POSITION_MAX_PERCENT.toFloat(),
                steps = 9,
            ) { onAppearanceChange(appearance.withVerticalPosition(it.roundToInt())) }

            Spacer(Modifier.height(20.dp))
            TextButton(
                onClick = { onAppearanceChange(SubtitleAppearance.DEFAULT) },
                colors = ButtonDefaults.textButtonColors(contentColor = CineFlowAccent),
            ) {
                Text(stringResource(R.string.subtitle_customize_reset))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValue: (Float) -> Unit,
) {
    Text(text = label, style = MaterialTheme.typography.bodyLarge)
    Text(text = valueText, style = MaterialTheme.typography.labelMedium, color = CineFlowAccent)
    Slider(
        value = value,
        valueRange = range,
        steps = steps,
        onValueChange = onValue,
    )
}

@Composable
private fun ColorRow(
    label: String,
    colors: List<Long>,
    selected: Long,
    onSelect: (Long) -> Unit,
) {
    Text(text = label, style = MaterialTheme.typography.bodyLarge)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        colors.forEach { color ->
            val chosen = color == selected
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(Color(color.toInt()))
                    .border(
                        width = if (chosen) 3.dp else 1.dp,
                        color = if (chosen) CineFlowAccent else Color(0xFF757575),
                    )
                    .clickable { onSelect(color) },
                contentAlignment = Alignment.Center,
            ) {
                if (chosen) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = if (isLightColor(color)) Color.Black else Color.White,
                    )
                }
            }
        }
    }
}

private fun isLightColor(argb: Long): Boolean {
    val value = argb.toInt()
    val r = (value shr 16) and 0xFF
    val g = (value shr 8) and 0xFF
    val b = value and 0xFF
    return (r + g + b) / 3 >= 0x80
}
