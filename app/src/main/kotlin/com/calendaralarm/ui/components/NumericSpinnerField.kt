package com.calendaralarm.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType.Companion.Number
import androidx.compose.ui.text.style.TextAlign.Companion.Center
import com.calendaralarm.ui.theme.AppIcons.Remove
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/**
 * Numeric text field with decrement/increment spinner controls supporting both single-tap
 * and press-and-hold repeat stepping within [[minValue], [maxValue]].
 */
@Composable
fun NumericSpinnerField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    minValue: Int,
    maxValue: Int,
    modifier: Modifier = Modifier,
    step: Int = 1,
) {
    val parsed = value.toIntOrNull()
    val canDecrement = parsed != null && parsed > minValue
    val canIncrement = parsed == null || parsed < maxValue

    OutlinedTextField(
        value = value,
        onValueChange = { input -> onValueChange(input.filter { it.isDigit() }) },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = Number),
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(textAlign = Center),
        leadingIcon = {
            SpinnerButton(
                icon = Remove,
                contentDescription = "Decrease $label",
                enabled = canDecrement,
                onStep = {
                    val next = stepNumericInput(value, -step, minValue, maxValue)
                    onValueChange(next.toString())
                },
            )
        },
        trailingIcon = {
            SpinnerButton(
                icon = Rounded.Add,
                contentDescription = "Increase $label",
                enabled = canIncrement,
                onStep = {
                    val next = stepNumericInput(value, step, minValue, maxValue)
                    onValueChange(next.toString())
                },
            )
        },
        modifier = modifier,
    )
}

@Composable
private fun SpinnerButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onStep: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val latestOnStep by rememberUpdatedState(onStep)
    val latestEnabled by rememberUpdatedState(enabled)
    var didRepeat by remember { mutableStateOf(false) }

    LaunchedEffect(isPressed) {
        if (isPressed) {
            didRepeat = false
            delay(REPEAT_INITIAL_DELAY)
            while (latestEnabled) {
                didRepeat = true
                latestOnStep()
                delay(REPEAT_INTERVAL)
            }
        }
    }

    IconButton(
        onClick = {
            if (!didRepeat) {
                latestOnStep()
            }
            didRepeat = false
        },
        enabled = enabled,
        interactionSource = interactionSource,
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription)
    }
}

internal fun stepNumericInput(
    currentText: String,
    delta: Int,
    minValue: Int,
    maxValue: Int,
): Int {
    val base = currentText.toIntOrNull()
    val next = if (base == null) {
        if (delta > 0) minValue + delta else minValue
    } else {
        base.coerceIn(minValue, maxValue) + delta
    }
    return next.coerceIn(minValue, maxValue)
}

private val REPEAT_INITIAL_DELAY = 400.milliseconds
private val REPEAT_INTERVAL = 75.milliseconds
