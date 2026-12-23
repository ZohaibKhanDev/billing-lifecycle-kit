package dev.zohaib.billingkit

import android.app.Activity
import android.content.Context
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lifecycle-safe Google Play Billing. Create one for the whole app (in your `Application` or a
 * ViewModel), call [start], and buy with [buy].
 *
 * - Every [buy] call that is accepted completes exactly once with a [PurchaseResult].
 * - [onGrant] runs once per purchase token, also for purchases that finish while the app is closed
 *   or later (pending payments). That is the only place to give the user what they paid for.
 * - Non-consumables and subscriptions are acknowledged; consumables are consumed after [onGrant].
 * - [owned] always reflects what Google Play says the user owns, so refunds and expired
 *   subscriptions disappear on the next [refresh].
 *
 * Call everything on the main thread.
 */
class BillingKit internal constructor(
    products: List<Product>,
    private val gateway: BillingGateway,
    private val grants: GrantStore,
    private val verify: (StorePurchase) -> Boolean,
    private val canLaunch: (Activity) -> Boolean,
    private val onGrant: (Grant) -> Unit
) {

    /**
     * @param products everything the app sells. IDs must match the Play Console.
     * @param gateway the store. Use [FakeBillingGateway] to develop without the Play Console.
     * @param verify return false to reject a purchase, for example after a failed server check.
     *   Rejected purchases are not granted, acknowledged or consumed.
     * @param onGrant give the user the item, and save it before returning.
     */
    constructor(
        context: Context,
        products: List<Product>,
        gateway: BillingGateway = PlayBillingGateway(context),
        verify: (StorePurchase) -> Boolean = { true },
        onGrant: (Grant) -> Unit
    ) : this(products, gateway, PrefsGrantStore(context), verify, ::isActive, onGrant)

    private val byId = products.associateBy { it.id }

    init {
        require(byId.size == products.size) { "Product IDs must be unique" }
    }

    private val connectionState = MutableStateFlow(Connection.DISCONNECTED)
    private val catalogState = MutableStateFlow<Map<String, ProductInfo>>(emptyMap())
    private val ownedState = MutableStateFlow<Set<String>>(emptySet())
    private val pendingState = MutableStateFlow<Set<String>>(emptySet())

    /** Connection to Google Play. */
    val connection: StateFlow<Connection> = connectionState.asStateFlow()

    /** Store details by product ID, with localized prices. Empty until connected. */
    val catalog: StateFlow<Map<String, ProductInfo>> = catalogState.asStateFlow()

    /** Non-consumables and active subscriptions the user owns. */
    val owned: StateFlow<Set<String>> = ownedState.asStateFlow()

    /** Products with a payment that is still pending. */
    val pending: StateFlow<Set<String>> = pendingState.asStateFlow()

    /** Receives diagnostic messages, such as missing products or failed acknowledgements. */
    var onLog: ((String) -> Unit)? = null

    private val ownedByType = HashMap<ProductType, Set<String>>()
    private val pendingByType = HashMap<ProductType, Set<String>>()
    private val working = HashSet<String>()
    private var inFlight: InFlight? = null
    private var started = false
    private var closed = false
    private var catalogLoaded = false
    private var restoreGeneration = 0

    private class InFlight(val productId: String, val onResult: (PurchaseResult) -> Unit)

    private val listener = object : BillingGateway.Listener {
        override fun onConnected(response: BillingResponse, message: String?) {
            if (closed) return
            when (response) {
                BillingResponse.OK -> {
                    connectionState.value = Connection.READY
                    loadCatalog()
                    restore()
                }
                BillingResponse.BILLING_UNAVAILABLE, BillingResponse.FEATURE_NOT_SUPPORTED -> {
                    connectionState.value = Connection.UNAVAILABLE
                    log("Billing unavailable: ${message.orEmpty()}")
                }
                else -> {
                    connectionState.value = Connection.DISCONNECTED
                    log("Connection failed: $response ${message.orEmpty()}")
                }
            }
        }

        override fun onDisconnected() {
            if (closed) return
            connectionState.value = Connection.DISCONNECTED
        }

        override fun onPurchasesUpdated(
            response: BillingResponse,
            purchases: List<StorePurchase>,
            message: String?
        ) {
            if (closed) return
            onUpdate(response, purchases, message)
        }
    }

    /** True when the user owns this non-consumable or active subscription. */
    fun isOwned(productId: String): Boolean = productId in ownedState.value

    /** Connects, loads product details and restores purchases. Safe to call more than once. */
    fun start() {
        checkMainThread()
        if (closed) return
        started = true
        if (connectionState.value == Connection.DISCONNECTED) connect()
    }

    /**
     * Re-reads purchases from Google Play. Call it when your screen resumes: it picks up pending
     * payments that completed, purchases made outside the app, refunds and expired subscriptions.
     */
    fun refresh() {
        checkMainThread()
        if (closed || !started) return
        when (connectionState.value) {
            Connection.READY -> {
                if (!catalogLoaded) loadCatalog()
                restore()
            }
            Connection.DISCONNECTED, Connection.UNAVAILABLE -> connect()
            Connection.CONNECTING -> Unit
        }
    }

    /**
     * Opens the purchase screen for [productId]. [onResult] runs exactly once, unless [close] is
     * called first. Grant items in `onGrant`, not here: a payment can finish later.
     *
     * @param offerToken a subscription offer from [ProductInfo.offers]. Defaults to the first one.
     */
    fun buy(
        activity: Activity,
        productId: String,
        offerToken: String? = null,
        onResult: (PurchaseResult) -> Unit
    ) {
        checkMainThread()
        fun reply(outcome: PurchaseOutcome, message: String? = null) =
            onResult(PurchaseResult(outcome, productId, message))

        if (closed) return reply(PurchaseOutcome.INACTIVE, "The kit is closed")
        if (inFlight != null) return reply(PurchaseOutcome.BUSY)
        val product = byId[productId]
            ?: return reply(PurchaseOutcome.UNKNOWN_PRODUCT, "Not in the kit's product list")
        if (!canLaunch(activity)) return reply(PurchaseOutcome.INACTIVE, "The screen isn't active")
        if (connectionState.value != Connection.READY) {
            if (started && connectionState.value == Connection.DISCONNECTED) connect()
            return reply(PurchaseOutcome.NOT_READY, "Not connected to Google Play")
        }
        val info = catalogState.value[productId]
            ?: return if (catalogLoaded) {
                reply(PurchaseOutcome.UNKNOWN_PRODUCT, "Not found in the Play Console")
            } else {
                reply(PurchaseOutcome.NOT_READY, "Product details are still loading")
            }
        if (!product.consumable && productId in ownedState.value) return reply(PurchaseOutcome.ALREADY_OWNED)
        if (productId in pendingState.value) return reply(PurchaseOutcome.PENDING, "A payment is already pending")

        val flight = InFlight(productId, onResult)
        inFlight = flight
        val response = gateway.launch(activity, info, offerToken ?: info.offers.firstOrNull()?.token)
        if (response != BillingResponse.OK && inFlight === flight) {
            finish(response.toOutcome(), "Launch failed: $response")
        }
    }

    /** Stops the kit. Pending [buy] results are dropped and late store callbacks are ignored. */
    fun close() {
        checkMainThread()
        if (closed) return
        closed = true
        inFlight = null
        gateway.disconnect()
        connectionState.value = Connection.DISCONNECTED
    }

    private fun connect() {
        connectionState.value = Connection.CONNECTING
        gateway.connect(listener)
    }

    private fun loadCatalog() {
        gateway.queryProducts(byId.values.toList()) { response, infos ->
            if (closed) return@queryProducts
            if (response != BillingResponse.OK) {
                log("Product query failed: $response")
                onServiceError(response)
                return@queryProducts
            }
            catalogState.value = infos.filter { it.id in byId }.associateBy { it.id }
            catalogLoaded = true
            val missing = byId.keys - catalogState.value.keys
            if (missing.isNotEmpty()) log("Not found in the Play Console: ${missing.joinToString()}")
        }
    }

    private fun restore() {
        val generation = ++restoreGeneration
        for (type in ProductType.entries) {
            if (byId.values.none { it.type == type }) continue
            gateway.queryPurchases(type) { response, purchases ->
                if (closed || generation != restoreGeneration) return@queryPurchases
                if (response != BillingResponse.OK) {
                    log("Purchase query failed for $type: $response")
                    onServiceError(response)
                    return@queryPurchases
                }
                val owned = HashSet<String>()
                val waiting = HashSet<String>()
                for (purchase in purchases) {
                    val ids = purchase.productIds.filter { byId[it]?.type == type }
                    when (handle(purchase)) {
                        PurchaseOutcome.PURCHASED -> owned += ids.filterNot { byId.getValue(it).consumable }
                        PurchaseOutcome.PENDING -> waiting += ids
                        else -> Unit
                    }
                }
                ownedByType[type] = owned
                pendingByType[type] = waiting
                publish()
            }
        }
    }

    /**
     * Google Play can accept the connection and then fail every call, for example when no Google
     * account is signed in. Reflect that in [connection] so the UI is honest and [refresh] retries.
     */
    private fun onServiceError(response: BillingResponse) {
        when (response) {
            BillingResponse.BILLING_UNAVAILABLE -> connectionState.value = Connection.UNAVAILABLE
            BillingResponse.SERVICE_UNAVAILABLE ->
                if (connectionState.value == Connection.READY) connectionState.value = Connection.DISCONNECTED
            else -> Unit
        }
    }

    private fun onUpdate(response: BillingResponse, purchases: List<StorePurchase>, message: String?) {
        val flight = inFlight
        when (response) {
            BillingResponse.OK -> {
                var flightOutcome: PurchaseOutcome? = null
                for (purchase in purchases) {
                    val outcome = handle(purchase)
                    val ids = purchase.productIds.filter { it in byId }
                    val type = ids.firstOrNull()?.let { byId.getValue(it).type }
                    if (type != null) {
                        when (outcome) {
                            PurchaseOutcome.PURCHASED -> {
                                ownedByType[type] = ownedByType[type].orEmpty() +
                                    ids.filterNot { byId.getValue(it).consumable }
                                pendingByType[type] = pendingByType[type].orEmpty() - ids.toSet()
                            }
                            PurchaseOutcome.PENDING ->
                                pendingByType[type] = pendingByType[type].orEmpty() + ids
                            else -> Unit
                        }
                    }
                    if (flight != null && flight.productId in purchase.productIds) flightOutcome = outcome
                }
                publish()
                when {
                    flightOutcome != null -> finish(flightOutcome)
                    flight != null && purchases.isEmpty() -> finish(PurchaseOutcome.FAILED, "No purchase returned")
                }
            }
            BillingResponse.USER_CANCELED -> finish(PurchaseOutcome.CANCELED)
            BillingResponse.ITEM_ALREADY_OWNED -> {
                finish(PurchaseOutcome.ALREADY_OWNED)
                refresh()
            }
            else -> {
                if (flight == null) log("Purchase update: $response ${message.orEmpty()}")
                finish(response.toOutcome(), message ?: response.name)
            }
        }
    }

    /** Grants, acknowledges or consumes one purchase. Returns what it means for a buy. */
    private fun handle(purchase: StorePurchase): PurchaseOutcome {
        val products = purchase.productIds.mapNotNull { byId[it] }
        if (products.isEmpty()) {
            log("Ignoring unknown products ${purchase.productIds}")
            return PurchaseOutcome.UNKNOWN_PRODUCT
        }
        return when (purchase.state) {
            StorePurchase.State.PENDING -> PurchaseOutcome.PENDING
            StorePurchase.State.UNSPECIFIED -> PurchaseOutcome.FAILED
            StorePurchase.State.PURCHASED -> {
                if (!verify(purchase)) {
                    log("Verification rejected ${purchase.productIds}")
                    return PurchaseOutcome.FAILED
                }
                if (!grants.isGranted(purchase.token)) {
                    for (product in products) {
                        onGrant(Grant(product.id, purchase.quantity, product.consumable, purchase.orderId, purchase.token))
                    }
                    grants.markGranted(purchase.token)
                }
                finalize(purchase, consumable = products.any { it.consumable })
                PurchaseOutcome.PURCHASED
            }
        }
    }

    private fun finalize(purchase: StorePurchase, consumable: Boolean) {
        val token = purchase.token
        if (!consumable && purchase.acknowledged) return
        if (!working.add(token)) return
        val done: (BillingResponse) -> Unit = { response ->
            working -= token
            if (response != BillingResponse.OK) {
                log("${if (consumable) "Consume" else "Acknowledge"} failed: $response. It retries on refresh().")
            }
        }
        if (consumable) gateway.consume(token, done) else gateway.acknowledge(token, done)
    }

    private fun publish() {
        ownedState.value = ownedByType.values.flatten().toSet()
        pendingState.value = pendingByType.values.flatten().toSet()
    }

    private fun finish(outcome: PurchaseOutcome, message: String? = null) {
        val flight = inFlight ?: return
        inFlight = null
        flight.onResult(PurchaseResult(outcome, flight.productId, message))
    }

    private fun log(message: String) {
        onLog?.invoke(message)
    }

    private fun checkMainThread() =
        check(Looper.myLooper() == Looper.getMainLooper()) { "BillingKit must be called on the main thread" }
}

private fun BillingResponse.toOutcome() = when (this) {
    BillingResponse.OK -> PurchaseOutcome.PURCHASED
    BillingResponse.USER_CANCELED -> PurchaseOutcome.CANCELED
    BillingResponse.ITEM_ALREADY_OWNED -> PurchaseOutcome.ALREADY_OWNED
    BillingResponse.ITEM_UNAVAILABLE -> PurchaseOutcome.UNKNOWN_PRODUCT
    BillingResponse.SERVICE_UNAVAILABLE, BillingResponse.BILLING_UNAVAILABLE -> PurchaseOutcome.NOT_READY
    else -> PurchaseOutcome.FAILED
}

private fun isActive(activity: Activity): Boolean {
    if (activity.isFinishing || activity.isDestroyed) return false
    val lifecycle = (activity as? LifecycleOwner)?.lifecycle ?: return true
    return lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
}
