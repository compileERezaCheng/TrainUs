package com.compileerezacheng.trainus.ui.body

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R

internal enum class BodyFigure(val label: Int, val frontImage: Int, val backImage: Int) {
    MALE(R.string.body_male, R.drawable.anatomy_male_front, R.drawable.anatomy_male_back),
    FEMALE(R.string.body_female, R.drawable.anatomy_female_front, R.drawable.anatomy_female_back),
}

internal fun Context.bodyPreferences(uid: String) = getSharedPreferences("body-$uid", Context.MODE_PRIVATE)

internal fun Context.readBodyFigure(uid: String): BodyFigure? {
    val savedFigure = bodyPreferences(uid).getString("figure", null)
    return BodyFigure.entries.firstOrNull { it.name == savedFigure }
}

internal fun Context.isBodyFigurePending(uid: String) = bodyPreferences(uid).getBoolean("figurePending", false)

internal fun Context.markBodyFigurePublished(uid: String) =
    bodyPreferences(uid).edit().remove("figurePending").apply()

internal fun Context.saveBodyFigure(uid: String, figure: BodyFigure) {
    bodyPreferences(uid).edit().putString("figure", figure.name).putBoolean("figurePending", true).apply()
}

@Composable
internal fun BodyFigurePicker(
    label: Int,
    selected: BodyFigure?,
    enabled: Boolean = true,
    onSelect: (BodyFigure) -> Unit,
) {
    Column {
        Text(stringResource(label))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BodyFigure.entries.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    label = { Text(stringResource(option.label)) },
                    enabled = enabled,
                    modifier = Modifier.testTag("body-figure-option-${option.name}"),
                )
            }
        }
    }
}
