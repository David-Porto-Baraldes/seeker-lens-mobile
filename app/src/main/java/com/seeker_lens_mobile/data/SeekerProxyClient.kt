package com.seeker_lens_mobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Zero-Key Network Client for Seeker Lens.
 *
 * Security Invariant: No CoinGecko API key is ever bundled inside the Android APK.
 * All market & DEX pool queries route through our Cloud Run proxy (`PROXY_BASE_URL`),
 * which also hosts `/.well-known/assetlinks.json` for MWA DappIdentity domain verification.
 */
object SeekerProxyClient {
    const val PROXY_BASE_URL = "https://seeker-lens-proxy-952479300704.europe-west1.run.app"
    const val COINGECKO_ATTR_TEXT = "Data Powered by CoinGecko API"
    const val COINGECKO_ATTR_URL = "https://www.coingecko.com/en/api"

    private const val DEVNET_RPC_URL = "https://api.devnet.solana.com"
    private const val MAINNET_RPC_URL = "https://api.mainnet-beta.solana.com"

    suspend fun fetchPocketScan(query: String): PocketScanResult = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query.trim().ifEmpty { "bonk" }, "UTF-8")
        val raw = httpGet("$PROXY_BASE_URL/api/v1/scan?q=$encoded")
        parseScanResponseJson(raw)
    }

    suspend fun fetchTrendingRadar(): List<RadarPoolItem> = withContext(Dispatchers.IO) {
        val raw = httpGet("$PROXY_BASE_URL/api/v1/radar")
        parseRadarResponseJson(raw)
    }

    suspend fun evaluateWatchRules(rules: List<PocketWatchRule>): List<TriggeredAlertItem> =
        withContext(Dispatchers.IO) {
            if (rules.isEmpty()) return@withContext emptyList()
            val arr = JSONArray()
            for (r in rules) {
                val obj = JSONObject()
                obj.put("rule_id", r.ruleId)
                obj.put("mint", r.mint)
                if (!r.priceAboveUsd.isNullOrBlank()) obj.put("price_above_usd", r.priceAboveUsd)
                if (!r.priceBelowUsd.isNullOrBlank()) obj.put("price_below_usd", r.priceBelowUsd)
                if (!r.minReserveUsd.isNullOrBlank()) obj.put("min_reserve_usd", r.minReserveUsd)
                arr.put(obj)
            }
            val body = JSONObject().put("rules", arr).toString()
            val raw = httpPostJson("$PROXY_BASE_URL/api/v1/alerts/evaluate", body)
            val root = JSONObject(raw)
            val trigArr = root.optJSONArray("triggered") ?: JSONArray()
            buildList {
                for (i in 0 until trigArr.length()) {
                    val item = trigArr.getJSONObject(i)
                    val reasonsJson = item.optJSONArray("reasons") ?: JSONArray()
                    val reasons = buildList {
                        for (j in 0 until reasonsJson.length()) add(reasonsJson.optString(j))
                    }
                    add(
                        TriggeredAlertItem(
                            ruleId = item.optString("rule_id"),
                            symbol = item.optString("symbol"),
                            mint = item.optString("mint"),
                            livePriceUsd = item.optString("live_price_usd"),
                            liveReserveUsd = item.optString("live_reserve_usd"),
                            reasons = reasons,
                        )
                    )
                }
            }
        }

    suspend fun fetchWalletPerks(wallet: String, isMainnet: Boolean): SeekerWalletPerks =
        withContext(Dispatchers.IO) {
            val net = if (isMainnet) "mainnet" else "devnet"
            val raw = httpGet("$PROXY_BASE_URL/api/v1/seeker-perks/$wallet?network=$net")
            val root = JSONObject(raw)
            val perksArr = root.optJSONArray("perks_unlocked") ?: JSONArray()
            val perks = buildList {
                for (i in 0 until perksArr.length()) add(perksArr.optString(i))
            }
            SeekerWalletPerks(
                wallet = root.optString("wallet", wallet),
                network = root.optString("network", net),
                solBalance = root.optString("sol_balance", "0.0000"),
                splTokenAccounts = root.optInt("spl_token_accounts", 0),
                token2022Accounts = root.optInt("token2022_accounts", 0),
                seekerGenesisDetected = root.optBoolean("seeker_genesis_detected", false),
                skrTier = root.optString("skr_tier", "SEEKER_POCKET_SENTINEL"),
                perksUnlocked = perks,
            )
        }

    suspend fun fetchLatestBlockhash(isMainnet: Boolean): String = withContext(Dispatchers.IO) {
        val rpcUrl = if (isMainnet) MAINNET_RPC_URL else DEVNET_RPC_URL
        val req = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put("method", "getLatestBlockhash")
            .put("params", JSONArray().put(JSONObject().put("commitment", "confirmed")))
            .toString()
        val resp = httpPostJson(rpcUrl, req)
        val root = JSONObject(resp)
        val blockhash = root.optJSONObject("result")
            ?.optJSONObject("value")
            ?.optString("blockhash")
            .orEmpty()
        if (blockhash.isBlank()) {
            throw IOException("Solana RPC getLatestBlockhash returned empty hash")
        }
        blockhash
    }

    fun parseScanResponseJson(rawJson: String): PocketScanResult {
        val root = JSONObject(rawJson)
        val scanInput = root.optJSONObject("scan_input") ?: JSONObject()
        val solPay = scanInput.optJSONObject("solana_pay")
        val tok = root.getJSONObject("token")
        val mintObj = root.optJSONObject("onchain_mint") ?: JSONObject()
        val safety = root.getJSONObject("safety")
        val slip = safety.optJSONObject("slippage_bps") ?: JSONObject()
        val receipt = root.optJSONObject("receipt") ?: JSONObject()
        val proxySec = root.optJSONObject("proxy_security") ?: JSONObject()
        val attr = root.optJSONObject("attribution") ?: JSONObject()

        val reasonsArr = safety.optJSONArray("reasons") ?: JSONArray()
        val reasons = buildList {
            for (i in 0 until reasonsArr.length()) add(reasonsArr.optString(i))
        }

        val poolsArr = root.optJSONArray("top_pools") ?: JSONArray()
        val pools = buildList {
            for (i in 0 until poolsArr.length()) {
                val p = poolsArr.getJSONObject(i)
                add(
                    PoolSummary(
                        poolAddress = p.optString("pool_address"),
                        name = p.optString("name"),
                        dex = p.optString("dex"),
                        reserveUsd = p.optString("reserve_usd", "0.00"),
                        volume24hUsd = p.optString("volume_24h_usd", "0.00"),
                        priceChange24hPct = p.optString("price_change_24h_pct", "0.00"),
                    )
                )
            }
        }

        val sparkArr = root.optJSONArray("sparkline_24h_usd") ?: JSONArray()
        val spark = buildList {
            for (i in 0 until sparkArr.length()) {
                sparkArr.optString(i).toDoubleOrNull()?.let { add(it) }
            }
        }

        val top10Raw = if (tok.isNull("top10_holder_pct")) null else tok.optString("top10_holder_pct").takeIf { it.isNotBlank() }

        return PocketScanResult(
            sourceKind = scanInput.optString("source_kind", "direct_mint"),
            solanaPayLabel = solPay?.optString("label")?.takeIf { it.isNotBlank() && it != "null" },
            solanaPayAmount = solPay?.optString("amount")?.takeIf { it.isNotBlank() && it != "null" },
            solanaPayRecipient = solPay?.optString("recipient")?.takeIf { it.isNotBlank() && it != "null" },
            mint = tok.optString("mint"),
            symbol = tok.optString("symbol", "TOKEN"),
            name = tok.optString("name", "Solana Token"),
            priceUsd = tok.optString("price_usd", "0.0000"),
            priceChange24hPct = tok.optString("price_change_24h_pct", "0.00"),
            fdvUsd = tok.optString("fdv_usd", "0.00"),
            totalReserveUsd = tok.optString("total_reserve_usd", "0.00"),
            volume24hUsd = tok.optString("volume_24h_usd", "0.00"),
            top10HolderPct = top10Raw,
            solanaSlot = mintObj.optLong("solana_slot", 0L),
            decimals = mintObj.optInt("decimals", 9),
            isToken2022 = mintObj.optBoolean("is_token_2022", false),
            hasToken2022Extensions = mintObj.optBoolean("has_token2022_extensions", false),
            mintAuthorityActive = mintObj.optBoolean("mint_authority_active", false),
            mintAuthority = if (mintObj.isNull("mint_authority")) null else mintObj.optString("mint_authority").takeIf { it.isNotBlank() },
            freezeAuthorityActive = mintObj.optBoolean("freeze_authority_active", false),
            freezeAuthority = if (mintObj.isNull("freeze_authority")) null else mintObj.optString("freeze_authority").takeIf { it.isNotBlank() },
            safetyScore = safety.optInt("safety_score", 50),
            verdict = safety.optString("verdict", "CAUTION_SMALL_SIZE"),
            headline = safety.optString("headline", "Pocket Safety Scan"),
            reasons = reasons,
            swap100ImpactBps = slip.optString("swap_100_usd", "30.00"),
            swap500ImpactBps = slip.optString("swap_500_usd", "30.00"),
            swap2500ImpactBps = slip.optString("swap_2500_usd", "30.00"),
            maxSafe100BpsUsd = slip.optString("max_clip_under_100bps_usd", "0.00"),
            topPools = pools,
            sparkline24h = spark,
            rfc6962Sha256 = receipt.optString("rfc6962_sha256"),
            mwaSignableMessage = receipt.optString("mwa_message"),
            splMemoPayload = receipt.optString("spl_memo"),
            coingeckoTier = proxySec.optString("coingecko_tier", "pro_analyst"),
            attributionText = attr.optString("text", COINGECKO_ATTR_TEXT),
            attributionUrl = attr.optString("url", COINGECKO_ATTR_URL),
        )
    }

    fun parseRadarResponseJson(rawJson: String): List<RadarPoolItem> {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("pools") ?: JSONArray()
        return buildList {
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                add(
                    RadarPoolItem(
                        poolAddress = p.optString("pool_address"),
                        name = p.optString("name"),
                        baseMint = p.optString("base_mint"),
                        dex = p.optString("dex"),
                        priceUsd = p.optString("price_usd", "0.0000"),
                        priceChange24hPct = p.optString("price_change_24h_pct", "0.00"),
                        reserveUsd = p.optString("reserve_usd", "0.00"),
                        volume24hUsd = p.optString("volume_24h_usd", "0.00"),
                    )
                )
            }
        }
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "SeekerLens-Android/1.0")
        }
        return readHttpBody(conn)
    }

    private fun httpPostJson(urlStr: String, jsonBody: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "SeekerLens-Android/1.0")
        }
        conn.outputStream.use { os ->
            os.write(jsonBody.toByteArray(Charsets.UTF_8))
        }
        return readHttpBody(conn)
    }

    private fun readHttpBody(conn: HttpURLConnection): String {
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IOException("HTTP $code: ${text.take(220)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
