package com.compileerezacheng.trainus.ui

import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.util.Locale

internal fun formatWeight(weight: Double, locale: Locale): String =
    BigDecimal.valueOf(weight).stripTrailingZeros().toPlainString()
        .replace('.', DecimalFormatSymbols.getInstance(locale).decimalSeparator)
