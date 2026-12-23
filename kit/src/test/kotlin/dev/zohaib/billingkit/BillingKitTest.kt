package dev.zohaib.billingkit

import android.app.Activity
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BillingKitTest {

    private val gems = Product.consumable("gems_100")
    private val noAds = Product.nonConsumable("remove_ads")
    private val pro = Product.subscription("pro_monthly")

    private lateinit var store: TestGateway
    private lateinit var grants: MemoryGrantStore
    private lateinit var granted: MutableList<Grant>
    private lateinit var results: MutableList<PurchaseResult>
    private var verifyResult = true
    private var screenActive = true
    private val activity = Activity()

    @BeforeTest
    fun setUp() {
        store = TestGateway(listOf(gems, noAds, pro))
        grants = MemoryGrantStore()
        granted = mutableListOf()
        results = mutableListOf()
        verifyResult = true
        screenActive = true
    }

    private fun kit(): BillingKit = BillingKit(
        products = listOf(gems, noAds, pro),
        gateway = store,
        grants = grants,
        verify = { verifyResult },
        canLaunch = { screenActive },
        onGrant = { granted += it }
    )

    private fun BillingKit.buy(id: String) = buy(activity, id) { results += it }

    private fun startedKit() = kit().also { it.start() }

    @Test
    fun connectsLoadsCatalogAndRestores() {
        val kit = startedKit()
        assertEquals(Connection.READY, kit.connection.value)
        assertEquals(setOf("gems_100", "remove_ads", "pro_monthly"), kit.catalog.value.keys)
        assertEquals(setOf(ProductType.INAPP, ProductType.SUBS), store.purchaseQueries.toSet())
    }

    @Test
    fun nonConsumableIsGrantedOnceAcknowledgedAndOwned() {
        val kit = startedKit()
        kit.buy("remove_ads")
        val purchase = store.approve("remove_ads")

        assertEquals(listOf(PurchaseOutcome.PURCHASED), results.map { it.outcome })
        assertEquals(listOf("remove_ads"), granted.map { it.productId })
        assertEquals(listOf(purchase.token), store.acknowledged)
        assertTrue(kit.isOwned("remove_ads"))

        // Google Play may deliver the same purchase again: no second grant or result.
        store.listener!!.onPurchasesUpdated(BillingResponse.OK, listOf(purchase), null)
        assertEquals(1, granted.size)
        assertEquals(1, results.size)
    }

    @Test
    fun consumableIsGrantedConsumedAndCanBeBoughtAgain() {
        val kit = startedKit()
        kit.buy("gems_100")
        val first = store.approve("gems_100")
        kit.buy("gems_100")
        store.approve("gems_100")

        assertEquals(List(2) { PurchaseOutcome.PURCHASED }, results.map { it.outcome })
        assertEquals(2, granted.size)
        assertTrue(granted.all { it.consumable })
        assertTrue(first.token in store.consumed)
        assertFalse(kit.isOwned("gems_100"))
    }

    @Test
    fun cancelGrantsNothing() {
        val kit = startedKit()
        kit.buy("remove_ads")
        store.listener!!.onPurchasesUpdated(BillingResponse.USER_CANCELED, emptyList(), null)

        assertEquals(PurchaseOutcome.CANCELED, results.single().outcome)
        assertTrue(granted.isEmpty())
        assertFalse(kit.isOwned("remove_ads"))
    }

    @Test
    fun pendingPaymentIsGrantedWhenItCompletes() {
        val kit = startedKit()
        kit.buy("remove_ads")
        val pending = store.deliver("remove_ads", StorePurchase.State.PENDING)

        assertEquals(PurchaseOutcome.PENDING, results.single().outcome)
        assertTrue(granted.isEmpty())
        assertEquals(setOf("remove_ads"), kit.pending.value)

        // Buying again while the payment is pending doesn't open the store.
        kit.buy("remove_ads")
        assertEquals(PurchaseOutcome.PENDING, results.last().outcome)
        assertEquals(1, store.launches)

        val paid = pending.copy(state = StorePurchase.State.PURCHASED)
        store.listener!!.onPurchasesUpdated(BillingResponse.OK, listOf(paid), null)
        assertEquals(listOf("remove_ads"), granted.map { it.productId })
        assertTrue(kit.isOwned("remove_ads"))
        assertTrue(kit.pending.value.isEmpty())
        assertEquals(2, results.size)
    }

    @Test
    fun secondBuyWhileInFlightIsBusy() {
        val kit = startedKit()
        kit.buy("remove_ads")
        kit.buy("gems_100")
        assertEquals(PurchaseOutcome.BUSY, results.single().outcome)
        assertEquals(1, store.launches)
    }

    @Test
    fun guardsReportWhyNothingHappened() {
        val kit = kit()
        kit.buy("remove_ads")
        assertEquals(PurchaseOutcome.NOT_READY, results.last().outcome)

        kit.start()
        kit.buy("unknown")
        assertEquals(PurchaseOutcome.UNKNOWN_PRODUCT, results.last().outcome)

        screenActive = false
        kit.buy("remove_ads")
        assertEquals(PurchaseOutcome.INACTIVE, results.last().outcome)
        assertEquals(0, store.launches)
    }

    @Test
    fun productMissingFromConsoleIsUnknown() {
        store.missing += "pro_monthly"
        val kit = startedKit()
        kit.buy("pro_monthly")
        assertEquals(PurchaseOutcome.UNKNOWN_PRODUCT, results.single().outcome)
    }

    @Test
    fun ownedNonConsumableIsAlreadyOwned() {
        val kit = startedKit()
        kit.buy("remove_ads")
        store.approve("remove_ads")
        kit.buy("remove_ads")
        assertEquals(PurchaseOutcome.ALREADY_OWNED, results.last().outcome)
        assertEquals(1, store.launches)
    }

    @Test
    fun restoreGrantsUnfinishedPurchasesOnceAndAcknowledges() {
        val old = store.seed("pro_monthly", acknowledged = false)
        val done = store.seed("remove_ads", acknowledged = true)
        grants.markGranted(done.token)

        val kit = startedKit()
        assertEquals(listOf("pro_monthly"), granted.map { it.productId })
        assertEquals(listOf(old.token), store.acknowledged)
        assertEquals(setOf("pro_monthly", "remove_ads"), kit.owned.value)

        kit.refresh()
        assertEquals(1, granted.size)
    }

    @Test
    fun refundDisappearsOnRefresh() {
        store.seed("remove_ads", acknowledged = true)
        val kit = startedKit()
        assertTrue(kit.isOwned("remove_ads"))

        store.purchases.clear()
        kit.refresh()
        assertFalse(kit.isOwned("remove_ads"))
    }

    @Test
    fun rejectedVerificationGrantsNothing() {
        verifyResult = false
        val kit = startedKit()
        kit.buy("remove_ads")
        store.approve("remove_ads")

        assertEquals(PurchaseOutcome.FAILED, results.single().outcome)
        assertTrue(granted.isEmpty())
        assertTrue(store.acknowledged.isEmpty())
        assertFalse(kit.isOwned("remove_ads"))
    }

    @Test
    fun launchErrorCompletesTheBuy() {
        val kit = startedKit()
        store.launchResponse = BillingResponse.DEVELOPER_ERROR
        kit.buy("remove_ads")
        assertEquals(PurchaseOutcome.FAILED, results.single().outcome)

        store.launchResponse = BillingResponse.OK
        kit.buy("remove_ads")
        assertEquals(2, store.launches)
    }

    @Test
    fun closeDropsResultsAndIgnoresLateCallbacks() {
        val kit = startedKit()
        kit.buy("remove_ads")
        kit.close()
        store.approve("remove_ads")

        assertTrue(results.isEmpty())
        assertTrue(granted.isEmpty())

        kit.buy("remove_ads")
        assertEquals(PurchaseOutcome.INACTIVE, results.single().outcome)
    }

    @Test
    fun failingServiceAfterConnectIsNotShownAsConnected() {
        store.queryResponse = BillingResponse.SERVICE_UNAVAILABLE
        val kit = startedKit()
        assertEquals(Connection.DISCONNECTED, kit.connection.value)

        store.queryResponse = BillingResponse.OK
        kit.refresh()
        assertEquals(Connection.READY, kit.connection.value)
        assertEquals(3, kit.catalog.value.size)
    }

    @Test
    fun billingUnavailableIsReported() {
        store.connectResponse = BillingResponse.BILLING_UNAVAILABLE
        val kit = startedKit()
        assertEquals(Connection.UNAVAILABLE, kit.connection.value)
    }
}

