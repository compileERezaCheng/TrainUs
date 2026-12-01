package com.compileerezacheng.trainus.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.ui.currentAppLocale
import com.compileerezacheng.trainus.ui.formatWeight

private val decimalWeight = Regex("[0-9]+([.,][0-9]*)?|[.,][0-9]+")

internal fun parseRepetitions(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it > 0 }

internal fun parseWeight(text: String): Double? = text.trim().takeIf(decimalWeight::matches)
    ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() }

@Composable
internal fun WorkoutSetInputs(
    repetitionsText: String,
    weightText: String,
    enabled: Boolean,
    showErrors: Boolean,
    onRepetitionsChange: (String) -> Unit,
    onWeightChange: (String) -> Unit,
    editIndex: Int? = null,
) {
    val repetitions = parseRepetitions(repetitionsText)
    val weight = parseWeight(weightText)
    val locale = currentAppLocale()
    val repetitionsError = showErrors && repetitions == null
    val weightError = showErrors && weight == null
    val suffix = editIndex?.let { "-$it" }.orEmpty()
    val prefix = if (editIndex == null) "" else "edit-"
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberControl(
                label = stringResource(R.string.repetitions),
                value = repetitionsText,
                testTag = "${prefix}repetitions$suffix",
                enabled = enabled,
                invalid = repetitionsError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                onValueChange = onRepetitionsChange,
                decrease = repetitions?.takeIf { it > 1 }?.let { { onRepetitionsChange((it - 1).toString()) } },
                increase = if (repetitions == Int.MAX_VALUE) null
                else ({ onRepetitionsChange(((repetitions ?: 0) + 1).toString()) }),
                modifier = Modifier.weight(1f),
            )
            NumberControl(
                label = stringResource(R.string.weight_kg),
                value = weightText,
                testTag = "${prefix}weight$suffix",
                enabled = enabled,
                invalid = weightError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                onValueChange = onWeightChange,
                decrease = weight?.takeIf { it > 0 }?.let {
                    { onWeightChange(formatWeight((it - 2.5).coerceAtLeast(0.0), locale)) }
                },
                increase = { onWeightChange(formatWeight((weight ?: 0.0) + 2.5, locale)) },
                modifier = Modifier.weight(1f),
            )
        }
        val errorStyle = MaterialTheme.typography.bodySmall
        val errorColor = MaterialTheme.colorScheme.error
        if (repetitionsError) Text(stringResource(R.string.invalid_repetitions), color = errorColor, style = errorStyle)
        if (weightError) Text(stringResource(R.string.invalid_weight), color = errorColor, style = errorStyle)
    }
}

@Composable
private fun NumberControl(
    label: String,
    value: String,
    testTag: String,
    enabled: Boolean,
    invalid: Boolean,
    keyboardOptions: KeyboardOptions,
    onValueChange: (String) -> Unit,
    decrease: (() -> Unit)?,
    increase: (() -> Unit)?,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.surfaceContainerHigh,
            border = if (invalid) BorderStroke(1.dp, colors.error) else null,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StepButton("−", stringResource(R.string.decrease_value, label), "$testTag-decrease", enabled, decrease)
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.weight(1f).testTag(testTag).semantics { contentDescription = label },
                    enabled = enabled,
                    singleLine = true,
                    keyboardOptions = keyboardOptions,
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(colors.primary),
                    decorationBox = { field ->
                        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                            if (value.isEmpty()) Text("–", color = colors.onSurfaceVariant)
                            field()
                        }
                    },
                )
                StepButton("+", stringResource(R.string.increase_value, label), "$testTag-increase", enabled, increase)
            }
        }
    }
}

@Composable
private fun StepButton(glyph: String, description: String, tag: String, enabled: Boolean, action: (() -> Unit)?) {
    IconButton(
        enabled = enabled && action != null,
        onClick = { action?.invoke() },
        modifier = Modifier.size(42.dp).testTag(tag).semantics { contentDescription = description },
    ) {
        Text(glyph, style = MaterialTheme.typography.titleLarge)
    }
}
