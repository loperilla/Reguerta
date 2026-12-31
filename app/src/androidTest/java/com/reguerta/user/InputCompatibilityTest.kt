package com.reguerta.user

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.reguerta.presentation.composables.CustomPhoneNumberInput
import com.reguerta.presentation.composables.CustomTextField
import com.reguerta.presentation.composables.ReguertaPasswordInput
import com.reguerta.presentation.ui.ReguertaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class InputCompatibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun passwordRemainsMaskedUnlessRevealedAndRejectsExcessInput() {
        val text = mutableStateOf("")
        compose.setContent {
            ReguertaTheme { ReguertaPasswordInput(text.value, { text.value = it }) }
        }
        val field = compose.onNode(hasSetTextAction())
        val toggle = compose.onNodeWithContentDescription("show or hide password")
        val key = SemanticsProperties.IsPasswordObfuscated
        field.performTextInput("abcdefghijklmnop")
        compose.runOnIdle { assertEquals("abcdefghijklmnop", text.value) }
        field.performTextInput("q")
        compose.runOnIdle { assertEquals("abcdefghijklmnop", text.value) }
        field.assert(SemanticsMatcher.expectValue(key, true))
        toggle.performClick()
        field.assert(SemanticsMatcher.expectValue(key, false))
        toggle.performClick()
        field.assert(SemanticsMatcher.expectValue(key, true))
        field.performTextClearance()
        compose.runOnIdle { assertEquals("", text.value) }
    }

    @Test
    fun phoneRejectsMoreThanNineCharacters() {
        val text = mutableStateOf("")
        compose.setContent {
            ReguertaTheme { CustomPhoneNumberInput(text.value, { text.value = it }) }
        }
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("123456789")
        field.performTextInput("0")
        compose.runOnIdle { assertEquals("123456789", text.value) }
        field.performTextReplacement("1234")
        compose.runOnIdle { assertEquals("1234", text.value) }
    }

    @Test
    fun productFieldAcceptsExternalAndTypedChangesWithoutEcho() {
        val text = mutableStateOf("2")
        val events = mutableListOf<String>()
        compose.setContent {
            ReguertaTheme {
                CustomTextField(text.value, { events.add(it); text.value = it })
            }
        }
        compose.runOnIdle { text.value = "15" }
        compose.onNode(hasSetTextAction()).performTextInput("0")
        compose.runOnIdle { assertEquals(listOf("150"), events) }
    }
}