/** A synchronous, scripted store. */
private class TestGateway(private val products: List<Product>) : BillingGateway {
    var listener: BillingGateway.Listener? = null
    var connectResponse = BillingResponse.OK
    var launchResponse = BillingResponse.OK
    var queryResponse = BillingResponse.OK
    val missing = mutableSetOf<String>()
    val purchases = LinkedHashMap<String, StorePurchase>()
    val purchaseQueries = mutableListOf<ProductType>()
    val acknowledged = mutableListOf<String>()
    val consumed = mutableListOf<String>()
    var launches = 0
    private var order = 0
    private var ready = false

    override val isReady get() = ready

    override fun connect(listener: BillingGateway.Listener) {
        this.listener = listener
        ready = connectResponse == BillingResponse.OK
        listener.onConnected(connectResponse, null)
    }

    override fun disconnect() {
        ready = false
    }

    override fun queryProducts(products: List<Product>, callback: (BillingResponse, List<ProductInfo>) -> Unit) {
        if (queryResponse != BillingResponse.OK) return callback(queryResponse, emptyList())
        callback(BillingResponse.OK, products.filter { it.id !in missing }.map {
            val offers = if (it.type == ProductType.SUBS) listOf(Offer("offer-${it.id}", "monthly", null, "$4.99", "P1M")) else emptyList()
            ProductInfo(it.id, it.type, it.id, "", "$0.99", offers)
        })
    }

