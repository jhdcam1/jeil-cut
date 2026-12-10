// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ai

import android.app.Activity
import android.content.Context
import android.util.Log
import app.concat.editor.tr
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** JEIL credit packs, bought with Google Play billing, confirmed by our server, then used up (consumed). */
class CreditShop(private val context: Context) {
    data class Pack(val id: String, val credits: Int, val price: String, val details: ProductDetails)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _packs = MutableStateFlow<List<Pack>>(emptyList())
    val packs: StateFlow<List<Pack>> = _packs
    private val _note = MutableStateFlow<String?>(null)
    val note: StateFlow<String?> = _note

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, purchases -> if (result.responseCode == BillingClient.BillingResponseCode.OK) purchases?.forEach(::deliver) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    fun start() {
        if (client.isReady) return query()
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) query()
            }
            override fun onBillingServiceDisconnected() = Unit
        })
    }

    fun end() = runCatching { client.endConnection() }

    private fun query() {
        val products = PACKS.keys.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.INAPP).build()
        }
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(products).build()) { _, list ->
            _packs.value = list.mapNotNull { d ->
                val price = d.oneTimePurchaseOfferDetails?.formattedPrice ?: return@mapNotNull null
                Pack(d.productId, PACKS[d.productId] ?: 0, price, d)
            }.sortedBy { it.credits }
        }
        // Bought before but not yet counted (the app closed mid-way): count it now.
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { _, owned ->
            owned.forEach(::deliver)
        }
    }

    fun buy(activity: Activity, pack: Pack) {
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pack.details).build()),
        ).build()
        client.launchBillingFlow(activity, params)
    }

    private fun deliver(purchase: Purchase) {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val product = purchase.products.firstOrNull { it in PACKS } ?: return
        scope.launch {
            try {
                AiClient.confirmPurchase(context, product, purchase.purchaseToken)
                client.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()) { _, _ -> }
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
