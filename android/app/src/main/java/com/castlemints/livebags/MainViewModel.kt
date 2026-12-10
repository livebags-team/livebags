package com.castlemints.livebags

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.castlemints.livebags.data.Bag
import com.castlemints.livebags.data.BagMode
import com.castlemints.livebags.data.BagStore
import com.castlemints.livebags.data.Candle
import com.castlemints.livebags.data.CloseReason
import com.castlemints.livebags.data.Holding
import com.castlemints.livebags.data.PriceQuote
import com.castlemints.livebags.data.SearchHit
import com.castlemints.livebags.data.TokenDetail
import com.castlemints.livebags.data.TokenPnl
import com.castlemints.livebags.live.BagActions
import com.castlemints.livebags.net.ProxyException
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
}

data class WalletState(val address: String? = null, val busy: Boolean = false, val message: String? = null)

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
            identity = DappIdentity("LiveBags", "https://github.com/castlejnr2-droid/livebags", "favicon.ico"),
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

    init {
        seekerConnect.authorization
            .onEach { auth ->
                val address = auth?.accounts?.firstOrNull()?.address
                val changed = address != _wallet.value.address
                _wallet.update { it.copy(address = address) }
                if (changed && address != null && _stack.value.lastOrNull() == Screen.Import) loadImport()
            }
            .launchIn(viewModelScope)
        viewModelScope.launch { runCatching { seekerConnect.restore() } }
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
    fun connect(host: ComponentActivity) = host.lifecycleScope.launch {
        _wallet.update { it.copy(busy = true, message = null) }
        try {
            seekerConnect.connect(host)
        } catch (e: SeekerConnectException) {
            _wallet.update { it.copy(message = "Wallet: ${e.code}") }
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
    fun quickBag(mint: String) = viewModelScope.launch {
        runCatching { proxy.token(mint) }
            .onSuccess { openPaperBag(it, 100.0, 10.0, 10.0) }
            .onFailure { e -> _toast.value = friendly(e) }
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

    /** Opens a simulated position at the live price and pins its Live Update. */
    fun openPaperBag(token: TokenDetail, sizeUsd: Double, tpPct: Double, slPct: Double, pin: Boolean = true) {
        viewModelScope.launch {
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
                _toast.value = "You can pin up to ${BagStore.MAX_PINNED} Live Updates. Unpin one first."
            }
            _stack.update { listOf(Screen.Home, Screen.BagDetail(bag.id)) }
            loadBagCandles(bag.id)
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
            _toast.value = "You can pin up to ${BagStore.MAX_PINNED} Live Updates. Unpin one first."
        }
        _stack.update { listOf(Screen.Home, Screen.BagDetail(bag.id)) }
        loadBagCandles(bag.id)
    }

    // ---- Bag actions ----
    fun togglePin(bag: Bag) {
        if (!BagActions.setPinned(app, bag.id, !bag.pinned)) {
            _toast.value = "You can pin up to ${BagStore.MAX_PINNED} Live Updates. Unpin one first."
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

    /** Debug builds only: open a paper bag straight from a deep link (used by CI screenshots). */
    fun debugOpen(mint: String, sizeUsd: Double, tpPct: Double, slPct: Double) = viewModelScope.launch {
        val recent = store.bags.value.any { it.mint == mint && it.isOpen && System.currentTimeMillis() - it.openedAt < 60_000 }
        if (recent) return@launch
        runCatching { proxy.token(mint) }
            .onSuccess { openPaperBag(it, sizeUsd, tpPct, slPct) }
            .onFailure { e -> _toast.value = friendly(e) }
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
