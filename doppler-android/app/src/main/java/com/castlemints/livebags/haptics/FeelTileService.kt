package com.castlemints.livebags.haptics

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.castlemints.livebags.R
import com.castlemints.livebags.app
import com.castlemints.livebags.data.Bag
import com.castlemints.livebags.data.BagMath

/**
 * Quick Settings tile "Feel my bags": tap it with the phone in your pocket (or the shade half open)
 * and the lead bag's PnL is tapped out as vibrations. The tile subtitle shows the PnL too.
 */
class FeelTileService : TileService() {

    private fun leadBag(): Bag? {
        val bags = app.store.bags.value.filter { it.isOpen }
        return bags.firstOrNull { it.pinned } ?: bags.maxByOrNull { it.openedAt }
    }

    private fun pnlOf(bag: Bag): Double = BagMath.pnlPct(bag.entryPriceUsd, bag.lastPriceUsd ?: bag.entryPriceUsd)

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val bag = leadBag()
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_bag)
        tile.label = "Feel my bags"
        tile.state = if (bag == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = bag?.let { "${it.symbol} ${BagMath.chipText(pnlOf(it))}" } ?: "No open bags"
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val bag = leadBag() ?: return
        Haptics.readout(this, pnlOf(bag))
    }
}
