// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ai

import android.app.Activity
import android.content.Context
import android.util.Log
import app.concat.editor.tr
import com.samsung.android.sdk.iap.lib.constants.HelperDefine
import com.samsung.android.sdk.iap.lib.helper.IapHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * JEIL credit packs on the Galaxy Store build: Samsung IAP (6.5), confirmed by
 * our server (/api/purchase, store=galaxy, Samsung's receipt API), then
 * consumed. Same face as the Play build's CreditShop.
 */
class CreditShop(private val context: Context) {
    data class Pack(val id: String, val credits: Int, val price: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _packs = MutableStateFlow<List<Pack>>(emptyList())
    val packs: StateFlow<List<Pack>> = _packs
    private val _note = MutableStateFlow<String?>(null)
    val note: StateFlow<String?> = _note

    private val iap: IapHelper? = runCatching {
        IapHelper.getInstance(context.applicationContext).also {
            it.setOperationMode(HelperDefine.OperationMode.OPERATION_MODE_PRODUCTION)
        }
    }.onFailure { Log.w("jeil-ai", "Samsung IAP unavailable", it) }.getOrNull()

    fun start() {
        val iap = iap ?: return
        runCatching {
            iap.getProductsDetails(PACKS.keys.joinToString(",")) { error, list ->
                if (error == null || error.errorCode != IapHelper.IAP_ERROR_NONE || list == null) return@getProductsDetails
                _packs.value = list.mapNotNull { p ->
                    val credits = PACKS[p.itemId] ?: return@mapNotNull null
                    Pack(p.itemId, credits, p.itemPriceString ?: "")
                }.sortedBy { it.credits }
            }
        }
        // Bought before but not yet counted (the app closed mid-way): count it now.
        runCatching {
            iap.getOwnedList(HelperDefine.PRODUCT_TYPE_ITEM) { error, owned ->
                if (error == null || error.errorCode != IapHelper.IAP_ERROR_NONE || owned == null) return@getOwnedList
                owned.filter { it.itemId in PACKS }.forEach { deliver(it.itemId, it.purchaseId) }
            }
        }
    }

    fun end() = Unit

    fun buy(activity: Activity, pack: Pack) {
        val iap = iap ?: run { _note.value = tr("Samsung checkout is not available on this phone."); return }
        val ok = runCatching {
            iap.startPayment(pack.id, null, null) { error, purchase ->
                when {
                    error == null -> _note.value = tr("Payment error")
                    error.errorCode == IapHelper.IAP_ERROR_NONE && purchase != null -> deliver(purchase.itemId, purchase.purchaseId)
                    error.errorCode == IapHelper.IAP_PAYMENT_IS_CANCELED -> Unit
                    error.errorCode == IapHelper.IAP_ERROR_ALREADY_PURCHASED -> start()
                    else -> _note.value = tr("Payment error") + " (${error.errorCode}) ${error.errorString ?: ""}"
                }
            }
        }.getOrDefault(false)
        if (!ok) _note.value = tr("Samsung checkout did not open.")
    }

    private fun deliver(product: String, purchaseId: String) {
        scope.launch {
            try {
                AiClient.confirmPurchase(context, product, purchaseId)
                runCatching { iap?.consumePurchasedItems(purchaseId) { _, _ -> } }
                _note.value = tr("Credits added.") + " ${AiSettings.credits(context)}"
            } catch (e: Exception) {
                Log.w("jeil-ai", "purchase confirm failed", e)
                _note.value = tr("The purchase could not be confirmed yet. It will be counted next time.")
            }
        }
    }

    companion object {
        val PACKS = mapOf("jeilcut_credit_1500" to 1500, "jeilcut_credit_4000" to 4000)
    }
}
