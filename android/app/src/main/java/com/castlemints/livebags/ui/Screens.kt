package com.castlemints.livebags.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.castlemints.livebags.ImportState
import com.castlemints.livebags.SearchState
import com.castlemints.livebags.TokenState
import com.castlemints.livebags.WalletState
import com.castlemints.livebags.data.Bag
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.data.BagMode
import com.castlemints.livebags.data.BagStore
import com.castlemints.livebags.data.Candle
import com.castlemints.livebags.data.CloseReason
import com.castlemints.livebags.data.Fmt
import com.castlemints.livebags.data.Holding
import com.castlemints.livebags.data.PriceQuote
import com.castlemints.livebags.data.SearchHit
import com.castlemints.livebags.data.TokenDetail
import com.castlemints.livebags.ui.theme.LB
import com.solanamobile.seekerconnect.compose.SeekerConnectButton

/** Live Update readiness, computed by the activity. */
data class LiveStatus(val notificationsOn: Boolean, val promotionAllowed: Boolean?)

@Composable
private fun Header(title: String, onBack: (() -> Unit)? = null, logo: Boolean = false, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (logo) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.castlemints.livebags.R.drawable.ic_bagsy),
                contentDescription = null,
                modifier = Modifier.size(width = 30.dp, height = 33.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        if (onBack != null) {
            TextButton(onClick = onBack) { Text("‹ Back", color = LB.Muted) }
            Spacer(Modifier.width(4.dp))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        trailing()
    }
}

// ---------------------------------------------------------------- Home

