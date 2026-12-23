package com.castlemints.livebags

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.castlemints.livebags.data.Bag
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.data.BagMode
import com.castlemints.livebags.data.BagStore
import com.castlemints.livebags.data.Candle
import com.castlemints.livebags.data.CloseReason
import com.castlemints.livebags.data.Holding
import com.castlemints.livebags.data.PriceQuote
import com.castlemints.livebags.data.SearchHit
import com.castlemints.livebags.data.TokenDetail
import com.castlemints.livebags.data.TokenPnl
import com.castlemints.livebags.data.Fmt
import com.castlemints.livebags.live.BagActions
import com.castlemints.livebags.net.ProxyClient
import com.castlemints.livebags.net.ProxyException
import com.castlemints.livebags.trade.TradeMath
import com.castlemints.livebags.update.UpdateChecker
import com.castlemints.livebags.data.DopplerTokenState
import com.castlemints.livebags.data.TradePlan
import com.castlemints.livebags.live.PhoneSale
import com.castlemints.livebags.trade.PhoneTrader
import com.castlemints.livebags.wallet.Evm
import com.castlemints.livebags.wallet.Vault
import java.math.BigInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data class Token(val address: String) : Screen
    data class BagDetail(val id: String) : Screen
    data object Import : Screen
    /** The LiveBags wallet on this phone: address, ETH for gas, payout wallet and lock-screen settings. */
    data object Wallet : Screen
    /** Debug only: fixed states of the premium pieces, for CI screenshots. */
    data object Gallery : Screen
}

data class WalletState(
    /** The LiveBags wallet on this phone (null until it is made). */
    val address: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    /** Kept for the screens' old "verified" tick: a phone wallet is always its own proof. */
    val verified: Boolean = true,
    val ethWei: BigInteger? = null,
    val ethUsd: Double? = null,
    /** Main wallet that sale proceeds go to. */
    val payout: String? = null,
    val fingerprintToSell: Boolean = false,
    val autoSell: Boolean = false,
    val maxPinned: Int = BagActions.MAX_PINNED,
)

data class SearchState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<SearchHit> = emptyList(),
    val trending: List<SearchHit> = emptyList(),
    val trendingLoading: Boolean = false,
    val error: String? = null,
)

data class TokenState(
    val address: String = "",
    val loading: Boolean = true,
    val token: TokenDetail? = null,
    val candles: List<Candle> = emptyList(),
    val error: String? = null,
)

/** The buy / sell flow: quote -> review -> sign in the wallet -> confirm on-chain. */
sealed interface TradeState {
    data object Idle : TradeState
    data class Working(val message: String) : TradeState
    data class Review(
        val isBuy: Boolean,
        val symbol: String,
        val logoUrl: String?,
        val payText: String,
        val receiveText: String,
        val minReceiveText: String?,
        val priceImpactPct: Double?,
        val route: List<String>,
        val warning: String?,
    ) : TradeState
    data class Done(val isBuy: Boolean, val signature: String, val bagId: String?) : TradeState
    data class Failed(val message: String) : TradeState
    /** Selling a wallet bag from the notification: the zipper follows the sale (0.5 approve -> 1 confirmed). */
    data class Zipping(
        val symbol: String,
        val stage: String,
        val zip: Float,
        val done: Boolean = false,
        val failed: Boolean = false,
        val title: String? = null,
        val detail: String? = null,
        val signature: String? = null,
        val profit: Boolean = true,
    ) : TradeState
}

