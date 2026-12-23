package dev.zohaib.billingkit

/** One-time product or subscription, as set up in the Play Console. */
enum class ProductType { INAPP, SUBS }

/**
 * A product your app sells.
 *
 * @param consumable true for items that can be bought again, such as coins. The kit consumes
 *   them after [BillingKit]'s `onGrant`. Non-consumables and subscriptions are acknowledged and
 *   stay in [BillingKit.owned].
 */
data class Product(
    val id: String,
    val type: ProductType,
    val consumable: Boolean = false
) {
    init {
        require(!(consumable && type == ProductType.SUBS)) { "A subscription can't be consumable: $id" }
    }

    companion object {
        fun consumable(id: String) = Product(id, ProductType.INAPP, consumable = true)
        fun nonConsumable(id: String) = Product(id, ProductType.INAPP)
        fun subscription(id: String) = Product(id, ProductType.SUBS)
    }
}

/** Store details for a product, with prices already formatted for the user's locale. */
data class ProductInfo(
    val id: String,
    val type: ProductType,
    val title: String,
    val description: String,
    /** Formatted price of the one-time product, or of the first offer of a subscription. */
    val price: String,
    /** Subscription base plans and offers. Empty for one-time products. */
    val offers: List<Offer> = emptyList()
)

/** A subscription base plan or offer. Pass its [token] to [BillingKit.buy] to pick it. */
data class Offer(
    val token: String,
    val basePlanId: String,
    val offerId: String?,
    val price: String,
    /** ISO 8601 billing period, for example `P1M`. */
    val period: String
)

/** State of the connection to Google Play. */
enum class Connection {
    DISCONNECTED,
    CONNECTING,
    READY,
    /** Billing isn't available on this device, for example no Play Store or an old version. */
    UNAVAILABLE
}

/** How a [BillingKit.buy] call ended. Delivered exactly once per accepted call. */
enum class PurchaseOutcome {
    /** Paid and verified. `onGrant` has already run for it. */
    PURCHASED,

    /** Waiting for payment, for example cash at a store. `onGrant` runs later, when it completes. */
    PENDING,

    /** The user closed the purchase screen. */
    CANCELED,

    /** The user already owns this non-consumable or subscription. */
    ALREADY_OWNED,

    /** Not connected to Google Play yet, or product details haven't loaded. */
    NOT_READY,

    /** The product ID isn't in the list given to the kit, or the Play Console doesn't have it. */
    UNKNOWN_PRODUCT,

    /** Another purchase is still in progress. */
    BUSY,

    /** The screen wasn't active, or the kit was closed. */
    INACTIVE,

    /** Google Play returned an error, or your `verify` check rejected the purchase. */
    FAILED
}

/** The result of a [BillingKit.buy] call. */
data class PurchaseResult(
    val outcome: PurchaseOutcome,
    val productId: String,
    val message: String? = null
)

/**
 * Something to give the user. Called once per purchase token, even across app restarts.
 * Save it before returning: for consumables the kit consumes the purchase right after.
 */
data class Grant(
    val productId: String,
    val quantity: Int,
    val consumable: Boolean,
    val orderId: String?,
    val purchaseToken: String
)

/** Google Play's response codes, as a Kotlin enum. */
enum class BillingResponse {
    OK,
    USER_CANCELED,
    ITEM_ALREADY_OWNED,
    ITEM_NOT_OWNED,
    ITEM_UNAVAILABLE,
    BILLING_UNAVAILABLE,
    SERVICE_UNAVAILABLE,
    NETWORK_ERROR,
    DEVELOPER_ERROR,
    FEATURE_NOT_SUPPORTED,
    ERROR
}

/** A purchase as the store reports it. */
data class StorePurchase(
    val token: String,
    val productIds: List<String>,
    val quantity: Int,
    val state: State,
    val acknowledged: Boolean,
    val orderId: String?,
    /** Original JSON and signature, for server-side verification. Empty in the demo store. */
    val originalJson: String = "",
    val signature: String = ""
) {
    enum class State { PURCHASED, PENDING, UNSPECIFIED }
}
