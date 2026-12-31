package com.compileerezacheng.trainus.ui.workout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
                label = stringResource(R.string.weight_kg),
                value = weightText,
                testTag = "${prefix}weight$suffix",
                enabled = enabled,
                invalid = weightError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                onValueChange = onWeightChange,
                decrease = weight?.takeIf { it > 0 }?.let {
                    { onWeightChange(formatWeight((it - 2.5).coerceAtLeast(0.0), locale)) }
                },
                increase = { onWeightChange(formatWeight((weight ?: 0.0) + 2.5, locale)) },
                modifier = Modifier.weight(1f),
            )
            NumberControl(
                label = stringResource(R.string.repetitions),
                value = repetitionsText,
                testTag = "${prefix}repetitions$suffix",
                enabled = enabled,
                invalid = repetitionsError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                onValueChange = onRepetitionsChange,
                decrease = repetitions?.takeIf { it > 1 }?.let { { onRepetitionsChange((it - 1).toString()) } },
                increase = if (repetitions == Int.MAX_VALUE) null
                else ({ onRepetitionsChange(((repetitions ?: 0) + 1).toString()) }),
                modifier = Modifier.weight(1f),
            )
        }
        val errorStyle = MaterialTheme.typography.bodySmall
        val errorColor = MaterialTheme.colorScheme.error
        if (repetitionsError) Text(stringResource(R.string.invalid_repetitions), color = errorColor, style = errorStyle)
        if (weightError) Text(stringResource(R.string.invalid_weight), color = errorColor, style = errorStyle)
    }
}

private data class PulleyOption(val ratio: Int, val art: Int, val name: Int, val effect: Int)

private val pulleyOptions = listOf(
    PulleyOption(1, R.drawable.pulley_1, R.string.pulley_direct, R.string.pulley_direct_effect),
    PulleyOption(2, R.drawable.pulley_2, R.string.pulley_single, R.string.pulley_single_effect),
    PulleyOption(4, R.drawable.pulley_4, R.string.pulley_double, R.string.pulley_double_effect),
)

/**
 * Asks how the machine is set up. A null [current] ratio means the user has not answered yet.
 * Without [onCancel] an answer is required.
 */
@Composable
internal fun PulleyQuestion(
    current: Int?,
    enabled: Boolean,
    onChoose: (Int) -> Unit,
    onCancel: (() -> Unit)?,
    note: String = "",
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.testTag("pulley-question"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.pulley_question),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.pulley_question_help) + note,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            pulleyOptions.forEach { option ->
                val selected = option.ratio == current
                Surface(
                    selected = selected,
                    onClick = { onChoose(option.ratio) },
                    enabled = enabled,
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
                    modifier = Modifier.weight(1f).fillMaxHeight().testTag("pulley-${option.ratio}"),
                ) {
                    Column(
                        Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(painterResource(option.art), contentDescription = null, Modifier.size(72.dp), tint = colors.primary)
                        Text(
                            stringResource(option.name),
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            stringResource(option.effect),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        if (current == null) PulleyButton(stringResource(R.string.pulley_unknown), "pulley-unknown", enabled) { onChoose(1) }
        if (onCancel != null) PulleyButton(stringResource(R.string.cancel), "pulley-dismiss", enabled, onCancel)
    }
}

/** Asks if a new ratio also corrects the [count] sets already logged with another one. */
@Composable
internal fun PulleyCorrection(count: Int, enabled: Boolean, onAll: () -> Unit, onNext: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.testTag("pulley-correction"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.pulley_correct_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            pluralStringResource(R.plurals.pulley_correct_help, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PulleyButton(pluralStringResource(R.plurals.pulley_correct_all, count, count), "pulley-all", enabled, onAll)
        PulleyButton(stringResource(R.string.pulley_correct_next), "pulley-next", enabled, onNext)
        PulleyButton(stringResource(R.string.cancel), "pulley-dismiss", enabled, onCancel)
    }
}

@Composable
private fun PulleyButton(text: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(enabled = enabled, onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(tag)) {
        Text(text, textAlign = TextAlign.Center)
    }
}

/** Shows what the chosen ratio does to the typed weight. Without [onChange] the ratio cannot be changed. */
@Composable
internal fun PulleySummary(ratio: Int?, weightText: String, enabled: Boolean, onChange: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            when (ratio) {
                null -> stringResource(R.string.pulley_unset)
                1 -> stringResource(R.string.pulley_full)
                else -> stringResource(R.string.pulley_divided, ratio) +
                    parseWeight(weightText)?.let { " = " + realLoad(it / ratio) }.orEmpty()
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).testTag("pulley-summary"),
        )
        if (onChange != null) {
            TextButton(enabled = enabled, onClick = onChange, modifier = Modifier.testTag("change-pulley")) {
                Text(stringResource(R.string.pulley_change))
            }
        }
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
