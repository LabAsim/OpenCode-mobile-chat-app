package com.opencodego.chat.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.opencodego.chat.data.prefs.ThemeMode
import com.opencodego.chat.ui.components.Composer
import com.opencodego.chat.ui.components.MarkdownContent
import com.opencodego.chat.ui.theme.OpenCodeChatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiSmokeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun markdownRendersRichBlocks() {
        compose.setContent {
            OpenCodeChatTheme(ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().padding(16.dp)) {
                    MarkdownContent(
                        """
                        # Heading

                        Some **bold** text and `code`.

                        - item one
                        - item two

                        ```kotlin
                        println("hi")
                        ```

                        | A | B |
                        | --- | --- |
                        | 1 | 2 |
                        """.trimIndent()
                    )
                }
            }
        }
        compose.onNodeWithText("Heading").assertIsDisplayed()
        compose.onNodeWithText("item one", substring = true).assertIsDisplayed()
        compose.onNodeWithText("println(\"hi\")").assertExists()
        compose.onNodeWithContentDescription("Copy code").assertExists()
        compose.onNodeWithText("A").assertExists()
        compose.onNodeWithText("2").assertExists()
    }

    @Test
    fun composerSendsStopsAndShowsDraftState() {
        var input by mutableStateOf("")
        var streaming by mutableStateOf(false)
        var sent = 0
        var stopped = 0
        compose.setContent {
            OpenCodeChatTheme(ThemeMode.DARK) {
                val focus = remember { FocusRequester() }
                Composer(
                    value = input,
                    attachments = emptyList(),
                    isImporting = false,
                    isStreaming = streaming,
                    focusRequester = focus,
                    onValueChange = { input = it },
                    onRemoveAttachment = {},
                    onAttachClick = {},
                    onSend = { sent++ },
                    onStop = { stopped++ }
                )
            }
        }
        compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
        compose.onNodeWithTag("composer_input").performTextInput("Hello world")
        assertEquals("Hello world", input)
        compose.onNodeWithContentDescription("Send message").assertIsEnabled().performClick()
        assertEquals(1, sent)

        streaming = true
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Send message").assertDoesNotExist()
        compose.onNodeWithContentDescription("Stop generating").assertIsDisplayed().performClick()
        assertEquals(1, stopped)
    }
}
