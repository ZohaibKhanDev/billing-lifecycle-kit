package dev.zohaib.billingdemo

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zohaib.billingkit.BillingKit
import dev.zohaib.billingkit.Connection
import dev.zohaib.billingkit.ProductInfo
import kotlinx.coroutines.delay

object Palette {
    val Background = Color(0xFF0A0F1C)
    val Surface = Color(0xFF121A2B)
    val SurfaceHigh = Color(0xFF1A2438)
    val Stroke = Color(0xFF243049)
    val Text = Color(0xFFF1F5F9)
    val Muted = Color(0xFF8A96AD)
    val Mint = Color(0xFF5EEAD4)
    val Sky = Color(0xFF60A5FA)
    val Violet = Color(0xFFA78BFA)
    val Amber = Color(0xFFFBBF24)
    val Rose = Color(0xFFFB7185)
}

@Composable
fun PlaygroundApp() {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Mint, onPrimary = Color(0xFF04201B),
            background = Palette.Background, surface = Palette.Surface,
            onSurface = Palette.Text, onBackground = Palette.Text
        )
    ) {
        // The kit is replaced when you switch stores; key the UI to the current one.
        key(Shop.generation) { Playground(Shop.kit) }
    }
}

@Composable
private fun Playground(kit: BillingKit) {
    val activity = LocalActivity.current ?: return
    val connection by kit.connection.collectAsState()
    val catalog by kit.catalog.collectAsState()
    val owned by kit.owned.collectAsState()
    val pending by kit.pending.collectAsState()
    val adFree = Shop.NO_ADS in owned || Shop.PRO in owned

    Scaffold(
        containerColor = Palette.Background,
        bottomBar = {
            AnimatedVisibility(!adFree, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                FakeBanner()
            }
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { TopBar(connection) }
            item { Hero(owned, connection) }
            item { StoreSwitch() }
            item { SectionTitle("Products", "Consumable · non-consumable · subscription") }
            items(Shop.products.size) { index ->
                val id = Shop.products[index].id
                ProductCard(
                    activity = activity,
                    id = id,
                    info = catalog[id],
                    owned = id in owned,
                    pending = id in pending,
                    ready = connection == Connection.READY
                )
            }
            if (Shop.mode == Shop.Mode.DEMO) {
                item { SectionTitle("Demo store tools", "Simulate what happens outside the app") }
                item { DemoTools(hasPending = pending.isNotEmpty()) }
            }
            item { SectionTitle("Live log", "Every result and grant, as it happens") }
            item { LogCard() }
        }
    }
}

