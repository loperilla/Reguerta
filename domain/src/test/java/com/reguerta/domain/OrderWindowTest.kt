package com.reguerta.domain

import com.reguerta.data.firebase.firestore.orderlines.OrderLinesService
import com.reguerta.data.firebase.firestore.orders.OrderModel
import com.reguerta.data.firebase.firestore.orders.OrdersService
import com.reguerta.data.firebase.model.DataError
import com.reguerta.data.firebase.model.DataResult
import com.reguerta.domain.enums.WeekDay
import com.reguerta.domain.model.CommonProduct
import com.reguerta.domain.model.NewOrderModel
import com.reguerta.domain.model.OrderLineProduct
import com.reguerta.domain.model.OrderPhase.*
import com.reguerta.domain.model.OrderWindow
import com.reguerta.domain.model.ProductWithOrderLine
import com.reguerta.domain.time.ClockProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OrderWindowTest {
    private var today = LocalDate.of(2026, 12, 29)
    private val clock = mockk<ClockProvider> { every { today() } answers { this@OrderWindowTest.today } }
    private val orders = mockk<OrdersService>()
    private val lines = mockk<OrderLinesService>()
    private val model = NewOrderModel(mockk(), orders, lines, clock)
    private val window get() = OrderWindow(today, WeekDay.WED)

    private fun basket(week: Int, id: String = "pedido") = listOf(
        ProductWithOrderLine(
            CommonProduct(id = "cesta", price = 1f),
            OrderLineProduct(id, "socio", "cesta", "huerta", 1, 1.0, week)
        )
    )

    @Test
    fun calendarUsesConfiguredDeliveryDay() {
        val monday = LocalDate.of(2026, 12, 28)
        fun phases(day: WeekDay) = (0L..6L).map { OrderWindow(monday.plusDays(it), day).phase }
        assertEquals(listOf(PREVIOUS, PREVIOUS, PREVIOUS, RESERVED, OPEN, OPEN, OPEN), phases(WeekDay.WED))
        assertEquals(listOf(PREVIOUS, PREVIOUS, RESERVED, OPEN, OPEN, OPEN, OPEN), phases(WeekDay.TUE))
        assertEquals(RESERVED, phases(WeekDay.SAT).last())
    }

    @Test
    fun previousEmptyHeaderCannotReceiveCurrentBasket() = runBlocking {
        coEvery { orders.getLastOrderByUserId() } returns DataResult.Success(OrderModel(id = "pedido", week = 52))
        coEvery { lines.checkIfExistOrderInFirebase("pedido") } returns Result.success(false)
        assertFalse(model.loadOrder(window).getOrThrow())
        model.addLocalOrderLine("cesta", "huerta")
        assertTrue(model.pushOrderLinesToFirebase(basket(53)).isFailure)
        assertTrue(model.deleteOrder().isFailure)
        coVerify(exactly = 0) { lines.addOrderLineInDatabase(any(), any(), any()) }
    }

    @Test
    fun missingPreviousOrderIsEmptyAndReservedDaySkipsQueries() = runBlocking {
        coEvery { orders.getLastOrderByUserId() } returns DataResult.Error(DataError.Firebase.EMPTY_LIST)
        assertFalse(model.loadOrder(window).getOrThrow())
        today = LocalDate.of(2026, 12, 31)
        assertFalse(model.loadOrder(window).getOrThrow())
        coVerify(exactly = 1) { orders.getLastOrderByUserId() }
        coVerify(exactly = 0) { orders.getOrCreateCurrentOrder(any()) }
    }

    @Test
    fun onlyMatchingBasketCanBeSubmittedAndMondayClosesExistingScreen() = runBlocking {
        today = LocalDate.of(2027, 1, 3)
        coEvery { orders.getOrCreateCurrentOrder(53) } returns DataResult.Success(OrderModel(id = "pedido", week = 53))
        coEvery { lines.checkIfExistOrderInFirebase("pedido") } returns Result.success(false)
        coEvery { lines.addOrderLineInFirebase(any()) } returns Result.success(Unit)
        assertFalse(model.loadOrder(window).getOrThrow())
        assertTrue(model.pushOrderLinesToFirebase(basket(52)).isFailure)
        assertTrue(model.pushOrderLinesToFirebase(basket(53, "otro")).isFailure)
        assertTrue(model.pushOrderLinesToFirebase(basket(53)).isSuccess)
        today = today.plusDays(1)
        assertFalse(model.canEdit())
        assertTrue(model.pushOrderLinesToFirebase(basket(53)).isFailure)
        assertTrue(model.deleteOrder().isFailure)
        coVerify(exactly = 1) { lines.addOrderLineInFirebase(any()) }
    }
}
