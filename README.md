# Billing Lifecycle Kit

[![CI](https://github.com/ZohaibKhanDev/billing-lifecycle-kit/actions/workflows/ci.yml/badge.svg)](https://github.com/ZohaibKhanDev/billing-lifecycle-kit/actions/workflows/ci.yml)
[![JitPack](https://jitpack.io/v/ZohaibKhanDev/billing-lifecycle-kit.svg)](https://jitpack.io/#ZohaibKhanDev/billing-lifecycle-kit)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
![minSdk](https://img.shields.io/badge/minSdk-23-blue)
![Play Billing](https://img.shields.io/badge/Play%20Billing-9.2.1-34A853?logo=googleplay&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-FFDD00?logo=buymeacoffee&logoColor=black)](https://buymeacoffee.com/khubaibkhan)

Lifecycle-safe **Google Play Billing** for Android. Consumables, non-consumables and subscriptions behind one small API that grants every purchase exactly once, handles pending payments, acknowledges and consumes for you, and keeps what the user owns in sync with Google Play.

```kotlin
billing.buy(activity, "remove_ads") { result -> showMessage(result.outcome) }
```

It ships with a **demo store**, so you can build and test the whole purchase flow before your products exist in the Play Console.

<p align="center">
  <img src="docs/home.png" width="230" alt="Billing Playground">
  <img src="docs/sheet.png" width="230" alt="Demo store purchase sheet">
  <img src="docs/owned.png" width="230" alt="Owned items and live log">
</p>

## Why

Billing code is easy to get almost right. The gaps cost real money:

| Problem | What the kit does |
|---|---|
| Item granted twice when Google Play repeats a purchase | `onGrant` runs once per purchase token, saved across restarts |
| Purchase refunded after 3 days because it was never acknowledged | Non-consumables and subscriptions are acknowledged automatically, with retry on `refresh()` |
| Coins bought once and never again | Consumables are consumed right after `onGrant` |
| Pending payments (cash, bank transfer) lost | Reported as `PENDING`, then granted when they complete, even days later |
| Purchase made while the app was closed | Restored and granted on the next `start()` or `refresh()` |
| Refunds and expired subscriptions keep their perks | `owned` mirrors Google Play on every `refresh()` |
| Double taps open two purchase screens | One purchase at a time; the second call returns `BUSY` |
| Rotation or a callback holding the Activity | The kit lives in your Application or ViewModel; results never touch the Activity |
| "Connected" while nothing works (no Google account) | Service errors move `connection` to `DISCONNECTED` or `UNAVAILABLE`, and `refresh()` retries |

## Installation

Add JitPack to `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

Add the dependency. It brings Play Billing `billing-ktx` 9.2.1 with it:

```kotlin
dependencies {
    implementation("com.github.ZohaibKhanDev:billing-lifecycle-kit:1.0.0")
}
```

## Usage

### 1. Create one kit for the app

```kotlin
class App : Application() {
    lateinit var billing: BillingKit

    override fun onCreate() {
        super.onCreate()
        billing = BillingKit(
            context = this,
            products = listOf(
                Product.consumable("gems_100"),
                Product.nonConsumable("remove_ads"),
                Product.subscription("pro_monthly")
            )
        ) { grant ->
            // The only place to give the user what they paid for. Save it before returning.
            when (grant.productId) {
                "gems_100" -> wallet.add(100 * grant.quantity)
                "remove_ads" -> settings.adFree = true
                "pro_monthly" -> Unit   // read billing.owned instead
            }
        }
        billing.start()
    }
}
```

### 2. Refresh when the screen comes back

```kotlin
override fun onResume() {
    super.onResume()
    app.billing.refresh()   // completed pending payments, refunds, expired subscriptions
}
```

### 3. Show prices and what the user owns

```kotlin
val catalog by billing.catalog.collectAsState()      // localized prices from Google Play
val owned by billing.owned.collectAsState()          // non-consumables + active subscriptions
val connection by billing.connection.collectAsState()

Text(catalog["remove_ads"]?.price ?: "…")
if ("pro_monthly" in owned) ProBadge()
```

### 4. Buy

```kotlin
billing.buy(activity, "remove_ads") { result ->
    when (result.outcome) {
        PurchaseOutcome.PURCHASED -> toast("Thanks!")              // onGrant already ran
        PurchaseOutcome.PENDING -> toast("We'll unlock it when the payment clears")
        PurchaseOutcome.CANCELED -> Unit
        else -> toast("Couldn't buy: ${result.outcome}")
    }
}
```

For subscriptions with several plans, pass an offer token from `catalog[id].offers`.

### Verify on your server

Reject a purchase before it is granted, acknowledged or consumed:

```kotlin
BillingKit(this, products, verify = { purchase ->
    myBackend.verify(purchase.originalJson, purchase.signature)   // must be quick; runs on the main thread
}) { grant -> … }
```

For production apps, verify on your server with the [Google Play Developer API](https://developer.android.com/google/play/billing/security).

## Demo store

`FakeBillingGateway` behaves like Google Play (async calls, pending payments, acknowledgement, consumption, refunds) but charges nothing and needs no Play Console. Swap it in during development:

```kotlin
val demo = FakeBillingGateway(
    catalog = listOf(
        ProductInfo("gems_100", ProductType.INAPP, "100 Gems", "A pouch of gems", "$0.99"),
        ProductInfo("remove_ads", ProductType.INAPP, "Remove ads", "Hide the banner", "$2.99")
    )
)
val billing = BillingKit(context, products, gateway = demo) { grant -> … }

demo.completePending()     // a "Pay later" payment clears
demo.refund("remove_ads")  // then billing.refresh()
```

Its purchase sheet offers **Buy**, **Pay later** and **Cancel**. Never ship it in a release build.

## Outcomes

| `PurchaseOutcome` | Meaning |
|---|---|
| `PURCHASED` | Paid and verified. `onGrant` has already run |
| `PENDING` | Waiting for payment. `onGrant` runs when it completes |
| `CANCELED` | The user closed the purchase screen |
| `ALREADY_OWNED` | The user already owns this non-consumable or subscription |
| `NOT_READY` | Not connected yet, or product details are still loading |
| `UNKNOWN_PRODUCT` | Not in the kit's list, or not in the Play Console |
| `BUSY` | Another purchase is in progress |
| `INACTIVE` | The screen wasn't active, or the kit was closed |
| `FAILED` | Google Play returned an error, or `verify` rejected it |

`Connection` values: `DISCONNECTED`, `CONNECTING`, `READY`, `UNAVAILABLE`.

## Behavior

- Call everything on the main thread. Every accepted `buy` completes exactly once.
- `onGrant` runs once per purchase token. Tokens are saved in SharedPreferences, so grants don't repeat after a restart. If the app dies inside `onGrant`, it runs again on the next start, so make it idempotent if you can.
- Consumables are consumed after `onGrant`; they never appear in `owned`.
- Failed acknowledgements and consumptions are retried on `refresh()`.
- `close()` drops pending results and ignores late callbacks. Create a new kit after closing.

## Demo: Billing Playground

Open the project in Android Studio (JDK 17, Android SDK 36) and run `demo`.

- **Demo store** (default) runs every flow on any emulator: buy gems twice, cancel, **Pay later** then **Complete payment**, subscribe, **Refund everything**, rotate the screen.
- **Google Play** uses the real Billing Library. The product IDs `gems_100`, `remove_ads` and `pro_monthly` don't exist in the Play Console, so it shows the honest states: "Not in the store", or "Offline" on a device without a Google account. To try real purchases, upload the app to an internal testing track with those products and add yourself as a license tester.

Build and test from the command line:

```bash
./gradlew :billing-lifecycle-kit:testDebugUnitTest :demo:assembleDebug
```

## Production checklist

- Create the products in the Play Console with the same IDs, and test with license testers on an internal track.
- Grant only in `onGrant`, and persist it there.
- Call `refresh()` in `onResume`.
- Verify purchases on your server for anything valuable.
- Don't ship `FakeBillingGateway` in release builds.

## Contributing

Pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) and the [CHANGELOG](CHANGELOG.md).

## Support

If this kit saves you time, you can buy me a coffee:

<a href="https://buymeacoffee.com/khubaibkhan"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me a Coffee" height="48"></a>

## License

[MIT](LICENSE) © Muhammad Zohaib Imtiaz
