package com.reguerta.data

import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import com.reguerta.data.firebase.firestore.COMPANY_NAME
import com.reguerta.data.firebase.firestore.USER_ID
import com.reguerta.data.firebase.firestore.WEEK
import com.reguerta.data.firebase.firestore.orderlines.OrderLinesServiceImpl
import com.reguerta.data.firebase.firestore.orders.OrdersServiceImpl
import com.reguerta.data.firebase.model.DataError
import com.reguerta.data.firebase.model.DataResult
import com.reguerta.localdata.datastore.ReguertaDataStore
import com.reguerta.localdata.time.WeekTimeImpl
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class OrderQueriesTest {
    private val clock = WeekTimeImpl()
    private val store = mockk<ReguertaDataStore> { coEvery { getStringByKey(any()) } returns "test" }
    private val collection = mockk<CollectionReference>()
    private val query = mockk<Query>()
    private val empty = mockk<QuerySnapshot> { every { documents } returns emptyList() }
    private val orders = OrdersServiceImpl(collection, store, clock)
    private val lines = OrderLinesServiceImpl(collection, mockk(), clock, store)

    init {
        every { collection.whereEqualTo(USER_ID, "test") } returns query
        every { collection.whereEqualTo(COMPANY_NAME, "test") } returns query
        every { query.whereEqualTo(WEEK, any<Int>()) } returns query
        every { query.get() } returns Tasks.forResult(empty)
        every { query.addSnapshotListener(any<EventListener<QuerySnapshot>>()) } answers {
            firstArg<EventListener<QuerySnapshot>>().onEvent(empty, null)
            mockk(relaxed = true)
        }
    }

    @Test
    fun readingAbsentPreviousOrderNeverInsertsHeader() = runBlocking {
        clock.setTestDate(LocalDate.of(2026, 12, 29))
        val result = orders.getLastOrderByUserId() as DataResult.Error
        assertEquals(DataError.Firebase.EMPTY_LIST, result.error)
        verify { query.whereEqualTo(WEEK, 52) }
        verify(exactly = 0) { collection.add(any()) }
    }

    @Test
    fun producerLinesAndHeadersUseSamePreviousWeekAcrossNewYear() = runBlocking {
        for ((monday, previous) in listOf("2025-12-29" to 52, "2027-01-04" to 53)) {
            clock.setTestDate(LocalDate.parse(monday))
            assertEquals(1, clock.getCurrentWeek())
            assertEquals(0, lines.getOrdersByCompanyAndWeek().first().getOrThrow().size)
            orders.getOrderByUserId("test")
            verify(exactly = 2) { query.whereEqualTo(WEEK, previous) }
        }
        verify(exactly = 0) { query.whereEqualTo(WEEK, 0) }
    }
}
