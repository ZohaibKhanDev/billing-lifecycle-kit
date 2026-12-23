plugins {
    id("com.android.library")
    kotlin("android")
    `maven-publish`
}

android {
    namespace = "dev.zohaib.billingkit"
    compileSdk = 36
    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    api("com.android.billingclient:billing-ktx:9.2.1")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("androidx.lifecycle:lifecycle-common:2.9.2")
    implementation("androidx.activity:activity-ktx:1.10.1")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "billing-lifecycle-kit"
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("Billing Lifecycle Kit")
                description.set("Lifecycle-safe Google Play Billing for Android")
                url.set("https://github.com/ZohaibKhanDev/billing-lifecycle-kit")
                licenses { license { name.set("MIT"); url.set("https://opensource.org/licenses/MIT") } }
            }
        }
    }
}
