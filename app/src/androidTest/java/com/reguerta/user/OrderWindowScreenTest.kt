package com.reguerta.user

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.reguerta.presentation.screen.new_order.NewOrderState
import com.reguerta.presentation.screen.new_order.NewOrderUiMode
import com.reguerta.presentation.screen.new_order.OrderContent
import com.reguerta.presentation.ui.ReguertaTheme
import org.junit.Rule
import org.junit.Test

class OrderWindowScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun emptyPreviousOrderIsReadOnly() {
        checkClosedScreen(NewOrderUiMode.EMPTY, "No hay ningún pedido registrado.")
    }

    @Test
    fun reservedDayExplainsClosure() {
        checkClosedScreen(NewOrderUiMode.RESERVED, "Hoy los productores actualizan sus productos.")
    }

    private fun checkClosedScreen(mode: NewOrderUiMode, message: String) {
        compose.setContent {
            ReguertaTheme {
                OrderContent(NewOrderState(uiState = mode, showShoppingCart = true, hasOrderLine = true)) {}
            }
        }
        compose.onNodeWithText(message, substring = true).assertIsDisplayed()
        compose.onNodeWithText("Finalizar compra").assertDoesNotExist()
    }
}
