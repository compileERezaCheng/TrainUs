package com.compileerezacheng.trainus.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R

/** Scrolls as a whole. A Spacer with weight pushes what follows to the bottom when there is room left. */
@Composable
internal fun AuthPage(scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding() // Includes the keyboard.
            .verticalScroll(scroll)
            .wrapContentWidth()
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun AuthHeader(title: String, text: AnnotatedString? = null, small: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().padding(top = if (small) 0.dp else 16.dp, bottom = if (small) 0.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val logo = if (small) 48.dp else 80.dp
        // The art has the wide margins of an adaptive icon, so it is drawn larger than the space it takes.
        Image(
            painterResource(R.drawable.trainus_foreground), contentDescription = null,
            modifier = Modifier.size(logo).requiredSize(logo * 1.56f),
        )
        Text(
            title,
            modifier = Modifier.padding(top = if (small) 0.dp else 8.dp).semantics { heading() },
            style = if (small) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (text != null) {
            Text(
                text,
                modifier = Modifier.padding(top = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Scrolls into view when it appears. [spoken] replaces a text that changes too often to be announced. */
@Composable
internal fun AuthMessage(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.error,
    spoken: String = text,
) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos {} // Waits for the message to be placed.
        requester.bringIntoView()
    }
    Text(
        text,
        modifier = modifier.fillMaxWidth().bringIntoViewRequester(requester).semantics {
            liveRegion = LiveRegionMode.Polite
            if (spoken != text) contentDescription = spoken
        },
        color = color,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
internal fun AuthButton(text: String, tag: String, enabled: Boolean, loading: Boolean, onClick: () -> Unit) {
    Button(
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag),
        onClick = onClick,
    ) {
        if (loading) {
            ButtonProgress()
            Spacer(Modifier.width(10.dp))
        }
        AuthButtonText(text)
    }
}

@Composable
internal fun AuthButtonText(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
    )
}

@Composable
internal fun ButtonProgress() {
    CircularProgressIndicator(Modifier.size(20.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
}
