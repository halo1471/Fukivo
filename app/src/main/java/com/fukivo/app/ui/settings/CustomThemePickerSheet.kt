package com.fukivo.app.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fukivo.app.ui.theme.CUSTOM_THEME_PRESETS
import com.fukivo.app.ui.theme.HsvColor
import com.fukivo.app.ui.theme.contrastSafeOnColor
import com.fukivo.app.ui.theme.formatHexColor
import com.fukivo.app.ui.theme.hsvToArgb
import com.fukivo.app.ui.theme.hsvToColor
import com.fukivo.app.ui.theme.hueSaturationToOffset
import com.fukivo.app.ui.theme.offsetToHueSaturation
import com.fukivo.app.ui.theme.parseHexColor
import com.fukivo.app.ui.theme.rgbToHsv
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import com.fukivo.app.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomThemePickerSheet(
    initialColorArgb: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var hsv by remember(initialColorArgb) { mutableStateOf(rgbToHsv(initialColorArgb)) }
    var hexInput by remember(initialColorArgb) { mutableStateOf(formatHexColor(initialColorArgb)) }
    val selectedArgb = hsvToArgb(hsv)
    val selectedColor = Color(selectedArgb)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.settings_custom_theme_color),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.settings_pick_hue_and_saturation_from_the_color_wheel_and),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ColorWheel(
                hsv = hsv,
                onPick = { hue, saturation ->
                    val next = hsv.copy(hue = hue, saturation = saturation)
                    hsv = next
                    hexInput = formatHexColor(hsvToArgb(next))
                },
                modifier = Modifier
                    .size(240.dp)
                    .align(Alignment.CenterHorizontally),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_brightness),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(hsv.value * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ValueSlider(
                    hsv = hsv,
                    onValueChange = { value ->
                        val next = hsv.copy(value = value)
                        hsv = next
                        hexInput = formatHexColor(hsvToArgb(next))
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ColorPreview(label = stringResource(R.string.settings_previous), argb = initialColorArgb)
                Text(
                    text = "→",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ColorPreview(label = stringResource(R.string.settings_new), argb = selectedArgb)
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        val limited = raw.take(7)
                        hexInput = limited
                        parseHexColor(limited)?.let { argb ->
                            hsv = rgbToHsv(argb)
                        }
                    },
                    label = { Text("Hex") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Button(
                onClick = { onConfirm(selectedArgb) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = selectedColor,
                    contentColor = contrastSafeOnColor(selectedColor),
                ),
            ) {
                Text(
                    text = stringResource(R.string.settings_confirm_color),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.settings_preset_palettes),
                    style = MaterialTheme.typography.titleMedium,
                )
                CUSTOM_THEME_PRESETS.forEach { preset ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            preset.colors.forEach { argb ->
                                val hex = formatHexColor(argb)
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(argb))
                                        .clickable {
                                            val next = rgbToHsv(argb)
                                            hsv = next
                                            hexInput = hex
                                        }
                                        .semantics {
                                            contentDescription = "${preset.name} $hex"
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorWheel(
    hsv: HsvColor,
    onPick: (hue: Float, saturation: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnPick by rememberUpdatedState(onPick)
    Canvas(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                fun update(position: Offset) {
                    val radius = minOf(size.width, size.height) / 2f
                    val centerX = size.width / 2f
                    val centerY = size.height / 2f
                    val (hue, saturation) = offsetToHueSaturation(
                        dx = position.x - centerX,
                        dy = position.y - centerY,
                        radius = radius,
                    )
                    currentOnPick(hue, saturation)
                }
                update(down.position)
                drag(down.id) { change ->
                    update(change.position)
                    change.consume()
                }
            }
        },
    ) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(
                    Color.Red,
                    Color.Yellow,
                    Color.Green,
                    Color.Cyan,
                    Color.Blue,
                    Color.Magenta,
                    Color.Red,
                ),
                center = center,
            ),
            radius = radius,
            center = center,
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White, Color.Transparent),
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )

        val (dx, dy) = hueSaturationToOffset(hsv.hue, hsv.saturation, radius)
        val indicator = Offset(center.x + dx, center.y + dy)
        drawCircle(
            color = Color.Black.copy(alpha = 0.45f),
            radius = 11.dp.toPx(),
            center = indicator,
            style = Stroke(width = 4.dp.toPx()),
        )
        drawCircle(
            color = Color.White,
            radius = 10.dp.toPx(),
            center = indicator,
            style = Stroke(width = 2.5.dp.toPx()),
        )
        drawCircle(
            color = hsvToColor(hsv),
            radius = 7.dp.toPx(),
            center = indicator,
        )
    }
}

@Composable
private fun ValueSlider(
    hsv: HsvColor,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    Canvas(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val margin = 11.dp.toPx() + 2.dp.toPx()
                val usable = (size.width - margin * 2f).coerceAtLeast(1f)
                fun update(position: Offset) {
                    val value = ((position.x - margin) / usable).coerceIn(0f, 1f)
                    currentOnValueChange(value)
                }
                update(down.position)
                drag(down.id) { change ->
                    update(change.position)
                    change.consume()
                }
            }
        },
    ) {
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Black, hsvToColor(hsv.copy(value = 1f))),
            ),
            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
        )
        val thumbRadius = 11.dp.toPx()
        val margin = thumbRadius + 2.dp.toPx()
        val usable = (size.width - margin * 2f).coerceAtLeast(1f)
        val center = Offset(margin + usable * hsv.value.coerceIn(0f, 1f), size.height / 2f)
        drawCircle(
            color = Color.Black.copy(alpha = 0.45f),
            radius = thumbRadius,
            center = center,
            style = Stroke(width = 4.dp.toPx()),
        )
        drawCircle(
            color = Color.White,
            radius = thumbRadius - 1.dp.toPx(),
            center = center,
            style = Stroke(width = 2.5.dp.toPx()),
        )
        drawCircle(
            color = hsvToColor(hsv),
            radius = thumbRadius - 4.dp.toPx(),
            center = center,
        )
    }
}

@Composable
private fun ColorPreview(
    label: String,
    argb: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(argb))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(14.dp),
                ),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = formatHexColor(argb),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
