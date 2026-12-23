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
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asImageBitmap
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
    Dialog(onDismissRequest = { if (state !is TradeState.Working && !(state is TradeState.Zipping && !state.done && !state.failed)) onDismiss() }) {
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
                        Fact("Route", state.route.joinToString(" → ").ifEmpty { "Doppler pool" })
                        Fact("Slippage", "up to 3%")
                    }
                    state.warning?.let { Text(it, color = LB.Gold, fontSize = 13.sp) }
                    Button(
                        onClick = { haptic(); onConfirm() },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (state.isBuy) LB.Gold else LB.Red, contentColor = if (state.isBuy) LB.OnGold else androidx.compose.ui.graphics.Color.White),
                    ) { Text(if (state.isBuy) "Buy from my LiveBags wallet" else "Sell from my LiveBags wallet", fontWeight = FontWeight.SemiBold) }
                    Text(
                        "Real trade on Base through this token's own Doppler pool. Your phone signs it; nothing else sees the key.",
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
                is TradeState.Zipping -> ZipSheetContent(state, onDismiss, onViewTx)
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

/** Zip-to-sell: a big Bagsy whose zipper follows the sale, then the real result. */
@Composable
private fun ZipSheetContent(state: TradeState.Zipping, onDismiss: () -> Unit, onViewTx: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val zip by androidx.compose.animation.core.animateFloatAsState(
        targetValue = state.zip,
        animationSpec = androidx.compose.animation.core.tween(if (state.done) 700 else 450),
        label = "zip",
    )
    val sizePx = with(androidx.compose.ui.platform.LocalDensity.current) { 180.dp.roundToPx() }
    val bmp = androidx.compose.runtime.remember(zip, state.done) {
        com.castlemints.livebags.live.NotificationArt.zipBagsy(ctx, if (state.profit) 6.0 else -1.0, zip, state.done, sizePx)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        androidx.compose.foundation.Image(
            bitmap = bmp.asImageBitmap(), contentDescription = "Bagsy",
            modifier = Modifier.width(180.dp).height(199.dp),
        )
        Spacer(Modifier.height(12.dp))
        val color = when {
            state.failed -> LB.Red
            state.done && state.profit -> LB.Green
            state.done -> LB.Text
            else -> LB.Gold
        }
        Text(state.stage, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = color)
        state.title?.let { Text(it, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = LB.Text, modifier = Modifier.padding(top = 4.dp)) }
        state.detail?.let { Text(it, color = LB.Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
        if (!state.done && !state.failed) {
            Text("${state.symbol} · selling what your wallet holds", color = LB.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
        if (state.done || state.failed) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 14.dp)) {
                state.signature?.let { sig -> TextButton(onClick = { onViewTx(sig) }) { Text("View on Solscan", color = LB.Muted) } }
                Button(onClick = onDismiss, shape = RoundedCornerShape(50)) { Text("Done") }
            }
        }
    }
}
