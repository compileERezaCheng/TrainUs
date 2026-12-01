package com.compileerezacheng.trainus

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.compileerezacheng.trainus.domain.GroupMessage
import com.compileerezacheng.trainus.ui.groups.GroupChatDayHeader
import com.compileerezacheng.trainus.ui.groups.MessageRow
import com.compileerezacheng.trainus.ui.groups.groupMessagesByLocalDate
import com.compileerezacheng.trainus.ui.theme.TrainUsTheme
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GroupChatDayTest {
    @get:Rule(order = 0) internal val locale = PortugueseUiTestRule()
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun messagesRemainUnderTheirGroupLocalDateAcrossMidnight() {
        val zone = ZoneId.of("Europe/Lisbon")
        val yesterday = LocalDate.of(2026, 11, 29)
        val today = yesterday.plusDays(1)
        val previousMessage = message("before-midnight", ZonedDateTime.of(2026, 11, 29, 23, 59, 0, 0, zone).toInstant().toEpochMilli())
        val currentMessage = message("after-midnight", ZonedDateTime.of(2026, 11, 30, 0, 1, 0, 0, zone).toInstant().toEpochMilli())

        val grouped = groupMessagesByLocalDate(listOf(currentMessage, previousMessage), zone)
        assertEquals(listOf(today, yesterday), grouped.keys.toList())
        assertEquals(listOf("before-midnight"), grouped.getValue(yesterday).map { it.id })
        assertEquals(listOf("after-midnight"), grouped.getValue(today).map { it.id })

        val olderHeader = yesterday.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("pt-PT")))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TrainUsTheme(dynamicColor = false) {
                        Column {
                            GroupChatDayHeader(yesterday, today)
                            GroupChatDayHeader(today, today)
                        }
                    }
                }
            }
            compose.onNodeWithText(olderHeader).assertIsDisplayed()
            compose.onNodeWithText("Hoje").assertIsDisplayed()
        }
    }

    private fun message(id: String, time: Long) = GroupMessage(id, "uid", "Nick", id, time)

    @Test
    fun ownMessagesAreOnTheRightAndOtherMessagesShowTheirNickOnTheLeft() {
        val zone = ZoneId.of("Europe/Lisbon")
        val mine = GroupMessage("mine", "uid", "Ana", "Olá", 0L)
        val theirs = GroupMessage("theirs", "friend", "Rui", "Oi", 0L)
        val long = GroupMessage("long", "uid", "Ana", "Uma mensagem comprida ".repeat(9), 0L)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TrainUsTheme(dynamicColor = false) {
                        Column {
                            MessageRow(mine, "uid", zone) { Box(Modifier.size(24.dp)) }
                            MessageRow(theirs, "uid", zone) { Box(Modifier.size(24.dp)) }
                            MessageRow(long, "uid", zone) { Box(Modifier.size(24.dp)) }
                        }
                    }
                }
            }
            val ownRow = compose.onNodeWithTag("message-row-mine").fetchSemanticsNode().boundsInRoot
            val otherRow = compose.onNodeWithTag("message-row-theirs").fetchSemanticsNode().boundsInRoot
            val ownBubble = compose.onNodeWithTag("message-bubble-mine").fetchSemanticsNode().boundsInRoot
            val otherBubble = compose.onNodeWithTag("message-bubble-theirs").fetchSemanticsNode().boundsInRoot
            assertEquals(ownRow.right, ownBubble.right, 1f)
            val avatar = compose.onNodeWithTag("message-avatar-theirs").fetchSemanticsNode().boundsInRoot
            assertEquals(otherRow.left, avatar.left, 1f)
            assertTrue(avatar.right < otherBubble.left)
            compose.onNodeWithTag("message-avatar-mine").assertDoesNotExist()
            assertTrue(ownBubble.width < ownRow.width * .8f)
            assertTrue(otherBubble.width < otherRow.width * .8f)
            val shortText = compose.onNodeWithTag("message-text-mine").fetchSemanticsNode().boundsInRoot
            val shortTime = compose.onNodeWithTag("message-time-mine").fetchSemanticsNode().boundsInRoot
            assertTrue(shortText.right < shortTime.left && shortTime.top < shortText.bottom)
            val longRow = compose.onNodeWithTag("message-row-long").fetchSemanticsNode().boundsInRoot
            val longBubble = compose.onNodeWithTag("message-bubble-long").fetchSemanticsNode().boundsInRoot
            val longText = compose.onNodeWithTag("message-text-long").fetchSemanticsNode().boundsInRoot
            val longTime = compose.onNodeWithTag("message-time-long").fetchSemanticsNode().boundsInRoot
            assertTrue(longBubble.width <= longRow.width * .8f + 1f)
            assertTrue(longTime.top >= longText.bottom && longTime.right >= longText.right - 1f)
            compose.onNodeWithText("Rui").assertIsDisplayed()
            compose.onNodeWithText("Ana").assertDoesNotExist()
        }
    }
}