@Composable
fun HomeScreen(
    bags: List<Bag>,
    quotes: Map<String, PriceQuote>,
    wallet: WalletState,
    live: LiveStatus,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onVerify: () -> Unit,
    onNewPaperBag: () -> Unit,
    onImport: () -> Unit,
    onOpenBag: (Bag) -> Unit,
    onEnableNotifications: () -> Unit,
    onEnableLiveUpdates: () -> Unit,
    hapticsOn: Boolean,
    onToggleHaptics: (Boolean) -> Unit,
    hapticStep: Double,
    onHapticStep: (Double) -> Unit,
    soundOn: Boolean,
    onToggleSound: (Boolean) -> Unit,
    onFeel: () -> Unit,
    onPreviewDesk: () -> Unit,
    onDeskSettings: () -> Unit,
    onQuickStart: () -> Unit,
    quickStarting: Boolean,
    updateAvailable: Boolean,
    onUpdate: () -> Unit,
    keepAliveNeeded: Boolean,
    isXiaomi: Boolean,
    onAllowBackground: () -> Unit,
    onAutostart: () -> Unit,
) {
    val open = bags.filter { it.isOpen }.sortedWith(compareByDescending<Bag> { it.pinned }.thenByDescending { it.openedAt })
    val closed = bags.filter { !it.isOpen }.sortedByDescending { it.closedAt ?: 0 }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Header("livebags", logo = true) {
                if (wallet.address != null) {
                    val label = (if (wallet.verified) "✓ " else "") + Fmt.shortAddress(wallet.address)
                    TextButton(onClick = onDisconnect) { Text(label, color = if (wallet.verified) LB.Green else LB.Muted) }
                }
            }
        }
        // Your bags come first: the hero number (or a one-tap start), then every open bag.
        item {
            if (open.isEmpty()) {
                EmptyHero(onQuickStart, quickStarting)
            } else {
                PortfolioHero(open, quotes)
            }
        }
        if (open.any { it.pinned } && (!live.notificationsOn || live.promotionAllowed == false)) {
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    Column {
                        Text("Live Updates are off", color = LB.Gold, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (!live.notificationsOn) "Allow notifications so your bags can show live PnL."
                            else "Turn on Live Updates for LiveBags so your PnL shows as a status-bar chip.",
                            color = LB.Muted, style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = if (!live.notificationsOn) onEnableNotifications else onEnableLiveUpdates, shape = RoundedCornerShape(50)) {
                            Text(if (!live.notificationsOn) "Allow notifications" else "Turn on Live Updates")
                        }
                    }
                }
            }
        }
        if (open.isNotEmpty()) {
            item { SectionTitle("Open · ${open.count { it.pinned }}/${wallet.maxPinned} live") }
            items(open, key = { it.id }) { bag -> BagRow(bag, quotes[bag.mint]?.priceUsd ?: bag.lastPriceUsd, onOpenBag) }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onNewPaperBag, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f).height(48.dp)) { Text("New paper bag") }
                OutlinedButton(onClick = onImport, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f).height(48.dp)) { Text("Track my wallet", color = LB.Text) }
            }
        }
        if (updateAvailable) {
            item {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(LB.GoldSoft).clickable(onClick = onUpdate).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("New version available", style = MaterialTheme.typography.titleMedium, color = LB.Text)
                        Text("Tap to download. It installs over this one and keeps your bags.", color = LB.Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Update", color = LB.Gold, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (keepAliveNeeded && open.any { it.pinned }) {
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Keep Live Updates ticking", style = MaterialTheme.typography.titleMedium, color = LB.Gold)
                        Text(
                            if (isXiaomi) "Xiaomi phones pause background apps to save battery, which freezes your Live Updates. Allow LiveBags to run in the background and turn on Autostart."
                            else "Your phone may pause LiveBags in the background, which freezes your Live Updates. Allow it to run in the background.",
                            color = LB.Muted, style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onAllowBackground, shape = RoundedCornerShape(50)) { Text("Allow background") }
                            if (isXiaomi) OutlinedButton(onClick = onAutostart, shape = RoundedCornerShape(50)) { Text("Autostart", color = LB.Text) }
                        }
                    }
                }
            }
        }
        // Wallet and Seeker sit under your bags: one tap when you want them, never in the way.
        if (wallet.seeker) {
            item { SeekerBadge(wallet.seekerNumber, Modifier.padding(horizontal = 16.dp)) }
        } else if (wallet.address == null && com.castlemints.livebags.seeker.Seeker.isSeekerDevice) {
            item {
                Text(
                    "On a Seeker? Connect your Seed Vault wallet to verify it and unlock 5 live bags.",
                    color = LB.Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        if (wallet.address == null) {
            item {
                Row(Modifier.padding(horizontal = 16.dp)) {
                    SeekerConnectButton(onClick = onConnect, enabled = !wallet.busy)
                }
            }
        } else if (!wallet.verified) {
            item {
                Row(Modifier.padding(horizontal = 16.dp)) {
                    TextButton(onClick = onVerify, enabled = !wallet.busy) { Text("Verify wallet (Sign in with Solana)", color = LB.Gold) }
                }
            }
        }
        if (closed.isNotEmpty()) {
            item { SectionTitle("Closed") }
            items(closed.take(20), key = { it.id }) { bag -> BagRow(bag, bag.closedPriceUsd, onOpenBag) }
        }
        item { SectionTitle("Phone-only") }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Haptic ticker", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Feel every ${fmtStep(hapticStep)} move of a live bag: a rise-and-click up, a fall-and-thud down, ticks near take-profit, thuds near stop-loss.",
                                color = LB.Muted, fontSize = 13.sp,
                            )
                        }
                        androidx.compose.material3.Switch(checked = hapticsOn, onCheckedChange = onToggleHaptics)
                    }
                    Text("Vibrate on every move of", color = LB.Muted, fontSize = 12.sp)
                    StepPicker(hapticStep, onHapticStep)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Tick sound", fontWeight = FontWeight.Medium)
                            Text("A short beep with each cue (follows your ringer mode).", color = LB.Muted, fontSize = 12.sp)
                        }
                        androidx.compose.material3.Switch(checked = soundOn, onCheckedChange = onToggleSound)
                    }
                    OutlinedButton(onClick = onFeel, enabled = open.isNotEmpty()) { Text("Feel my bags now") }
                    Text("Tip: add the \"Feel my bags\" tile to Quick Settings to check your PnL without looking.", color = LB.Muted, fontSize = 12.sp)
                }
            }
        }
        item { CloseTapsCard() }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Desk mode", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Set LiveBags as your screen saver and your phone becomes a live PnL board while it charges on your desk or nightstand.",
                        color = LB.Muted, fontSize = 13.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onPreviewDesk) { Text("Preview") }
                        OutlinedButton(onClick = onDeskSettings) { Text("Set as screen saver") }
                    }
                }
            }
        }
        item { Attribution(Modifier.padding(16.dp), extra = "PnL and targets calculated by LiveBags") }
        // Diagnostics: copies a plain-text report (why the app last stopped, recent tracker events).
        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            var copied by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            androidx.compose.material3.OutlinedButton(
                onClick = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(com.castlemints.livebags.diag.Diag.report(ctx)))
                    copied = true
                },
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
            ) { Text(if (copied) "Diagnostics copied, paste it to the developer" else "Copy diagnostics", fontSize = 12.sp) }
        }
        // Build stamp, so it's easy to confirm which update is installed.
        item {
            Text(
                "LiveBags build ${com.castlemints.livebags.BuildConfig.GIT_SHA.take(7)}",
                color = LB.Muted, fontSize = 11.sp,
                modifier = Modifier.padding(start = 16.dp, bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun EmptyHero(onQuickStart: () -> Unit, starting: Boolean) {
    Card(Modifier.padding(horizontal = 16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your trades, live on your lock screen", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Pin a bag and its PnL rides in your status bar, on your lock screen and in your pocket as vibrations.",
                        color = LB.Muted, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.width(12.dp))
                LiveBagsy(pnlPct = 0.0, fullness = 0f, size = 64.dp)
            }
            Button(
                onClick = onQuickStart,
                enabled = !starting,
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(disabledContainerColor = LB.Gold.copy(alpha = 0.6f), disabledContentColor = LB.OnGold),
            ) {
                if (starting) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = LB.OnGold, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Opening your bag…")
                } else {
                    Text("Try it: \$100 paper bag on BONK")
                }
            }
            Text("No wallet or funds needed. Prices are live.", color = LB.Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PortfolioHero(open: List<Bag>, quotes: Map<String, PriceQuote>) {
    fun priceOf(b: Bag) = quotes[b.mint]?.priceUsd ?: b.lastPriceUsd ?: b.entryPriceUsd
    val pnl = open.sumOf { BagMath.pnlUsd(it.entryPriceUsd, priceOf(it), it.amountTokens) }
    val size = open.sumOf { it.sizeUsd }
    val pct = if (size > 0) pnl / size * 100 else 0.0
    val fullness = if (size > 0) {
        (open.sumOf { BagMath.fullness(it.entryPriceUsd, priceOf(it), it.takeProfitPct, it.stopLossPct).toDouble() * it.sizeUsd } / size).toFloat()
    } else 0f
    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text("Open PnL", color = LB.Muted, style = MaterialTheme.typography.labelMedium)
            RollingText(Fmt.signedUsd(pnl), pnl, MaterialTheme.typography.displayLarge, LB.pnl(pnl))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChangeText(pct)
                Text(
                    "  on ${Fmt.usd(size)} across ${open.size} bag${if (open.size == 1) "" else "s"}",
                    color = LB.Muted, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        LiveBagsy(pnlPct = pct, fullness = fullness, size = 72.dp, modifier = Modifier.padding(bottom = 4.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        color = LB.Muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
    )
}

@Composable
private fun BagRow(bag: Bag, price: Double?, onOpen: (Bag) -> Unit) {
    val p = price ?: bag.entryPriceUsd
    val pct = BagMath.pnlPct(bag.entryPriceUsd, p)
    Card(Modifier.padding(horizontal = 16.dp).clickable { onOpen(bag) }) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TokenLogo(bag.logoUrl, bag.symbol)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(bag.symbol, style = MaterialTheme.typography.titleMedium)
                        if (bag.pinned) Text("  ● LIVE", color = LB.Gold, style = MaterialTheme.typography.labelSmall)
                    }
                    Text(
                        (if (bag.mode == BagMode.PAPER) "Paper" else "Wallet") + " · " + Fmt.usd(p),
                        color = LB.Muted, fontSize = 13.sp,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    val usd = BagMath.pnlUsd(bag.entryPriceUsd, p, bag.amountTokens)
                    RollingText(BagMath.signedPct(pct), pct, MaterialTheme.typography.titleMedium, LB.pnl(pct))
                    RollingText(Fmt.signedUsd(usd), usd, MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), LB.pnl(pct))
                }
            }
            if (bag.isOpen) {
                Spacer(Modifier.height(10.dp))
                PnlBar(bag.entryPriceUsd, p, bag.takeProfitPct, bag.stopLossPct)
            } else {
                val why = when (bag.closeReason) {
                    CloseReason.TAKE_PROFIT -> "Closed at take-profit"
                    CloseReason.STOP_LOSS -> "Closed at stop-loss"
                    else -> "Closed"
                }
                Text(why, color = LB.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- Search / Discover

@Composable
fun SearchScreen(
    state: SearchState,
    onQuery: (String) -> Unit,
    onPick: (String) -> Unit,
    onQuickBag: (String) -> Unit,
    onBack: () -> Unit,
) {
    val showingTrending = state.query.trim().length < 2
    val list = if (showingTrending) state.trending else state.results
    Column(Modifier.fillMaxSize()) {
        Header("Discover", onBack)
        OutlinedTextField(
            value = state.query,
            onValueChange = onQuery,
            placeholder = { Text("Search name, ticker or address") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        val waiting = state.loading || (showingTrending && state.trendingLoading)
        state.error?.let { Text(it, color = LB.Red, modifier = Modifier.padding(16.dp)) }
        LazyColumn(Modifier.weight(1f)) {
            // Never a blank list: placeholder rows until the first results land; old results stay while new ones load.
            if (waiting && list.isEmpty()) {
                items(7) { SkeletonRow() }
            }
            item {
                Text(
                    if (showingTrending) "TRENDING ON SOLANA · LAST HOUR" else "RESULTS",
                    color = LB.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(list, key = { it.address }) { hit ->
                TokenListRow(hit, onClick = { onPick(hit.address) }, onQuickBag = { onQuickBag(hit.address) })
            }
            if (list.isNotEmpty()) {
                item {
                    Text(
                        "Tap a token for details, or + Bag for a one-tap \$100 paper bag with ±10% targets.",
                        color = LB.Muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
                    )
                }
                item { Attribution(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
        }
    }
}

/** Dense, FOMO-style row: logo, bold ticker, a liquidity pill, price and coloured change on the right. */
@Composable
private fun TokenListRow(hit: SearchHit, onClick: () -> Unit, onQuickBag: () -> Unit) {
    val haptic = rememberTap()
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenLogo(hit.imageUrl, hit.symbol ?: "?", 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text((hit.symbol ?: "?").uppercase(), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("LIQ ${Fmt.usd(hit.liquidityUsd)}")
                Spacer(Modifier.width(6.dp))
                Text(hit.name ?: "", color = LB.Muted, fontSize = 12.sp, maxLines = 1)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.usd(hit.priceUsd), fontWeight = FontWeight.Medium)
            ChangeText(hit.change24hPct)
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(LB.GoldSoft)
                .clickable { haptic(); onQuickBag() }.padding(horizontal = 10.dp, vertical = 6.dp),
        ) { Text("+ Bag", color = LB.Gold, style = MaterialTheme.typography.labelLarge) }
    }
}

// ---------------------------------------------------------------- Token -> open paper bag (Jumper-style single card)

@Composable
fun TokenScreen(
    state: TokenState,
    walletConnected: Boolean,
    onOpen: (TokenDetail, Double, Double, Double) -> Unit,
    onReviewBuy: (TokenDetail, Double, Double, Double) -> Unit,
    onConnect: () -> Unit,
    onBack: () -> Unit,
) {
    var real by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(100.0) }
    var tp by remember { mutableStateOf(10.0) }
    var sl by remember { mutableStateOf(10.0) }
    val haptic = rememberTap()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val t = state.token
        Header((t?.symbol ?: "Token").uppercase(), onBack)
        when {
            state.loading -> TokenSkeleton()
            state.error != null -> Text(state.error, color = LB.Red, modifier = Modifier.padding(16.dp))
            t != null -> Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TokenLogo(t.imageUrl, t.symbol ?: "?", 52.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(t.name ?: "", color = LB.Muted)
                        Text(Fmt.usd(t.priceUsd), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                PriceChart(state.candles)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("LIQ ${Fmt.usd(t.liquidityUsd)}")
                    Pill("VOL ${Fmt.usd(t.volume24hUsd)}")
                    Pill("MC ${Fmt.usd(t.marketCapUsd ?: t.fdvUsd)}")
                }

                // The trade card: one panel, presets instead of typing, one contextual button.
                Card {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(LB.SurfaceHi).padding(4.dp),
                        ) {
                            listOf(false to "Paper", true to "Real · SOL").forEach { (isReal, label) ->
                                val on = real == isReal
                                Box(
                                    Modifier.weight(1f).clip(RoundedCornerShape(50))
                                        .background(if (on) LB.Gold else LB.SurfaceHi)
                                        .clickable { haptic(); real = isReal }.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text(label, fontWeight = FontWeight.SemiBold, color = if (on) LB.OnGold else LB.Muted) }
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LB.SurfaceHi).padding(14.dp),
                        ) {
                            Text(if (real) "You spend (in SOL)" else "You put in", color = LB.Muted, fontSize = 12.sp)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(Fmt.usd(size), style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
                                Row(
                                    Modifier.clip(RoundedCornerShape(50)).background(LB.Bg).padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TokenLogo(t.imageUrl, t.symbol ?: "?", 22.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text((t.symbol ?: "?").uppercase(), fontWeight = FontWeight.SemiBold)
                                }
                            }
                            val price = t.priceUsd
                            Text(
                                if (price != null && price > 0) "≈ ${Fmt.amount(size / price)} ${(t.symbol ?: "").uppercase()}" else "No live price",
                                color = LB.Muted, fontSize = 13.sp,
                            )
                        }
                        ChipRow(listOf(10.0, 25.0, 50.0, 100.0, 250.0), size, { "\$" + it.toInt() }) { haptic(); size = it }
                        Text("Take profit", color = LB.Muted, fontSize = 12.sp)
                        ChipRow(listOf(5.0, 10.0, 25.0, 50.0, 100.0), tp, { "+${it.toInt()}%" }, LB.Green) { haptic(); tp = it }
                        Text("Stop loss", color = LB.Muted, fontSize = 12.sp)
                        ChipRow(listOf(5.0, 10.0, 20.0, 30.0, 50.0), sl, { "−${it.toInt()}%" }, LB.Red) { haptic(); sl = it }
                        t.priceUsd?.let { p ->
                            PnlBar(p, p, tp, sl)
                        }
                        val needsWallet = real && !walletConnected
                        Button(
                            onClick = {
                                haptic()
                                when {
                                    needsWallet -> onConnect()
                                    real -> onReviewBuy(t, size, tp, sl)
                                    else -> onOpen(t, size, tp, sl)
                                }
                            },
                            enabled = t.priceUsd != null,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = LB.Gold),
                        ) {
                            Text(
                                when {
                                    t.priceUsd == null -> "No live price right now"
                                    needsWallet -> "Connect wallet to trade"
                                    real -> "Review buy"
                                    else -> "Open & pin Live Update"
                                },
                                fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                            )
                        }
                        Text(
                            if (real) "Real swap from SOL via Jupiter, signed in your wallet. The bag goes live as soon as it confirms."
                            else "Simulated at the live CoinGecko price. No funds move.",
                            color = LB.Muted, fontSize = 12.sp,
                        )
                    }
                }

                Card {
                    Column {
                        Text("Safety check", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        t.safety.gtScore?.let { Fact("GT Score", "%.0f / 100".format(it)) }
                        val mintOk = t.safety.mintAuthority.isNullOrBlank() || t.safety.mintAuthority == "no"
                        val freezeOk = t.safety.freezeAuthority.isNullOrBlank() || t.safety.freezeAuthority == "no"
                        Fact("Mint authority", if (mintOk) "Revoked" else "Active", if (mintOk) LB.Green else LB.Gold)
                        Fact("Freeze authority", if (freezeOk) "Revoked" else "Active", if (freezeOk) LB.Green else LB.Gold)
                        t.safety.top10Pct?.let { Fact("Top 10 holders", "%.1f%%".format(it), if (it > 50) LB.Gold else LB.Text) }
                        t.safety.holders?.let { Fact("Holders", Fmt.amount(it)) }
                        Spacer(Modifier.height(6.dp))
                        Attribution()
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' }) },
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

// ---------------------------------------------------------------- Bag detail

/** The result of a closed bag, in the same words as the Live Update's result card. */
@Composable
private fun ClosedResult(bag: Bag, exit: Double, usd: Double) {
    val outcome = com.castlemints.livebags.data.CloseWords.outcome(usd)
    val tint = when (outcome) {
        com.castlemints.livebags.data.CloseWords.Outcome.PROFIT -> LB.Green
        com.castlemints.livebags.data.CloseWords.Outcome.LOSS -> LB.Red
        else -> LB.Text
    }
    val why = when (bag.closeReason) {
        CloseReason.TAKE_PROFIT -> " at take-profit"
        CloseReason.STOP_LOSS -> " at stop-loss"
        else -> ""
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LB.Surface).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(com.castlemints.livebags.data.CloseWords.headline(outcome), style = MaterialTheme.typography.titleMedium, color = tint)
            Text("${bag.symbol} bag closed$why at ${Fmt.usd(exit)}.", style = MaterialTheme.typography.bodySmall, color = LB.Muted)
        }
    }
}

/** Placeholder for the token page while it loads: same shapes, no spinner. */
@Composable
private fun TokenSkeleton() {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SkeletonBox(Modifier.size(52.dp), androidx.compose.foundation.shape.CircleShape)
            Spacer(Modifier.width(12.dp))
            Column {
                SkeletonBox(Modifier.width(90.dp).height(13.dp))
                Spacer(Modifier.height(8.dp))
                SkeletonBox(Modifier.width(150.dp).height(26.dp))
            }
        }
        SkeletonBox(Modifier.fillMaxWidth().height(180.dp), RoundedCornerShape(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { SkeletonBox(Modifier.width(78.dp).height(20.dp), RoundedCornerShape(6.dp)) }
        }
        SkeletonBox(Modifier.fillMaxWidth().height(320.dp), RoundedCornerShape(16.dp))
    }
}

@Composable
fun BagDetailScreen(
    bag: Bag?,
    price: Double?,
    candles: List<Candle>,
    onTogglePin: (Bag) -> Unit,
    onClose: (Bag) -> Unit,
    onSell: (Bag) -> Unit,
    onDelete: (Bag) -> Unit,
    onViewTx: (String) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header(bag?.symbol ?: "Bag", onBack)
        if (bag == null) {
            Text("This bag no longer exists.", color = LB.Muted, modifier = Modifier.padding(16.dp))
            return@Column
        }
        val p = (if (bag.isOpen) price ?: bag.lastPriceUsd else bag.closedPriceUsd) ?: bag.entryPriceUsd
        val pct = BagMath.pnlPct(bag.entryPriceUsd, p)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val usd = BagMath.pnlUsd(bag.entryPriceUsd, p, bag.amountTokens)
            if (!bag.isOpen) ClosedResult(bag, p, usd)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TokenLogo(bag.logoUrl, bag.symbol, 48.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    RollingText(BagMath.signedPct(pct), pct, MaterialTheme.typography.headlineLarge, LB.pnl(pct))
                    RollingText(Fmt.signedUsd(usd), usd, MaterialTheme.typography.titleSmall, LB.pnl(pct))
                }
                // The bag itself: fuller toward take-profit, slumped toward stop-loss.
                LiveBagsy(
                    pnlPct = pct,
                    fullness = BagMath.fullness(bag.entryPriceUsd, p, bag.takeProfitPct, bag.stopLossPct),
                    size = 60.dp,
                )
            }
            if (bag.isOpen) PnlBar(bag.entryPriceUsd, p, bag.takeProfitPct, bag.stopLossPct)
            PriceChart(
                candles,
                entry = bag.entryPriceUsd,
                tp = BagMath.takeProfitPrice(bag.entryPriceUsd, bag.takeProfitPct),
                sl = BagMath.stopLossPrice(bag.entryPriceUsd, bag.stopLossPct),
            )
            Card {
                Column {
                    Fact("Mode", if (bag.mode == BagMode.PAPER) "Paper (simulated)" else "Wallet (read-only)")
                    Fact("Price now", Fmt.usd(p))
                    Fact("Entry" + if (bag.entryEstimated) " (estimated)" else "", Fmt.usd(bag.entryPriceUsd))
                    Fact("Size", "${Fmt.amount(bag.amountTokens)} ${bag.symbol} · ${Fmt.usd(bag.sizeUsd)}")
                    Fact("Take-profit", "+${bag.takeProfitPct}% · ${Fmt.usd(BagMath.takeProfitPrice(bag.entryPriceUsd, bag.takeProfitPct))}", LB.Green)
                    Fact("Stop-loss", "−${bag.stopLossPct}% · ${Fmt.usd(BagMath.stopLossPrice(bag.entryPriceUsd, bag.stopLossPct))}", LB.Red)
                    Fact("Token", Fmt.shortAddress(bag.mint))
                    bag.openTxSig?.let { sig ->
                        Row(Modifier.fillMaxWidth().clickable { onViewTx(sig) }) { Fact("Buy transaction", Fmt.shortAddress(sig) + " ↗", LB.Gold) }
                    }
                    bag.closeTxSig?.let { sig ->
                        Row(Modifier.fillMaxWidth().clickable { onViewTx(sig) }) { Fact("Sell transaction", Fmt.shortAddress(sig) + " ↗", LB.Gold) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Attribution(extra = "PnL and targets calculated by LiveBags")
                }
            }
            if (bag.isOpen) {
                // One gesture closes a bag everywhere in the app: press and hold, the zipper runs, it shuts.
                if (bag.mode == BagMode.PAPER) {
                    HoldToZip("Hold to zip & close", onZipped = { onClose(bag) })
                } else {
                    // A wallet bag's hold opens the sell review; the wallet still asks before anything is sold.
                    HoldToZip("Hold to zip & sell", onZipped = { onSell(bag) })
                }
                if (bag.pinned) {
                    OutlinedButton(onClick = { onTogglePin(bag) }, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text("Unpin Live Update", color = LB.Text)
                    }
                } else {
                    Button(onClick = { onTogglePin(bag) }, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text("Pin as Live Update")
                    }
                }
                if (bag.mode != BagMode.PAPER) {
                    TextButton(onClick = { onClose(bag) }, modifier = Modifier.fillMaxWidth()) { Text("Stop tracking (keep tokens)", color = LB.Muted) }
                }
            } else {
                TextButton(onClick = { onDelete(bag) }, modifier = Modifier.fillMaxWidth()) { Text("Delete from history", color = LB.Muted) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------------------------------------------------------------- Import from wallet

@Composable
fun ImportScreen(
    state: ImportState,
    wallet: WalletState,
    onConnect: () -> Unit,
    onImport: (Holding, Double, Double) -> Unit,
    onBack: () -> Unit,
) {
    var tp by remember { mutableStateOf("20") }
    var sl by remember { mutableStateOf("15") }
    Column(Modifier.fillMaxSize()) {
        Header("Track my wallet", onBack)
        if (wallet.address == null) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Connect your wallet to pick a token you hold. LiveBags only reads balances.", color = LB.Muted)
                SeekerConnectButton(onClick = onConnect, enabled = !wallet.busy)
            }
            return@Column
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("Take-profit %", tp, { tp = it }, Modifier.weight(1f))
            NumberField("Stop-loss %", sl, { sl = it }, Modifier.weight(1f))
        }
        state.error?.let { Text(it, color = LB.Red, modifier = Modifier.padding(16.dp)) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Spacer(Modifier.height(8.dp)) }
            if (state.loading && state.holdings.isEmpty()) items(5) { SkeletonRow() }
            items(state.holdings, key = { it.address }) { h ->
                val avg = state.pnl[h.address]?.averageBuyPriceUsd
                Card(
                    Modifier.padding(horizontal = 16.dp).clickable {
                        val tpV = tp.toDoubleOrNull() ?: 20.0
                        val slV = (sl.toDoubleOrNull() ?: 15.0).coerceIn(1.0, 99.0)
                        onImport(h, tpV, slV)
                    },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TokenLogo(null, h.symbol ?: "?")
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(h.symbol ?: "?", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (avg != null) "Avg buy ${Fmt.usd(avg)}" else "No buy history · entry = today's price",
                                color = LB.Muted, fontSize = 12.sp,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Fmt.usd(h.valueUsd))
                            Text(Fmt.usd(h.priceUsd), color = LB.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (state.holdings.isNotEmpty()) item { Attribution(Modifier.padding(16.dp)) }
        }
    }
}

private fun fmtStep(v: Double): String =
    (if (v == Math.floor(v)) v.toInt().toString() else java.math.BigDecimal(v).round(java.math.MathContext(3)).stripTrailingZeros().toPlainString()) + "%"

/** 1% / 5% / 25% / 50% / 100% presets plus a Custom chip that takes any value. */
@Composable
private fun StepPicker(selected: Double, onSelect: (Double) -> Unit) {
    val opts = com.castlemints.livebags.haptics.Haptics.STEP_OPTIONS
    val isCustom = opts.none { it == selected }
    var editing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        opts.forEach { v ->
            val on = v == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50))
                    .background(if (on) LB.GoldSoft else LB.SurfaceHi)
                    .clickable { onSelect(v) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(fmtStep(v), color = if (on) LB.Gold else LB.Text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, fontSize = 13.sp) }
        }
        Box(
            Modifier.weight(1.4f).clip(RoundedCornerShape(50))
                .background(if (isCustom) LB.GoldSoft else LB.SurfaceHi)
                .clickable { editing = true }.padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (isCustom) fmtStep(selected) else "Custom",
                color = if (isCustom) LB.Gold else LB.Text,
                fontWeight = if (isCustom) FontWeight.SemiBold else FontWeight.Normal, fontSize = 13.sp,
            )
        }
    }
    if (editing) {
        var text by remember { mutableStateOf(if (isCustom) fmtStep(selected).removeSuffix("%") else "") }
        val value = text.toDoubleOrNull()
        val H = com.castlemints.livebags.haptics.Haptics
        val valid = value != null && value >= H.MIN_STEP && value <= H.MAX_STEP
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { editing = false },
            containerColor = LB.Surface,
            title = { Text("Custom step") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Vibrate each time a live bag moves by this much.", color = LB.Muted, fontSize = 13.sp)
                    OutlinedTextField(
                        value = text,
                        onValueChange = { v -> text = v.filter { it.isDigit() || it == '.' }.take(6) },
                        suffix = { Text("%") },
                        singleLine = true,
                        isError = text.isNotEmpty() && !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    if (text.isNotEmpty() && !valid) Text("Enter a value from 0.1 to 100", color = LB.Red, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { if (valid) { onSelect(value!!); editing = false } }, enabled = valid) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel", color = LB.Muted) } },
        )
    }
}

/** Gold "Seeker verified" pill shown when the wallet holds a Seeker Genesis Token. */
@Composable
fun SeekerBadge(memberNumber: Int?, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(androidx.compose.ui.graphics.Color(0xFF3B2A06), androidx.compose.ui.graphics.Color(0xFF1A1330)),
                ),
                androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("✦", color = LB.Gold, fontSize = 20.sp)
        Column {
            Text(
                "Seeker verified" + (memberNumber?.let { " · Genesis #$it" } ?: ""),
                color = LB.Gold, style = MaterialTheme.typography.titleSmall,
            )
            Text("Seeker perk: 5 live bags on your lock screen", color = LB.Muted, fontSize = 12.sp)
        }
    }
}


/** How a bag closes from its Live Update: two taps to confirm (default) or one tap for speed. */
@Composable
private fun CloseTapsCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val Z = com.castlemints.livebags.live.ZipState
    var taps by remember { mutableStateOf(Z.taps(ctx)) }
    Card(Modifier.padding(horizontal = 16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Close from the Live Update", fontWeight = FontWeight.SemiBold)
            Text(
                if (taps == com.castlemints.livebags.live.ZipState.Taps.TWO) "Tap Bagsy or Close bag once to zip halfway, then again to zip shut and close. You feel a buzz on each tap, so a stray tap in your pocket can't close a trade."
                else "One tap on Bagsy or Close bag zips the bag shut and closes it, with one buzz that runs all the way to the close.",
                color = LB.Muted, fontSize = 13.sp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(com.castlemints.livebags.live.ZipState.Taps.TWO to "Two taps · safer", com.castlemints.livebags.live.ZipState.Taps.ONE to "One tap · faster").forEach { (opt, label) ->
                    val on = taps == opt
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(50))
                            .background(if (on) LB.GoldSoft else LB.SurfaceHi)
                            .clickable { taps = opt; Z.setTaps(ctx, opt); com.castlemints.livebags.live.BagTrackerService.sync(ctx) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(label, color = if (on) LB.Gold else LB.Text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, fontSize = 13.sp) }
                }
            }
        }
    }
}
