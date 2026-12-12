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
import com.funkatronics.encoders.Base58
import android.util.Base64
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.SeekerSignInPayload
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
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
    /** Debug only: fixed states of the premium pieces, for CI screenshots. */
    data object Gallery : Screen
}

data class WalletState(
    val address: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    /** The wallet proved ownership via Sign-In with Solana (no funds needed). */
    val verified: Boolean = false,
    /** Verified Seeker owner (holds a Seeker Genesis Token). */
    val seeker: Boolean = false,
    val seekerNumber: Int? = null,
    val maxPinned: Int = com.castlemints.livebags.seeker.Seeker.FREE_PINNED,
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

    // ---- Wallet (Seeker Connect over Mobile Wallet Adapter) ----
    val dialogs = SeekerConnectDialogState()
    private val seekerConnect = SeekerConnect(
        SeekerConnectConfig(
            identity = DappIdentity("LiveBags", "https://github.com/livebags-team/livebags", "favicon.ico"),
            chain = "solana:mainnet",
        ),
        MwaSeekerLink(application),
        SharedPreferencesAuthorizationCache(application),
        dialogs,
    )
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
        val quote: ProxyClient.Quote,
        val solPriceUsd: Double,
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

    /** Checks the connected wallet for a Seeker Genesis Token and unlocks the Seeker perks. */
    private fun checkSeeker(address: String?) {
        val ctx = getApplication<Application>()
        if (address == null) {
            com.castlemints.livebags.seeker.Seeker.clear(ctx)
            _wallet.update { it.copy(seeker = false, seekerNumber = null, maxPinned = com.castlemints.livebags.seeker.Seeker.FREE_PINNED) }
            return
        }
        viewModelScope.launch {
            runCatching { proxy.seeker(address) }
                .onSuccess { s ->
                    com.castlemints.livebags.seeker.Seeker.save(ctx, address, s.seeker, s.memberNumber)
                    _wallet.update {
                        it.copy(seeker = s.seeker, seekerNumber = s.memberNumber, maxPinned = com.castlemints.livebags.seeker.Seeker.maxPinned(ctx))
                    }
                    if (s.seeker) com.castlemints.livebags.diag.Diag.record(ctx, "Seeker verified (#${s.memberNumber})")
                }
        }
    }

    init {
        seekerConnect.authorization
            .onEach { auth ->
                val address = auth?.accounts?.firstOrNull()?.address
                val prev = _wallet.value.address
                val changed = address != prev
                // Dropping the wallet, or switching to a different account, clears the SIWS-verified flag.
                // A fresh connect (prev == null) keeps whatever connect()/signIn just set.
                val keepVerified = address != null && (prev == null || prev == address)
                _wallet.update { it.copy(address = address, verified = if (keepVerified) it.verified else false) }
                if (changed && address != null && _stack.value.lastOrNull() == Screen.Import) loadImport()
                if (changed) checkSeeker(address)
            }
            .launchIn(viewModelScope)
        viewModelScope.launch { runCatching { seekerConnect.restore() } }
        checkForUpdate()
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
                        quotes[b.mint]?.priceUsd?.let { p -> store.update(b.id) { it.copy(lastPriceUsd = p, lastPriceAt = now) } }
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
    /**
     * Connect with Seeker using Sign-In with Solana: authorize and prove wallet ownership in one tap,
     * with no funds and no transaction. A judge testing the APK (on a Seeker or with the Fake Wallet)
     * sees the full connect-and-sign flow here. If the wallet doesn't support SIWS, fall back to a plain
     * authorize so connecting still works.
     */
    fun connect(host: ComponentActivity) = host.lifecycleScope.launch {
        _wallet.update { it.copy(busy = true, message = null) }
        try {
            val payload = SeekerSignInPayload(
                domain = "livebags.app",
                statement = "Sign in to LiveBags to track and secure your bags.",
            )
            val result = seekerConnect.signIn(host, payload)
            // signIn also authorizes, so the authorization flow sets the address; mark it verified.
            _wallet.update { it.copy(verified = true) }
            com.castlemints.livebags.diag.Diag.record(getApplication(), "Wallet verified (SIWS) ${result.address.take(4)}…")
        } catch (e: SeekerConnectException) {
            // SIWS unsupported or declined: fall back to a plain connect so authorization still happens.
            val siws = runCatching {
                seekerConnect.connect(host); true
            }.getOrElse { false }
            if (!siws) _wallet.update { it.copy(message = "Wallet: ${e.code}") }
        } finally {
            _wallet.update { it.copy(busy = false) }
        }
    }

    /** Re-prove ownership on demand (the Home "Verify wallet" action). Signs a message, no funds. */
    fun verifyWallet(host: ComponentActivity) = host.lifecycleScope.launch {
        _wallet.update { it.copy(busy = true, message = null) }
        try {
            seekerConnect.signIn(host, SeekerSignInPayload(domain = "livebags.app", statement = "Verify your wallet for LiveBags."))
            _wallet.update { it.copy(verified = true) }
        } catch (e: SeekerConnectException) {
            _wallet.update { it.copy(message = "Verify: ${e.code}") }
        } finally {
            _wallet.update { it.copy(busy = false) }
        }
    }

    fun disconnect() = viewModelScope.launch { runCatching { seekerConnect.disconnect() } }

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
            _import.value = ImportState(error = "Connect your wallet first")
            return@launch
        }
        _import.value = ImportState(loading = true)
        val holdings = runCatching { proxy.holdings(address) }
        val pnl = runCatching { proxy.pnl(address) }.getOrNull().orEmpty()
        holdings
            .onSuccess { h ->
                _import.value = ImportState(
                    holdings = h.holdings.filter { (it.valueUsd ?: 0.0) >= 0.5 && it.tokenType != "native" },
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

    // ---- Real trades (Jupiter, signed in the Seeker wallet) ----

    private suspend fun solPrice(): Double =
        proxy.prices(listOf(TradeMath.WSOL))[TradeMath.WSOL]?.priceUsd ?: throw IllegalStateException("No SOL price right now")

    private fun impactWarning(impact: Double?): String? = when {
        impact == null -> null
        impact >= 5 -> "High price impact (${"%.1f".format(impact)}%). You'd move the price against yourself; consider a smaller size."
        impact >= 2 -> "Price impact is ${"%.1f".format(impact)}%."
        else -> null
    }

    /** Step 1 of a buy: quote SOL -> token for [sizeUsd] and show the review sheet. */
    fun reviewBuy(token: TokenDetail, sizeUsd: Double, tpPct: Double, slPct: Double) = viewModelScope.launch {
        if (_wallet.value.address == null) { _toast.value = "Connect your wallet first"; return@launch }
        _trade.value = TradeState.Working("Finding the best route…")
        try {
            val decimals = token.decimals ?: proxy.token(token.address).decimals
                ?: throw IllegalStateException("Couldn't read this token's decimals")
            val sol = solPrice()
            val lamports = TradeMath.lamportsFor(sizeUsd, sol)
            val q = proxy.quote(TradeMath.WSOL, token.address, lamports.toString())
            val out = TradeMath.fromBaseUnits(q.summary.outAmount, decimals)
            val minOut = q.summary.minOutAmount?.let { TradeMath.fromBaseUnits(it, decimals) }
            val sym = (token.symbol ?: "?").uppercase()
            pending = Pending(true, q, sol, token, null, decimals, tpPct, slPct)
            _trade.value = TradeState.Review(
                isBuy = true, symbol = sym, logoUrl = token.imageUrl,
                payText = "${"%.4f".format(TradeMath.fromBaseUnits(q.summary.inAmount, 9))} SOL  (${Fmt.usd(sizeUsd)})",
                receiveText = "≈ ${Fmt.amount(out)} $sym",
                minReceiveText = minOut?.let { "${Fmt.amount(it)} $sym" },
                priceImpactPct = q.summary.priceImpactPct,
                route = q.summary.route,
                warning = impactWarning(q.summary.priceImpactPct),
            )
        } catch (e: Exception) {
            _trade.value = TradeState.Failed(friendly(e))
        }
    }

    /** Step 1 of a sell: quote the whole bag back to SOL. */
    fun reviewSell(bag: Bag) = viewModelScope.launch {
        if (_wallet.value.address == null) { _toast.value = "Connect your wallet to sell"; return@launch }
        _trade.value = TradeState.Working("Finding the best route…")
        try {
            val decimals = bag.decimals ?: proxy.token(bag.mint).decimals
                ?: throw IllegalStateException("Couldn't read this token's decimals")
            val raw = sellableRaw(bag, decimals)
            val sol = solPrice()
            val q = proxy.quote(bag.mint, TradeMath.WSOL, raw)
            val solOut = TradeMath.fromBaseUnits(q.summary.outAmount, 9)
            pending = Pending(false, q, sol, null, bag, decimals, bag.takeProfitPct, bag.stopLossPct)
            _trade.value = TradeState.Review(
                isBuy = false, symbol = bag.symbol, logoUrl = bag.logoUrl,
                payText = "${Fmt.amount(TradeMath.fromBaseUnits(raw, decimals))} ${bag.symbol}",
                receiveText = "≈ ${"%.4f".format(solOut)} SOL  (${Fmt.usd(solOut * sol)})",
                minReceiveText = q.summary.minOutAmount?.let { "${"%.4f".format(TradeMath.fromBaseUnits(it, 9))} SOL" },
                priceImpactPct = q.summary.priceImpactPct,
                route = q.summary.route,
                warning = impactWarning(q.summary.priceImpactPct),
            )
        } catch (e: Exception) {
            _trade.value = TradeState.Failed(friendly(e))
        }
    }

    /** Step 2: build the transaction, have the wallet sign and send it, then wait for confirmation. */
    fun confirmTrade(host: ComponentActivity) = host.lifecycleScope.launch {
        val p = pending ?: return@launch
        val user = _wallet.value.address ?: run { _trade.value = TradeState.Failed("Wallet disconnected"); return@launch }
        try {
            _trade.value = TradeState.Working("Preparing transaction…")
            val tx = proxy.swapTransaction(p.quote, user)
            val bytes = Base64.decode(tx.swapTransaction, Base64.DEFAULT)
            _trade.value = TradeState.Working("Approve in your wallet…")
            val sigBytes = seekerConnect.signAndSendTransactions(host, listOf(bytes)).single()
            val sig = Base58.encodeToString(sigBytes)
            _trade.value = TradeState.Working("Confirming on Solana…")
            var confirmed = false
            repeat(40) {
                if (confirmed) return@repeat
                delay(1500)
                val st = runCatching { proxy.txStatus(sig) }.getOrNull()
                if (st?.failed == true) throw IllegalStateException("The transaction failed on-chain (price may have moved). Nothing was swapped.")
                if (st?.status == "confirmed" || st?.status == "finalized") confirmed = true
            }
            if (!confirmed) throw IllegalStateException("Sent, but not confirmed yet. Check your wallet history for $sig")
            val bagId = if (p.isBuy) recordBuy(p, sig, user) else recordSell(p, sig)
            pending = null
            _trade.value = TradeState.Done(p.isBuy, sig, bagId)
        } catch (e: SeekerConnectException) {
            _trade.value = TradeState.Failed("Wallet: ${e.code}")
        } catch (e: Exception) {
            _trade.value = TradeState.Failed(e.message ?: friendly(e))
        }
    }

    /**
     * The bag's amount as base units, capped at what the wallet really holds now, so a sale never asks
     * for tokens that aren't there (e.g. a buy that filled a little under its quote).
     */
    private suspend fun sellableRaw(bag: Bag, decimals: Int): String {
        val owner = bag.walletAddress ?: _wallet.value.address ?: throw IllegalStateException("Connect your wallet to sell")
        val bagRaw = TradeMath.toBaseUnits(bag.amountTokens, decimals)
        val held = runCatching { proxy.walletToken(owner, bag.mint).raw }.getOrNull()
        val raw = if (held != null) TradeMath.sellAmountRaw(bagRaw, held) else bagRaw
        if (raw == "0") throw IllegalStateException("Your wallet doesn't hold any ${bag.symbol} any more")
        return raw
    }

    /** What a confirmed transaction really moved for [owner]; retries briefly while the RPC indexes it. */
    private suspend fun actualDelta(sig: String, owner: String, mint: String): com.castlemints.livebags.data.TxDelta? {
        repeat(4) { attempt ->
            val d = runCatching { proxy.txDelta(sig, owner, mint) }.getOrNull()
            if (d != null && !d.failed) return d
            delay(1200L * (attempt + 1))
        }
        return null
    }

    private suspend fun recordBuy(p: Pending, sig: String, user: String): String {
        val t = p.token!!
        // Record what actually landed in the wallet, not what the quote predicted.
        val got = actualDelta(sig, user, t.address)?.tokenDeltaRaw?.takeIf { (it.toBigIntegerOrNull() ?: java.math.BigInteger.ZERO).signum() > 0 }
        val tokensRaw = got ?: p.quote.summary.outAmount
        val entry = TradeMath.fillPriceUsd(p.quote.summary.inAmount, p.solPriceUsd, tokensRaw, p.decimals)
        val bag = Bag(
            id = BagStore.newId(),
            mint = t.address,
            symbol = (t.symbol ?: "?").uppercase(),
            name = t.name ?: t.symbol ?: "Token",
            logoUrl = t.imageUrl,
            poolAddress = t.topPool?.address,
            mode = BagMode.WALLET,
            entryPriceUsd = entry,
            amountTokens = TradeMath.fromBaseUnits(tokensRaw, p.decimals),
            takeProfitPct = p.tpPct,
            stopLossPct = p.slPct,
            openedAt = System.currentTimeMillis(),
            lastPriceUsd = entry,
            lastPriceAt = System.currentTimeMillis(),
            walletAddress = user,
            decimals = p.decimals,
            openTxSig = sig,
        )
        store.add(bag)
        if (!BagActions.setPinned(app, bag.id, true)) {
            _toast.value = "Bought. Pin limit reached, so this bag isn't live yet."
        }
        _stack.update { listOf(Screen.Home, Screen.BagDetail(bag.id)) }
        loadBagCandles(bag.id)
        return bag.id
    }

    private suspend fun recordSell(p: Pending, sig: String): String = recordSellResult(p, sig).first

    /** Closes the bag at the real proceeds. Returns (bagId, exit price, SOL received). */
    private suspend fun recordSellResult(p: Pending, sig: String): Triple<String, Double, Double> {
        val bag = p.bag!!
        val owner = bag.walletAddress ?: _wallet.value.address
        val d = owner?.let { actualDelta(sig, it, bag.mint) }
        // SOL the wallet really gained (after fees); fall back to the quote if the chain read isn't ready.
        val lamportsOut = d?.solDeltaLamports?.takeIf { (it.toBigIntegerOrNull() ?: java.math.BigInteger.ZERO).signum() > 0 } ?: p.quote.summary.outAmount
        val tokensIn = d?.tokenDeltaRaw?.removePrefix("-")?.takeIf { it != "0" } ?: p.quote.summary.inAmount
        val exit = TradeMath.salePriceUsd(tokensIn, p.decimals, lamportsOut, p.solPriceUsd)
        BagActions.close(app, bag.id, exit, CloseReason.MANUAL)
        store.update(bag.id) { it.copy(closeTxSig = sig) }
        return Triple(bag.id, exit, TradeMath.fromBaseUnits(lamportsOut, 9))
    }

    /**
     * Zip-to-sell from the Live Update: the zipper is already half way in the notification and here.
     * Quote what the wallet holds, open the wallet approval at once, and let the zipper follow the sale:
     * approved -> sending -> confirmed -> zipped shut with the real proceeds. A big price impact falls
     * back to the normal review sheet so nothing risky is signed in a hurry.
     */
    fun zipSell(host: ComponentActivity, bagId: String) = host.lifecycleScope.launch {
        val bag = store.get(bagId)?.takeIf { it.isOpen && it.mode == BagMode.WALLET } ?: return@launch
        // Opened cold from the notification: give the saved wallet session a moment to restore.
        val user = _wallet.value.address
            ?: kotlinx.coroutines.withTimeoutOrNull(3000) { _wallet.first { it.address != null }.address }
        val ctx = getApplication<Application>()
        com.castlemints.livebags.live.ZipState.hold(bag.id)
        com.castlemints.livebags.haptics.Haptics.zip(ctx, com.castlemints.livebags.haptics.Haptics.ZipRun.HALF)
        fun stage(text: String, zip: Float) { _trade.value = TradeState.Zipping(bag.symbol, text, zip) }
        try {
            if (user == null) throw IllegalStateException("Connect your wallet to sell this bag")
            if (bag.walletAddress != null && bag.walletAddress != user) throw IllegalStateException("This bag belongs to a different wallet")
            stage("Finding the best price…", 0.5f)
            val decimals = bag.decimals ?: proxy.token(bag.mint).decimals ?: throw IllegalStateException("Couldn't read this token's decimals")
            val raw = sellableRaw(bag, decimals)
            val sol = solPrice()
            val q = proxy.quote(bag.mint, TradeMath.WSOL, raw)
            val p = Pending(false, q, sol, null, bag, decimals, bag.takeProfitPct, bag.stopLossPct)
            if ((q.summary.priceImpactPct ?: 0.0) > 3.0) {
                // Too much price impact to sign on one tap: show the full review instead.
                com.castlemints.livebags.live.ZipState.clear(bag.id)
                reviewSell(bag)
                return@launch
            }
            val tx = proxy.swapTransaction(q, user)
            val bytes = Base64.decode(tx.swapTransaction, Base64.DEFAULT)
            stage("Approve in your wallet to zip it shut", 0.5f)
            val sigBytes = seekerConnect.signAndSendTransactions(host, listOf(bytes)).single()
            val sig = Base58.encodeToString(sigBytes)
            com.castlemints.livebags.live.ZipState.stage(bag.id, com.castlemints.livebags.live.ZipState.Stage.CONFIRMING)
            stage("Zipping… confirming on Solana", 0.62f)
            var confirmed = false
            for (i in 0 until 40) {
                delay(1500)
                val st = runCatching { proxy.txStatus(sig) }.getOrNull()
                if (st?.failed == true) throw IllegalStateException("The sale failed on-chain (price moved). Your tokens are still in your wallet.")
                if (st?.status == "confirmed" || st?.status == "finalized") { confirmed = true; break }
                stage("Zipping… confirming on Solana", (0.62f + i * 0.02f).coerceAtMost(0.86f))
            }
            if (!confirmed) throw IllegalStateException("Sent, but not confirmed yet. Check your wallet history.")
            // Zip the notification shut, then record the real result.
            com.castlemints.livebags.live.ZipState.finish(bag.id)
            com.castlemints.livebags.haptics.Haptics.zip(ctx, com.castlemints.livebags.haptics.Haptics.ZipRun.SHUT)
            // Let the card run its zip shut and read "Confirmed · zipped shut" before the bag closes.
            delay(com.castlemints.livebags.live.ZipState.CLOSE_MS + 400)
            val (_, exit, solGot) = recordSellResult(p, sig)
            com.castlemints.livebags.live.ZipState.clear(bag.id)
            val pct = BagMath.pnlPct(bag.entryPriceUsd, exit)
            val usd = BagMath.pnlUsd(bag.entryPriceUsd, exit, bag.amountTokens)
            val profit = usd >= 0
            com.castlemints.livebags.live.LiveUpdates.postSecured(ctx, bag, exit, solGot)
            _trade.value = TradeState.Zipping(
                bag.symbol, if (profit) "Profit bagged" else "Bag closed", 1f, done = true, profit = profit,
                title = "${bag.symbol} ${BagMath.signedPct(pct)} · ${Fmt.signedUsd(usd)}",
                detail = "Received ${"%.4f".format(solGot)} SOL", signature = sig,
            )
            pending = null
        } catch (e: SeekerConnectException) {
            com.castlemints.livebags.live.ZipState.clear(bag.id)
            _trade.value = TradeState.Zipping(bag.symbol, "Sale cancelled", 0f, failed = true, detail = "Nothing was sold. Your bag is still live.")
        } catch (e: Exception) {
            com.castlemints.livebags.live.ZipState.clear(bag.id)
            _trade.value = TradeState.Zipping(bag.symbol, "Couldn't zip it", 0f, failed = true, detail = e.message ?: friendly(e))
        }
    }

    fun dismissTrade() {
        pending = null
        _trade.value = TradeState.Idle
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
            402 -> "Your CoinGecko plan doesn't include this data"
            429 -> "Rate limited, try again in a moment"
            503 -> "The data proxy has no API key configured"
            else -> e.message ?: "Proxy error"
        }
        else -> "Can't reach the LiveBags proxy"
    }
}