data class ImportState(
    val loading: Boolean = false,
    val holdings: List<Holding> = emptyList(),
    val pnl: Map<String, TokenPnl> = emptyMap(),
    val error: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LiveBagsApp
    val store = app.store
    private val proxy = app.proxy

    // ---- The LiveBags wallet on this phone ----
    private val _wallet = MutableStateFlow(WalletState())
    val wallet: StateFlow<WalletState> = _wallet.asStateFlow()

    // ---- Navigation ----
    private val _stack = MutableStateFlow<List<Screen>>(listOf(Screen.Home))
    val stack: StateFlow<List<Screen>> = _stack.asStateFlow()

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()
    private val _token = MutableStateFlow(TokenState())
    val token: StateFlow<TokenState> = _token.asStateFlow()
    private val _import = MutableStateFlow(ImportState())
    val importState: StateFlow<ImportState> = _import.asStateFlow()
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()
    private val _bagCandles = MutableStateFlow<Map<String, List<Candle>>>(emptyMap())
    val bagCandles: StateFlow<Map<String, List<Candle>>> = _bagCandles.asStateFlow()

    private var searchJob: Job? = null

    // ---- Trading ----
    private val _trade = MutableStateFlow<TradeState>(TradeState.Idle)
    val trade: StateFlow<TradeState> = _trade.asStateFlow()

    /** Everything needed to execute the trade currently under review. */
    private data class Pending(
        val isBuy: Boolean,
        val plan: TradePlan,
        val state: DopplerTokenState,
        val token: TokenDetail?,
        val bag: Bag?,
        val decimals: Int,
        val tpPct: Double,
        val slPct: Double,
    )
    private var pending: Pending? = null

    // ---- Updates ----
    private val _update = MutableStateFlow<UpdateChecker.Update?>(null)
    val update: StateFlow<UpdateChecker.Update?> = _update.asStateFlow()
    private var lastUpdateCheck = 0L

    /** Checks for a newer build. Called at start and whenever the app comes back to the front (max once a minute). */
    fun checkForUpdate(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUpdateCheck < 60_000) return
        lastUpdateCheck = now
        viewModelScope.launch { UpdateChecker(proxy.http).check()?.let { _update.value = it } }
    }

    init {
        refreshWallet()
        checkForUpdate()
    }

    /** Re-reads the wallet's settings and its ETH on Base. */
    fun refreshWallet() {
        val ctx = getApplication<Application>()
        _wallet.update {
            it.copy(
                address = Vault.address(ctx), payout = Vault.payout(ctx),
                fingerprintToSell = Vault.fingerprintToSell(ctx), autoSell = Vault.autoSellAtTargets(ctx),
            )
        }
        val addr = Vault.address(ctx) ?: return
        viewModelScope.launch {
            runCatching { BigInteger(proxy.balances(addr, emptyList()).eth) }.onSuccess { wei -> _wallet.update { it.copy(ethWei = wei) } }
            runCatching { ethUsd() }.onSuccess { p -> _wallet.update { it.copy(ethUsd = p) } }
        }
    }

    /** ETH in dollars, from a Doppler pool that trades against ETH (any recent launch will do). */
    private suspend fun ethUsd(): Double {
        _wallet.value.ethUsd?.let { return it }
        val recent = proxy.recent(6)
        for (t in recent) {
            val p = runCatching { proxy.phonePrices(listOf(t.address)).firstOrNull() }.getOrNull() ?: continue
            val usd = p.numeraireUsd ?: continue
            if ((p.numeraire == "ETH" || p.numeraire == "WETH") && usd > 0) return usd
        }
        throw IllegalStateException("No ETH price right now")
    }

    /** Live prices for every open bag, polled only while the UI is visible (collected with lifecycle). */
    val openQuotes: Flow<Map<String, PriceQuote>> = flow {
        while (true) {
            val mints = store.bags.value.filter { it.isOpen }.map { it.mint }.distinct()
            if (mints.isNotEmpty()) {
                runCatching { proxy.prices(mints) }.onSuccess { quotes ->
                    emit(quotes)
                    val now = System.currentTimeMillis()
                    store.bags.value.filter { it.isOpen }.forEach { b ->
                        quotes[b.mint]?.priceUsd?.let { p ->
                            store.update(b.id) { it.copy(lastPriceUsd = p, lastPriceAt = now) }
                            // Each poll adds a point to the bag's chart (there is no candle feed for Doppler pools).
                            val pt = Candle(now / 1000.0, p, p, p, p)
                            _bagCandles.update { m -> m + (b.id to ((m[b.id].orEmpty()) + pt).takeLast(360)) }
                        }
                    }
                }
            }
            delay(10_000)
        }
    }

    fun navigate(screen: Screen) {
        _stack.update { it + screen }
        when (screen) {
            is Screen.Token -> loadToken(screen.address)
            is Screen.BagDetail -> loadBagCandles(screen.id)
            Screen.Import -> loadImport()
            Screen.Search -> loadTrending()
            Screen.Wallet -> refreshWallet()
            else -> Unit
        }
    }

    fun back(): Boolean {
        if (_stack.value.size <= 1) return false
        _stack.update { it.dropLast(1) }
        return true
    }

    fun home() = _stack.update { listOf(Screen.Home) }

    fun consumeToast() { _toast.value = null }

    // ---- Wallet actions ----
    /** "Make my LiveBags wallet": a new Base key made and kept on this phone, then its page. */
    fun connect(@Suppress("UNUSED_PARAMETER") host: ComponentActivity? = null) {
        val ctx = getApplication<Application>()
        runCatching { Vault.ensure(ctx) }
            .onSuccess { com.castlemints.livebags.diag.Diag.record(ctx, "LiveBags wallet ready ${it.take(6)}…"); refreshWallet(); navigate(Screen.Wallet) }
            .onFailure { e -> _wallet.update { it.copy(message = "Couldn't make the wallet: ${e.message}") } }
    }

    /** The header's wallet chip opens the wallet page. */
    fun disconnect() = navigate(Screen.Wallet)

    fun setPayout(address: String?) {
        val ctx = getApplication<Application>()
        val a = address?.trim()?.ifBlank { null }
        if (a != null && !Evm.isAddress(a)) { _toast.value = "That isn't a 0x address"; return }
        Vault.setPayout(ctx, a)
        refreshWallet()
        _toast.value = if (a == null) "Sales now stay in your LiveBags wallet" else "Sales now pay out to ${Fmt.shortAddress(Evm.checksum(a))}"
    }

    fun setFingerprintToSell(on: Boolean) {
        Vault.setFingerprintToSell(getApplication(), on)
        refreshWallet()
        com.castlemints.livebags.live.BagTrackerService.sync(getApplication())
    }

    fun setAutoSell(on: Boolean) {
        Vault.setAutoSellAtTargets(getApplication(), on)
        refreshWallet()
    }

    /** Sends all the wallet's ETH, less gas, to the payout wallet. Asked for in the app, never from the lock screen. */
    fun withdrawEth() = viewModelScope.launch {
        val ctx = getApplication<Application>()
        val me = Vault.address(ctx) ?: return@launch
        val to = Vault.payout(ctx) ?: run { _toast.value = "Add your main wallet first"; return@launch }
        _wallet.update { it.copy(busy = true, message = "Sending your ETH to ${Fmt.shortAddress(to)}…") }
        try {
            val bal = BigInteger(proxy.balances(me, emptyList()).eth)
            val probe = com.castlemints.livebags.data.TxStep("Send ETH", to, "0x", "0", "send")
            val gas = BigInteger(proxy.prepare(me, probe).maxGasCostWei)
            val value = bal - gas
            if (value.signum() <= 0) throw PhoneTrader.TradeFailed("Not enough ETH to cover the gas")
            PhoneTrader.run(ctx, proxy, listOf(probe.copy(value = value.toString())))
            _wallet.update { it.copy(message = "Sent ${com.castlemints.livebags.trade.TradeMath.ethText(com.castlemints.livebags.trade.TradeMath.eth(value))} to ${Fmt.shortAddress(to)}") }
        } catch (e: Exception) {
            _wallet.update { it.copy(message = e.message ?: friendly(e)) }
        } finally {
            _wallet.update { it.copy(busy = false) }
            refreshWallet()
        }
    }

    /** The key as hex for the user's own backup; the wallet page asks for the screen lock first. */
    fun exportKey(): String? = runCatching { Vault.exportHex(getApplication()) }.getOrNull()

    // ---- Search ----
    fun onQuery(q: String) {
        _search.update { it.copy(query = q, error = null) }
        searchJob?.cancel()
        if (q.trim().length < 2) {
            _search.update { it.copy(results = emptyList(), loading = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            _search.update { it.copy(loading = true) }
            runCatching { proxy.search(q.trim()) }
                .onSuccess { r -> _search.update { it.copy(results = r, loading = false) } }
                .onFailure { e -> _search.update { it.copy(loading = false, error = friendly(e)) } }
        }
    }

    private fun loadTrending() = viewModelScope.launch {
        if (_search.value.trending.isNotEmpty()) return@launch
        _search.update { it.copy(trendingLoading = true) }
        runCatching { proxy.trending() }
            .onSuccess { r -> _search.update { it.copy(trending = r, trendingLoading = false) } }
            .onFailure { e -> _search.update { it.copy(trendingLoading = false, error = friendly(e)) } }
    }

    /** One tap from a list: open a $100 paper bag with ±10% targets (pump-style "tap to ape", minus the risk). */
    private var quickBusy = false
    private val _quickStarting = MutableStateFlow(false)
    /** True while the one-tap starter bag is being opened, so its button can say so. */
    val quickStarting: StateFlow<Boolean> = _quickStarting.asStateFlow()

    fun quickBag(mint: String) = viewModelScope.launch {
        if (quickBusy) return@launch
        quickBusy = true
        _quickStarting.value = true
        runCatching { proxy.token(mint) }
            .onSuccess { openPaperBag(it, 100.0, 10.0, 10.0) }
            .onFailure { e -> _toast.value = friendly(e) }
        quickBusy = false
        _quickStarting.value = false
    }

    // ---- Token page ----
    private fun loadToken(address: String) = viewModelScope.launch {
        _token.value = TokenState(address = address, loading = true)
        runCatching { proxy.token(address) }
            .onSuccess { t ->
                _token.update { it.copy(token = t, loading = false) }
                val pool = t.topPool?.address ?: return@onSuccess
                runCatching { proxy.ohlcv(pool, address) }.onSuccess { c -> _token.update { it.copy(candles = c) } }
            }
            .onFailure { e -> _token.update { it.copy(loading = false, error = friendly(e)) } }
    }

    private fun loadBagCandles(bagId: String) = viewModelScope.launch {
        val bag = store.get(bagId) ?: return@launch
        val pool = bag.poolAddress ?: runCatching { proxy.token(bag.mint).topPool?.address }.getOrNull() ?: return@launch
        if (bag.poolAddress == null) store.update(bag.id) { it.copy(poolAddress = pool) }
        runCatching { proxy.ohlcv(pool, bag.mint) }.onSuccess { c -> _bagCandles.update { it + (bagId to c) } }
    }

    private var opening = false

    /** Opens a simulated position at the live price and pins its Live Update. */
    fun openPaperBag(token: TokenDetail, sizeUsd: Double, tpPct: Double, slPct: Double, pin: Boolean = true) {
        // A double tap (or a touch registered twice) must not open the same bag twice.
        val dup = store.bags.value.firstOrNull { it.mint == token.address && it.isOpen && System.currentTimeMillis() - it.openedAt < 20_000 }
        if (dup != null) { _stack.update { listOf(Screen.Home, Screen.BagDetail(dup.id)) }; return }
        if (opening) return
        opening = true
        viewModelScope.launch {
          try {
            val price = runCatching { proxy.prices(listOf(token.address))[token.address]?.priceUsd }.getOrNull() ?: token.priceUsd
            if (price == null || price <= 0) {
                _toast.value = "No live price for this token right now"
                return@launch
            }
            val bag = Bag(
                id = BagStore.newId(),
                mint = token.address,
                symbol = (token.symbol ?: "?").uppercase(),
                name = token.name ?: token.symbol ?: "Token",
                logoUrl = token.imageUrl,
                poolAddress = token.topPool?.address,
                mode = BagMode.PAPER,
                entryPriceUsd = price,
                amountTokens = sizeUsd / price,
                takeProfitPct = tpPct,
                stopLossPct = slPct,
                openedAt = System.currentTimeMillis(),
                lastPriceUsd = price,
                lastPriceAt = System.currentTimeMillis(),
            )
            store.add(bag)
            if (pin && !BagActions.setPinned(app, bag.id, true)) {
                _toast.value = "You can pin up to ${_wallet.value.maxPinned} Live Updates. Unpin one first."
            }
            _stack.update { listOf(Screen.Home, Screen.BagDetail(bag.id)) }
            loadBagCandles(bag.id)
          } finally {
            opening = false
          }
        }
    }

    // ---- Import from wallet ----
    private fun loadImport() = viewModelScope.launch {
        val address = _wallet.value.address ?: run {
            _import.value = ImportState(error = "Make your LiveBags wallet first")
            return@launch
        }
        _import.value = ImportState(loading = true)
        val holdings = runCatching { proxy.holdings(address, store.bags.value.map { it.mint }) }
        val pnl = runCatching { proxy.pnl(address) }.getOrNull().orEmpty()
        holdings
            .onSuccess { h ->
                _import.value = ImportState(
                    holdings = h.holdings.filter { (it.valueUsd ?: 0.0) >= 0.01 },
                    pnl = pnl.associateBy { it.address },
                )
            }
            .onFailure { e -> _import.value = ImportState(error = friendly(e)) }
    }

    fun importHolding(h: Holding, tpPct: Double, slPct: Double) {
        val price = h.priceUsd ?: return
        val avg = _import.value.pnl[h.address]?.averageBuyPriceUsd
        val bag = Bag(
            id = BagStore.newId(),
            mint = h.address,
            symbol = (h.symbol ?: "?").uppercase(),
            name = h.name ?: h.symbol ?: "Token",
            mode = BagMode.WALLET,
            entryPriceUsd = avg ?: price,
            entryEstimated = avg == null,
            amountTokens = h.balance ?: 0.0,
            takeProfitPct = tpPct,
            stopLossPct = slPct,
            openedAt = System.currentTimeMillis(),
            lastPriceUsd = price,
            lastPriceAt = System.currentTimeMillis(),
            walletAddress = _wallet.value.address,
        )
        store.add(bag)
        if (!BagActions.setPinned(app, bag.id, true)) {
            _toast.value = "You can pin up to ${_wallet.value.maxPinned} Live Updates. Unpin one first."
        }
        _stack.update { listOf(Screen.Home, Screen.BagDetail(bag.id)) }
        loadBagCandles(bag.id)
    }

    // ---- Bag actions ----
    fun togglePin(bag: Bag) {
        if (!BagActions.setPinned(app, bag.id, !bag.pinned)) {
            _toast.value = "You can pin up to ${_wallet.value.maxPinned} Live Updates. Unpin one first."
        }
    }

    fun closeBag(bag: Bag) = viewModelScope.launch {
        val price = runCatching { proxy.prices(listOf(bag.mint))[bag.mint]?.priceUsd }.getOrNull()
        BagActions.close(app, bag.id, price, CloseReason.MANUAL)
    }

    fun deleteBag(bag: Bag) {
        BagActions.setPinned(app, bag.id, false)
        store.remove(bag.id)
        home()
    }

    // ---- Real trades: Doppler pool on Base, signed by the LiveBags wallet on this phone ----

    private fun numUsd(s: DopplerTokenState): Double =
        s.numeraire.usd ?: s.priceUsd?.let { p -> s.priceNumeraire?.takeIf { it > 0 }?.let { p / it } }
            ?: throw IllegalStateException("No ${s.numeraire.symbol} price right now")

    private fun minOutWarning(plan: TradePlan): String? =
        if (plan.quote.slippageBps > 500) "Slippage is set above 5%." else null

    /** Gas for the whole plan at the fee cap, as "≈ 0.00002 ETH ($0.05)", or null when it can't be read yet. */
    private suspend fun gasText(me: String, plan: TradePlan, ethUsd: Double): String? = runCatching {
        var gas = BigInteger.ZERO
        for (st in plan.steps) gas += BigInteger(proxy.prepare(me, st).maxGasCostWei)
        val eth = com.castlemints.livebags.trade.TradeMath.eth(gas)
        "up to ${com.castlemints.livebags.trade.TradeMath.ethText(eth)} (${Fmt.usd(eth * ethUsd)})"
    }.getOrNull()

    /** Step 1 of a buy: quote ETH -> token for [sizeUsd] through the token's Doppler pool and show the review. */
    fun reviewBuy(token: TokenDetail, sizeUsd: Double, tpPct: Double, slPct: Double) = viewModelScope.launch {
        val me = _wallet.value.address ?: run { _toast.value = "Make your LiveBags wallet first"; return@launch }
        _trade.value = TradeState.Working("Pricing it in the Doppler pool…")
        try {
            val state = proxy.tokenState(token.address)
            if (state.numeraire.symbol != "ETH" && state.numeraire.symbol != "WETH") {
                throw IllegalStateException("This token trades against ${state.numeraire.symbol}. LiveBags buys with ETH only for now.")
            }
            val ethUsd = numUsd(state)
            val wei = com.castlemints.livebags.trade.TradeMath.weiFor(sizeUsd, ethUsd)
            val plan = proxy.trade(token.address, "buy", wei.toString(), me, null)
            val decimals = state.token.decimals
            val out = com.castlemints.livebags.trade.TradeMath.fromBaseUnits(plan.quote.amountOut, decimals)
            val minOut = com.castlemints.livebags.trade.TradeMath.fromBaseUnits(plan.quote.minAmountOut, decimals)
            val sym = state.token.symbol.uppercase().ifBlank { "?" }
            val ethIn = com.castlemints.livebags.trade.TradeMath.eth(wei)
            pending = Pending(true, plan, state, token, null, decimals, tpPct, slPct)
            val gas = gasText(me, plan, ethUsd)
            _trade.value = TradeState.Review(
                isBuy = true, symbol = sym, logoUrl = token.imageUrl,
                payText = "${com.castlemints.livebags.trade.TradeMath.ethText(ethIn)}  (${Fmt.usd(sizeUsd)})" + (gas?.let { "\nGas $it" } ?: ""),
                receiveText = "≈ ${Fmt.amount(out)} $sym",
                minReceiveText = "${Fmt.amount(minOut)} $sym",
                priceImpactPct = null,
                route = listOf("ETH", "Doppler pool", sym),
                warning = minOutWarning(plan),
            )
        } catch (e: Exception) {
            _trade.value = TradeState.Failed(e.message ?: friendly(e))
        }
    }

    /** Step 1 of a sell in the app: quote the whole bag back to ETH, paid to the main wallet. */
    fun reviewSell(bag: Bag) = viewModelScope.launch {
        val me = _wallet.value.address ?: run { _toast.value = "Make your LiveBags wallet first"; return@launch }
        _trade.value = TradeState.Working("Pricing it in the Doppler pool…")
        try {
            val state = proxy.tokenState(bag.mint)
            val decimals = bag.decimals ?: state.token.decimals
            val held = proxy.balances(me, listOf(bag.mint)).tokens.firstOrNull()?.balance ?: "0"
            val raw = com.castlemints.livebags.trade.TradeMath.sellAmountRaw(com.castlemints.livebags.trade.TradeMath.toBaseUnits(bag.amountTokens, decimals), held)
            if (raw == "0") throw IllegalStateException("Your LiveBags wallet doesn't hold any ${bag.symbol} any more")
            val payout = Vault.payout(getApplication())
            val plan = proxy.trade(bag.mint, "sell", raw, me, payout)
            val nd = state.numeraire.decimals
            val got = com.castlemints.livebags.trade.TradeMath.fromBaseUnits(plan.quote.amountOut, nd)
            val usd = runCatching { numUsd(state) }.getOrDefault(0.0)
            pending = Pending(false, plan, state, null, bag, decimals, bag.takeProfitPct, bag.stopLossPct)
            val gas = gasText(me, plan, usd)
            _trade.value = TradeState.Review(
                isBuy = false, symbol = bag.symbol, logoUrl = bag.logoUrl,
                payText = "${Fmt.amount(com.castlemints.livebags.trade.TradeMath.fromBaseUnits(raw, decimals))} ${bag.symbol}" + (gas?.let { "\nGas $it" } ?: ""),
                receiveText = "≈ ${com.castlemints.livebags.trade.TradeMath.ethText(got)}  (${Fmt.usd(got * usd)})" + (payout?.let { "\nto ${Fmt.shortAddress(it)}" } ?: ""),
                minReceiveText = com.castlemints.livebags.trade.TradeMath.ethText(com.castlemints.livebags.trade.TradeMath.fromBaseUnits(plan.quote.minAmountOut, nd)),
                priceImpactPct = null,
                route = listOf(bag.symbol, "Doppler pool", "ETH"),
                warning = minOutWarning(plan),
            )
        } catch (e: Exception) {
            _trade.value = TradeState.Failed(e.message ?: friendly(e))
        }
    }

    /** Step 2: the phone signs and sends each step, one at a time, then the bag goes live (or closes). */
    fun confirmTrade(@Suppress("UNUSED_PARAMETER") host: ComponentActivity? = null) = viewModelScope.launch {
        val p = pending ?: return@launch
        val ctx = getApplication<Application>()
        try {
            if (!p.isBuy) {
                // A sale in the app runs exactly like the lock-screen one, so the card zips the same way.
                _trade.value = TradeState.Working("Signing on your phone…")
                val o = PhoneSale.sell(ctx, p.bag!!.id)
                pending = null
                _trade.value = if (o.ok) TradeState.Done(false, o.hash ?: "", p.bag.id) else TradeState.Failed(o.detail)
                return@launch
            }
            val sent = PhoneTrader.run(ctx, proxy, p.plan.steps) { phase, _ ->
                _trade.value = TradeState.Working(if (phase == PhoneTrader.Phase.SIGNING) "Signing on your phone…" else "Confirming on Base…")
            }
            val bagId = recordBuy(p, sent.swapHash)
            pending = null
            _trade.value = TradeState.Done(true, sent.swapHash, bagId)
            refreshWallet()
        } catch (e: Exception) {
            _trade.value = TradeState.Failed(e.message ?: friendly(e))
        }
    }

    private suspend fun recordBuy(p: Pending, hash: String): String {
        val t = p.token!!
        val me = _wallet.value.address!!
        // Record what actually landed in the wallet (it may hold some from before, so take the quote if lower).
        val held = runCatching { proxy.balances(me, listOf(t.address)).tokens.firstOrNull()?.balance }.getOrNull()
        val tokensRaw = held?.let { com.castlemints.livebags.trade.TradeMath.sellAmountRaw(p.plan.quote.amountOut, it) }?.takeIf { it != "0" } ?: p.plan.quote.amountOut
        val entry = com.castlemints.livebags.trade.TradeMath.fillPriceUsd(p.plan.quote.amountIn, 18, numUsd(p.state), tokensRaw, p.decimals)
        val bag = Bag(
            id = BagStore.newId(),
            mint = t.address,
            symbol = (t.symbol ?: "?").uppercase(),
            name = t.name ?: t.symbol ?: "Token",
            logoUrl = t.imageUrl,
            poolAddress = t.topPool?.address,
            mode = BagMode.WALLET,
            entryPriceUsd = entry,
            amountTokens = com.castlemints.livebags.trade.TradeMath.fromBaseUnits(tokensRaw, p.decimals),
            takeProfitPct = p.tpPct,
            stopLossPct = p.slPct,
            openedAt = System.currentTimeMillis(),
            lastPriceUsd = entry,
            lastPriceAt = System.currentTimeMillis(),
            walletAddress = me,
            decimals = p.decimals,
            openTxSig = hash,
        )
        store.add(bag)
        if (!BagActions.setPinned(app, bag.id, true)) {
            _toast.value = "Bought. Pin limit reached, so this bag isn't live yet."
        }
        _stack.update { listOf(Screen.Home, Screen.BagDetail(bag.id)) }
        loadBagCandles(bag.id)
        // Allow the router to sell it now, while the app is open, so the lock-screen sale is one transaction.
        app.appScope.launch { prepareSale(bag.id) }
        return bag.id
    }

    /** Sends the token approvals a later sale needs (Permit2, then Doppler's router), if any are missing. */
    private suspend fun prepareSale(bagId: String) {
        val ctx = getApplication<Application>()
        val bag = store.get(bagId) ?: return
        val me = Vault.address(ctx) ?: return
        runCatching {
            val raw = com.castlemints.livebags.trade.TradeMath.toBaseUnits(bag.amountTokens, bag.decimals ?: 18)
            val plan = proxy.trade(bag.mint, "sell", raw, me, Vault.payout(ctx))
            val approvals = PhoneTrader.approvals(plan)
            if (approvals.isNotEmpty()) PhoneTrader.run(ctx, proxy, approvals)
            com.castlemints.livebags.diag.Diag.record(ctx, "sale ready for ${bag.symbol}: ${approvals.size} approvals")
        }.onFailure { com.castlemints.livebags.diag.Diag.record(ctx, "sale prep failed: ${it.message?.take(60)}") }
    }

    /**
     * Zip-to-sell started in the app (a bag opened from the card with the zip extra): same sale as the
     * lock screen, with the zipper following it in the app's sheet too.
     */
    fun zipSell(@Suppress("UNUSED_PARAMETER") host: ComponentActivity?, bagId: String) = viewModelScope.launch {
        val bag = store.get(bagId)?.takeIf { it.isOpen && it.mode == BagMode.WALLET } ?: return@launch
        _trade.value = TradeState.Zipping(bag.symbol, "Signing on your phone…", 0.5f)
        val o = PhoneSale.sell(getApplication(), bagId)
        _trade.value = if (o.ok) TradeState.Zipping(bag.symbol, if (o.profit) "Profit bagged" else "Bag closed", 1f, done = true, profit = o.profit, title = o.title, detail = o.detail, signature = o.hash)
            else TradeState.Zipping(bag.symbol, "Couldn't zip it", 0f, failed = true, detail = o.detail)
        refreshWallet()
    }

    fun dismissTrade() {
        pending = null
        _trade.value = TradeState.Idle
    }

    /** One tap from home: a $100 paper bag on the newest Doppler launch. */
    fun quickStartNewest() = viewModelScope.launch {
        runCatching { proxy.recent(1).first().address }
            .onSuccess { quickBag(it) }
            .onFailure { _toast.value = "Couldn't read Doppler's newest launch right now" }
    }

    /** Debug builds only (CI): a LiveBags wallet bag whose sale is a dry run, to film the lock-screen sale. */
    fun debugWalletBag(mint: String, tpPct: Double, slPct: Double) = viewModelScope.launch {
        if (!BuildConfig.DEBUG) return@launch
        val ctx = getApplication<Application>()
        val me = Vault.ensure(ctx)
        refreshWallet()
        runCatching { proxy.token(mint) }.onSuccess { t ->
            val price = t.priceUsd ?: return@onSuccess
            val bag = Bag(
                id = BagStore.newId(), mint = t.address, symbol = (t.symbol ?: "?").uppercase(), name = t.name ?: "Token",
                logoUrl = t.imageUrl, poolAddress = t.topPool?.address, mode = BagMode.WALLET, entryPriceUsd = price,
                amountTokens = 100.0 / price, takeProfitPct = tpPct, stopLossPct = slPct, openedAt = System.currentTimeMillis(),
                lastPriceUsd = price, lastPriceAt = System.currentTimeMillis(), walletAddress = me, decimals = t.decimals,
            )
            store.add(bag)
            PhoneSale.dryRun += bag.id
            BagActions.setPinned(app, bag.id, true)
            _stack.update { listOf(Screen.Home, Screen.BagDetail(bag.id)) }
        }.onFailure { e -> _toast.value = friendly(e) }
    }

    /** Debug builds only: open a paper bag straight from a deep link (used by CI screenshots). */
    fun debugOpen(mint: String, sizeUsd: Double, tpPct: Double, slPct: Double) = viewModelScope.launch {
        val recent = store.bags.value.any { it.mint == mint && it.isOpen && System.currentTimeMillis() - it.openedAt < 60_000 }
        if (recent) return@launch
        runCatching { proxy.token(mint) }
            .onSuccess {
                android.util.Log.i("LiveBags", "debugOpen: token ${it.symbol} ok, opening paper bag")
                openPaperBag(it, sizeUsd, tpPct, slPct)
            }
            .onFailure { e ->
                android.util.Log.w("LiveBags", "debugOpen failed: ${e.javaClass.simpleName}: ${e.message}")
                _toast.value = friendly(e)
            }
    }

    private fun friendly(e: Throwable): String = when (e) {
        is ProxyException -> when (e.status) {
            429 -> "Rate limited, try again in a moment"
            else -> e.message ?: "LiveBags API error"
        }
        else -> "Can't reach the LiveBags API"
    }
}
