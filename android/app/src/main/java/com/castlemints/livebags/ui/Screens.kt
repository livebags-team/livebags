package com.castlemints.livebags.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.castlemints.livebags.data.TokenDetail
import com.castlemints.livebags.ui.theme.LB
import com.solanamobile.seekerconnect.compose.SeekerConnectButton

/** Live Update readiness, computed by the activity. */
data class LiveStatus(val notificationsOn: Boolean, val promotionAllowed: Boolean?)

@Composable
private fun Header(title: String, onBack: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            TextButton(onClick = onBack) { Text("‹ Back", color = LB.Muted) }
            Spacer(Modifier.width(4.dp))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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
    onNewPaperBag: () -> Unit,
    onImport: () -> Unit,
    onOpenBag: (Bag) -> Unit,
    onEnableNotifications: () -> Unit,
    onEnableLiveUpdates: () -> Unit,
    hapticsOn: Boolean,
    onToggleHaptics: (Boolean) -> Unit,
    onFeel: () -> Unit,
    onPreviewDesk: () -> Unit,
    onDeskSettings: () -> Unit,
) {
    val open = bags.filter { it.isOpen }.sortedWith(compareByDescending<Bag> { it.pinned }.thenByDescending { it.openedAt })
    val closed = bags.filter { !it.isOpen }.sortedByDescending { it.closedAt ?: 0 }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Header("LiveBags") {
                if (wallet.address != null) {
                    TextButton(onClick = onDisconnect) { Text(Fmt.shortAddress(wallet.address), color = LB.Muted) }
                }
            }
        }
        if (wallet.address == null) {
            item {
                Row(Modifier.padding(horizontal = 16.dp)) {
                    SeekerConnectButton(onClick = onConnect, enabled = !wallet.busy)
                }
            }
        }
        item {
            Text(
                "Pin a bag and its PnL lives in your status bar and on your lock screen.",
                color = LB.Muted,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        if (!live.notificationsOn || live.promotionAllowed == false) {
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    Column {
                        Text("Live Updates are off", color = LB.Amber, fontWeight = FontWeight.Bold)
                        Text(
                            if (!live.notificationsOn) "Allow notifications so your bags can show live PnL."
                            else "Turn on Live Updates for LiveBags so your PnL shows as a status-bar chip.",
                            color = LB.Muted,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = if (!live.notificationsOn) onEnableNotifications else onEnableLiveUpdates) {
                            Text(if (!live.notificationsOn) "Allow notifications" else "Turn on Live Updates")
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onNewPaperBag, modifier = Modifier.weight(1f)) { Text("New paper bag") }
                OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) { Text("Track my wallet") }
            }
        }
        if (open.isEmpty()) {
            item {
                Card(Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        "No open bags yet. Start a paper bag on any Solana token (no funds needed), or track a token your wallet holds.",
                        color = LB.Muted,
                    )
                }
            }
        } else {
            item { SectionTitle("Open · ${open.count { it.pinned }}/${BagStore.MAX_PINNED} live") }
            items(open, key = { it.id }) { bag -> BagRow(bag, quotes[bag.mint]?.priceUsd ?: bag.lastPriceUsd, onOpenBag) }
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
                            Text("Haptic ticker", fontWeight = FontWeight.Bold)
                            Text(
                                "Feel each 1% move of a live bag: a rise-and-click up, a fall-and-thud down, ticks near take-profit, thuds near stop-loss.",
                                color = LB.Muted, fontSize = 13.sp,
                            )
                        }
                        androidx.compose.material3.Switch(checked = hapticsOn, onCheckedChange = onToggleHaptics)
                    }
                    OutlinedButton(onClick = onFeel, enabled = open.isNotEmpty()) { Text("Feel my bags now") }
                    Text("Tip: add the \"Feel my bags\" tile to Quick Settings to check your PnL without looking.", color = LB.Muted, fontSize = 12.sp)
                }
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Desk mode", fontWeight = FontWeight.Bold)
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
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        color = LB.Muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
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
                        Text(bag.symbol, fontWeight = FontWeight.Bold)
                        if (bag.pinned) Text("  ● LIVE", color = LB.Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        (if (bag.mode == BagMode.PAPER) "Paper" else "Wallet") + " · " + Fmt.usd(p),
                        color = LB.Muted, fontSize = 13.sp,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(BagMath.signedPct(pct), color = LB.pnl(pct), fontWeight = FontWeight.Bold)
                    Text(Fmt.signedUsd(BagMath.pnlUsd(bag.entryPriceUsd, p, bag.amountTokens)), color = LB.pnl(pct), fontSize = 13.sp)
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

// ---------------------------------------------------------------- Search

@Composable
fun SearchScreen(state: SearchState, onQuery: (String) -> Unit, onPick: (String) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Header("Pick a token", onBack)
        OutlinedTextField(
            value = state.query,
            onValueChange = onQuery,
            placeholder = { Text("Name, ticker or token address") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (state.loading) CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
        state.error?.let { Text(it, color = LB.Red, modifier = Modifier.padding(16.dp)) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Spacer(Modifier.height(8.dp)) }
            items(state.results, key = { it.address }) { hit ->
                Card(Modifier.padding(horizontal = 16.dp).clickable { onPick(hit.address) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TokenLogo(hit.imageUrl, hit.symbol ?: "?")
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(hit.symbol ?: "?", fontWeight = FontWeight.Bold)
                            Text(hit.name ?: Fmt.shortAddress(hit.address), color = LB.Muted, fontSize = 13.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Fmt.usd(hit.priceUsd))
                            Text("Liq ${Fmt.usd(hit.liquidityUsd)}", color = LB.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (state.results.isNotEmpty()) item { Attribution(Modifier.padding(16.dp)) }
        }
    }
}

// ---------------------------------------------------------------- Token -> open paper bag

@Composable
fun TokenScreen(state: TokenState, onOpen: (TokenDetail, Double, Double, Double) -> Unit, onBack: () -> Unit) {
    var size by remember { mutableStateOf("100") }
    var tp by remember { mutableStateOf("10") }
    var sl by remember { mutableStateOf("10") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val t = state.token
        Header(t?.symbol ?: "Token", onBack)
        when {
            state.loading -> CircularProgressIndicator(Modifier.padding(32.dp).align(Alignment.CenterHorizontally))
            state.error != null -> Text(state.error, color = LB.Red, modifier = Modifier.padding(16.dp))
            t != null -> Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TokenLogo(t.imageUrl, t.symbol ?: "?", 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(t.name ?: "", color = LB.Muted)
                        Text(Fmt.usd(t.priceUsd), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    }
                }
                PriceChart(state.candles)
                Card {
                    Column {
                        Fact("Liquidity", Fmt.usd(t.liquidityUsd))
                        Fact("24h volume", Fmt.usd(t.volume24hUsd))
                        Fact("Market cap", Fmt.usd(t.marketCapUsd ?: t.fdvUsd))
                        t.safety.gtScore?.let { Fact("GT Score", "%.0f / 100".format(it)) }
                        Fact(
                            "Mint authority",
                            if (t.safety.mintAuthority.isNullOrBlank() || t.safety.mintAuthority == "no") "Revoked" else "Active",
                            if (t.safety.mintAuthority.isNullOrBlank() || t.safety.mintAuthority == "no") LB.Green else LB.Amber,
                        )
                        Fact(
                            "Freeze authority",
                            if (t.safety.freezeAuthority.isNullOrBlank() || t.safety.freezeAuthority == "no") "Revoked" else "Active",
                            if (t.safety.freezeAuthority.isNullOrBlank() || t.safety.freezeAuthority == "no") LB.Green else LB.Amber,
                        )
                        t.safety.top10Pct?.let { Fact("Top 10 holders", "%.1f%%".format(it), if (it > 50) LB.Amber else LB.Text) }
                        Spacer(Modifier.height(6.dp))
                        Attribution()
                    }
                }
                Text("Open a paper bag", fontWeight = FontWeight.Bold)
                Text("Simulated at the live price. No funds move.", color = LB.Muted, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Size ($)", size, { size = it }, Modifier.weight(1f))
                    NumberField("Take-profit %", tp, { tp = it }, Modifier.weight(1f))
                    NumberField("Stop-loss %", sl, { sl = it }, Modifier.weight(1f))
                }
                val sizeV = size.toDoubleOrNull()
                val tpV = tp.toDoubleOrNull()
                val slV = sl.toDoubleOrNull()
                val valid = sizeV != null && sizeV > 0 && tpV != null && tpV > 0 && slV != null && slV > 0 && slV < 100
                Button(
                    onClick = { onOpen(t, sizeV!!, tpV!!, slV!!) },
                    enabled = valid && t.priceUsd != null,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LB.Green),
                ) { Text("Open & pin Live Update", fontWeight = FontWeight.Bold) }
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

@Composable
fun BagDetailScreen(
    bag: Bag?,
    price: Double?,
    candles: List<Candle>,
    onTogglePin: (Bag) -> Unit,
    onClose: (Bag) -> Unit,
    onDelete: (Bag) -> Unit,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                TokenLogo(bag.logoUrl, bag.symbol, 48.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(BagMath.signedPct(pct), color = LB.pnl(pct), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Text(Fmt.signedUsd(BagMath.pnlUsd(bag.entryPriceUsd, p, bag.amountTokens)), color = LB.pnl(pct))
                }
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
                    Spacer(Modifier.height(6.dp))
                    Attribution(extra = "PnL and targets calculated by LiveBags")
                }
            }
            if (bag.isOpen) {
                Button(
                    onClick = { onTogglePin(bag) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (bag.pinned) LB.SurfaceHi else LB.Green),
                ) { Text(if (bag.pinned) "Unpin Live Update" else "Pin as Live Update", fontWeight = FontWeight.Bold) }
                if (bag.mode == BagMode.PAPER) {
                    OutlinedButton(onClick = { onClose(bag) }, modifier = Modifier.fillMaxWidth()) { Text("Close paper bag at live price") }
                } else {
                    OutlinedButton(onClick = { onClose(bag) }, modifier = Modifier.fillMaxWidth()) { Text("Stop tracking") }
                }
            } else {
                OutlinedButton(onClick = { onDelete(bag) }, modifier = Modifier.fillMaxWidth()) { Text("Delete from history") }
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
        if (state.loading) CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
        state.error?.let { Text(it, color = LB.Red, modifier = Modifier.padding(16.dp)) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Spacer(Modifier.height(8.dp)) }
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
                            Text(h.symbol ?: "?", fontWeight = FontWeight.Bold)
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
