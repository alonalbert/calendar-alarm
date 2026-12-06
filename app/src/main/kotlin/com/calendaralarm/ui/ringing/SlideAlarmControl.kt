package com.calendaralarm.ui.ringing

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode.Reverse
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.SpaceBetween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment.Companion.Center
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType.Companion.LongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.calendaralarm.ui.theme.AppIcons.Alarm
import com.calendaralarm.ui.theme.AppIcons.AlarmOff
import com.calendaralarm.ui.theme.AppIcons.Snooze
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Google Clock-inspired horizontal pill slider:
 * Drag the pulsing alarm handle left to Snooze, or right to Dismiss.
 */
@Composable
fun SlideAlarmControl(
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thumbSizeDp = 72.dp
    val trackHeightDp = 88.dp
    val trackPaddingDp = 8.dp

    val pulseTransition = rememberInfiniteTransition(label = "alarmPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = Reverse,
        ),
        label = "pulseScale",
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = Reverse,
        ),
        label = "pulseAlpha",
    )

    val thumbSizePx = with(density) { thumbSizeDp.toPx() }
    val trackPaddingPx = with(density) { trackPaddingDp.toPx() }
    var trackWidthPx by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(trackHeightDp)
            .onSizeChanged { trackWidthPx = it.width }
            .clip(RoundedCornerShape(44.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics { contentDescription = "Slide left to snooze, slide right to dismiss" },
        contentAlignment = Center,
    ) {
        val maxOffsetPx = ((trackWidthPx - thumbSizePx - trackPaddingPx * 2f) / 2f).coerceAtLeast(1f)
        val triggerThresholdPx = maxOffsetPx * 0.68f

        var rawOffsetPx by remember { mutableFloatStateOf(0f) }
        var isDragging by remember { mutableStateOf(false) }
        var crossedThreshold by remember { mutableStateOf(false) }

        val animatedOffsetPx by animateFloatAsState(
            targetValue = if (isDragging) rawOffsetPx else 0f,
            animationSpec = tween(durationMillis = 220),
            label = "thumbReturn",
        )

        val currentOffset = if (isDragging) rawOffsetPx else animatedOffsetPx
        val dragFraction = (currentOffset / maxOffsetPx).coerceIn(-1f, 1f)

        // Left (Snooze) and Right (Dismiss) hints inside the pill track
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            horizontalArrangement = SpaceBetween,
            verticalAlignment = CenterVertically,
        ) {
            Row(
                verticalAlignment = CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.alpha((1f - dragFraction.coerceAtLeast(0f)).coerceIn(0.25f, 1f)),
            ) {
                Icon(
                    imageVector = Snooze,
                    contentDescription = "Snooze",
                    tint = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = "Snooze",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                verticalAlignment = CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.alpha((1f + dragFraction.coerceAtMost(0f)).coerceIn(0.25f, 1f)),
            ) {
                Text(
                    text = "Stop",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Icon(
                    imageVector = AlarmOff,
                    contentDescription = "Stop alarm",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // Pulsing halo behind the center alarm handle
        if (!isDragging) {
            Box(
                modifier = Modifier
                    .size(thumbSizeDp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha)),
            )
        }

        // Draggable handle
        Box(
            modifier = Modifier
                .offset { IntOffset(currentOffset.roundToInt(), 0) }
                .size(thumbSizeDp)
                .clip(CircleShape)
                .background(
                    when {
                        currentOffset <= -triggerThresholdPx -> MaterialTheme.colorScheme.secondary
                        currentOffset >= triggerThresholdPx -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.primary
                    },
                )
                .pointerInput(maxOffsetPx) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            crossedThreshold = false
                        },
                        onDragCancel = {
                            isDragging = false
                            rawOffsetPx = 0f
                            crossedThreshold = false
                        },
                        onDragEnd = {
                            val finalOffset = rawOffsetPx
                            isDragging = false
                            rawOffsetPx = 0f
                            crossedThreshold = false
                            when {
                                finalOffset <= -triggerThresholdPx -> onSnooze()
                                finalOffset >= triggerThresholdPx -> onDismiss()
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            rawOffsetPx = (rawOffsetPx + dragAmount).coerceIn(-maxOffsetPx, maxOffsetPx)
                            val nowCrossed = abs(rawOffsetPx) >= triggerThresholdPx
                            if (nowCrossed && !crossedThreshold) {
                                haptic.performHapticFeedback(LongPress)
                            }
                            crossedThreshold = nowCrossed
                        },
                    )
                },
            contentAlignment = Center,
        ) {
            Icon(
                imageVector = when {
                    currentOffset <= -triggerThresholdPx -> Snooze
                    currentOffset >= triggerThresholdPx -> AlarmOff
                    else -> Alarm
                },
                contentDescription = "Alarm handle",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}
