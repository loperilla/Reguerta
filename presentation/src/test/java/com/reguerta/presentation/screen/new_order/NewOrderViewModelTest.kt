package com.reguerta.presentation.screen.new_order

import com.reguerta.domain.enums.WeekDay
import com.reguerta.domain.model.CommonProduct
import com.reguerta.domain.model.NewOrderModel
import com.reguerta.domain.model.OrderLineReceived
import com.reguerta.domain.model.OrderWindow
import com.reguerta.domain.model.User
import com.reguerta.domain.time.ClockProvider
import com.reguerta.domain.usecase.auth.CheckCurrentUserLoggedUseCase
import com.reguerta.domain.usecase.config.GetDeliveryDayUseCase
import com.reguerta.domain.usecase.products.GetAvailableProductsUseCase
import com.reguerta.testutils.MainCoroutineExtension
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.LocalDate

@ExtendWith(MainCoroutineExtension::class)
class NewOrderViewModelTest {
    private val model = mockk<NewOrderModel>()
    private val catalog = mockk<GetAvailableProductsUseCase>()
    private val clock = mockk<ClockProvider>()
    private val delivery = mockk<GetDeliveryDayUseCase>()
    private val user = mockk<CheckCurrentUserLoggedUseCase>()

    private fun open(date: String, hasLines: Boolean): NewOrderViewModel {
        val today = LocalDate.parse(date)
        every { clock.today() } returns today
        coEvery { delivery() } returns WeekDay.WED
        coEvery { user() } returns Result.success(mockk<User>(relaxed = true))
        coEvery { model.loadOrder(OrderWindow(today, WeekDay.WED)) } returns Result.success(hasLines)
        return NewOrderViewModel(
            model, catalog, clock, mockk(relaxed = true), mockk(relaxed = true),
            mockk(), mockk(), mockk(), user, mockk(), delivery
        )
    }

    private suspend fun NewOrderViewModel.ready() = withTimeout(5_000) {
        state.first { it.uiState != NewOrderUiMode.LOADING }
    }

    @Test
    fun emptyPreviousOrderDoesNotLoadCatalog() = runBlocking {
        val state = open("2026-12-29", false).ready()
        assertEquals(NewOrderUiMode.EMPTY, state.uiState)
        coVerify(exactly = 0) { catalog(any()) }
    }

    @Test
    fun deliveryDayShowsOnlyPreviousLines() = runBlocking {
        val line = OrderLineReceived("Socio", "", CommonProduct(id = "cesta"), 1, 1.0, "Huerta")
        coEvery { model.observeOrderLines() } returns flowOf(listOf(line))
        val state = open("2026-12-30", true).ready()
        assertEquals(NewOrderUiMode.SHOW_PREVIOUS_ORDER, state.uiState)
        assertEquals(listOf(line), state.orderLinesByCompanyName["Huerta"])
        coVerify(exactly = 0) { catalog(any()) }
    }

    @Test
    fun reservedDayBlocksDirectNavigation() = runBlocking {
        val state = open("2026-12-31", false).ready()
        assertEquals(NewOrderUiMode.RESERVED, state.uiState)
        coVerify(exactly = 0) { model.loadOrder(any()) }
        coVerify(exactly = 0) { catalog(any()) }
    }

    @Test
    fun fridayLoadsProducts() = runBlocking {
        every { model.canEdit() } returns true
        coEvery { model.getOrderLinesList() } returns emptyList()
        coEvery { catalog(true) } returns flowOf(listOf(CommonProduct(id = "cesta")))
        val state = open("2027-01-01", false).ready()
        assertEquals(NewOrderUiMode.SELECT_PRODUCTS, state.uiState)
        assertEquals("cesta", state.productsGroupedByCompany.values.flatten().single().id)
    }

    @Test
    fun sundayCartIsDiscardedOnMondayResume() = runBlocking {
        every { model.canEdit() } returns true
        coEvery { model.getOrderLinesList() } returns emptyList()
        coEvery { catalog(true) } returns flowOf(listOf(CommonProduct(id = "cesta")))
        val vm = open("2027-01-03", false)
        assertEquals(NewOrderUiMode.SELECT_PRODUCTS, vm.ready().uiState)
        val monday = LocalDate.of(2027, 1, 4)
        every { clock.today() } returns monday
        coEvery { model.loadOrder(OrderWindow(monday, WeekDay.WED)) } returns Result.success(false)
        vm.refreshDate()
        val state = vm.ready()
        assertEquals(NewOrderUiMode.EMPTY, state.uiState)
        assertEquals(emptyMap<String, List<CommonProduct>>(), state.productsGroupedByCompany)
        coVerify(exactly = 1) { catalog(any()) }
    }
}
