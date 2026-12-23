package com.castlemints.livebags

import com.castlemints.livebags.live.NotificationArt

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.desk.DeskActivity
import com.castlemints.livebags.haptics.Haptics
import com.castlemints.livebags.live.BagTrackerService
import com.castlemints.livebags.live.LiveUpdates
import com.castlemints.livebags.ui.BagDetailScreen
import com.castlemints.livebags.ui.HomeScreen
import com.castlemints.livebags.ui.ImportScreen
import com.castlemints.livebags.ui.LiveStatus
import com.castlemints.livebags.ui.SearchScreen
import com.castlemints.livebags.ui.TokenScreen
import com.castlemints.livebags.ui.TradeSheet
import com.castlemints.livebags.system.KeepAlive
import com.castlemints.livebags.ui.theme.LB
import com.castlemints.livebags.ui.theme.LiveBagsTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        // Only act on the launch intent once; recreations (rotation, theme) must not replay it.
        if (savedInstanceState == null) handleIntent(intent)
        // Resume Live Updates after a process restart.
        BagTrackerService.sync(this)

        setContent {
            LiveBagsTheme {
                Scaffold(modifier = Modifier.fillMaxSize(), containerColor = LB.Bg) { padding ->
                    App(Modifier.padding(padding))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.action == ACTION_OPEN_BAG) {
            intent.getStringExtra(EXTRA_BAG_ID)?.let { id ->
                vm.home(); vm.navigate(Screen.BagDetail(id))
                // "Sell" on a wallet bag's Live Update: go straight to the sell review.
                when {
                    intent.getBooleanExtra(EXTRA_ZIP, false) -> vm.zipSell(this, id)
                    intent.getBooleanExtra(EXTRA_SELL, false) -> vm.store.get(id)?.let { vm.reviewSell(it) }
                }
            }
            return
        }
        val data = intent.data ?: return
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/desk") {
            startActivity(Intent(this, DeskActivity::class.java))
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/zip") {
            // Same as tapping Bagsy on the first pinned bag's Live Update: the same broadcast the tap sends (used by the CI demo).
            app.store.pinnedOpen().firstOrNull()?.let {
                sendBroadcast(
                    Intent(this, com.castlemints.livebags.live.BagActionReceiver::class.java)
                        .setAction(com.castlemints.livebags.live.BagActionReceiver.ACTION_ZIP)
                        .putExtra(com.castlemints.livebags.live.BagActionReceiver.EXTRA_BAG_ID, it.id),
                )
            }
            finish()
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/details") {
            // Flips the compact card of the first pinned bag to its details side (?open=1) or back (?open=0), for the CI demo.
            val show = data.getQueryParameter("open") != "0"
            app.store.pinnedOpen().firstOrNull()?.let { com.castlemints.livebags.live.CardDetails.set(it.id, show) }
            com.castlemints.livebags.diag.Diag.record(this, "card details set ${if (show) "shown" else "hidden"}")
            com.castlemints.livebags.live.BagTrackerService.sync(this)
            finish()
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/closetaps") {
            // Sets the "close from the Live Update" choice: ?n=1 for one tap, ?n=2 for two (used by the CI demo).
            val one = data.getQueryParameter("n") == "1"
            com.castlemints.livebags.live.ZipState.setTaps(this, if (one) com.castlemints.livebags.live.ZipState.Taps.ONE else com.castlemints.livebags.live.ZipState.Taps.TWO)
            com.castlemints.livebags.diag.Diag.record(this, "close taps set to ${if (one) 1 else 2}")
            finish()
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/motion") {
            // Contact sheet of the progress bar in set states, so CI can show motion that a flat market hides.
            val d = resources.displayMetrics.density
            val w = (320 * d).toInt(); val h = (30 * d).toInt()
            val states = listOf(
                Triple("Flat, idle (frame A)", 1.0, NotificationArt.Motion(frame = 2)),
                Triple("Flat, idle (frame B)", 1.0, NotificationArt.Motion(frame = 5)),
                Triple("Rising, calm", 1.01, NotificationArt.Motion(frame = 0, trend = 1, energy = 0.2f)),
                Triple("Rising fast", 1.025, NotificationArt.Motion(frame = 3, trend = 1, energy = 1f)),
                Triple("Milestone burst", 1.0255, NotificationArt.Motion(frame = 5, trend = 1, energy = 0.6f, burstAge = 1)),
                Triple("Burst, later frame", 1.0255, NotificationArt.Motion(frame = 8, trend = 1, energy = 0.6f, burstAge = 3)),
                Triple("Almost at take-profit", 1.045, NotificationArt.Motion(frame = 2, trend = 1, energy = 0.5f)),
                Triple("Falling", 0.985, NotificationArt.Motion(frame = 1, trend = -1, energy = 0.4f)),
                Triple("Close to stop-loss", 0.956, NotificationArt.Motion(frame = 2, trend = -1, energy = 0.7f)),
                Triple("Remove animations on", 1.025, NotificationArt.Motion(frame = 3, trend = 1, energy = 1f, reduceMotion = true)),
            )
            val col = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setBackgroundColor(0xFF120B22.toInt()); setPadding((16 * d).toInt(), (40 * d).toInt(), (16 * d).toInt(), 0)
            }
            states.forEach { (label, mult, mo) ->
                val pct = (mult - 1) * 100
                col.addView(android.widget.TextView(this).apply { text = label; setTextColor(0xFFCBD5E1.toInt()); setPadding(0, (10 * d).toInt(), 0, (4 * d).toInt()) })
                val rider = if (mo.burstAge >= 0 || label.startsWith("Almost") || label.startsWith("Close")) NotificationArt.rider(this, pct, h) else null
                col.addView(android.widget.ImageView(this).apply {
                    setImageBitmap(NotificationArt.targetBar(1.0, mult, 5.0, 5.0, w, h, mo.copy(rider = rider)))
                })
            }
            col.addView(android.widget.TextView(this).apply { text = "Secure the bag: open · armed · zipping · secured"; setTextColor(0xFFCBD5E1.toInt()); setPadding(0, (14 * d).toInt(), 0, (6 * d).toInt()) })
            val row = android.widget.LinearLayout(this)
            listOf(0f to false, 0.5f to false, 0.8f to false, 1f to true).forEach { (z, sp) ->
                row.addView(android.widget.ImageView(this).apply {
                    setImageBitmap(NotificationArt.zipBagsy(this@MainActivity, 2.0, z, sp, (64 * d).toInt()))
                    setPadding(0, 0, (14 * d).toInt(), 0)
                })
            }
            col.addView(row)
            setContentView(col)
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/polish") {
            vm.home(); vm.navigate(Screen.Gallery)
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/bag") {
            // Opens the first open bag's page (CI uses it to reach the hold-to-zip control).
            vm.store.bags.value.firstOrNull { it.isOpen }?.let { vm.home(); vm.navigate(Screen.BagDetail(it.id)) }
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/discover") {
            vm.home(); vm.navigate(Screen.Search)
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/token") {
            data.getQueryParameter("mint")?.let { vm.home(); vm.navigate(Screen.Token(it)) }
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/walletbag") {
            // CI only: a LiveBags wallet bag that sells as a dry run (every stage on the card, nothing sent),
            // so the emulator can show a full lock-screen sale without real funds.
            val mint = data.getQueryParameter("mint") ?: return
            vm.debugWalletBag(mint, data.getQueryParameter("tp")?.toDoubleOrNull() ?: 5.0, data.getQueryParameter("sl")?.toDoubleOrNull() ?: 5.0)
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/clearalerts") {
            // CI: clears result cards so the next live bag shows on its own.
            androidx.core.app.NotificationManagerCompat.from(this).activeNotifications
                .filter { it.notification.channelId == LiveUpdates.CHANNEL_ALERTS }
                .forEach { androidx.core.app.NotificationManagerCompat.from(this).cancel(it.tag, it.id) }
            finish()
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/fingerprint") {
            vm.setFingerprintToSell(data.getQueryParameter("on") != "0")
            finish()
            return
        }
        if (BuildConfig.DEBUG && data.scheme == "livebags" && data.host == "debug" && data.path == "/open") {
            val mint = data.getQueryParameter("mint") ?: return
            vm.debugOpen(
                mint = mint,
                sizeUsd = data.getQueryParameter("size")?.toDoubleOrNull() ?: 100.0,
                tpPct = data.getQueryParameter("tp")?.toDoubleOrNull() ?: 5.0,
                slPct = data.getQueryParameter("sl")?.toDoubleOrNull() ?: 5.0,
            )
        }
    }

    private fun copy(text: String) {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("LiveBags", text))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    private var afterConfirm: (() -> String?)? = null
    private val confirmLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val f = afterConfirm; afterConfirm = null
        if (r.resultCode == RESULT_OK && f != null) showKey(f())
    }

    /** Asks for the screen lock before the key is shown. */
    private fun confirmThen(get: () -> String?) {
        val km = getSystemService(android.app.KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val i = km.createConfirmDeviceCredentialIntent("Back up your LiveBags wallet", "Anyone with this key can move what's in the wallet.")
        if (i == null) {
            Toast.makeText(this, "Set a screen lock first to back up the key", Toast.LENGTH_LONG).show()
            return
        }
        afterConfirm = get
        confirmLauncher.launch(i)
    }

    private fun showKey(key: String?) {
        key ?: return
        android.app.AlertDialog.Builder(this)
            .setTitle("Your LiveBags wallet key")
            .setMessage("Keep it somewhere safe and private. It can be imported into any Base wallet.\n\n$key")
            .setPositiveButton("Copy") { _, _ -> copy(key) }
            .setNegativeButton("Done", null)
            .show()
            .window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onResume() {
        super.onResume()
        // Bring the Live Update back if the phone stopped the tracker while the app was in the background.
        BagTrackerService.sync(this)
        // The tracker keeps the app alive, so a fresh start can be rare: look for updates on every return.
        vm.checkForUpdate()
    }

    @Composable
    private fun App(modifier: Modifier) {
        val stack by vm.stack.collectAsStateWithLifecycle()
        val bags by vm.store.bags.collectAsStateWithLifecycle()
        val quotes by vm.openQuotes.collectAsStateWithLifecycle(initialValue = emptyMap())
        val wallet by vm.wallet.collectAsStateWithLifecycle()
        val toast by vm.toast.collectAsStateWithLifecycle()
        val hapticsOn = remember { mutableStateOf(Haptics.isEnabled(this@MainActivity)) }
        val hapticStep = remember { mutableStateOf(Haptics.stepPct(this@MainActivity)) }
        val soundOn = remember { mutableStateOf(Haptics.isSoundOn(this@MainActivity)) }
        val trade by vm.trade.collectAsStateWithLifecycle()
        val update by vm.update.collectAsStateWithLifecycle()
        val quickStarting by vm.quickStarting.collectAsStateWithLifecycle()
        val openUrl: (String) -> Unit = { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) } }

        // Re-read notification / Live Update permissions whenever the user comes back to the app.
        val refresh = remember { mutableIntStateOf(0) }
        LifecycleResumeEffect(Unit) {
            refresh.intValue++
            onPauseOrDispose { }
        }
        val keepAliveNeeded = remember(refresh.intValue) { !KeepAlive.isUnrestricted(this@MainActivity) }
        val live = remember(refresh.intValue) {
            LiveStatus(LiveUpdates.canNotify(this@MainActivity), null)
        }
        val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            refresh.intValue++
            BagTrackerService.sync(this@MainActivity)
        }
        val askNotifications = {
            if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else startActivity(LiveUpdates.promotionSettingsIntent(this@MainActivity))
        }
        // No permission prompt on first open: the app opens straight to your bags. We ask for
        // notifications the moment there's a Live Update to show, which is when the ask makes sense.
        val hasLiveBag = bags.any { it.isOpen && it.pinned }
        val askedThisRun = remember { mutableStateOf(false) }
        LaunchedEffect(hasLiveBag) {
            if (hasLiveBag && !askedThisRun.value && Build.VERSION.SDK_INT >= 33 && !LiveUpdates.canNotify(this@MainActivity)) {
                askedThisRun.value = true
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        LaunchedEffect(toast) {
            toast?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show(); vm.consumeToast() }
        }
        BackHandler(enabled = stack.size > 1) { vm.back() }

        // Zip-to-sell finished: show the result for a moment, then step back out of the way.
        androidx.compose.runtime.LaunchedEffect(trade) {
            val z = trade as? TradeState.Zipping ?: return@LaunchedEffect
            if (z.done) {
                kotlinx.coroutines.delay(3200)
                vm.dismissTrade()
                moveTaskToBack(true)
            }
        }
        TradeSheet(
            state = trade,
            onConfirm = { vm.confirmTrade(this@MainActivity) },
            onDismiss = { vm.dismissTrade() },
            onViewTx = { sig -> openUrl("https://basescan.org/tx/$sig") },
        )
        androidx.compose.foundation.layout.Box(modifier) {
            when (val screen = stack.last()) {
                Screen.Home -> HomeScreen(
                    bags = bags,
                    quotes = quotes,
                    wallet = wallet,
                    live = live,
                    onConnect = { vm.connect(this@MainActivity) },
                    onDisconnect = { vm.disconnect() },
                    onVerify = { vm.navigate(Screen.Wallet) },
                    onNewPaperBag = { vm.navigate(Screen.Search) },
                    onImport = { vm.navigate(Screen.Import) },
                    onOpenBag = { vm.navigate(Screen.BagDetail(it.id)) },
                    onEnableNotifications = askNotifications,
                    onEnableLiveUpdates = { startActivity(LiveUpdates.promotionSettingsIntent(this@MainActivity)) },
                    hapticsOn = hapticsOn.value,
                    onToggleHaptics = { on -> Haptics.setEnabled(this@MainActivity, on); hapticsOn.value = on },
                    hapticStep = hapticStep.value,
                    onHapticStep = { v -> Haptics.setStepPct(this@MainActivity, v); hapticStep.value = v },
                    soundOn = soundOn.value,
                    onToggleSound = { on -> Haptics.setSoundOn(this@MainActivity, on); soundOn.value = on },
                    onFeel = {
                        val lead = bags.filter { it.isOpen }.let { o -> o.firstOrNull { it.pinned } ?: o.firstOrNull() }
                        if (lead != null) {
                            val p = quotes[lead.mint]?.priceUsd ?: lead.lastPriceUsd ?: lead.entryPriceUsd
                            Haptics.readout(this@MainActivity, BagMath.pnlPct(lead.entryPriceUsd, p))
                        }
                    },
                    onPreviewDesk = { startActivity(Intent(this@MainActivity, DeskActivity::class.java)) },
                    updateAvailable = update != null,
                    onUpdate = { update?.let { openUrl(it.downloadUrl) } },
                    keepAliveNeeded = keepAliveNeeded,
                    isXiaomi = KeepAlive.isXiaomi,
                    onAllowBackground = { runCatching { startActivity(KeepAlive.batteryIntent(this@MainActivity)) } },
                    onAutostart = { runCatching { startActivity(KeepAlive.autostartIntent(this@MainActivity)) } },
                    onQuickStart = { vm.quickStartNewest() },
                    quickStarting = quickStarting,
                    onDeskSettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_DREAM_SETTINGS)) }
                            .onFailure { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
                    },
                )
                Screen.Search -> {
                    val s by vm.search.collectAsStateWithLifecycle()
                    SearchScreen(s, vm::onQuery, { vm.navigate(Screen.Token(it)) }, { vm.quickBag(it) }, { vm.back() })
                }
                is Screen.Token -> {
                    val t by vm.token.collectAsStateWithLifecycle()
                    TokenScreen(
                        state = t,
                        walletConnected = wallet.address != null,
                        onOpen = { token, size, tp, sl -> vm.openPaperBag(token, size, tp, sl) },
                        onReviewBuy = { token, size, tp, sl -> vm.reviewBuy(token, size, tp, sl) },
                        onConnect = { vm.connect(this@MainActivity) },
                        onBack = { vm.back() },
                    )
                }
                is Screen.BagDetail -> {
                    val candles by vm.bagCandles.collectAsStateWithLifecycle()
                    val bag = bags.firstOrNull { it.id == screen.id }
                    BagDetailScreen(
                        bag = bag,
                        price = bag?.let { quotes[it.mint]?.priceUsd },
                        candles = candles[screen.id].orEmpty(),
                        onTogglePin = { b -> vm.togglePin(b) },
                        onClose = { b -> vm.closeBag(b) },
                        onSell = { b -> vm.reviewSell(b) },
                        onDelete = { b -> vm.deleteBag(b) },
                        onViewTx = { sig -> openUrl("https://basescan.org/tx/$sig") },
                        onBack = { if (!vm.back()) vm.home() },
                    )
                }
                Screen.Gallery -> com.castlemints.livebags.ui.PolishGallery(onBack = { vm.back() })
                Screen.Import -> {
                    val s by vm.importState.collectAsStateWithLifecycle()
                    ImportScreen(s, wallet, { vm.connect(this@MainActivity) }, vm::importHolding, { vm.back() })
                }
                Screen.Wallet -> com.castlemints.livebags.ui.WalletScreen(
                    wallet = wallet,
                    taps = com.castlemints.livebags.live.ZipState.taps(this@MainActivity),
                    onMake = { vm.connect(this@MainActivity) },
                    onRefresh = { vm.refreshWallet() },
                    onPayout = { vm.setPayout(it) },
                    onFingerprint = { vm.setFingerprintToSell(it) },
                    onAutoSell = { vm.setAutoSell(it) },
                    onTaps = { one -> com.castlemints.livebags.live.ZipState.setTaps(this@MainActivity, if (one) com.castlemints.livebags.live.ZipState.Taps.ONE else com.castlemints.livebags.live.ZipState.Taps.TWO) },
                    onWithdraw = { vm.withdrawEth() },
                    onExport = { confirmThen { vm.exportKey() } },
                    onCopy = { text -> copy(text) },
                    onViewAddress = { a -> openUrl("https://basescan.org/address/$a") },
                    onBack = { vm.back() },
                )
            }
        }
    }

    companion object {
        const val ACTION_OPEN_BAG = "com.castlemints.livebags.OPEN_BAG"
        const val EXTRA_BAG_ID = "bag_id"
        const val EXTRA_SELL = "sell"
        const val EXTRA_ZIP = "zip"
    }
}
