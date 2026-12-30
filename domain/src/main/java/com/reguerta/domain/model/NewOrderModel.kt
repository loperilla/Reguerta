package com.reguerta.domain.model

import com.reguerta.data.firebase.firestore.orderlines.OrderLinesService
import com.reguerta.data.firebase.firestore.orders.OrderModel
import com.reguerta.data.firebase.firestore.orders.OrdersService
import com.reguerta.data.firebase.firestore.products.ProductsService
import com.reguerta.data.firebase.model.DataError
import com.reguerta.data.firebase.model.DataResult
import com.reguerta.domain.model.mapper.toDomain
import com.reguerta.domain.model.mapper.toDto
import com.reguerta.domain.model.mapper.toOrderLineDto
import com.reguerta.domain.model.mapper.toReceived
import com.reguerta.domain.time.ClockProvider
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/*****
 * Project: Reguerta
 * From: com.reguerta.domain.model.new_order
 * Created By Manuel Lopera on 3/4/24 at 19:53
 * All rights reserved 2024
 */

class NewOrderModel @Inject constructor(
    private val productService: ProductsService,
    private val orderService: OrdersService,
    private val orderLinesService: OrderLinesService,
    private val clock: ClockProvider
) {
    private data class LoadedOrder(val header: OrderModel, val window: OrderWindow)

    @Volatile
    private var loaded: LoadedOrder? = null

    suspend fun loadOrder(period: OrderWindow): Result<Boolean> {
        loaded = null
        if (period.date != clock.today()) return Result.failure(IllegalStateException("El día ha cambiado"))
        val result = when (period.phase) {
            OrderPhase.RESERVED -> return Result.success(false)
            OrderPhase.PREVIOUS -> orderService.getLastOrderByUserId()
            OrderPhase.OPEN -> orderService.getOrCreateCurrentOrder(period.week)
        }
        return when (result) {
            is DataResult.Success -> {
                val hasLines = orderLinesService.checkIfExistOrderInFirebase(result.data.id)
                currentCoroutineContext().ensureActive()
                if (hasLines.isSuccess) loaded = LoadedOrder(result.data, period)
                hasLines
            }
            is DataResult.Error -> {
                if (period.phase == OrderPhase.PREVIOUS && result.error == DataError.Firebase.EMPTY_LIST) {
                    Result.success(false)
                } else {
                    Result.failure(IllegalStateException("No se pudo consultar el pedido"))
                }
            }
        }
    }

    // Una cabecera anterior nunca se convierte en un carrito, aunque esté vacía.
    private fun editableOrder(): OrderModel? {
        val (header, period) = loaded ?: return null
        if (period.phase != OrderPhase.OPEN || period.date != clock.today()) return null
        return header.takeIf { it.week == period.week }
    }

    fun canEdit(): Boolean = editableOrder() != null

    suspend fun getOrderLines(): Flow<List<OrderLineProduct>> {
        val currentOrder = loaded?.header ?: return flowOf(emptyList())
        return orderLinesService.getOrderLines(currentOrder.id).map {
            it.map { orderLineDTO -> orderLineDTO.toOrderLine() }
        }
    }

    suspend fun deleteOrderLineLocal(productId: String) =
        editableOrder()?.let { currentOrder ->
            orderLinesService.deleteOrderLine(currentOrder.id, productId)
        }

    suspend fun updateProductStock(productId: String, newQuantity: Int) =
        editableOrder()?.let { currentOrder ->
            orderLinesService.updateQuantity(currentOrder.id, productId, newQuantity)
        }

    suspend fun addLocalOrderLine(productId: String, productCompany: String) {
        editableOrder()?.let { currentOrder ->
            orderLinesService.addOrderLineInDatabase(currentOrder.id, productId, productCompany)
        }
    }

    suspend fun pushOrderLinesToFirebase(listToPush: List<ProductWithOrderLine>): Result<Unit> {
        val currentOrder = editableOrder() ?: return Result.failure(
            IllegalStateException("No hay pedido activo para subir líneas")
        )
        val matchesOrder = listToPush.all {
            it.getOrderId() == currentOrder.id && it.getWeek() == currentOrder.week
        }
        if (listToPush.isEmpty() || !matchesOrder) {
            return Result.failure(IllegalStateException("El carrito no corresponde al pedido actual"))
        }
        return orderLinesService.addOrderLineInFirebase(listToPush.map { it.toOrderLineDto() })
    }

    suspend fun observeOrderLines(): Flow<List<OrderLineReceived>> {
        val currentOrder = loaded?.header ?: return flowOf(emptyList())
        return orderLinesService.getOrdersByOrderId(currentOrder.id).map { result ->
            result.getOrThrow().map { line ->
                val product = productService.getProductById(line.productId.orEmpty()).getOrThrow().toDomain()
                line.toReceived(product, currentOrder.toDto())
            }
        }
    }

    suspend fun deleteOrder(): Result<Unit> {
        val currentOrder = editableOrder() ?: return Result.failure(
            IllegalStateException("No hay pedido activo para borrar")
        )

        return orderLinesService.deleteFirebaseOrderLine(currentOrder.id).fold(
            onSuccess = {
                when (orderService.deleteOrder(currentOrder.id)) {
                    is DataResult.Success -> {
                        if (loaded?.header === currentOrder) loaded = null
                        Result.success(Unit)
                    }
                    is DataResult.Error -> Result.failure(
                        IllegalStateException("No se pudo borrar el pedido en Firebase")
                    )
                }
            },
            onFailure = { Result.failure(it) }
        )
    }

    suspend fun getOrderLinesList(): List<OrderLineProduct> = getOrderLines().first()
}
