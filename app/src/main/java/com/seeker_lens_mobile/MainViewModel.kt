package com.seeker_lens_mobile

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.seeker_lens_mobile.data.PocketScanResult
import com.seeker_lens_mobile.data.PocketWatchRule
import com.seeker_lens_mobile.data.RadarPoolItem
import com.seeker_lens_mobile.data.SeekerProxyClient
import com.seeker_lens_mobile.data.SeekerWalletPerks
import com.seeker_lens_mobile.domain.ExactRational
import com.seeker_lens_mobile.domain.SolanaWireCodec
import com.seeker_lens_mobile.hardware.PocketAlertNotifier
import com.seeker_lens_mobile.hardware.PocketWatchWorker
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.SeekerSignInPayload
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PocketTab {
    SCAN,
    RADAR,
    ALERTS,
    WALLET,
}

data class SeekerLensUiState(
    val activeTab: PocketTab = PocketTab.SCAN,
    val queryInput: String = "bonk",
    val cameraOpen: Boolean = false,
    val isMainnetMwa: Boolean = false, // Defaults to solana:devnet so MWA FakeWallet & Devnet work out of the box
    val isScanning: Boolean = false,
    val isRadarLoading: Boolean = false,
    val isWalletBusy: Boolean = false,
    val swapClipUsd: Int = 500,
    val currentScan: PocketScanResult? = null,
    val radarPools: List<RadarPoolItem> = emptyList(),
    val watchRules: List<PocketWatchRule> = emptyList(),
    val connectedAddress: String? = null,
    val walletLabel: String? = null,
    val walletPerks: SeekerWalletPerks? = null,
    val latestSignatureTitle: String? = null,
    val latestSignatureProof: String? = null,
    val statusBanner: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val dialogs = SeekerConnectDialogState()

    private var seekerConnect: SeekerConnect<ComponentActivity> = buildClient(isMainnet = false)

    private val _uiState = MutableStateFlow(
        SeekerLensUiState(
            watchRules = PocketAlertNotifier.loadWatchRules(application),
        )
    )
    val uiState: StateFlow<SeekerLensUiState> = _uiState.asStateFlow()

    init {
        PocketAlertNotifier.ensureNotificationChannel(application)
        PocketWatchWorker.schedulePeriodicSentinel(application)
        observeWalletAuthorization()
        viewModelScope.launch {
            runCatching { seekerConnect.restore() }
        }
        scanToken("bonk")
        refreshRadar()
    }

    private fun buildClient(isMainnet: Boolean): SeekerConnect<ComponentActivity> {
        val app = getApplication<Application>()
        return SeekerConnect(
            SeekerConnectConfig(
                identity = DappIdentity(
                    "Seeker Lens",
                    SeekerProxyClient.PROXY_BASE_URL,
                    "favicon.ico",
                ),
                chain = if (isMainnet) "solana:mainnet" else "solana:devnet",
            ),
            MwaSeekerLink(app),
            SharedPreferencesAuthorizationCache(app),
            dialogs,
        )
    }

    private fun observeWalletAuthorization() {
        seekerConnect.authorization
            .onEach { auth ->
                val account = auth?.accounts?.firstOrNull()
                _uiState.update {
                    it.copy(
                        connectedAddress = account?.address,
                        walletLabel = account?.label,
                    )
                }
                if (account != null) {
                    refreshWalletPerks(account.address)
                }
            }
            .launchIn(viewModelScope)
    }

    fun selectTab(tab: PocketTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == PocketTab.RADAR && _uiState.value.radarPools.isEmpty()) {
            refreshRadar()
        }
    }

    fun updateQueryInput(text: String) {
        _uiState.update { it.copy(queryInput = text) }
    }

    fun setCameraOpen(open: Boolean) {
        _uiState.update { it.copy(cameraOpen = open) }
    }

    fun selectSwapClipUsd(amountUsd: Int) {
        _uiState.update { it.copy(swapClipUsd = amountUsd) }
    }

    fun computeCustomClipSlippageBps(reserveUsdStr: String, clipUsd: Int): String {
        val reserveQ = ExactRational.parse(reserveUsdStr)
        val tradeQ = ExactRational.of(clipUsd.toLong(), 1L)
        return ExactRational.computeAmmImpactBps(reserveQ, tradeQ, lpFeeBps = 30L).formatDecimal(2)
    }

    fun toggleMwaNetwork(isMainnet: Boolean) {
        if (_uiState.value.isMainnetMwa == isMainnet) return
        viewModelScope.launch {
            runCatching { seekerConnect.disconnect() }
            seekerConnect = buildClient(isMainnet)
            _uiState.update {
                it.copy(
                    isMainnetMwa = isMainnet,
                    connectedAddress = null,
                    walletLabel = null,
                    walletPerks = null,
                    statusBanner = "Switched Mobile Wallet Adapter target to ${if (isMainnet) "solana:mainnet" else "solana:devnet"}",
                )
            }
            observeWalletAuthorization()
        }
    }

    fun handleIncomingQrOrNfc(rawPayload: String) {
        val parsed = SolanaWireCodec.parsePocketQrPayload(rawPayload)
        _uiState.update {
            it.copy(
                activeTab = PocketTab.SCAN,
                cameraOpen = false,
                queryInput = parsed.resolvedMintOrQuery,
                statusBanner = "Scanned ${parsed.sourceKind.replace('_', ' ').uppercase()}: ${parsed.label ?: parsed.resolvedMintOrQuery.take(14)}",
            )
        }
        scanToken(rawPayload)
    }

    fun scanToken(rawQuery: String = _uiState.value.queryInput) {
        val q = rawQuery.trim().ifEmpty { "bonk" }
        _uiState.update { it.copy(isScanning = true, statusBanner = null) }
        viewModelScope.launch {
            try {
                val result = SeekerProxyClient.fetchPocketScan(q)
                PocketAlertNotifier.pulseHaptic(
                    getApplication(),
                    isDanger = result.verdict == "DANGER_DO_NOT_SWAP",
                )
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        currentScan = result,
                        queryInput = q,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        statusBanner = "Scan failed: ${e.message?.take(120) ?: "Check network"}",
                    )
                }
            }
        }
    }

    fun refreshRadar() {
        _uiState.update { it.copy(isRadarLoading = true) }
        viewModelScope.launch {
            try {
                val pools = SeekerProxyClient.fetchTrendingRadar()
                _uiState.update { it.copy(isRadarLoading = false, radarPools = pools) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRadarLoading = false,
                        statusBanner = "Radar refresh error: ${e.message?.take(100)}",
                    )
                }
            }
        }
    }

    fun armAlertForCurrentToken(priceAboveUsd: String?, minReserveUsd: String?) {
        val scan = _uiState.value.currentScan ?: return
        val rule = PocketWatchRule(
            ruleId = "${scan.symbol.lowercase()}-${System.currentTimeMillis() % 10000}",
            symbol = scan.symbol,
            mint = scan.mint,
            priceAboveUsd = priceAboveUsd?.trim()?.takeIf { it.isNotEmpty() },
            priceBelowUsd = null,
            minReserveUsd = minReserveUsd?.trim()?.takeIf { it.isNotEmpty() },
        )
        val updated = listOf(rule) + _uiState.value.watchRules.filterNot { it.mint == scan.mint }
        PocketAlertNotifier.saveWatchRules(getApplication(), updated)
        _uiState.update {
            it.copy(
                watchRules = updated,
                statusBanner = "Armed pocket push alert for ${scan.symbol} (WorkManager active)",
            )
        }
    }

    fun removeWatchRule(ruleId: String) {
        val updated = _uiState.value.watchRules.filterNot { it.ruleId == ruleId }
        PocketAlertNotifier.saveWatchRules(getApplication(), updated)
        _uiState.update { it.copy(watchRules = updated) }
    }

    fun evaluateAndFireLivePushAlertNow() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val scan = _uiState.value.currentScan
            try {
                val triggered = SeekerProxyClient.evaluateWatchRules(_uiState.value.watchRules)
                if (triggered.isNotEmpty()) {
                    val first = triggered.first()
                    val posted = PocketAlertNotifier.firePocketNotification(
                        context = app,
                        title = "Seeker Lens Alert: ${first.symbol} ($${first.livePriceUsd})",
                        body = "${first.reasons.joinToString(" • ")} | Pool Reserve: $${first.liveReserveUsd}",
                        mintToOpen = first.mint,
                    )
                    _uiState.update {
                        it.copy(
                            statusBanner = if (posted) {
                                "Push notification dispatched: ${first.symbol} at $${first.livePriceUsd}"
                            } else {
                                "Alert triggered (${first.symbol} $${first.livePriceUsd}) — grant notification permission to display banner"
                            }
                        )
                    }
                } else if (scan != null) {
                    val posted = PocketAlertNotifier.firePocketNotification(
                        context = app,
                        title = "Seeker Lens Live Check: ${scan.symbol} ($${scan.priceUsd})",
                        body = "Safety ${scan.safetyScore}/100 (${scan.headline}) • DEX Reserve $${scan.totalReserveUsd}",
                        mintToOpen = scan.mint,
                    )
                    _uiState.update {
                        it.copy(
                            statusBanner = if (posted) {
                                "Live CoinGecko push alert posted for ${scan.symbol} ($${scan.priceUsd})"
                            } else {
                                "Live check complete — grant POST_NOTIFICATIONS permission"
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(statusBanner = "Alert check error: ${e.message?.take(100)}")
                }
            }
        }
    }

    private fun refreshWalletPerks(wallet: String) {
        viewModelScope.launch {
            runCatching {
                SeekerProxyClient.fetchWalletPerks(wallet, isMainnet = _uiState.value.isMainnetMwa)
            }.onSuccess { perks ->
                _uiState.update { it.copy(walletPerks = perks) }
            }
        }
    }

    fun connectWallet(host: ComponentActivity) = runWalletAction(host, "MWA Connect") {
        val auth = seekerConnect.connect(host)
        val addr = auth.accounts.first().address
        refreshWalletPerks(addr)
        "Authorized ${addr.take(6)}…${addr.takeLast(6)} on ${auth.chain}"
    }

    fun signInWithSolana(host: ComponentActivity) = runWalletAction(host, "SIWS Sign-In") {
        val res = seekerConnect.signIn(
            host,
            SeekerSignInPayload(
                domain = "seeker-lens-proxy-952479300704.europe-west1.run.app",
                statement = "Sign in to Seeker Lens Pocket Token & DEX Liquidity Guardian",
            ),
        )
        refreshWalletPerks(res.address)
        "SIWS Verified: ${SolanaWireCodec.base58Encode(res.signature).take(32)}…"
    }

    fun signSafetyReceiptMessage(host: ComponentActivity) = runWalletAction(host, "MWA Signed Safety Receipt") {
        val address = _uiState.value.connectedAddress
            ?: seekerConnect.connect(host).accounts.first().address
        val scan = _uiState.value.currentScan
        val message = scan?.mwaSignableMessage
            ?: "SEEKER-LENS-V1|SOL|${SolanaWireCodec.WRAPPED_SOL_MINT}|VERIFIED"
        val sigBytes = seekerConnect.signMessages(
            host,
            listOf(address),
            listOf(message.toByteArray(Charsets.UTF_8)),
        ).single()
        val sigB58 = SolanaWireCodec.base58Encode(sigBytes)
        "Ed25519 Signature (${sigBytes.size}B): $sigB58"
    }

    fun signSplMemoTransaction(host: ComponentActivity, broadcastOnChain: Boolean = false) =
        runWalletAction(
            host,
            if (broadcastOnChain) "MWA Broadcast SPL Memo Tx" else "MWA Signed SPL Memo v2 Tx",
        ) {
            val address = _uiState.value.connectedAddress
                ?: seekerConnect.connect(host).accounts.first().address
            val blockhash = SeekerProxyClient.fetchLatestBlockhash(_uiState.value.isMainnetMwa)
            val memo = _uiState.value.currentScan?.splMemoPayload
                ?: "SEEKER_LENS:SOL:VERIFIED"
            val unsignedTx = SolanaWireCodec.buildUnsignedSplMemoTransaction(
                feePayerBase58 = address,
                recentBlockhashBase58 = blockhash,
                memoText = memo,
            )
            if (broadcastOnChain) {
                val txSig = seekerConnect.signAndSendTransactions(host, listOf(unsignedTx)).single()
                "On-Chain Tx Signature: ${SolanaWireCodec.base58Encode(txSig)}"
            } else {
                val signedWire = seekerConnect.signTransactions(host, listOf(unsignedTx)).single()
                val ed25519Sig = if (signedWire.size >= 65) signedWire.copyOfRange(1, 65) else signedWire
                "Signed Wire Tx (${signedWire.size}B) • Sig: ${SolanaWireCodec.base58Encode(ed25519Sig)}"
            }
        }

    fun disconnectWallet() {
        viewModelScope.launch {
            runCatching { seekerConnect.disconnect() }
            _uiState.update {
                it.copy(
                    connectedAddress = null,
                    walletLabel = null,
                    walletPerks = null,
                    latestSignatureTitle = null,
                    latestSignatureProof = null,
                    statusBanner = "Wallet disconnected",
                )
            }
        }
    }

    private fun runWalletAction(
        host: ComponentActivity,
        title: String,
        block: suspend () -> String,
    ) {
        if (_uiState.value.isWalletBusy) return
        _uiState.update { it.copy(isWalletBusy = true, statusBanner = null) }
        host.lifecycleScope.launch {
            try {
                val proof = block()
                _uiState.update {
                    it.copy(
                        latestSignatureTitle = title,
                        latestSignatureProof = proof,
                        statusBanner = "$title succeeded",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SeekerConnectException) {
                _uiState.update {
                    it.copy(statusBanner = "$title cancelled/failed: ${e.code} (${e.message ?: ""})")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(statusBanner = "$title error: ${e.message?.take(120)}")
                }
            } finally {
                _uiState.update { it.copy(isWalletBusy = false) }
            }
        }
    }
}
