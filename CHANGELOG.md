# Changelog

All notable changes to this project are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org/).

## [1.0.0] - 2026-12-23

### Added
- `BillingKit`: connection, product catalog with localized prices, restore, and `buy` with exactly-once `PurchaseResult`.
- `onGrant` called once per purchase token, persisted across restarts.
- Automatic acknowledgement of non-consumables and subscriptions, consumption of consumables, retried on `refresh()`.
- Pending payments: reported as `PENDING`, granted when they complete.
- `owned` and `pending` state flows that mirror Google Play, including refunds and expired subscriptions.
- `verify` hook to reject purchases before they are granted.
- `PlayBillingGateway` on Play Billing Library 9.2.1 with automatic service reconnection.
- `FakeBillingGateway`: an in-app demo store with Buy, Pay later, Cancel, `completePending()` and `refund()`.
- Billing Playground demo app, JitPack publishing, CI and 16 unit tests.
