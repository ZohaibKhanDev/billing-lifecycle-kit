package dev.zohaib.billingkit

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/** [BillingGateway] backed by the Google Play Billing Library. */
class PlayBillingGateway(context: Context) : BillingGateway {

    private val main = Handler(Looper.getMainLooper())
    private var listener: BillingGateway.Listener? = null
    private val details = HashMap<String, ProductDetails>()

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, purchases ->
            val update = purchases.orEmpty().map { it.toStore() }
            post { listener?.onPurchasesUpdated(result.toResponse(), update, result.debugMessage) }
        }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    override val isReady: Boolean get() = client.isReady

    override fun connect(listener: BillingGateway.Listener) {
        this.listener = listener
        if (client.isReady) {
            post { this.listener?.onConnected(BillingResponse.OK, null) }
            return
        }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                post { this@PlayBillingGateway.listener?.onConnected(result.toResponse(), result.debugMessage) }
            }

            override fun onBillingServiceDisconnected() {
                post { this@PlayBillingGateway.listener?.onDisconnected() }
            }
        })
    }

    override fun disconnect() {
        listener = null
        client.endConnection()
    }

    override fun queryProducts(products: List<Product>, callback: (BillingResponse, List<ProductInfo>) -> Unit) {
        val byType = products.groupBy { it.type }
        if (byType.isEmpty()) return post { callback(BillingResponse.OK, emptyList()) }
        var remaining = byType.size
        var response = BillingResponse.OK
        val infos = ArrayList<ProductInfo>()
        for ((type, list) in byType) {
            val params = QueryProductDetailsParams.newBuilder()
                .setProductList(list.map {
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(it.id)
                        .setProductType(type.play)
                        .build()
                })
                .build()
            client.queryProductDetailsAsync(params) { result, found ->
                val productDetails = found.productDetailsList
                post {
                    if (result.responseCode == BillingResponseCode.OK) {
                        for (item in productDetails) {
                            details[item.productId] = item
                            infos += item.toInfo(type)
                        }
                    } else {
                        response = result.toResponse()
                    }
                    if (--remaining == 0) callback(response, infos)
                }
            }
        }
    }

    override fun queryPurchases(type: ProductType, callback: (BillingResponse, List<StorePurchase>) -> Unit) {
        val params = QueryPurchasesParams.newBuilder().setProductType(type.play).build()
        client.queryPurchasesAsync(params) { result, purchases ->
            val list = purchases.map { it.toStore() }
            post { callback(result.toResponse(), list) }
        }
    }

    override fun launch(activity: Activity, product: ProductInfo, offerToken: String?): BillingResponse {
        val productDetails = details[product.id] ?: return BillingResponse.ITEM_UNAVAILABLE
        val item = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(productDetails)
            .apply { if (offerToken != null) setOfferToken(offerToken) }
            .build()
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item)).build()
        return client.launchBillingFlow(activity, params).toResponse()
    }

    override fun acknowledge(token: String, callback: (BillingResponse) -> Unit) {
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()
        client.acknowledgePurchase(params) { result -> post { callback(result.toResponse()) } }
    }

    override fun consume(token: String, callback: (BillingResponse) -> Unit) {
        val params = ConsumeParams.newBuilder().setPurchaseToken(token).build()
        client.consumeAsync(params) { result, _ -> post { callback(result.toResponse()) } }
    }

    private fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}

private val ProductType.play: String
    get() = when (this) {
        ProductType.INAPP -> BillingClient.ProductType.INAPP
        ProductType.SUBS -> BillingClient.ProductType.SUBS
    }

private fun ProductDetails.toInfo(type: ProductType): ProductInfo {
    val offers = subscriptionOfferDetails.orEmpty().map { offer ->
        val recurring = offer.pricingPhases.pricingPhaseList.last()
        Offer(offer.offerToken, offer.basePlanId, offer.offerId, recurring.formattedPrice, recurring.billingPeriod)
    }
    val price = oneTimePurchaseOfferDetails?.formattedPrice ?: offers.firstOrNull()?.price.orEmpty()
    return ProductInfo(productId, type, name, description, price, offers)
}

private fun Purchase.toStore() = StorePurchase(
    token = purchaseToken,
    productIds = products,
    quantity = quantity,
    state = when (purchaseState) {
        Purchase.PurchaseState.PURCHASED -> StorePurchase.State.PURCHASED
        Purchase.PurchaseState.PENDING -> StorePurchase.State.PENDING
        else -> StorePurchase.State.UNSPECIFIED
    },
    acknowledged = isAcknowledged,
    orderId = orderId,
    originalJson = originalJson,
    signature = signature
)

private fun BillingResult.toResponse() = when (responseCode) {
    BillingResponseCode.OK -> BillingResponse.OK
    BillingResponseCode.USER_CANCELED -> BillingResponse.USER_CANCELED
    BillingResponseCode.ITEM_ALREADY_OWNED -> BillingResponse.ITEM_ALREADY_OWNED
    BillingResponseCode.ITEM_NOT_OWNED -> BillingResponse.ITEM_NOT_OWNED
    BillingResponseCode.ITEM_UNAVAILABLE -> BillingResponse.ITEM_UNAVAILABLE
    BillingResponseCode.BILLING_UNAVAILABLE -> BillingResponse.BILLING_UNAVAILABLE
    BillingResponseCode.SERVICE_UNAVAILABLE, BillingResponseCode.SERVICE_DISCONNECTED -> BillingResponse.SERVICE_UNAVAILABLE
    BillingResponseCode.NETWORK_ERROR -> BillingResponse.NETWORK_ERROR
    BillingResponseCode.DEVELOPER_ERROR -> BillingResponse.DEVELOPER_ERROR
    BillingResponseCode.FEATURE_NOT_SUPPORTED -> BillingResponse.FEATURE_NOT_SUPPORTED
    else -> BillingResponse.ERROR
}
