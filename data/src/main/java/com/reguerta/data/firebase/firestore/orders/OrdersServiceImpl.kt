package com.reguerta.data.firebase.firestore.orders

import com.google.firebase.firestore.CollectionReference
import com.reguerta.data.firebase.firestore.USER_ID
import com.reguerta.data.firebase.firestore.WEEK
import com.reguerta.data.firebase.model.DataError
import com.reguerta.data.firebase.model.DataResult
import com.reguerta.localdata.datastore.NAME_KEY
import com.reguerta.localdata.datastore.ReguertaDataStore
import com.reguerta.localdata.datastore.SURNAME_KEY
import com.reguerta.localdata.datastore.UID_KEY
import com.reguerta.localdata.time.WeekTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import android.util.Log
import javax.inject.Inject

/*****
 * Project: Reguerta
 * From: com.reguerta.data.firebase.firestore.order
 * Created By Manuel Lopera on 13/3/24 at 19:11
 * All rights reserved 2024
 */

class OrdersServiceImpl @Inject constructor(
    private val collection: CollectionReference,
    private val dataStore: ReguertaDataStore,
    private val weekTime: WeekTime
) : OrdersService {
    override suspend fun getOrCreateCurrentOrder(expectedWeek: Int): DataResult<OrderModel, DataError.Firebase> {
        return try {
            val uid = withContext(Dispatchers.IO) { dataStore.getStringByKey(UID_KEY) }
            val snapshot = collection
                .whereEqualTo(USER_ID, uid)
                .whereEqualTo(WEEK, expectedWeek)
                .get()
                .await()
            val document = snapshot.documents.firstOrNull() ?: return insertDefaultModel(expectedWeek)
            val orderModel = document.toObject(OrderModel::class.java)!!
            orderModel.id = document.id
            DataResult.Success(orderModel)
        } catch (ex: Exception) {
            DataResult.Error(DataError.Firebase.UNKNOWN)
        }
    }

    override suspend fun getLastOrderByUserId(): DataResult<OrderModel, DataError.Firebase> {
        return try {
            val uid = withContext(Dispatchers.IO) { dataStore.getStringByKey(UID_KEY) }
            val snapshot = collection
                .whereEqualTo(USER_ID, uid)
                .whereEqualTo(WEEK, weekTime.getLastWeek())
                .get()
                .await()
            val document = snapshot.documents.firstOrNull()
                ?: return DataResult.Error(DataError.Firebase.EMPTY_LIST)
            val orderModel = document.toObject(OrderModel::class.java)!!
            orderModel.id = document.id
            DataResult.Success(orderModel)
        } catch (ex: Exception) {
            DataResult.Error(DataError.Firebase.UNKNOWN)
        }
    }

    override suspend fun getOrderByUserId(userId: String): DataResult<OrderModel, DataError.Firebase> {
        return try {
            val snapshot = collection
                .whereEqualTo(USER_ID, userId)
                .whereEqualTo(WEEK, weekTime.getLastWeek())
                .get()
                .await()
            if (snapshot.documents.isEmpty()) {
                return DataResult.Error(DataError.Firebase.EMPTY_LIST)
            }
            val document = snapshot.documents.first()
            val orderModel = document.toObject(OrderModel::class.java)!!
            orderModel.id = document.id
            DataResult.Success(orderModel)
        } catch (ex: Exception) {
            DataResult.Error(DataError.Firebase.UNKNOWN)
        }
    }

    override suspend fun getLastOrderByUserId(userId: String): DataResult<OrderModel, DataError.Firebase> {
        return try {
            val snapshot = collection
                .whereEqualTo(USER_ID, userId)
                .whereEqualTo(WEEK, weekTime.getTwoWeeksAgo())
                .get()
                .await()
            if (snapshot.documents.isEmpty()) {
                return DataResult.Error(DataError.Firebase.EMPTY_LIST)
            }
            val document = snapshot.documents.first()
            val orderModel = document.toObject(OrderModel::class.java)!!
            orderModel.id = document.id
            DataResult.Success(orderModel)
        } catch (ex: Exception) {
            DataResult.Error(DataError.Firebase.UNKNOWN)
        }
    }

    private suspend fun insertDefaultModel(expectedWeek: Int): DataResult<OrderModel, DataError.Firebase> {
        return try {
            val (uid, name, surname) = withContext(Dispatchers.IO) {
                Triple(
                    dataStore.getStringByKey(UID_KEY),
                    dataStore.getStringByKey(NAME_KEY),
                    dataStore.getStringByKey(SURNAME_KEY)
                )
            }
            // La consulta puede haber empezado antes del cierre del domingo.
            if (weekTime.getCurrentWeek() != expectedWeek) return DataResult.Error(DataError.Firebase.UNKNOWN)
            val orderModelDefault = OrderModel(
                week = expectedWeek,
                userId = uid,
                name = name,
                surname = surname
            )
            val documentReference = collection
                .add(orderModelDefault.toMapWithoutId())
                .await()
            orderModelDefault.id = documentReference.id
            DataResult.Success(orderModelDefault)
        } catch (ex: Exception) {
            DataResult.Error(DataError.Firebase.UNKNOWN)
        }
    }

    override suspend fun deleteOrder(orderId: String): DataResult<Unit, DataError.Firebase> {
        return try {
            collection
                .document(orderId)
                .delete()
                .await()
            DataResult.Success(Unit)
        } catch (ex: Exception) {
            DataResult.Error(DataError.Firebase.UNKNOWN)
        }
    }

    override suspend fun getAllOrders(): Result<List<OrderModel>> {
        return try {
            val currentWeek = weekTime.getCurrentWeek()
            val lastWeek = weekTime.getLastWeek()

            val snapshot = collection
                .whereIn(WEEK, listOf(currentWeek, lastWeek))
                .get()
                .await()

            val orders = snapshot.documents.mapNotNull { doc ->
                doc.toObject(OrderModel::class.java)?.apply { id = doc.id }
            }

            Log.d("ORDERS_SERVICE", "Pedidos recibidos: ${orders.size}")
            Result.success(orders)
        } catch (e: Exception) {
            Log.e("ORDERS_SERVICE", "Error al obtener pedidos", e)
            Result.failure(e)
        }
    }
}