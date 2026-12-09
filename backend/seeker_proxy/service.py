"""Live Zero-Key CoinGecko Onchain DEX + Solana Mainnet/Devnet RPC Pocket Service."""

from __future__ import annotations

import json
import os
import time
from fractions import Fraction
from typing import Any

import httpx

from seeker_proxy.rational_guard import (
    SPL_TOKEN_2022_PROGRAM_ID,
    SPL_TOKEN_PROGRAM_ID,
    WRAPPED_SOL_MINT,
    decode_spl_mint_82,
    evaluate_pocket_safety,
    fmt_q,
    is_valid_solana_pubkey,
    parse_pocket_scan_input,
    rfc6962_leaf_sha256,
    to_fraction,
)

COINGECKO_ATTRIBUTION = {
    "text": "Data Powered by CoinGecko API",
    "url": "https://www.coingecko.com/en/api",
    "guide": "https://brand.coingecko.com/resources/attribution-guide",
}

# Seeker Genesis Token (Token-2022 non-transferable hardware attestation mint family) & SKR ecosystem metadata
SEEKER_GENESIS_MINT_HINT = "SGT"


class SeekerPocketService:
    """Server-side CoinGecko + Solana RPC proxy keeping API keys 100% out of the Android APK."""

    def __init__(self) -> None:
        self.pro_key = os.getenv("COINGECKO_PRO_API_KEY", "").strip()
        self.demo_key = os.getenv("COINGECKO_DEMO_API_KEY", "").strip()
        self.mainnet_rpc = os.getenv("SOLANA_RPC_URL", "https://api.mainnet-beta.solana.com").strip()
        self.devnet_rpc = os.getenv("SOLANA_DEVNET_RPC_URL", "https://api.devnet.solana.com").strip()
        self._cache: dict[str, tuple[float, Any]] = {}
        self.cache_ttl = 35.0

    @property
    def cg_tier(self) -> str:
        if self.pro_key:
            return "pro_analyst"
        if self.demo_key:
            return "demo"
        return "public_v3"

    def _cg_target(self, prefer_pro: bool = True) -> tuple[str, dict[str, str]]:
        headers = {"Accept": "application/json", "User-Agent": "SeekerLens-SolanaMobile/1.0"}
        if prefer_pro and self.pro_key:
            headers["x-cg-pro-api-key"] = self.pro_key
            return "https://pro-api.coingecko.com/api/v3", headers
        if self.demo_key:
            headers["x-cg-demo-api-key"] = self.demo_key
        return "https://api.coingecko.com/api/v3", headers

    async def _cg_get(self, path: str, params: dict[str, Any] | None = None) -> dict[str, Any]:
        cache_key = f"cg:{path}:{json.dumps(params or {}, sort_keys=True)}"
        now = time.monotonic()
        cached = self._cache.get(cache_key)
        if cached and (now - cached[0]) < self.cache_ttl:
            return cached[1]

        async with httpx.AsyncClient(timeout=12.0) as client:
            resp = None
            if self.pro_key or self.demo_key:
                base, headers = self._cg_target(prefer_pro=bool(self.pro_key))
                resp = await client.get(f"{base}{path}", params=params, headers=headers)

            if resp is None or resp.status_code in (401, 403, 429):
                if path.startswith("/onchain/"):
                    gt_path = path[len("/onchain"):]
                    gt_headers = {
                        "Accept": "application/json;version=20230302",
                        "User-Agent": "SeekerLens-SolanaMobile/1.0",
                    }
                    resp = await client.get(
                        f"https://api.geckoterminal.com/api/v2{gt_path}",
                        params=params,
                        headers=gt_headers,
                    )
                else:
                    pub_base, pub_headers = self._cg_target(prefer_pro=False)
                    resp = await client.get(f"{pub_base}{path}", params=params, headers=pub_headers)

            resp.raise_for_status()
            parsed = json.loads(resp.text, parse_float=str)
            self._cache[cache_key] = (now, parsed)
            return parsed

    async def _solana_rpc(self, method: str, params: list[Any], network: str = "mainnet") -> Any:
        rpc_url = self.devnet_rpc if network == "devnet" else self.mainnet_rpc
        payload = {"jsonrpc": "2.0", "id": 1, "method": method, "params": params}
        async with httpx.AsyncClient(timeout=10.0) as client:
            resp = await client.post(rpc_url, json=payload)
            resp.raise_for_status()
            body = json.loads(resp.text, parse_float=str)
            if "error" in body:
                raise RuntimeError(f"Solana RPC {method} error: {body['error']}")
            return body.get("result")

    async def _resolve_mint_from_search(self, query: str) -> str:
        data = await self._cg_get("/onchain/search/pools", {"query": query, "network": "solana"})
        pools = data.get("data") or []
        for pool in pools:
            rels = (pool.get("relationships") or {}).get("base_token") or {}
            token_id = ((rels.get("data") or {}).get("id") or "")
            if token_id.startswith("solana_"):
                cand = token_id[len("solana_"):]
                if is_valid_solana_pubkey(cand):
                    return cand
        return WRAPPED_SOL_MINT

    async def _fetch_onchain_mint_and_holders(self, mint: str) -> tuple[int, dict[str, Any], Fraction | None]:
        cache_key = f"sol_mint:{mint}"
        now = time.monotonic()
        cached = self._cache.get(cache_key)
        if cached and (now - cached[0]) < self.cache_ttl:
            return cached[1]

        slot = 0
        mint_info: dict[str, Any] = {
            "owner_program": SPL_TOKEN_PROGRAM_ID,
            "is_token_2022": False,
            "has_token2022_extensions": False,
            "is_initialized": True,
            "decimals": 9,
            "supply_atomic": "0",
            "mint_authority_active": False,
            "mint_authority": None,
            "freeze_authority_active": False,
            "freeze_authority": None,
        }
        top10_pct: Fraction | None = None

        try:
            slot_res = await self._solana_rpc("getSlot", [{"commitment": "confirmed"}])
            slot = int(slot_res or 0)
        except Exception:
            slot = 0

        try:
            acc = await self._solana_rpc("getAccountInfo", [mint, {"encoding": "base64", "commitment": "confirmed"}])
            val = (acc or {}).get("value")
            if val and isinstance(val.get("data"), list) and val["data"]:
                owner = val.get("owner") or SPL_TOKEN_PROGRAM_ID
                mint_info = decode_spl_mint_82(val["data"][0], owner)
        except Exception:
            pass

        # Compute exact Top-10 Holder Concentration % in Q when supply > 0 (skip Wrapped SOL native mint)
        supply_atomic = int(mint_info.get("supply_atomic") or "0")
        if supply_atomic > 0 and mint != WRAPPED_SOL_MINT:
            try:
                largest = await self._solana_rpc(
                    "getTokenLargestAccounts", [mint, {"commitment": "confirmed"}]
                )
                vals = (largest or {}).get("value") or []
                top10_sum = sum(int(item.get("amount") or "0") for item in vals[:10])
                top10_pct = (Fraction(top10_sum, supply_atomic) * Fraction(100, 1))
            except Exception:
                top10_pct = None

        bundle = (slot, mint_info, top10_pct)
        self._cache[cache_key] = (now, bundle)
        return bundle

    async def scan_token(self, raw_query: str) -> dict[str, Any]:
        parsed = parse_pocket_scan_input(raw_query)
        mint = parsed["resolved_mint"]
        if not mint:
            mint = await self._resolve_mint_from_search(parsed["search_query"] or "sol")

        # 1. CoinGecko Onchain Token + Top Pools
        token_resp = await self._cg_get(f"/onchain/networks/solana/tokens/{mint}")
        t_attr = ((token_resp.get("data") or {}).get("attributes")) or {}

        pools_resp = await self._cg_get(f"/onchain/networks/solana/tokens/{mint}/pools", {"page": 1})
        pool_items = pools_resp.get("data") or []

        symbol = (t_attr.get("symbol") or "TOKEN").upper()
        name = t_attr.get("name") or symbol
        image_url = t_attr.get("image_url") or ""
        price_q = to_fraction(t_attr.get("price_usd"))
        fdv_q = to_fraction(t_attr.get("fdv_usd")) or to_fraction(t_attr.get("market_cap_usd"))
        vol_token_q = to_fraction((t_attr.get("volume_usd") or {}).get("h24"))
        total_reserve_q = to_fraction(t_attr.get("total_reserve_in_usd"))

        top_pools: list[dict[str, Any]] = []
        best_pool_addr = ""
        best_pool_reserve = Fraction(0, 1)
        best_pool_change_24h = Fraction(0, 1)

        for p in pool_items[:5]:
            pattr = p.get("attributes") or {}
            p_addr = pattr.get("address") or ""
            p_name = pattr.get("name") or f"{symbol} Pool"
            p_res = to_fraction(pattr.get("reserve_in_usd"))
            p_vol = to_fraction((pattr.get("volume_usd") or {}).get("h24"))
            p_chg = to_fraction((pattr.get("price_change_percentage") or {}).get("h24"))
            dex_id = (((p.get("relationships") or {}).get("dex") or {}).get("data") or {}).get("id") or "solana_dex"
            if p_res > best_pool_reserve and p_addr:
                best_pool_reserve = p_res
                best_pool_addr = p_addr
                best_pool_change_24h = p_chg
            top_pools.append(
                {
                    "pool_address": p_addr,
                    "name": p_name,
                    "dex": dex_id,
                    "reserve_usd": fmt_q(p_res, 2),
                    "volume_24h_usd": fmt_q(p_vol, 2),
                    "price_change_24h_pct": fmt_q(p_chg, 2),
                }
            )

        effective_reserve_q = max(total_reserve_q, best_pool_reserve)
        effective_vol_q = vol_token_q if vol_token_q > 0 else (
            to_fraction((pool_items[0].get("attributes") or {}).get("volume_usd", {}).get("h24"))
            if pool_items
            else Fraction(0, 1)
        )

        # 2. 24-hour Hourly Sparkline from Best Pool OHLCV
        sparkline_closes: list[str] = []
        if best_pool_addr:
            try:
                ohlcv_resp = await self._cg_get(
                    f"/onchain/networks/solana/pools/{best_pool_addr}/ohlcv/hour",
                    {"limit": 24, "currency": "usd"},
                )
                raw_list = (((ohlcv_resp.get("data") or {}).get("attributes") or {}).get("ohlcv_list")) or []
                for candle in reversed(raw_list):
                    if isinstance(candle, list) and len(candle) >= 5:
                        cq = to_fraction(candle[4])
                        cdec = 8 if cq < Fraction(1, 100) else (6 if cq < Fraction(1, 1) else 4)
                        sparkline_closes.append(fmt_q(cq, cdec))
            except Exception:
                sparkline_closes = []

        # 3. Live Solana Mainnet 82-byte Binary SPL Mint + Top-10 Holder Concentration
        slot, mint_authority_data, top10_pct = await self._fetch_onchain_mint_and_holders(mint)

        # 4. Deterministic Exact-Q Pocket Safety Assessment
        safety = evaluate_pocket_safety(
            mint=mint,
            reserve_usd=effective_reserve_q,
            volume_24h_usd=effective_vol_q,
            fdv_usd=fdv_q,
            freeze_active=bool(mint_authority_data["freeze_authority_active"]),
            mint_active=bool(mint_authority_data["mint_authority_active"]),
            has_t22_extensions=bool(mint_authority_data["has_token2022_extensions"]),
            top10_holder_pct=top10_pct,
        )

        price_decimals = 8 if price_q < Fraction(1, 100) else (6 if price_q < Fraction(1, 1) else 4)
        receipt_core = {
            "mint": mint,
            "symbol": symbol,
            "price_usd": fmt_q(price_q, price_decimals),
            "reserve_usd": fmt_q(effective_reserve_q, 2),
            "verdict": safety["verdict"],
            "safety_score": safety["safety_score"],
            "freeze_authority_active": mint_authority_data["freeze_authority_active"],
            "solana_slot": slot,
        }
        merkle_leaf = rfc6962_leaf_sha256(receipt_core)
        mwa_signable_message = (
            f"SEEKER-LENS-V1|{symbol}|{mint}|score={safety['safety_score']}|"
            f"verdict={safety['verdict']}|price=${receipt_core['price_usd']}|"
            f"reserve=${receipt_core['reserve_usd']}|slot={slot}|rfc6962={merkle_leaf[:24]}"
        )

        return {
            "scan_input": parsed,
            "token": {
                "mint": mint,
                "symbol": symbol,
                "name": name,
                "image_url": image_url,
                "price_usd": fmt_q(price_q, price_decimals),
                "price_change_24h_pct": fmt_q(best_pool_change_24h, 2),
                "fdv_usd": fmt_q(fdv_q, 2),
                "total_reserve_usd": fmt_q(effective_reserve_q, 2),
                "volume_24h_usd": fmt_q(effective_vol_q, 2),
                "top10_holder_pct": fmt_q(top10_pct, 2) if top10_pct is not None else None,
                "best_pool_address": best_pool_addr,
            },
            "onchain_mint": {
                "solana_slot": slot,
                **mint_authority_data,
            },
            "safety": safety,
            "top_pools": top_pools,
            "sparkline_24h_usd": sparkline_closes,
            "receipt": {
                "rfc6962_sha256": merkle_leaf,
                "mwa_message": mwa_signable_message,
                "spl_memo": f"SEEKER_LENS:{symbol}:{safety['safety_score']}:{merkle_leaf[:16]}",
            },
            "proxy_security": {
                "coingecko_tier": self.cg_tier,
                "api_key_in_apk": False,
            },
            "attribution": COINGECKO_ATTRIBUTION,
        }

    async def trending_radar(self) -> dict[str, Any]:
        data = await self._cg_get("/onchain/networks/solana/trending_pools", {"page": 1})
        raw_pools = data.get("data") or []
        items: list[dict[str, Any]] = []
        for p in raw_pools[:12]:
            attr = p.get("attributes") or {}
            rels = p.get("relationships") or {}
            base_id = (((rels.get("base_token") or {}).get("data") or {}).get("id") or "")
            mint = base_id[len("solana_"):] if base_id.startswith("solana_") else ""
            dex_id = (((rels.get("dex") or {}).get("data") or {}).get("id") or "solana_dex")
            price_q = to_fraction(attr.get("base_token_price_usd"))
            res_q = to_fraction(attr.get("reserve_in_usd"))
            vol_q = to_fraction((attr.get("volume_usd") or {}).get("h24"))
            chg_q = to_fraction((attr.get("price_change_percentage") or {}).get("h24"))
            p_dec = 8 if price_q < Fraction(1, 100) else (6 if price_q < Fraction(1, 1) else 4)
            items.append(
                {
                    "pool_address": attr.get("address") or "",
                    "name": attr.get("name") or "Solana Pool",
                    "base_mint": mint,
                    "dex": dex_id,
                    "price_usd": fmt_q(price_q, p_dec),
                    "price_change_24h_pct": fmt_q(chg_q, 2),
                    "reserve_usd": fmt_q(res_q, 2),
                    "volume_24h_usd": fmt_q(vol_q, 2),
                }
            )
        return {
            "count": len(items),
            "pools": items,
            "coingecko_tier": self.cg_tier,
            "attribution": COINGECKO_ATTRIBUTION,
        }

    async def evaluate_watch_rules(self, rules: list[dict[str, Any]]) -> dict[str, Any]:
        """Evaluate Android WorkManager background pocket alerts against live CoinGecko Onchain prices & reserves."""
        triggered: list[dict[str, Any]] = []
        evaluated: list[dict[str, Any]] = []

        for rule in rules[:10]:
            mint = (rule.get("mint") or WRAPPED_SOL_MINT).strip()
            target_above = to_fraction(rule.get("price_above_usd")) if rule.get("price_above_usd") else None
            target_below = to_fraction(rule.get("price_below_usd")) if rule.get("price_below_usd") else None
            min_reserve = to_fraction(rule.get("min_reserve_usd")) if rule.get("min_reserve_usd") else None

            scan = await self.scan_token(mint)
            tok = scan["token"]
            cur_price = to_fraction(tok["price_usd"])
            cur_reserve = to_fraction(tok["total_reserve_usd"])
            symbol = tok["symbol"]

            reasons: list[str] = []
            if target_above is not None and target_above > 0 and cur_price >= target_above:
                reasons.append(f"{symbol} crossed above ${fmt_q(target_above, 4)} (live ${tok['price_usd']})")
            if target_below is not None and target_below > 0 and cur_price <= target_below:
                reasons.append(f"{symbol} dropped below ${fmt_q(target_below, 4)} (live ${tok['price_usd']})")
            if min_reserve is not None and min_reserve > 0 and cur_reserve <= min_reserve:
                reasons.append(
                    f"{symbol} DEX liquidity fell below ${fmt_q(min_reserve, 2)} floor (live ${tok['total_reserve_usd']})"
                )

            entry = {
                "rule_id": rule.get("rule_id") or mint[:8],
                "mint": tok["mint"],
                "symbol": symbol,
                "live_price_usd": tok["price_usd"],
                "live_reserve_usd": tok["total_reserve_usd"],
                "triggered": len(reasons) > 0,
                "reasons": reasons,
            }
            evaluated.append(entry)
            if reasons:
                triggered.append(entry)

        return {
            "evaluated_count": len(evaluated),
            "triggered_count": len(triggered),
            "triggered": triggered,
            "evaluated": evaluated,
            "attribution": COINGECKO_ATTRIBUTION,
        }

    async def check_seeker_wallet_perks(self, wallet: str, network: str = "devnet") -> dict[str, Any]:
        """Inspect connected MWA / Seeker wallet SOL balance + Token-2022 Seeker Genesis Token (SGT) & SKR status."""
        if not is_valid_solana_pubkey(wallet):
            raise ValueError("Invalid Solana Base58 wallet address")

        net = "devnet" if network.lower() == "devnet" else "mainnet"
        lamports = 0
        token2022_count = 0
        spl_token_count = 0
        has_sgt = False

        try:
            bal = await self._solana_rpc("getBalance", [wallet, {"commitment": "confirmed"}], network=net)
            lamports = int((bal or {}).get("value") or 0)
        except Exception:
            lamports = 0

        try:
            t22 = await self._solana_rpc(
                "getTokenAccountsByOwner",
                [wallet, {"programId": SPL_TOKEN_2022_PROGRAM_ID}, {"encoding": "jsonParsed"}],
                network=net,
            )
            t22_vals = (t22 or {}).get("value") or []
            token2022_count = len(t22_vals)
            for item in t22_vals:
                parsed_info = ((((item.get("account") or {}).get("data") or {}).get("parsed") or {}).get("info") or {})
                extensions = parsed_info.get("extensions") or []
                amt = ((parsed_info.get("tokenAmount") or {}).get("uiAmountString") or "0")
                # Non-transferable Token-2022 NFT (decimals == 0, amount == 1) matches Seeker Genesis Token profile
                if amt == "1" and any(
                    (ext if isinstance(ext, str) else ext.get("extension", "")) == "nonTransferable"
                    for ext in extensions
                ):
                    has_sgt = True
        except Exception:
            token2022_count = 0

        try:
            spl = await self._solana_rpc(
                "getTokenAccountsByOwner",
                [wallet, {"programId": SPL_TOKEN_PROGRAM_ID}, {"encoding": "jsonParsed"}],
                network=net,
            )
            spl_token_count = len((spl or {}).get("value") or [])
        except Exception:
            spl_token_count = 0

        sol_q = Fraction(lamports, 10**9)
        return {
            "wallet": wallet,
            "network": net,
            "sol_balance": fmt_q(sol_q, 4),
            "spl_token_accounts": spl_token_count,
            "token2022_accounts": token2022_count,
            "seeker_genesis_detected": has_sgt,
            "skr_tier": "SEEKER_GENESIS_GUARDIAN" if has_sgt else "SEEKER_POCKET_SENTINEL",
            "perks_unlocked": [
                "Unlimited CoinGecko Long-Tail Pocket Scans",
                "Background WorkManager Price & Liquidity Rug-Drop Push Alerts",
                "MWA Signed RFC 6962 Safety Receipts & On-Chain SPL Memo Stamps",
            ],
            "dapp_store_ready": True,
            "attribution": COINGECKO_ATTRIBUTION,
        }
