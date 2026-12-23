package dev.zohaib.billingkit

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import java.util.UUID

/**
 * An in-app demo store. It behaves like Google Play (async callbacks, pending payments,
 * acknowledgement, consumption, refunds) but charges nothing and needs no Play Console setup.
 * Use it for development, demos and UI tests. Never ship it.
 *
 * Purchases are kept in memory, so they reset when the process dies.
 *
 * @param catalog the products the demo store sells.
 * @param latencyMs how long each store call takes, to make loading states visible.
 */
class FakeBillingGateway(
    private val catalog: List<ProductInfo>,
    private val latencyMs: Long = 400
) : BillingGateway {

    private val main = Handler(Looper.getMainLooper())
    private var listener: BillingGateway.Listener? = null
    private val purchases = LinkedHashMap<String, StorePurchase>()
    private var nextOrder = 1
    private var ready = false

    override val isReady: Boolean get() = ready

    override fun connect(listener: BillingGateway.Listener) {
        this.listener = listener
        later {
            ready = true
            this.listener?.onConnected(BillingResponse.OK, null)
        }
    }

    override fun disconnect() {
        ready = false
        listener = null
        main.removeCallbacksAndMessages(null)
    }

    override fun queryProducts(products: List<Product>, callback: (BillingResponse, List<ProductInfo>) -> Unit) {
        val ids = products.map { it.id }.toSet()
        later { callback(BillingResponse.OK, catalog.filter { it.id in ids }) }
    }

    override fun queryPurchases(type: ProductType, callback: (BillingResponse, List<StorePurchase>) -> Unit) {
        later { callback(BillingResponse.OK, purchases.values.filter { typeOf(it) == type }) }
    }

    override fun launch(activity: Activity, product: ProductInfo, offerToken: String?): BillingResponse {
        if (!ready) return BillingResponse.SERVICE_UNAVAILABLE
        if (purchases.values.any { product.id in it.productIds }) return BillingResponse.ITEM_ALREADY_OWNED
        val price = product.offers.firstOrNull { it.token == offerToken }?.price ?: product.price
        var answered = false
        fun answer(block: () -> Unit) {
            if (answered) return
            answered = true
            block()
        }
        AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Demo store")
            .setMessage("${product.title}\n$price\n\nThis is a test purchase. Nothing is charged.")
            .setPositiveButton("Buy") { _, _ -> answer { deliver(product, StorePurchase.State.PURCHASED) } }
            .setNeutralButton("Pay later") { _, _ -> answer { deliver(product, StorePurchase.State.PENDING) } }
            .setNegativeButton("Cancel") { _, _ -> answer { update(BillingResponse.USER_CANCELED, emptyList()) } }
            .setOnCancelListener { answer { update(BillingResponse.USER_CANCELED, emptyList()) } }
            .show()
        return BillingResponse.OK
    }

    override fun acknowledge(token: String, callback: (BillingResponse) -> Unit) {
        later {
            val purchase = purchases[token]
            if (purchase == null) {
                callback(BillingResponse.ITEM_NOT_OWNED)
            } else {
                purchases[token] = purchase.copy(acknowledged = true)
                callback(BillingResponse.OK)
            }
        }
    }

    override fun consume(token: String, callback: (BillingResponse) -> Unit) {
        later { callback(if (purchases.remove(token) != null) BillingResponse.OK else BillingResponse.ITEM_NOT_OWNED) }
    }

    /** Completes every pending payment, as if the user paid at the store. */
    fun completePending() {
        val done = purchases.values.filter { it.state == StorePurchase.State.PENDING }
            .map { it.copy(state = StorePurchase.State.PURCHASED) }
        if (done.isEmpty()) return
        done.forEach { purchases[it.token] = it }
        update(BillingResponse.OK, done)
    }

    /** Removes a purchase, as a refund or an expired subscription would. Call refresh() after. */
    fun refund(productId: String) {
        purchases.values.removeAll { productId in it.productIds }
    }

    private fun deliver(product: ProductInfo, state: StorePurchase.State) {
        val order = nextOrder++
        val purchase = StorePurchase(
            // Unique across app restarts, like real purchase tokens: the kit remembers granted tokens.
            token = "demo-${UUID.randomUUID()}",
            productIds = listOf(product.id),
            quantity = 1,
            state = state,
            acknowledged = false,
            orderId = "DEMO.${System.currentTimeMillis()}.$order"
        )
        purchases[purchase.token] = purchase
        update(BillingResponse.OK, listOf(purchase))
    }

    private fun update(response: BillingResponse, list: List<StorePurchase>) =
        later { listener?.onPurchasesUpdated(response, list, null) }

    private fun typeOf(purchase: StorePurchase) =
        catalog.firstOrNull { it.id in purchase.productIds }?.type ?: ProductType.INAPP

    private fun later(block: () -> Unit) {
        main.postDelayed(block, latencyMs)
    }
}