@Composable
private fun TopBar(connection: Connection) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(Palette.Violet, Palette.Sky))),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.ShoppingCart, null, tint = Palette.Background, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Billing Playground", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Billing Lifecycle Kit · v1.0.0", color = Palette.Muted, fontSize = 12.sp)
        }
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(Palette.Surface)
                .clickable(enabled = connection == Connection.READY) { Shop.kit.refresh() },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Refresh, "Refresh purchases", tint = Palette.Muted, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun Hero(owned: Set<String>, connection: Connection) {
    val gems by animateIntAsCount(Shop.gems)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1E1B4B), Color(0xFF172554), Color(0xFF134E4A))))
            .border(1.dp, Palette.Stroke, RoundedCornerShape(24.dp))
            .padding(20.dp)
    ) {
        Text("Wallet", color = Palette.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("💎", fontSize = 30.sp)
            Spacer(Modifier.width(10.dp))
            Text("$gems", fontSize = 46.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(8.dp))
            Text("gems", color = Palette.Muted, fontSize = 16.sp, modifier = Modifier.padding(bottom = 9.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectionPill(connection)
            if (Shop.PRO in owned) Pill("PRO", Palette.Violet)
            if (Shop.NO_ADS in owned || Shop.PRO in owned) Pill("Ad-free", Palette.Mint)
        }
    }
}

@Composable
private fun ConnectionPill(connection: Connection) {
    val (text, color) = when (connection) {
        Connection.READY -> "Connected" to Palette.Mint
        Connection.CONNECTING -> "Connecting…" to Palette.Amber
        Connection.DISCONNECTED -> "Offline" to Palette.Muted
        Connection.UNAVAILABLE -> "Billing unavailable" to Palette.Rose
    }
    val pulse = rememberInfiniteTransition(label = "pulse")
    val alpha by pulse.animateFloat(1f, 0.35f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "alpha")
    Row(
        Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(7.dp).alpha(if (connection == Connection.CONNECTING) alpha else 1f)
                .clip(CircleShape).background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StoreSwitch() {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.Surface)
            .border(1.dp, Palette.Stroke, RoundedCornerShape(16.dp)).padding(4.dp)
    ) {
        for (mode in Shop.Mode.entries) {
            val selected = Shop.mode == mode
            val bg by animateColorAsState(if (selected) Palette.SurfaceHigh else Color.Transparent, label = "bg")
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(bg)
                    .clickable { Shop.switchTo(mode) }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (mode == Shop.Mode.DEMO) "Demo store" else "Google Play",
                    fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    color = if (selected) Palette.Text else Palette.Muted
                )
                Text(
                    if (mode == Shop.Mode.DEMO) "FakeBillingGateway" else "PlayBillingGateway",
                    fontSize = 11.sp, color = Palette.Muted, fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun ProductCard(activity: Activity, id: String, info: ProductInfo?, owned: Boolean, pending: Boolean, ready: Boolean) {
    val (icon, accent, kind) = when (id) {
        Shop.GEMS -> Triple(Icons.Rounded.Star, Palette.Sky, "Consumable · buy again anytime")
        Shop.NO_ADS -> Triple(Icons.Rounded.Close, Palette.Mint, "Non-consumable · yours for good")
        else -> Triple(Icons.Rounded.Favorite, Palette.Violet, "Subscription · monthly")
    }
    val last = Shop.lastOutcome?.takeIf { it.first == id }?.second
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.Surface)
            .border(1.dp, Palette.Stroke, RoundedCornerShape(20.dp)).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, accent)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(info?.title ?: Shop.titleOf(id), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(kind, color = Palette.Muted, fontSize = 12.sp)
            }
            when {
                owned -> Pill("OWNED", Palette.Mint)
                pending -> Pill("PENDING", Palette.Amber)
                info != null -> Text(
                    info.price + if (info.offers.isNotEmpty()) "/mo" else "",
                    fontWeight = FontWeight.Bold, fontSize = 15.sp
                )
                else -> Text("—", color = Palette.Muted)
            }
        }
        if (last != null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Last result", color = Palette.Muted, fontSize = 12.sp)
                Spacer(Modifier.width(8.dp))
                Text(last.name, color = last.color(), fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(12.dp))
        val label = when {
            owned && id == Shop.PRO -> "Subscribed"
            owned -> "Owned"
            pending -> "Payment pending…"
            !ready -> "Store not connected"
            info == null -> "Not in the store"
            id == Shop.GEMS -> "Buy 100 gems"
            id == Shop.NO_ADS -> "Remove ads"
            else -> "Subscribe"
        }
        Button(
            onClick = { Shop.buy(activity, id) },
            enabled = ready && info != null && !owned && !pending,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = accent, contentColor = Palette.Background,
                disabledContainerColor = Palette.SurfaceHigh, disabledContentColor = Palette.Muted
            )
        ) {
            if (owned) {
                Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun DemoTools(hasPending: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ToolButton("Complete payment", Palette.Amber, enabled = hasPending, modifier = Modifier.weight(1f)) {
            Shop.completePending()
        }
        ToolButton("Refund everything", Palette.Rose, enabled = true, modifier = Modifier.weight(1f)) {
            Shop.refundAll()
        }
    }
}

@Composable
private fun ToolButton(text: String, color: Color, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(if (enabled) color.copy(alpha = 0.14f) else Palette.Surface)
            .border(1.dp, if (enabled) color.copy(alpha = 0.4f) else Palette.Stroke, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (enabled) color else Palette.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LogCard() {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Palette.Surface)
            .border(1.dp, Palette.Stroke, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (Shop.log.isEmpty()) Text("Nothing yet. Buy something above.", color = Palette.Muted, fontSize = 13.sp)
        Shop.log.take(12).forEach { entry ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(entry.time, color = Palette.Muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(8.dp).clip(CircleShape).background(entry.color))
                Spacer(Modifier.width(8.dp))
                Text(entry.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(
                    entry.message, color = entry.color, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.4f, fill = false)
                )
            }
        }
    }
}

@Composable
private fun FakeBanner() {
    Row(
        Modifier.fillMaxWidth().background(Palette.Surface).navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("AD", color = Palette.Background, fontSize = 10.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Palette.Amber).padding(horizontal = 5.dp, vertical = 2.dp))
        Spacer(Modifier.width(10.dp))
        Text("Your banner ad here. Buy Remove ads to hide it.", color = Palette.Muted, fontSize = 13.sp)
    }
}

@Composable
private fun IconTile(icon: ImageVector, color: Color) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = color, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun Pill(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(subtitle, color = Palette.Muted, fontSize = 13.sp)
    }
}

@Composable
private fun animateIntAsCount(target: Int): State<Int> {
    val value = remember { mutableIntStateOf(target) }
    LaunchedEffect(target) {
        val step = maxOf(1, kotlin.math.abs(target - value.intValue) / 40)
        while (value.intValue != target) {
            val diff = target - value.intValue
            value.intValue += if (diff > 0) minOf(step, diff) else maxOf(-step, diff)
            delay(16)
        }
    }
    return value
}
