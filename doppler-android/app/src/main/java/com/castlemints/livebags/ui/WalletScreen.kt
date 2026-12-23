package com.castlemints.livebags.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.castlemints.livebags.WalletState
import com.castlemints.livebags.data.Fmt
import com.castlemints.livebags.live.ZipState
import com.castlemints.livebags.trade.TradeMath
import com.castlemints.livebags.ui.theme.LB

/**
 * The LiveBags wallet: the Base key on this phone that lets a bag sell from the lock screen. Shows where
 * to send ETH for gas, where sale proceeds go (the user's main wallet), and the lock-screen settings.
 */
@Composable
fun WalletScreen(
    wallet: WalletState,
    taps: ZipState.Taps,
    onMake: () -> Unit,
    onRefresh: () -> Unit,
    onPayout: (String?) -> Unit,
    onFingerprint: (Boolean) -> Unit,
    onAutoSell: (Boolean) -> Unit,
    onTaps: (Boolean) -> Unit,
    onWithdraw: () -> Unit,
    onExport: () -> Unit,
    onCopy: (String) -> Unit,
    onViewAddress: (String) -> Unit,
    onBack: () -> Unit,
) {
    var oneTap by remember { mutableStateOf(taps == ZipState.Taps.ONE) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Back", color = LB.Muted) }
            Spacer(Modifier.width(4.dp))
            Text("LiveBags wallet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (wallet.address != null) TextButton(onClick = onRefresh) { Text("Refresh", color = LB.Gold) }
        }
        val addr = wallet.address
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (addr == null) {
                Card {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Sell from your lock screen", fontWeight = FontWeight.SemiBold)
                        Text(
                            "A LiveBags wallet is a Base wallet that lives only on this phone. It holds the bags you buy here and a little ETH for gas, so two taps on Bagsy can sell a bag right on the lock screen, with no unlock and no other app. What a sale brings back goes to your main wallet.",
                            color = LB.Muted, fontSize = 13.sp,
                        )
                        Button(onClick = onMake, colors = ButtonDefaults.buttonColors(containerColor = LB.Gold, contentColor = LB.OnGold)) { Text("Make my LiveBags wallet") }
                    }
                }
                return@Column
            }
            Card {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Address on Base", color = LB.Muted, fontSize = 12.sp)
                    Text(addr, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onCopy(addr) }) { Text("Copy", color = LB.Gold) }
                        OutlinedButton(onClick = { onViewAddress(addr) }) { Text("Basescan", color = LB.Gold) }
                    }
                    val eth = wallet.ethWei?.let { TradeMath.eth(it) }
                    Fact("ETH for gas and buys", eth?.let { TradeMath.ethText(it) + (wallet.ethUsd?.let { u -> "  (${Fmt.usd(it * u)})" } ?: "") } ?: "…")
                    Text("Send ETH on Base to this address from your main wallet. A sale costs a few cents of gas on Base.", color = LB.Muted, fontSize = 12.sp)
                }
            }
            PayoutCard(wallet.payout, onPayout)
            Card {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("On the lock screen", fontWeight = FontWeight.SemiBold)
                    Toggle("One tap to sell", "Off: tap Bagsy, then tap again within 6 seconds (safer in a pocket).", oneTap) { oneTap = it; onTaps(it) }
                    Toggle("Fingerprint to sell", "Ask for a fingerprint or the screen lock before the sale is signed.", wallet.fingerprintToSell, onFingerprint)
                    Toggle("Sell at my targets", "Sell automatically, from the phone, the moment take-profit or stop-loss is hit.", wallet.autoSell, onAutoSell)
                }
            }
            Card {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Move funds out", fontWeight = FontWeight.SemiBold)
                    Button(
                        onClick = onWithdraw, enabled = !wallet.busy && wallet.payout != null,
                        colors = ButtonDefaults.buttonColors(containerColor = LB.Gold, contentColor = LB.OnGold),
                    ) { Text(if (wallet.payout == null) "Add your main wallet to send ETH out" else "Send all ETH to ${Fmt.shortAddress(wallet.payout)}") }
                    OutlinedButton(onClick = onExport) { Text("Back up the key", color = LB.Gold) }
                    Text("The key never leaves this phone unless you back it up. Uninstalling the app deletes it, so move funds out or back it up first.", color = LB.Muted, fontSize = 12.sp)
                }
            }
            wallet.message?.let { Text(it, color = LB.Muted, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun PayoutCard(payout: String?, onPayout: (String?) -> Unit) {
    var text by remember(payout) { mutableStateOf(payout ?: "") }
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Where sales pay out", fontWeight = FontWeight.SemiBold)
            Text("Your main wallet on Base. Each lock-screen sale sends its ETH straight there, so this phone only keeps the bags.", color = LB.Muted, fontSize = 12.sp)
            OutlinedTextField(
                value = text, onValueChange = { text = it.trim() }, singleLine = true,
                label = { Text("0x… main wallet") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onPayout(text) }, enabled = text != (payout ?: ""), colors = ButtonDefaults.buttonColors(containerColor = LB.Gold, contentColor = LB.OnGold)) { Text("Save") }
                if (payout != null) TextButton(onClick = { onPayout(null) }) { Text("Keep sales here instead", color = LB.Muted) }
            }
        }
    }
}

@Composable
private fun Toggle(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(sub, color = LB.Muted, fontSize = 12.sp)
        }
        Switch(checked = on, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = LB.Gold))
    }
}
