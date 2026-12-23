package dev.zohaib.billingdemo

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import dev.zohaib.billingkit.BillingKit
import dev.zohaib.billingkit.FakeBillingGateway
import dev.zohaib.billingkit.Offer
import dev.zohaib.billingkit.Product
import dev.zohaib.billingkit.ProductInfo
import dev.zohaib.billingkit.ProductType
import dev.zohaib.billingkit.PurchaseOutcome
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** App-wide store state. In a real app this lives in your Application or a ViewModel. */
object Shop {
    const val GEMS = "gems_100"
    const val NO_ADS = "remove_ads"
    const val PRO = "pro_monthly"

    val products = listOf(
        Product.consumable(GEMS),
        Product.nonConsumable(NO_ADS),
        Product.subscription(PRO)
    )

    /** What the demo store sells. With Google Play, the same IDs come from the Play Console. */
    private val demoCatalog = listOf(
        ProductInfo(GEMS, ProductType.INAPP, "100 Gems", "A pouch of gems to spend in game", "$0.99"),
        ProductInfo(NO_ADS, ProductType.INAPP, "Remove ads", "Hide the banner for good", "$2.99"),
        ProductInfo(
            PRO, ProductType.SUBS, "Pro", "Every feature, billed monthly", "$4.99",
            listOf(Offer("demo-offer-monthly", "monthly", null, "$4.99", "P1M"))
        )
    )

    enum class Mode { DEMO, PLAY }

    class LogEntry(val time: String, val label: String, val message: String, val color: Color)

    private lateinit var app: Application
    lateinit var kit: BillingKit
        private set
    var demoStore: FakeBillingGateway? = null
        private set

    var mode by mutableStateOf(Mode.DEMO)
        private set
    var gems by mutableIntStateOf(0)
        private set
    var lastOutcome by mutableStateOf<Pair<String, PurchaseOutcome>?>(null)
        private set
    var generation by mutableIntStateOf(0)
        private set
    val log = mutableStateListOf<LogEntry>()

    private val prefs get() = app.getSharedPreferences("billing-demo", Context.MODE_PRIVATE)

    fun init(application: Application) {
        app = application
        gems = prefs.getInt("gems", 0)
        create(Mode.DEMO)
    }

    fun switchTo(newMode: Mode) {
        if (newMode == mode) return
        kit.close()
        create(newMode)
    }

    private fun create(newMode: Mode) {
        mode = newMode
        val gateway = if (newMode == Mode.DEMO) FakeBillingGateway(demoCatalog) else null
        demoStore = gateway
        kit = if (gateway != null) {
            BillingKit(app, products, gateway, onGrant = ::grant)
        } else {
            BillingKit(app, products, onGrant = ::grant)
        }
        kit.onLog = { add("Kit", it, Palette.Muted) }
        generation++
        add("Store", if (newMode == Mode.DEMO) "Demo store" else "Google Play", Palette.Sky)
        kit.start()
    }

    /** The only place items are given. It runs once per purchase, even after a restart. */
    private fun grant(grant: dev.zohaib.billingkit.Grant) {
        when (grant.productId) {
            GEMS -> {
                gems += 100 * grant.quantity
                prefs.edit().putInt("gems", gems).apply()
                add("Grant", "+${100 * grant.quantity} gems", Palette.Violet)
            }
            NO_ADS -> add("Grant", "Ads removed", Palette.Violet)
            PRO -> add("Grant", "Pro unlocked", Palette.Violet)
        }
    }

    fun buy(activity: Activity, productId: String) {
        kit.buy(activity, productId) { result ->
            lastOutcome = productId to result.outcome
            add(titleOf(productId), result.outcome.name, result.outcome.color())
        }
    }

    fun completePending() {
        demoStore?.completePending()
        add("Demo store", "Payment completed", Palette.Amber)
    }

    fun refundAll() {
        val store = demoStore ?: return
        products.forEach { store.refund(it.id) }
        add("Demo store", "Refunded everything", Palette.Rose)
        kit.refresh()
    }

    fun titleOf(id: String) = when (id) {
        GEMS -> "100 Gems"
        NO_ADS -> "Remove ads"
        else -> "Pro"
    }

    private fun add(label: String, message: String, color: Color) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        log.add(0, LogEntry(time, label, message, color))
        if (log.size > 40) log.removeAt(log.lastIndex)
    }
}

fun PurchaseOutcome.color(): Color = when (this) {
    PurchaseOutcome.PURCHASED -> Palette.Mint
    PurchaseOutcome.PENDING, PurchaseOutcome.BUSY, PurchaseOutcome.NOT_READY -> Palette.Amber
    PurchaseOutcome.ALREADY_OWNED -> Palette.Sky
    PurchaseOutcome.CANCELED, PurchaseOutcome.INACTIVE -> Palette.Muted
    PurchaseOutcome.UNKNOWN_PRODUCT, PurchaseOutcome.FAILED -> Palette.Rose
}
