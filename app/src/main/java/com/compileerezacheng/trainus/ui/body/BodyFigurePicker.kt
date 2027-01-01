package com.compileerezacheng.trainus.ui.body

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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

/** The sign-up version of [BodyFigurePicker], with a picture of each figure. */
@Composable
internal fun BodyFigureCards(selected: BodyFigure?, enabled: Boolean, onSelect: (BodyFigure) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BodyFigure.entries.forEach { option ->
            val chosen = selected == option
            val colors = MaterialTheme.colorScheme
            Surface(
                selected = chosen,
                onClick = { onSelect(option) },
                modifier = Modifier.weight(1f).fillMaxHeight().testTag("body-figure-option-${option.name}")
                    .semantics { role = Role.RadioButton },
                enabled = enabled,
                shape = RoundedCornerShape(16.dp),
                color = if (chosen) colors.secondaryContainer else colors.background,
                border = BorderStroke(2.dp, if (chosen) colors.primary else colors.outlineVariant),
            ) {
                Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painterResource(option.frontImage), contentDescription = null,
                        modifier = Modifier.size(100.dp, 92.dp),
                        alignment = Alignment.TopCenter,
                        contentScale = ContentScale.Crop,
                    )
                    Text(
                        stringResource(option.label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (chosen) FontWeight.SemiBold else null,
                    )
                }
            }
        }
    }
}
