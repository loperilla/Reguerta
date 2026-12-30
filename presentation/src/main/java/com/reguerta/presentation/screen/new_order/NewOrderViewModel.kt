package com.reguerta.presentation.screen.new_order

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reguerta.domain.enums.ContainerType
import com.reguerta.domain.model.CommonProduct
import com.reguerta.domain.model.NewOrderModel
import com.reguerta.domain.model.OrderLineProduct
import com.reguerta.domain.model.OrderPhase
import com.reguerta.domain.model.OrderWindow
import com.reguerta.domain.model.ProductWithOrderLine
import com.reguerta.domain.model.interfaces.Product
import com.reguerta.domain.time.ClockProvider
import com.reguerta.domain.usecase.auth.CheckCurrentUserLoggedUseCase
import com.reguerta.domain.usecase.config.GetDeliveryDayUseCase
import com.reguerta.domain.usecase.config.UpdateTableTimestampsUseCase
import com.reguerta.domain.usecase.containers.GetAllContainersUseCase
import com.reguerta.domain.usecase.measures.GetAllMeasuresUseCase
import com.reguerta.domain.usecase.orderlines.MapOrderLinesWithProductsUseCase
import com.reguerta.domain.usecase.products.CheckCommitmentsUseCase
import com.reguerta.domain.usecase.products.GetAvailableProductsUseCase
import com.reguerta.domain.usecase.products.UpdateProductStockUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.Normalizer
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/*****
 * Project: Reguerta
 * From: com.reguerta.presentation.screen.new_order
 * Created By Manuel Lopera on 10/3/24 at 12:12
 * All rights reserved 2024
 */

