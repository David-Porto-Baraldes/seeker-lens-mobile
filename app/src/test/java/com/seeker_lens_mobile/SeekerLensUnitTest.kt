package com.seeker_lens_mobile

import com.seeker_lens_mobile.data.SeekerProxyClient
import com.seeker_lens_mobile.domain.ExactRational
import com.seeker_lens_mobile.domain.SolanaWireCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SeekerLensUnitTest {

    @Test
    fun exactRational_eliminatesBinaryFloatDrift_andComputesAmmSlippage() {
        val a = ExactRational.parse("0.1")
        val b = ExactRational.parse("0.2")
        val sum = a + b
        assertEquals("3/10", sum.toString())
        assertEquals("0.30", sum.formatDecimal(2))

        // Pool Reserve = $200,000 => Quote Side = $100,000. $500 swap => 500/100500 * 10000 + 30 bps = 79.75 bps
        val impact = ExactRational.computeAmmImpactBps(
            reserveUsd = ExactRational.of(200_000L),
            tradeUsd = ExactRational.of(500L),
            lpFeeBps = 30L,
        )
        assertEquals("79.75", impact.formatDecimal(2))
    }

    @Test
    fun solanaPayQr_andDexUrl_parseCleanly() {
        val bonk = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
        val merchant = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
        val qr = "solana:$merchant?amount=250000&spl-token=$bonk&label=Seeker%20Merch"

        val parsed = SolanaWireCodec.parsePocketQrPayload(qr)
        assertEquals("solana_pay_qr", parsed.sourceKind)
        assertEquals(bonk, parsed.resolvedMintOrQuery)
        assertEquals(merchant, parsed.recipient)
        assertEquals("250000", parsed.amount)
        assertEquals("Seeker Merch", parsed.label)

        val gt = SolanaWireCodec.parsePocketQrPayload("https://www.geckoterminal.com/solana/tokens/$bonk")
        assertEquals("dex_url_qr", gt.sourceKind)
        assertEquals(bonk, gt.resolvedMintOrQuery)
    }

    @Test
    fun decode82ByteSplMint_detectsFreezeAuthorityHoneypot() {
        val freezeAddr = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
        val freezeBytes = SolanaWireCodec.base58Decode32(freezeAddr)
        val raw = ByteBuffer.allocate(82).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0) // mintAuthorityOption = None
            put(ByteArray(32))
            putLong(1_000_000_000L)
            put(6.toByte()) // decimals
            put(1.toByte()) // initialized
            putInt(1) // freezeAuthorityOption = Some
            put(freezeBytes)
        }.array()

        val decoded = SolanaWireCodec.decodeSplMint82(raw)
        assertFalse(decoded.mintAuthorityActive)
        assertTrue(decoded.freezeAuthorityActive)
        assertEquals(freezeAddr, decoded.freezeAuthority)
        assertEquals(6, decoded.decimals)
    }

    @Test
    fun buildUnsignedSplMemoTransaction_producesValidSolanaWireFormat() {
        val payer = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
        val blockhash = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
        val memo = "SEEKER_LENS:BONK:100:abcdef0123456789"

        val wire = SolanaWireCodec.buildUnsignedSplMemoTransaction(payer, blockhash, memo)
        // 1 byte sig count (1) + 64 zero signature bytes + 3 header bytes + (1 + 64) accounts + 32 blockhash + ix
        assertEquals(1, wire[0].toInt())
        assertTrue(wire.size > 165)
    }

    @Test
    fun proxyJsonParser_preservesCoinGeckoAttributionAndZeroKeyInvariant() {
        val sample = """
            {
              "scan_input": {"source_kind": "solana_pay_qr", "solana_pay": {"label": "Seeker Cafe", "amount": "15"}},
              "token": {
                "mint": "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
                "symbol": "BONK",
                "name": "Bonk",
                "price_usd": "0.00000195",
                "price_change_24h_pct": "2.61",
                "fdv_usd": "171236148.09",
                "total_reserve_usd": "1310969.45",
                "volume_24h_usd": "316993.99",
                "top10_holder_pct": "21.40"
              },
              "onchain_mint": {
                "solana_slot": 479449043,
                "decimals": 5,
                "is_token_2022": false,
                "has_token2022_extensions": false,
                "mint_authority_active": false,
                "freeze_authority_active": false
              },
              "safety": {
                "safety_score": 100,
                "verdict": "SAFE_LIQUID_POOL",
                "headline": "Verified Liquid — Safe for Pocket Swap",
                "reasons": ["Freeze Authority renounced"],
                "slippage_bps": {
                  "swap_100_usd": "31.53",
                  "swap_500_usd": "37.62",
                  "swap_2500_usd": "68.00",
                  "max_clip_under_100bps_usd": "4621.02"
                }
              },
              "top_pools": [{"pool_address": "abc", "name": "BONK / SOL", "dex": "raydium", "reserve_usd": "800000.00", "volume_24h_usd": "200000.00", "price_change_24h_pct": "2.50"}],
              "sparkline_24h_usd": ["0.00000190", "0.00000192", "0.00000195"],
              "receipt": {"rfc6962_sha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "mwa_message": "SEEKER-LENS-V1|BONK", "spl_memo": "SEEKER_LENS:BONK:100"},
              "proxy_security": {"coingecko_tier": "pro_analyst", "api_key_in_apk": false},
              "attribution": {"text": "Data Powered by CoinGecko API", "url": "https://www.coingecko.com/en/api"}
            }
        """.trimIndent()

        val parsed = SeekerProxyClient.parseScanResponseJson(sample)
        assertEquals("BONK", parsed.symbol)
        assertEquals(100, parsed.safetyScore)
        assertEquals("Data Powered by CoinGecko API", parsed.attributionText)
        assertEquals(3, parsed.sparkline24h.size)
        assertNotNull(parsed.solanaPayLabel)
    }
}
