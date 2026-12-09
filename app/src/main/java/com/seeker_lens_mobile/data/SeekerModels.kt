package com.seeker_lens_mobile.data

data class PoolSummary(
    val poolAddress: String,
    val name: String,
    val dex: String,
    val reserveUsd: String,
    val volume24hUsd: String,
    val priceChange24hPct: String,
)

data class PocketScanResult(
    val sourceKind: String,
    val solanaPayLabel: String?,
    val solanaPayAmount: String?,
    val solanaPayRecipient: String?,
    val mint: String,
    val symbol: String,
    val name: String,
    val priceUsd: String,
    val priceChange24hPct: String,
    val fdvUsd: String,
    val totalReserveUsd: String,
    val volume24hUsd: String,
    val top10HolderPct: String?,
    val solanaSlot: Long,
    val decimals: Int,
    val isToken2022: Boolean,
    val hasToken2022Extensions: Boolean,
    val mintAuthorityActive: Boolean,
    val mintAuthority: String?,
    val freezeAuthorityActive: Boolean,
    val freezeAuthority: String?,
    val safetyScore: Int,
    val verdict: String,
    val headline: String,
    val reasons: List<String>,
    val swap100ImpactBps: String,
    val swap500ImpactBps: String,
    val swap2500ImpactBps: String,
    val maxSafe100BpsUsd: String,
    val topPools: List<PoolSummary>,
    val sparkline24h: List<Double>,
    val rfc6962Sha256: String,
    val mwaSignableMessage: String,
    val splMemoPayload: String,
    val coingeckoTier: String,
    val attributionText: String,
    val attributionUrl: String,
)

data class RadarPoolItem(
    val poolAddress: String,
    val name: String,
    val baseMint: String,
    val dex: String,
    val priceUsd: String,
    val priceChange24hPct: String,
    val reserveUsd: String,
    val volume24hUsd: String,
)

data class PocketWatchRule(
    val ruleId: String,
    val symbol: String,
    val mint: String,
    val priceAboveUsd: String?,
    val priceBelowUsd: String?,
    val minReserveUsd: String?,
)

data class TriggeredAlertItem(
    val ruleId: String,
    val symbol: String,
    val mint: String,
    val livePriceUsd: String,
    val liveReserveUsd: String,
    val reasons: List<String>,
)

data class SeekerWalletPerks(
    val wallet: String,
    val network: String,
    val solBalance: String,
    val splTokenAccounts: Int,
    val token2022Accounts: Int,
    val seekerGenesisDetected: Boolean,
    val skrTier: String,
    val perksUnlocked: List<String>,
)
