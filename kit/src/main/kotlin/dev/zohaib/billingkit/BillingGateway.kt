package dev.zohaib.billingkit

import android.app.Activity

/**
 * The store [BillingKit] talks to. [PlayBillingGateway] is Google Play; [FakeBillingGateway] is
 * an in-app demo store for development and tests.
 *
 * Implementations must call every callback on the main thread.
 */
interface BillingGateway {
    val isReady: Boolean

    fun connect(listener: Listener)

    fun disconnect()

    fun queryProducts(products: List<Product>, callback: (BillingResponse, List<ProductInfo>) -> Unit)

    fun queryPurchases(type: ProductType, callback: (BillingResponse, List<StorePurchase>) -> Unit)

    /** Opens the purchase screen. The result arrives later in [Listener.onPurchasesUpdated]. */
    fun launch(activity: Activity, product: ProductInfo, offerToken: String?): BillingResponse

    fun acknowledge(token: String, callback: (BillingResponse) -> Unit)

    fun consume(token: String, callback: (BillingResponse) -> Unit)

    interface Listener {
        fun onConnected(response: BillingResponse, message: String?)
        fun onDisconnected()
        fun onPurchasesUpdated(response: BillingResponse, purchases: List<StorePurchase>, message: String?)
    }
}

/** Remembers which purchase tokens were already granted, so a grant never repeats. */
interface GrantStore {
    fun isGranted(token: String): Boolean
    fun markGranted(token: String)
}

/** In-memory [GrantStore], for tests and previews. */
class MemoryGrantStore : GrantStore {
    private val tokens = LinkedHashSet<String>()
    override fun isGranted(token: String) = token in tokens
    override fun markGranted(token: String) {
        tokens += token
    }
}
