# Contributing

Thanks for helping improve Billing Lifecycle Kit.

1. Fork the repo and create a branch from `main`.
2. Use JDK 17 and Android SDK 36.
3. Keep purchase logic in `BillingKit` behind the `BillingGateway` interface so it stays unit-testable, and add a test for any behavior change.
4. Run the checks before opening a pull request:

   ```bash
   ./gradlew :billing-lifecycle-kit:testDebugUnitTest :demo:assembleDebug
   ```

5. Never commit real purchase tokens, service account keys or license keys.
6. Describe the change and how you verified it (device, Android version) in the pull request.

Bugs and ideas are welcome in [Issues](https://github.com/ZohaibKhanDev/billing-lifecycle-kit/issues).
