package com.castlemints.livebags.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.castlemints.livebags.TradeState
import com.castlemints.livebags.data.Fmt
import com.castlemints.livebags.ui.theme.LB

/** Jumper-style review: what you pay, what you get, impact and route, then one button that opens the wallet. */
@Composable
fun TradeSheet(state: TradeState, onConfirm: () -> Unit, onDismiss: () -> Unit, onViewTx: (String) -> Unit) {
    if (state == TradeState.Idle) return
    val haptic = rememberTap()
    Dialog(onDismissRequest = { if (state !is TradeState.Working) onDismiss() }) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(LB.Surface).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (state) {
                is TradeState.Working -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 14.dp), color = LB.Gold)
                        Text(state.message, fontWeight = FontWeight.Medium)
                    }
                }
                is TradeState.Review -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TokenLogo(state.logoUrl, state.symbol, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(if (state.isBuy) "Buy ${state.symbol}" else "Sell ${state.symbol}", fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                    }
                    Panel("You pay", state.payText)
                    Panel("You receive", state.receiveText)
                    Column {
                        state.minReceiveText?.let { Fact("Minimum received", it) }
                        Fact(
                            "Price impact",
                            state.priceImpactPct?.let { "%.2f%%".format(it) } ?: "—",
                            if ((state.priceImpactPct ?: 0.0) >= 2) LB.Gold else LB.Text,
                        )
                        Fact("Route", state.route.joinToString(" → ").ifEmpty { "Jupiter" })
                        Fact("Slippage", "1%")
                    }
                    state.warning?.let { Text(it, color = LB.Gold, fontSize = 13.sp) }
                    Button(
                        onClick = { haptic(); onConfirm() },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (state.isBuy) LB.Gold else LB.Red, contentColor = if (state.isBuy) LB.OnGold else androidx.compose.ui.graphics.Color.White),
                    ) { Text(if (state.isBuy) "Buy with Seeker wallet" else "Sell with Seeker wallet", fontWeight = FontWeight.SemiBold) }
                    Text(
                        "Real swap on Solana mainnet via Jupiter. Your wallet shows the exact transaction before you approve.",
                        color = LB.Muted, fontSize = 12.sp,
                    )
                    TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Cancel", color = LB.Muted) }
                }
                is TradeState.Done -> {
                    Text(if (state.isBuy) "Bought. Your bag is live." else "Sold. Bag closed.", fontWeight = FontWeight.SemiBold, fontSize = 20.sp, color = LB.Green)
                    Text("Transaction ${Fmt.shortAddress(state.signature)}", color = LB.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onDismiss, shape = RoundedCornerShape(50)) { Text("Done") }
                        TextButton(onClick = { onViewTx(state.signature) }) { Text("View on Solscan") }
                    }
                }
                is TradeState.Failed -> {
                    Text("Trade didn't go through", fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = LB.Red)
                    Text(state.message, color = LB.Text)
                    Button(onClick = onDismiss, shape = RoundedCornerShape(50)) { Text("Close") }
                }
                TradeState.Idle -> Unit
            }
        }
    }
}

@Composable
private fun Panel(label: String, value: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LB.SurfaceHi).padding(14.dp)) {
        Text(label, color = LB.Muted, fontSize = 12.sp)
        Text(value, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
    }
}
