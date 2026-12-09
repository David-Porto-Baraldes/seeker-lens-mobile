package com.seeker_lens_mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.seeker_lens_mobile.data.PocketScanResult
import com.seeker_lens_mobile.data.SeekerProxyClient
import com.seeker_lens_mobile.hardware.LiveQrCameraViewfinder
import com.seeker_lens_mobile.hardware.PocketAlertNotifier
import com.seeker_lens_mobile.hardware.generateQrBitmap
import com.seeker_lens_mobile.ui.theme.CoinGeckoLime
import com.seeker_lens_mobile.ui.theme.SeekerAmber
import com.seeker_lens_mobile.ui.theme.SeekerCardBg
import com.seeker_lens_mobile.ui.theme.SeekerCardElevated
import com.seeker_lens_mobile.ui.theme.SeekerCrimson
import com.seeker_lens_mobile.ui.theme.SeekerEmerald
import com.seeker_lens_mobile.ui.theme.SeekerLensTheme
import com.seeker_lens_mobile.ui.theme.SeekerObsidian
import com.seeker_lens_mobile.ui.theme.SeekerPurple
import com.seeker_lens_mobile.ui.theme.SeekerTextMuted
import com.solanamobile.seekerconnect.compose.SeekerConnectButton
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        inspectIncomingIntent(intent)

        setContent {
            SeekerLensTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                SeekerLensApp(
                    state = state,
                    viewModel = viewModel,
                    hostActivity = this,
                )
                SeekerConnectDialogs(viewModel.dialogs)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        inspectIncomingIntent(intent)
    }

    private fun inspectIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val notifMint = intent.getStringExtra(PocketAlertNotifier.EXTRA_SCAN_MINT)
        if (!notifMint.isNullOrBlank()) {
            viewModel.handleIncomingQrOrNfc(notifMint)
            return
        }
        val dataUri = intent.dataString
        if (!dataUri.isNullOrBlank()) {
            viewModel.handleIncomingQrOrNfc(dataUri)
            return
        }
        if (intent.action == NfcAdapter.ACTION_NDEF_DISCOVERED) {
            val rawMsgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
            }
            val firstMsg = rawMsgs?.firstOrNull() as? NdefMessage
            val payloadBytes = firstMsg?.records?.firstOrNull()?.payload
            if (payloadBytes != null && payloadBytes.isNotEmpty()) {
                val decoded = String(payloadBytes, Charsets.UTF_8).trim()
                if (decoded.isNotEmpty()) {
                    viewModel.handleIncomingQrOrNfc(decoded)
                }
            }
        }
    }
}

