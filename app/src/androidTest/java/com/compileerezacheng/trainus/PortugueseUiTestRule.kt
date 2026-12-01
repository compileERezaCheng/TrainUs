package com.compileerezacheng.trainus

import android.app.LocaleManager
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import org.junit.rules.ExternalResource

// These UI tests assert concrete Portuguese labels, dates, and decimal separators.
internal class PortugueseUiTestRule : ExternalResource() {
    private var restore: (() -> Unit)? = null

    @Suppress("DEPRECATION")
    override fun before() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val portuguese = Locale.forLanguageTag("pt-PT")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = checkNotNull(context.getSystemService(LocaleManager::class.java))
            val original = manager.applicationLocales
            manager.applicationLocales = LocaleList(portuguese)
            restore = { manager.applicationLocales = original }
        } else {
            val resources = context.resources
            val original = Configuration(resources.configuration)
            val localized = Configuration(original).apply { setLocale(portuguese) }
            resources.updateConfiguration(localized, resources.displayMetrics)
            restore = { resources.updateConfiguration(original, resources.displayMetrics) }
        }
    }

    override fun after() {
        restore?.invoke()
    }
}
