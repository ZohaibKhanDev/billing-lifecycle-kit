plugins {
    id("com.android.library") version "8.11.1" apply false
    id("com.android.application") version "8.11.1" apply false
    kotlin("android") version "2.4.20" apply false
    kotlin("plugin.compose") version "2.4.20" apply false
}

subprojects {
    group = "com.github.ZohaibKhanDev"
    version = providers.gradleProperty("VERSION_NAME").get()
}