@Composable
fun SeekerLensApp(
    state: SeekerLensUiState,
    viewModel: MainViewModel,
    hostActivity: ComponentActivity,
) {
    val context = LocalContext.current

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.setCameraOpen(granted)
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        viewModel.evaluateAndFireLivePushAlertNow()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = SeekerObsidian,
        topBar = {
            SeekerTopHeader(
                state = state,
                onToggleMainnet = { viewModel.toggleMwaNetwork(it) },
                onWalletBadgeClick = { viewModel.selectTab(PocketTab.WALLET) },
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = SeekerCardBg,
                tonalElevation = 8.dp,
            ) {
                NavigationBarItem(
                    selected = state.activeTab == PocketTab.SCAN,
                    onClick = { viewModel.selectTab(PocketTab.SCAN) },
                    icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan") },
                    label = { Text("Scan") },
                )
                NavigationBarItem(
                    selected = state.activeTab == PocketTab.RADAR,
                    onClick = { viewModel.selectTab(PocketTab.RADAR) },
                    icon = { Icon(Icons.Default.Radar, contentDescription = "Radar") },
                    label = { Text("Radar") },
                )
                NavigationBarItem(
                    selected = state.activeTab == PocketTab.ALERTS,
                    onClick = { viewModel.selectTab(PocketTab.ALERTS) },
                    icon = { Icon(Icons.Default.NotificationsActive, contentDescription = "Alerts") },
                    label = { Text("Alerts") },
                )
                NavigationBarItem(
                    selected = state.activeTab == PocketTab.WALLET,
                    onClick = { viewModel.selectTab(PocketTab.WALLET) },
                    icon = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = "Seeker") },
                    label = { Text("Seeker") },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            state.statusBanner?.let { banner ->
                Surface(
                    color = SeekerCardElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = banner,
                        color = SeekerEmerald,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            when (state.activeTab) {
                PocketTab.SCAN -> ScanBeforeYouBuyScreen(
                    state = state,
                    viewModel = viewModel,
                    onToggleCamera = {
                        if (state.cameraOpen) {
                            viewModel.setCameraOpen(false)
                        } else {
                            val hasCam = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasCam) viewModel.setCameraOpen(true)
                            else cameraPermLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onSignReceiptClick = {
                        viewModel.selectTab(PocketTab.WALLET)
                        viewModel.signSafetyReceiptMessage(hostActivity)
                    },
                )

                PocketTab.RADAR -> TrendingRadarScreen(
                    state = state,
                    onRefresh = { viewModel.refreshRadar() },
                    onInspectPoolMint = { mintOrPool ->
                        viewModel.selectTab(PocketTab.SCAN)
                        viewModel.scanToken(mintOrPool)
                    },
                )

                PocketTab.ALERTS -> PocketAlertsScreen(
                    state = state,
                    onArmCurrent = { above, floor -> viewModel.armAlertForCurrentToken(above, floor) },
                    onRemoveRule = { viewModel.removeWatchRule(it) },
                    onTriggerLiveTest = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.evaluateAndFireLivePushAlertNow()
                        }
                    },
                )

                PocketTab.WALLET -> SeekerWalletScreen(
                    state = state,
                    onConnect = { viewModel.connectWallet(hostActivity) },
                    onSignInSiws = { viewModel.signInWithSolana(hostActivity) },
                    onSignReceipt = { viewModel.signSafetyReceiptMessage(hostActivity) },
                    onSignMemoTx = { broadcast -> viewModel.signSplMemoTransaction(hostActivity, broadcast) },
                    onDisconnect = { viewModel.disconnectWallet() },
                )
            }
        }
    }
}

