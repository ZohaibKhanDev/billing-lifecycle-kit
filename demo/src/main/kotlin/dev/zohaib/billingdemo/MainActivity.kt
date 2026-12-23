package dev.zohaib.billingdemo

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class DemoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Shop.init(this)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent { PlaygroundApp() }
    }

    override fun onResume() {
        super.onResume()
        // Picks up pending payments that completed, refunds and expired subscriptions.
        Shop.kit.refresh()
    }
}