    override fun queryPurchases(type: ProductType, callback: (BillingResponse, List<StorePurchase>) -> Unit) {
        purchaseQueries += type
        if (queryResponse != BillingResponse.OK) return callback(queryResponse, emptyList())
        callback(BillingResponse.OK, purchases.values.filter { p -> products.first { it.id == p.productIds[0] }.type == type })
    }

    override fun launch(activity: Activity, product: ProductInfo, offerToken: String?): BillingResponse {
        launches++
        return launchResponse
    }

    override fun acknowledge(token: String, callback: (BillingResponse) -> Unit) {
        acknowledged += token
        purchases[token]?.let { purchases[token] = it.copy(acknowledged = true) }
        callback(BillingResponse.OK)
    }

    override fun consume(token: String, callback: (BillingResponse) -> Unit) {
        consumed += token
        purchases.remove(token)
        callback(BillingResponse.OK)
    }

    fun seed(id: String, acknowledged: Boolean): StorePurchase {
        val p = StorePurchase("token-${++order}", listOf(id), 1, StorePurchase.State.PURCHASED, acknowledged, "GPA.$order")
        purchases[p.token] = p
        return p
    }

    fun deliver(id: String, state: StorePurchase.State): StorePurchase {
        val p = StorePurchase("token-${++order}", listOf(id), 1, state, false, "GPA.$order")
        purchases[p.token] = p
        listener!!.onPurchasesUpdated(BillingResponse.OK, listOf(p), null)
        return p
    }

    fun approve(id: String) = deliver(id, StorePurchase.State.PURCHASED)
}