@Composable
private fun SeekerTopHeader(
    state: SeekerLensUiState,
    onToggleMainnet: (Boolean) -> Unit,
    onWalletBadgeClick: () -> Unit,
) {
    Surface(
        color = SeekerCardBg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 38.dp, bottom = 10.dp, start = 14.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(SeekerEmerald),
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        text = "SEEKER LENS",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        letterSpacing = 1.2.sp,
                    )
                    Text(
                        text = "Pocket QR/NFC Token Safety & DEX Guard",
                        color = SeekerTextMuted,
                        fontSize = 11.sp,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    color = if (state.isMainnetMwa) SeekerPurple.copy(alpha = 0.25f) else SeekerEmerald.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.clickable { onToggleMainnet(!state.isMainnetMwa) },
                ) {
                    Text(
                        text = if (state.isMainnetMwa) "MAINNET" else "DEVNET",
                        color = if (state.isMainnetMwa) Color(0xFFD8B4FE) else SeekerEmerald,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    color = SeekerCardElevated,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.clickable { onWalletBadgeClick() },
                ) {
                    val addr = state.connectedAddress
                    Text(
                        text = if (addr != null) "${addr.take(4)}…${addr.takeLast(4)}" else "MWA Wallet",
                        color = if (addr != null) SeekerEmerald else SeekerTextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScanBeforeYouBuyScreen(
    state: SeekerLensUiState,
    viewModel: MainViewModel,
    onToggleCamera: () -> Unit,
    onSignReceiptClick: () -> Unit,
) {
    val scroll = rememberScrollState()
    var showShareQr by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Search / Mint / Solana Pay Input + Camera QR Toggle
        Card(
            colors = CardDefaults.cardColors(containerColor = SeekerCardBg),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.queryInput,
                        onValueChange = { viewModel.updateQueryInput(it) },
                        label = { Text("Scan QR, Solana Pay URI, or Mint", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { viewModel.scanToken(state.queryInput) },
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(SeekerEmerald),
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Run Scan", tint = Color(0xFF03140C))
                    }
                    IconButton(
                        onClick = onToggleCamera,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (state.cameraOpen) SeekerCrimson else SeekerPurple),
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Camera QR", tint = Color.White)
                    }
                }

                if (state.cameraOpen) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(2.dp, SeekerEmerald, RoundedCornerShape(14.dp)),
                    ) {
                        LiveQrCameraViewfinder(
                            onQrDetected = { qr -> viewModel.handleIncomingQrOrNfc(qr) },
                            modifier = Modifier.fillMaxSize(),
                        )
                        Text(
                            text = "Point Seeker Camera at Solana Pay / Token Mint QR",
                            color = SeekerEmerald,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .background(Color(0xCC060D12))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                // Quick One-Tap Pocket Presets (including Solana Pay QR simulation!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val presets = listOf(
                        "BONK" to "bonk",
                        "SOL" to "sol",
                        "JUP" to "jup",
                        "WIF" to "wif",
                        "USDC" to "usdc",
                        "Solana Pay QR" to "solana:9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM?amount=250000&spl-token=DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263&label=Seeker%20Merch",
                    )
                    presets.forEach { (label, query) ->
                        AssistChip(
                            onClick = { viewModel.handleIncomingQrOrNfc(query) },
                            label = { Text(label, fontSize = 11.sp) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = SeekerCardElevated,
                                labelColor = SeekerEmerald,
                            ),
                        )
                    }
                }
            }
        }

        if (state.isScanning && state.currentScan == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = SeekerEmerald)
            }
        }

        state.currentScan?.let { scan ->
            PocketVerdictCard(
                scan = scan,
                selectedClipUsd = state.swapClipUsd,
                computedClipBps = viewModel.computeCustomClipSlippageBps(scan.totalReserveUsd, state.swapClipUsd),
                onSelectClip = { viewModel.selectSwapClipUsd(it) },
                onSignReceiptClick = onSignReceiptClick,
                onToggleShareQr = { showShareQr = !showShareQr },
            )

            if (showShareQr) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SeekerCardBg),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Peer-to-Peer Seeker Safety QR (${scan.symbol})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                        val qrBitmap = remember(scan.mint) {
                            generateQrBitmap("solana:${scan.mint}?label=${scan.symbol}_Verified_${scan.safetyScore}", 420)
                        }
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Solana Safety QR",
                            modifier = Modifier
                                .size(170.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                        Text(
                            text = "Another Seeker can scan this QR or tap via NFC",
                            color = SeekerTextMuted,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }

        CoinGeckoAttributionFooter()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PocketVerdictCard(
    scan: PocketScanResult,
    selectedClipUsd: Int,
    computedClipBps: String,
    onSelectClip: (Int) -> Unit,
    onSignReceiptClick: () -> Unit,
    onToggleShareQr: () -> Unit,
) {
    val verdictColor = when (scan.verdict) {
        "SAFE_LIQUID_POOL" -> SeekerEmerald
        "DANGER_DO_NOT_SWAP" -> SeekerCrimson
        else -> SeekerAmber
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = SeekerCardBg),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.border(1.dp, verdictColor.copy(alpha = 0.55f), RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Solana Pay Banner if scanned from merchant QR
            if (scan.sourceKind == "solana_pay_qr") {
                Surface(
                    color = SeekerPurple.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "SOLANA PAY QR • ${scan.solanaPayLabel ?: "Merchant Request"} " +
                            (scan.solanaPayAmount?.let { "• Amount: $it ${scan.symbol}" } ?: ""),
                        color = Color(0xFFE9D5FF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // Header: Symbol + Price + Safety Score Ring
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = scan.symbol,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 22.sp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = scan.name,
                            color = SeekerTextMuted,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "$${scan.priceUsd} USD  (${if (scan.priceChange24hPct.startsWith("-")) "" else "+"}${scan.priceChange24hPct}% 24h)",
                        color = if (scan.priceChange24hPct.startsWith("-")) SeekerCrimson else SeekerEmerald,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    Text(
                        text = "Mint: ${scan.mint.take(8)}…${scan.mint.takeLast(8)} • Slot #${scan.solanaSlot}",
                        color = SeekerTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    )
                }

                Surface(
                    color = verdictColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.border(1.dp, verdictColor, RoundedCornerShape(14.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "${scan.safetyScore}/100",
                            color = verdictColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                        )
                        Text(
                            text = "SAFETY",
                            color = verdictColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Plain-Language Verdict Headline
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (scan.verdict == "SAFE_LIQUID_POOL") Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = verdictColor,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = scan.headline,
                    color = verdictColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }

            // Key Metrics Grid (CoinGecko Reserve, 24h Volume, FDV, Max 100-bps Safe Clip)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricTile("DEX Reserve", "$${scan.totalReserveUsd}", Modifier.weight(1f))
                MetricTile("24h Volume", "$${scan.volume24hUsd}", Modifier.weight(1f))
                MetricTile("100bps Safe Clip", "$${scan.maxSafe100BpsUsd}", Modifier.weight(1f))
            }

            // Binary 82-Byte SPL Mint On-Chain Authority Badges
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AuthorityPill(
                    label = if (scan.freezeAuthorityActive) "Freeze Auth: ACTIVE" else "Freeze Auth: Renounced",
                    isSafe = !scan.freezeAuthorityActive,
                )
                AuthorityPill(
                    label = if (scan.mintAuthorityActive) "Mint Auth: ACTIVE" else "Mint Auth: Immutable",
                    isSafe = !scan.mintAuthorityActive,
                )
                AuthorityPill(
                    label = if (scan.isToken2022) "Token-2022" else "SPL Token Standard",
                    isSafe = !scan.hasToken2022Extensions,
                )
                scan.top10HolderPct?.let { pct ->
                    AuthorityPill(label = "Top-10 Holders: $pct%", isSafe = (pct.toDoubleOrNull() ?: 0.0) < 50.0)
                }
            }

            // 24h Hourly CoinGecko OHLCV Sparkline
            if (scan.sparkline24h.size >= 3) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SeekerCardElevated)
                        .padding(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("24h Solana DEX Pool Price Curve", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text("CoinGecko OHLCV", fontSize = 10.sp, color = CoinGeckoLime)
                    }
                    Spacer(Modifier.height(6.dp))
                    SparklineCanvas(
                        points = scan.sparkline24h,
                        strokeColor = verdictColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    )
                }
            }

            // Exact-Q Pocket Swap Slippage Simulator
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SeekerCardElevated)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Exact-Q Pocket Swap Impact", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "$computedClipBps bps",
                        color = SeekerEmerald,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(100, 500, 2500, 10000).forEach { clip ->
                        FilterChip(
                            selected = selectedClipUsd == clip,
                            onClick = { onSelectClip(clip) },
                            label = { Text("$$clip", fontSize = 11.sp) },
                        )
                    }
                }
            }

            // Plain-Language Reasons
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                scan.reasons.forEach { reason ->
                    Text(
                        text = "• $reason",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 16.sp,
                    )
                }
            }

            // Top Solana DEX Pools from CoinGecko
            if (scan.topPools.isNotEmpty()) {
                Text(
                    text = "Top Active Solana DEX Pools (CoinGecko Onchain)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = CoinGeckoLime,
                )
                scan.topPools.take(3).forEach { pool ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SeekerCardElevated)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pool.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(pool.dex.uppercase(), fontSize = 10.sp, color = SeekerTextMuted)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Res: $${pool.reserveUsd}", fontSize = 11.sp, color = SeekerEmerald)
                            Text("Vol: $${pool.volume24hUsd}", fontSize = 10.sp, color = SeekerTextMuted)
                        }
                    }
                }
            }

            // Action Row: Sign via MWA + Share QR
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onSignReceiptClick,
                    colors = ButtonDefaults.buttonColors(containerColor = SeekerEmerald),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sign Receipt (MWA)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(onClick = onToggleShareQr) {
                    Icon(Icons.Default.QrCode2, contentDescription = "QR", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("QR", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun TrendingRadarScreen(
    state: SeekerLensUiState,
    onRefresh: () -> Unit,
    onInspectPoolMint: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Solana Long-Tail DEX Radar", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text("Tap any trending pool to run 82-byte SPL & liquidity audit", color = SeekerTextMuted, fontSize = 12.sp)
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh Radar", tint = SeekerEmerald)
            }
        }

        if (state.isRadarLoading && state.radarPools.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SeekerEmerald)
            }
        }

        state.radarPools.forEach { item ->
            Card(
                colors = CardDefaults.cardColors(containerColor = SeekerCardBg),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onInspectPoolMint(item.baseMint.ifBlank { item.name.substringBefore(" /") })
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.name, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            text = "${item.dex.uppercase()} • Mint ${item.baseMint.take(6)}…${item.baseMint.takeLast(4)}",
                            color = SeekerTextMuted,
                            fontSize = 11.sp,
                        )
                        Text(
                            text = "Pool Reserve: $${item.reserveUsd} • 24h Vol: $${item.volume24hUsd}",
                            color = SeekerTextMuted,
                            fontSize = 11.sp,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("$${item.priceUsd}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        val neg = item.priceChange24hPct.startsWith("-")
                        Text(
                            text = "${if (neg) "" else "+"}${item.priceChange24hPct}%",
                            color = if (neg) SeekerCrimson else SeekerEmerald,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        CoinGeckoAttributionFooter()
    }
}

@Composable
private fun PocketAlertsScreen(
    state: SeekerLensUiState,
    onArmCurrent: (String?, String?) -> Unit,
    onRemoveRule: (String) -> Unit,
    onTriggerLiveTest: () -> Unit,
) {
    val scan = state.currentScan
    var targetPrice by remember(scan?.mint) { mutableStateOf(scan?.priceUsd ?: "0.000001") }
    var reserveFloor by remember(scan?.mint) { mutableStateOf("250000") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Pocket Price & Liquidity Push Alerts", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        Text(
            text = "Android WorkManager evaluates armed Solana long-tail tokens against CoinGecko Onchain reserves to warn before liquidity rug-drops.",
            color = SeekerTextMuted,
            fontSize = 12.sp,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = SeekerCardBg),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Arm Watch for ${scan?.symbol ?: "Current Token"}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = SeekerEmerald,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = targetPrice,
                        onValueChange = { targetPrice = it },
                        label = { Text("Price >= USD", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = reserveFloor,
                        onValueChange = { reserveFloor = it },
                        label = { Text("Min Reserve USD", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onArmCurrent(targetPrice, reserveFloor) },
                        colors = ButtonDefaults.buttonColors(containerColor = SeekerEmerald),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Arm Pocket Watch", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    Button(
                        onClick = onTriggerLiveTest,
                        colors = ButtonDefaults.buttonColors(containerColor = SeekerPurple),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Test Push Alert", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        Text("Armed Watchlist (${state.watchRules.size})", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        state.watchRules.forEach { rule ->
            Card(
                colors = CardDefaults.cardColors(containerColor = SeekerCardBg),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rule.symbol, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            text = "Price >= $${rule.priceAboveUsd ?: "—"} • Liquidity Floor $${rule.minReserveUsd ?: "—"}",
                            color = SeekerTextMuted,
                            fontSize = 11.sp,
                        )
                    }
                    IconButton(onClick = { onRemoveRule(rule.ruleId) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Rule", tint = SeekerCrimson)
                    }
                }
            }
        }

        CoinGeckoAttributionFooter()
    }
}

@Composable
private fun SeekerWalletScreen(
    state: SeekerLensUiState,
    onConnect: () -> Unit,
    onSignInSiws: () -> Unit,
    onSignReceipt: () -> Unit,
    onSignMemoTx: (Boolean) -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Seeker Connect & Mobile Wallet Adapter", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        Text(
            text = "Cryptographically sign RFC 6962 CoinGecko token safety receipts or stamp SPL Memo v2 audit transactions via Seeker Vault, Phantom, Solflare, or MWA Fake Wallet.",
            color = SeekerTextMuted,
            fontSize = 12.sp,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = SeekerCardBg),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val addr = state.connectedAddress
                if (addr == null) {
                    SeekerConnectButton(
                        onClick = onConnect,
                        enabled = !state.isWalletBusy,
                        darkTheme = true,
                    )
                    OutlinedButton(
                        onClick = onSignInSiws,
                        enabled = !state.isWalletBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Sign-In With Solana (SIWS)")
                    }
                } else {
                    Text(
                        text = "Connected (${if (state.isMainnetMwa) "solana:mainnet" else "solana:devnet"})",
                        color = SeekerEmerald,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                    Text(
                        text = addr,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = SeekerTextMuted,
                    )

                    Button(
                        onClick = onSignReceipt,
                        enabled = !state.isWalletBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = SeekerEmerald),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Sign Safety Receipt (MWA signMessages)", fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = { onSignMemoTx(false) },
                        enabled = !state.isWalletBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = SeekerPurple),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Sign SPL Memo v2 Tx (MWA signTransactions)", color = Color.White, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = { onSignMemoTx(true) },
                        enabled = !state.isWalletBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Sign & Broadcast SPL Memo On-Chain")
                    }

                    OutlinedButton(
                        onClick = onDisconnect,
                        enabled = !state.isWalletBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Disconnect Wallet", color = SeekerCrimson)
                    }
                }
            }
        }

        // Latest Cryptographic Signature Proof Box
        state.latestSignatureProof?.let { proof ->
            Card(
                colors = CardDefaults.cardColors(containerColor = SeekerCardElevated),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.border(1.dp, SeekerEmerald, RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = state.latestSignatureTitle ?: "MWA Cryptographic Proof",
                        color = SeekerEmerald,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                    Text(
                        text = proof,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    )
                    state.currentScan?.let { scan ->
                        Text(
                            text = "RFC 6962 Leaf SHA-256: ${scan.rfc6962Sha256}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = SeekerTextMuted,
                        )
                    }
                }
            }
        }

        // Seeker Hardware & Genesis Token (SGT / SKR) Perks Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SeekerCardBg),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Seeker Genesis Token (SGT) & \$SKR Perks",
                    fontWeight = FontWeight.Bold,
                    color = SeekerEmerald,
                    fontSize = 14.sp,
                )
                val perks = state.walletPerks
                if (perks != null) {
                    Text("Tier: ${perks.skrTier} • Balance: ${perks.solBalance} SOL", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "SPL Accounts: ${perks.splTokenAccounts} • Token-2022 Accounts: ${perks.token2022Accounts} • SGT Hardware NFT: ${if (perks.seekerGenesisDetected) "VERIFIED" else "Standard Mode"}",
                        fontSize = 11.sp,
                        color = SeekerTextMuted,
                    )
                    perks.perksUnlocked.forEach { p ->
                        Text("✓ $p", fontSize = 11.sp, color = SeekerEmerald)
                    }
                } else {
                    Text(
                        text = "Connect your Seeker / MWA wallet to verify Token-2022 Seeker Genesis Token (SGT) holdings, SOL balance, and \$SKR Guardian perks.",
                        fontSize = 12.sp,
                        color = SeekerTextMuted,
                    )
                }
            }
        }

        CoinGeckoAttributionFooter()
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(SeekerCardElevated)
            .padding(8.dp),
    ) {
        Text(label, fontSize = 10.sp, color = SeekerTextMuted)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AuthorityPill(label: String, isSafe: Boolean) {
    val c = if (isSafe) SeekerEmerald else SeekerAmber
    Surface(
        color = c.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.border(1.dp, c.copy(alpha = 0.5f), RoundedCornerShape(8.dp)),
    ) {
        Text(
            text = label,
            color = c,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SparklineCanvas(
    points: List<Double>,
    strokeColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        val minV = points.minOrNull() ?: 0.0
        val maxV = points.maxOrNull() ?: 1.0
        val span = (maxV - minV).takeIf { it > 0.0 } ?: 1.0
        val path = Path()
        points.forEachIndexed { i, v ->
            val x = (i.toFloat() / (points.size - 1).toFloat()) * size.width
            val normY = ((v - minV) / span).toFloat()
            val y = size.height - (normY * (size.height - 6f)) - 3f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = strokeColor,
            style = Stroke(width = 4f, cap = StrokeCap.Round),
        )
        val lastY = size.height - (((points.last() - minV) / span).toFloat() * (size.height - 6f)) - 3f
        drawCircle(color = strokeColor, radius = 6f, center = Offset(size.width, lastY))
    }
}

@Composable
private fun CoinGeckoAttributionFooter() {
    val uriHandler = LocalUriHandler.current
    Surface(
        color = SeekerCardBg,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { uriHandler.openUri(SeekerProxyClient.COINGECKO_ATTR_URL) },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(CoinGeckoLime),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = SeekerProxyClient.COINGECKO_ATTR_TEXT,
                    color = CoinGeckoLime,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
            }
            Text(
                text = "coingecko.com/api ↗",
                color = SeekerTextMuted,
                fontSize = 11.sp,
            )
        }
    }
}