@HiltViewModel
class NewOrderViewModel @Inject constructor(
    private val orderModel: NewOrderModel,
    private val getAvailableProductsUseCase: GetAvailableProductsUseCase,
    private val clock: ClockProvider,
    private val getAllMeasuresUseCase: GetAllMeasuresUseCase,
    private val getAllContainersUseCase: GetAllContainersUseCase,
    private val updateProductStockUseCase: UpdateProductStockUseCase,
    private val checkCommitmentsUseCase: CheckCommitmentsUseCase,
    private val mapOrderLinesWithProductsUseCase: MapOrderLinesWithProductsUseCase,
    private val checkCurrentUserLoggedUseCase: CheckCurrentUserLoggedUseCase,
    private val updateTableTimestampsUseCase: UpdateTableTimestampsUseCase,
    private val getDeliveryDayUseCase: GetDeliveryDayUseCase,
) : ViewModel() {
    private var _state: MutableStateFlow<NewOrderState> = MutableStateFlow(NewOrderState())
    val state: StateFlow<NewOrderState> = _state.asStateFlow()

    private var initialCommonProducts: List<CommonProduct> = emptyList()

    private var loadJob: Job? = null
    private var searchJob: Job? = null

    init {
        reload()
    }

    fun refreshDate() {
        val window = state.value.window ?: return
        if (window.date != clock.today()) reload()
    }

    private fun reload() {
        loadJob?.cancel()
        searchJob?.cancel()
        initialCommonProducts = emptyList()
        _state.value = NewOrderState()
        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                val deliveryDay = getDeliveryDayUseCase()
                val window = OrderWindow(clock.today(), deliveryDay)
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(window = window) }
                if (window.phase == OrderPhase.RESERVED) {
                    _state.update { it.copy(uiState = NewOrderUiMode.RESERVED) }
                    return@launch
                }

                val user = checkCurrentUserLoggedUseCase().getOrThrow()
                currentCoroutineContext().ensureActive()
                _state.update {
                    it.copy(
                        kgMangoes = user.tropical1.roundToInt(),
                        kgAvocados = user.tropical2.roundToInt()
                    )
                }
                val hasLines = orderModel.loadOrder(window).getOrThrow()
                currentCoroutineContext().ensureActive()
                when {
                    hasLines -> observeOrderLines(isEdit = window.phase == OrderPhase.OPEN)
                    window.phase == OrderPhase.PREVIOUS ->
                        _state.update { it.copy(uiState = NewOrderUiMode.EMPTY) }
                    orderModel.canEdit() -> {
                        loadAvailableProducts()
                        currentCoroutineContext().ensureActive()
                        if (!orderModel.canEdit()) return@launch reload()
                        _state.update { it.copy(uiState = NewOrderUiMode.SELECT_PRODUCTS) }
                    }
                    else -> _state.update { it.copy(uiState = NewOrderUiMode.ERROR) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error al consultar el pedido")
                _state.update { it.copy(uiState = NewOrderUiMode.ERROR) }
            }
        }
        loadJob = job
        // Evita duplicar la creación de cabeceras cuando una consulta tarda en responder.
        viewModelScope.launch {
            delay(15_000)
            if (loadJob === job && state.value.uiState == NewOrderUiMode.LOADING) {
                job.cancel()
                _state.update { it.copy(uiState = NewOrderUiMode.ERROR) }
            }
        }
    }

    private suspend fun loadAvailableProducts() {
        initialCommonProducts = try {
            getAvailableProductsUseCase(forceFromServer = true).first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "No se pudo actualizar el catálogo desde el servidor")
            getAvailableProductsUseCase().first()
        }
        applySearchFilter()
    }

    // Helper to normalize strings for diacritics-insensitive search
    private fun String.foldSearch(): String {
        val nfd = Normalizer.normalize(this, Normalizer.Form.NFD)
        // Remove all combining marks (accents/diacritics) and lowercase
        return nfd.replace(Regex("\\p{M}+"), "").lowercase()
    }

    // Construye la lista de productos con líneas de pedido
    private fun buildProductWithOrderList(
        orderList: List<OrderLineProduct>,
        filterQuery: String? = null
    ) {
        val productList = mutableListOf<Product>()
        for (common in initialCommonProducts) {
            val matchingOrder = orderList.find { it.productId == common.id }
            if (matchingOrder != null) {
                productList.add(ProductWithOrderLine(common, matchingOrder))
            } else {
                productList.add(common)
            }
        }
        val filteredList = if (!filterQuery.isNullOrBlank()) {
            val q = filterQuery.foldSearch()
            productList.filter { p ->
                val company = p.companyName.foldSearch()
                val text = p.toString().foldSearch()
                company.contains(q) || text.contains(q)
            }
        } else productList
        val productsWithOrderLine = filteredList.filterIsInstance<ProductWithOrderLine>()
        val groupedByCompany = filteredList.groupBy { it.companyName }.toSortedMap()
        _state.update {
            it.copy(
                productsGroupedByCompany = groupedByCompany,
                productsOrderLineList = productsWithOrderLine,
                hasOrderLine = orderList.isNotEmpty()
            )
        }
    }

    private suspend fun applySearchFilter() {
        val currentOrderLines = orderModel.getOrderLinesList()
        currentCoroutineContext().ensureActive()
        // reconstruye la lista fusionada + aplica el filtro activo (puede ser cadena vacía)
        buildProductWithOrderList(
            orderList = currentOrderLines,
            filterQuery = state.value.searchQuery
        )
    }

    // Maneja los eventos de la UI relacionados con la creación de pedidos
    fun onEvent(newEvent: NewOrderEvent) {
        val window = state.value.window
        viewModelScope.launch(Dispatchers.IO) {
            if (newEvent != NewOrderEvent.GoOut && newEvent != NewOrderEvent.HideDialog) {
                val expectedMode = when (newEvent) {
                    NewOrderEvent.DeleteOrder, NewOrderEvent.ShowAreYouSureDeleteOrder -> NewOrderUiMode.EDIT_ORDER
                    else -> NewOrderUiMode.SELECT_PRODUCTS
                }
                if (state.value.uiState != expectedMode || window != state.value.window) return@launch
                if (!orderModel.canEdit()) {
                    reload()
                    return@launch
                }
            }
            when (newEvent) {
                is NewOrderEvent.GoOut -> {
                    _state.update { it.copy(goOut = true, showSearch = false, searchQuery = "") }
                }

                is NewOrderEvent.StartOrder -> {
                    val selectedProduct = state.value.productsGroupedByCompany.values.flatten()
                        .find { it.id == newEvent.productId }
                    selectedProduct?.let {
                        orderModel.addLocalOrderLine(
                            newEvent.productId,
                            it.companyName
                        )
                        // Siempre reconstruir la lista global y grouping tras añadir línea
                        buildProductWithOrderList(orderModel.getOrderLinesList())
                    }
                }

                is NewOrderEvent.PlusQuantityProduct -> {
                    val productUpdated =
                        state.value.productsOrderLineList.singleOrNull { it.id == newEvent.productId }
                    productUpdated?.let { line ->
                        val newQuantity = line.quantity.plus(1)
                        orderModel.updateProductStock(newEvent.productId, newQuantity)
                        // Siempre reconstruir la lista global y grouping tras actualizar cantidad
                        buildProductWithOrderList(orderModel.getOrderLinesList())
                    }
                }

                is NewOrderEvent.MinusQuantityProduct -> {
                    val productUpdated =
                        state.value.productsOrderLineList.singleOrNull { it.id == newEvent.productId }
                    productUpdated?.let { line ->
                        val newQuantity = line.quantity.minus(1)
                        if (newQuantity == 0) {
                            orderModel.deleteOrderLineLocal(newEvent.productId)
                            // Siempre reconstruir la lista global y grouping tras borrar línea
                            buildProductWithOrderList(orderModel.getOrderLinesList())
                        } else {
                            orderModel.updateProductStock(newEvent.productId, newQuantity)
                            // Siempre reconstruir la lista global y grouping tras actualizar cantidad
                            buildProductWithOrderList(orderModel.getOrderLinesList())
                        }
                    }
                }

                NewOrderEvent.HideShoppingCart -> {
                    _state.update { it.copy(showShoppingCart = false) }
                }

                NewOrderEvent.ShowShoppingCart -> {
                    Timber.i("SYNC_VIEWMODEL_EVENT - Ejecutando ShowShoppingCart, productsOrderLineList.size = ${state.value.productsOrderLineList.size}")
                    _state.update { it.copy(showShoppingCart = true, showSearch = false) }
                }

                is NewOrderEvent.ShowSearch -> {
                    _state.update { it.copy(showSearch = true) }
                }

                is NewOrderEvent.HideSearch -> {
                    _state.update { it.copy(showSearch = false, searchQuery = "") }
                    searchJob?.cancel()
                    searchJob = viewModelScope.launch(Dispatchers.IO) {
                        applySearchFilter()
                    }
                }

                is NewOrderEvent.UpdateSearchQuery -> {
                    _state.update { it.copy(searchQuery = newEvent.query) }
                    searchJob?.cancel()
                    searchJob = viewModelScope.launch(Dispatchers.IO) {
                        delay(300)
                        applySearchFilter()
                    }
                }

                NewOrderEvent.PushOrder -> {
                    _state.update { it.copy(isOrdering = true) }
                    val updatedProductsOrderLineList = state.value.productsOrderLineList.map {
                        val adjustedQuantity = when (it.container) {
                            ContainerType.COMMIT_MANGOES.value -> state.value.kgMangoes
                            ContainerType.COMMIT_AVOCADOS.value -> state.value.kgAvocados
                            else -> it.orderLine.quantity
                        }
                        /*
                        val adjustedSubtotal =
                            if (it.container == ContainerType.COMMIT_MANGOES.value ||
                                it.container == ContainerType.COMMIT_AVOCADOS.value
                            ) {
                                it.price.toDouble()
                            } else {
                                it.getAmount()
                            }

                         */
                        val updatedOrderLine =
                            it.orderLine.copy(quantity = adjustedQuantity)//, subtotal = adjustedSubtotal)

                        it.copy(orderLine = updatedOrderLine)
                    }

                    val productsInOrder = updatedProductsOrderLineList.map {
                        OrderLineProduct(
                            orderId = it.getOrderId(),
                            userId = it.getUserId(),
                            productId = it.id,
                            companyName = it.companyName,
                            quantity = it.quantity,
                            subtotal = it.getAmount(),
                            week = it.getWeek()
                        )
                    }

                    val checkResult = checkCommitmentsUseCase(productsInOrder)

                    if (checkResult.isSuccess) {
                        if (!confirmWindow(window)) return@launch
                        orderModel.pushOrderLinesToFirebase(updatedProductsOrderLineList).fold(
                            onSuccess = {
                                updateTableTimestampsUseCase("orders")
                                _state.update { it.copy(showPopup = PopupType.ORDER_ADDED) }
                                _state.update { it.copy(isOrdering = false) }
                            },
                            onFailure = { throwable ->
                                _state.update {
                                    it.copy(
                                        isOrdering = false,
                                        showPopup = PopupType.MISSING_COMMIT,
                                        errorMessage = throwable.message ?: "No se pudo confirmar el pedido"
                                    )
                                }
                            }
                        )
                    } else {
                        val errorMessage = checkResult.exceptionOrNull()?.message ?: "Error desconocido"
                        _state.update {
                            it.copy(
                                showPopup = PopupType.MISSING_COMMIT,
                                errorMessage = errorMessage
                            )
                        }
                        _state.update { it.copy(isOrdering = false) }
                    }
                }

                NewOrderEvent.DeleteOrder -> {
                    _state.update { it.copy(isDeletingOrder = true) }
                    if (!confirmWindow(window)) return@launch
                    for (orderLines in state.value.ordersFromExistingOrder.values.flatten()) {
                        if (!orderModel.canEdit()) {
                            reload()
                            return@launch
                        }
                        val product = initialCommonProducts.find { it.id == orderLines.product.id }
                        product?.let {
                            updateProductStockUseCase(
                                it.id,
                                it.stock.plus(orderLines.quantity)
                            )
                        }
                    }
                    orderModel.deleteOrder().fold(
                        onSuccess = {
                            updateTableTimestampsUseCase("orders")
                            _state.update { it.copy(isDeletingOrder = false) }
                            _state.update { it.copy(goOut = true) }
                        },
                        onFailure = { throwable ->
                            Timber.e(throwable, "SYNC_DELETE_ORDER - Error al borrar pedido")
                            _state.update {
                                it.copy(
                                    isDeletingOrder = false,
                                    showPopup = PopupType.NONE,
                                    errorMessage = throwable.message ?: "No se pudo borrar el pedido"
                                )
                            }
                        }
                    )
                }

                NewOrderEvent.HideDialog -> _state.update { it.copy(showPopup = PopupType.NONE) }
                NewOrderEvent.ShowAreYouSureDeleteOrder -> _state.update { it.copy(showPopup = PopupType.ARE_YOU_SURE_DELETE) }
            }
        }
    }

    private suspend fun confirmWindow(expected: OrderWindow?): Boolean {
        if (expected == null || state.value.window != expected) return false
        val deliveryDay = try {
            getDeliveryDayUseCase()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state.value.window != expected) return false
            loadJob?.cancel()
            _state.value = NewOrderState(uiState = NewOrderUiMode.ERROR)
            return false
        }
        if (state.value.window != expected) return false
        if (expected != OrderWindow(clock.today(), deliveryDay) || !orderModel.canEdit()) {
            reload()
            return false
        }
        return true
    }

    private suspend fun observeOrderLines(isEdit: Boolean) {
        val measures = getAllMeasuresUseCase()
        val containers = getAllContainersUseCase()
        if (isEdit) {
            initialCommonProducts = getAvailableProductsUseCase().firstOrNull().orEmpty()
        }
        orderModel.observeOrderLines().collectLatest { lines ->
            currentCoroutineContext().ensureActive()
            val mapped = if (isEdit) mapOrderLinesWithProductsUseCase(lines, initialCommonProducts) else lines
            val mode = when {
                !isEdit && mapped.isEmpty() -> NewOrderUiMode.EMPTY
                !isEdit -> NewOrderUiMode.SHOW_PREVIOUS_ORDER
                orderModel.canEdit() -> NewOrderUiMode.EDIT_ORDER
                else -> NewOrderUiMode.ERROR
            }
            _state.update {
                it.copy(
                    measures = measures,
                    containers = containers,
                    orderLinesByCompanyName = mapped.groupBy { line -> line.companyName }.toSortedMap(),
                    ordersFromExistingOrder = mapped.groupBy { line -> line.product },
                    uiState = mode
                )
            }
        }
    }
}
