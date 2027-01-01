package com.compileerezacheng.trainus.ui

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.compileerezacheng.trainus.R
import java.util.Locale

private const val LANGUAGE_PREFERENCES = "app-language"
private const val LANGUAGE_TAG = "language-tag"

private enum class AppLanguage(val tag: String, val label: Int) {
    SYSTEM("", R.string.language_system),
    PORTUGUESE("pt-PT", R.string.language_portuguese),
    ENGLISH("en", R.string.language_english),
}

internal fun Context.withAppLanguage(): Context {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return this
    val tag = getSharedPreferences(LANGUAGE_PREFERENCES, Context.MODE_PRIVATE).getString(LANGUAGE_TAG, null)
    if (tag.isNullOrEmpty()) return this
    val config = Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
    return createConfigurationContext(config)
}

private fun Context.appLanguageTag(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getSystemService(LocaleManager::class.java)?.applicationLocales?.get(0)?.toLanguageTag().orEmpty()
    } else {
        getSharedPreferences(LANGUAGE_PREFERENCES, Context.MODE_PRIVATE).getString(LANGUAGE_TAG, "").orEmpty()
    }

private fun Activity.changeAppLanguage(tag: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getSystemService(LocaleManager::class.java)?.applicationLocales = LocaleList.forLanguageTags(tag)
    } else {
        getSharedPreferences(LANGUAGE_PREFERENCES, Context.MODE_PRIVATE).edit().putString(LANGUAGE_TAG, tag).apply()
        recreate()
    }
}

@Composable
internal fun currentAppLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()

@Composable
internal fun AppLanguagePicker(enabled: Boolean = true, compact: Boolean = false) {
    val activity = LocalContext.current as? Activity ?: return
    val configuration = LocalConfiguration.current
    var current by remember(activity, configuration) {
        val tag = activity.appLanguageTag().substringBefore('-')
        mutableStateOf(AppLanguage.entries.firstOrNull { it.tag.substringBefore('-') == tag } ?: AppLanguage.SYSTEM)
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (compact) {
            val language = stringResource(R.string.language_name)
            val description = stringResource(R.string.language_setting, language)
            TextButton(
                onClick = { expanded = true },
                modifier = Modifier.semantics { contentDescription = description },
                enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) { Text("$language \u25BE") }
        } else {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled) {
                Text(stringResource(R.string.language_setting, stringResource(current.label)))
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AppLanguage.entries.forEach { language ->
                DropdownMenuItem(
                    text = { Text(stringResource(language.label)) },
                    onClick = {
                        expanded = false
                        if (language != current) {
                            current = language
                            activity.changeAppLanguage(language.tag)
                        }
                    },
                )
            }
        }
    }
}
