"""Exact-Rational (Q) AMM Slippage, Solana Pay QR Parser, 82-Byte SPL Mint Decoder & RFC 6962 Receipt Guard."""

from __future__ import annotations

import base64
import hashlib
import json
import re
import struct
from decimal import Decimal
from fractions import Fraction
from typing import Any
from urllib.parse import parse_qs, urlparse

BASE58_ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
BASE58_MAP = {ch: idx for idx, ch in enumerate(BASE58_ALPHABET)}

SPL_TOKEN_PROGRAM_ID = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
SPL_TOKEN_2022_PROGRAM_ID = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"
WRAPPED_SOL_MINT = "So11111111111111111111111111111111111111112"
USDC_SOL_MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

# Canonical Solana token shortcuts for instant camera/preset testing
KNOWN_TOKEN_ALIASES: dict[str, str] = {
    "sol": WRAPPED_SOL_MINT,
    "solana": WRAPPED_SOL_MINT,
    "usdc": USDC_SOL_MINT,
    "bonk": "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
    "jup": "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
    "jupiter": "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
    "wif": "EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm",
    "popcat": "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr",
    "ray": "4k3Dyjzvzp8eMZWUXbBCjEvwSkkk59S5iCNLY3QrkX6R",
    "nvdax": "Xsc9qvGR1efVDFGLrVsmkzv3qi45LTBjeUKSPmx9qEh",
}

BASE58_CANDIDATE_RE = re.compile(r"\b([1-9A-HJ-NP-Za-km-z]{32,44})\b")


def to_fraction(val: Any, default: Fraction = Fraction(0, 1)) -> Fraction:
    if val is None or val == "":
        return default
    if isinstance(val, Fraction):
        return val
    if isinstance(val, int):
        return Fraction(val, 1)
    s = str(val).strip()
    if not s or s.lower() in ("nan", "inf", "-inf", "none", "null"):
        return default
    try:
        return Fraction(Decimal(s))
    except Exception:
        return default


def fmt_q(q: Fraction, places: int = 4) -> str:
    if places <= 0:
        return str(q.numerator // q.denominator)
    scale = 10**places
    neg = q < 0
    aq = -q if neg else q
    scaled = (aq.numerator * scale * 2 + aq.denominator) // (2 * aq.denominator)
    whole, frac = divmod(scaled, scale)
    sign = "-" if neg and (whole > 0 or frac > 0) else ""
    return f"{sign}{whole}.{frac:0{places}d}"


def b58encode(data: bytes) -> str:
    raw = bytes(data)
    leading_zeros = len(raw) - len(raw.lstrip(b"\x00"))
    num = int.from_bytes(raw, "big")
    chars: list[str] = []
    while num > 0:
        num, rem = divmod(num, 58)
        chars.append(BASE58_ALPHABET[rem])
    return ("1" * leading_zeros) + "".join(reversed(chars))


def b58decode_32(addr: str) -> bytes:
    if not isinstance(addr, str) or not (32 <= len(addr.strip()) <= 44):
        raise ValueError("Invalid Solana Base58 address length")
    s = addr.strip()
    leading_zeros = 0
    for ch in s:
        if ch == "1":
            leading_zeros += 1
        else:
            break
    num = 0
    for ch in s:
        val = BASE58_MAP.get(ch)
        if val is None:
            raise ValueError(f"Invalid Base58 character: {ch!r}")
        num = num * 58 + val
    body = b"" if num == 0 else num.to_bytes((num.bit_length() + 7) // 8, "big")
    out = (b"\x00" * leading_zeros) + body
    if len(out) != 32:
        raise ValueError(f"Expected 32-byte Solana key, got {len(out)} bytes")
    return out


def is_valid_solana_pubkey(addr: str) -> bool:
    try:
        b58decode_32(addr)
        return True
    except Exception:
        return False


def parse_pocket_scan_input(raw_input: str) -> dict[str, Any]:
    """
    Parse any camera QR / NFC NDEF / clipboard payload scanned on Solana Seeker:
      1. Solana Pay URI: `solana:<recipient>?amount=15&spl-token=<mint>&label=Coffee`
      2. DEX / Explorer URL: `https://www.geckoterminal.com/solana/tokens/<mint>` or `.../pools/<addr>`
      3. Raw Base58 Solana Mint address
      4. Ticker symbol / search term (`bonk`, `jup`, `wif`, `sol`)
    """
    text = (raw_input or "").strip()
    if not text:
        return {
            "raw": WRAPPED_SOL_MINT,
            "source_kind": "default_sol",
            "resolved_mint": WRAPPED_SOL_MINT,
            "search_query": None,
            "solana_pay": None,
        }

    lower = text.lower()
    if lower in KNOWN_TOKEN_ALIASES:
        mint = KNOWN_TOKEN_ALIASES[lower]
        return {
            "raw": text,
            "source_kind": "ticker_alias",
            "resolved_mint": mint,
            "search_query": lower,
            "solana_pay": None,
        }

    if lower.startswith("solana:"):
        without_scheme = text[7:]
        path_part, _, query_part = without_scheme.partition("?")
        recipient = path_part.strip()
        params = parse_qs(query_part)
        spl_token = (params.get("spl-token") or [None])[0]
        amount = (params.get("amount") or [None])[0]
        label = (params.get("label") or [None])[0]
        message = (params.get("message") or [None])[0]
        target_mint = spl_token if (spl_token and is_valid_solana_pubkey(spl_token)) else (
            recipient if is_valid_solana_pubkey(recipient) else WRAPPED_SOL_MINT
        )
        # If recipient is a normal wallet and no spl-token was specified, Solana Pay settles in native SOL
        if not spl_token:
            target_mint = WRAPPED_SOL_MINT
        return {
            "raw": text,
            "source_kind": "solana_pay_qr",
            "resolved_mint": target_mint,
            "search_query": None,
            "solana_pay": {
                "recipient": recipient if is_valid_solana_pubkey(recipient) else None,
                "spl_token": spl_token,
                "amount": amount,
                "label": label,
                "message": message,
            },
        }

    if lower.startswith("http://") or lower.startswith("https://"):
        parsed = urlparse(text)
        candidates = BASE58_CANDIDATE_RE.findall(parsed.path + " " + parsed.query)
        for cand in reversed(candidates):
            if is_valid_solana_pubkey(cand):
                return {
                    "raw": text,
                    "source_kind": "dex_url_qr",
                    "resolved_mint": cand,
                    "search_query": cand,
                    "solana_pay": None,
                }

    if is_valid_solana_pubkey(text):
        return {
            "raw": text,
            "source_kind": "direct_mint",
            "resolved_mint": text,
            "search_query": None,
            "solana_pay": None,
        }

    # Check embedded base58 inside arbitrary QR text
    for cand in BASE58_CANDIDATE_RE.findall(text):
        if is_valid_solana_pubkey(cand):
            return {
                "raw": text,
                "source_kind": "embedded_mint_qr",
                "resolved_mint": cand,
                "search_query": None,
                "solana_pay": None,
            }

    return {
        "raw": text,
        "source_kind": "search_query",
        "resolved_mint": None,
        "search_query": text,
        "solana_pay": None,
    }


def decode_spl_mint_82(raw_data_b64: str, owner_program: str = SPL_TOKEN_PROGRAM_ID) -> dict[str, Any]:
    """Decode the 82-byte binary Solana SPL Mint C-struct for Mint/Freeze authority & Token-2022 extensions."""
    raw = base64.b64decode(raw_data_b64)
    if len(raw) < 82:
        raise ValueError(f"Account data shorter than 82-byte SPL Mint ({len(raw)} bytes)")
    mint_opt = struct.unpack_from("<I", raw, 0)[0]
    mint_auth = raw[4:36]
    supply_atomic = struct.unpack_from("<Q", raw, 36)[0]
    decimals = int(raw[44])
    is_initialized = bool(raw[45])
    freeze_opt = struct.unpack_from("<I", raw, 46)[0]
    freeze_auth = raw[50:82]

    if mint_opt not in (0, 1) or freeze_opt not in (0, 1):
        raise ValueError("Invalid SPL Mint COption tag")

    has_mint = mint_opt == 1
    has_freeze = freeze_opt == 1
    is_t22 = owner_program == SPL_TOKEN_2022_PROGRAM_ID
    has_t22_ext = is_t22 and len(raw) > 82

    return {
        "owner_program": owner_program,
        "is_token_2022": is_t22,
        "has_token2022_extensions": has_t22_ext,
        "is_initialized": is_initialized,
        "decimals": decimals,
        "supply_atomic": str(supply_atomic),
        "mint_authority_active": has_mint,
        "mint_authority": b58encode(mint_auth) if has_mint else None,
        "freeze_authority_active": has_freeze,
        "freeze_authority": b58encode(freeze_auth) if has_freeze else None,
    }


def compute_pocket_amm_impact_bps(reserve_usd: Fraction, trade_usd: Fraction, lp_fee_bps: int = 30) -> Fraction:
    """
    Exact rational Constant-Product AMM (x * y = k) price impact + LP fee in basis points (bps).
    Assuming symmetric 50/50 pool reserves (R_quote = reserve_usd / 2):
      price_impact = dx / (R_quote + dx)
    """
    if reserve_usd <= 0 or trade_usd <= 0:
        return Fraction(10000, 1)
    quote_side = reserve_usd / Fraction(2, 1)
    impact_ratio = trade_usd / (quote_side + trade_usd)
    return impact_ratio * Fraction(10000, 1) + Fraction(lp_fee_bps, 1)


def evaluate_pocket_safety(
    *,
    mint: str,
    reserve_usd: Fraction,
    volume_24h_usd: Fraction,
    fdv_usd: Fraction,
    freeze_active: bool,
    mint_active: bool,
    has_t22_extensions: bool,
    top10_holder_pct: Fraction | None,
) -> dict[str, Any]:
    """Produce a deterministic, plain-language 'Scan Before You Buy' pocket verdict and 0..100 score."""
    score = 100
    reasons: list[str] = []

    # Well-known regulated stablecoin (USDC) legitimately retains issuer freeze/mint compliance authority
    is_canonical_stable = mint == USDC_SOL_MINT

    if freeze_active and not is_canonical_stable:
        score -= 55
        reasons.append("Freeze Authority is ACTIVE on-chain: issuer can freeze your token account after purchase.")
    elif freeze_active and is_canonical_stable:
        score -= 5
        reasons.append("Regulated stablecoin issuer Freeze Authority present (standard Circle USDC compliance).")
    else:
        reasons.append("Freeze Authority renounced (0x00): tokens cannot be frozen in your Seeker wallet.")

    if mint_active and mint not in (WRAPPED_SOL_MINT, USDC_SOL_MINT):
        score -= 20
        reasons.append("Mint Authority is ACTIVE: supply can be diluted by new token minting.")
    else:
        reasons.append("Mint Authority immutable or canonical wrapped asset.")

    if has_t22_extensions:
        score -= 10
        reasons.append("Token-2022 extensions detected (>82 bytes): inspect transfer hooks/fees before swapping.")

    if reserve_usd < Fraction(10000, 1):
        score -= 40
        reasons.append(f"Critically thin DEX pool liquidity (${fmt_q(reserve_usd, 2)} reserve): high slippage & rug risk.")
    elif reserve_usd < Fraction(100000, 1):
        score -= 18
        reasons.append(f"Moderate long-tail DEX reserve (${fmt_q(reserve_usd, 2)}): keep pocket swaps small.")
    else:
        reasons.append(f"Deep Solana DEX pool liquidity (${fmt_q(reserve_usd, 2)} reserve across active pools).")

    if top10_holder_pct is not None:
        if top10_holder_pct >= Fraction(65, 1) and mint not in (WRAPPED_SOL_MINT, USDC_SOL_MINT):
            score -= 22
            reasons.append(f"High Top-10 holder concentration ({fmt_q(top10_holder_pct, 2)}% of supply).")
        elif top10_holder_pct >= Fraction(40, 1) and mint not in (WRAPPED_SOL_MINT, USDC_SOL_MINT):
            score -= 10
            reasons.append(f"Moderate Top-10 holder concentration ({fmt_q(top10_holder_pct, 2)}% of supply).")
        else:
            reasons.append(f"Healthy holder distribution (Top-10 accounts hold {fmt_q(top10_holder_pct, 2)}%).")

    if fdv_usd > 0 and reserve_usd > 0:
        fdv_liq = fdv_usd / reserve_usd
        if fdv_liq > Fraction(250, 1) and reserve_usd < Fraction(500000, 1):
            score -= 12
            reasons.append(f"Elevated FDV/Liquidity multiple ({fmt_q(fdv_liq, 1)}x): valuation far exceeds exit depth.")

    if volume_24h_usd < Fraction(2500, 1):
        score -= 10
        reasons.append(f"Low 24h DEX turnover (${fmt_q(volume_24h_usd, 2)}).")

    clamped = max(0, min(100, score))
    if (freeze_active and not is_canonical_stable) or clamped < 45:
        verdict = "DANGER_DO_NOT_SWAP"
        headline = "High Risk — Freeze / Liquidity Hazard"
    elif clamped < 75:
        verdict = "CAUTION_SMALL_SIZE"
        headline = "Caution — Long-Tail Volatility / Concentration"
    else:
        verdict = "SAFE_LIQUID_POOL"
        headline = "Verified Liquid — Safe for Pocket Swap"

    imp_100 = compute_pocket_amm_impact_bps(reserve_usd, Fraction(100, 1))
    imp_500 = compute_pocket_amm_impact_bps(reserve_usd, Fraction(500, 1))
    imp_2500 = compute_pocket_amm_impact_bps(reserve_usd, Fraction(2500, 1))
    # Max clip under 100 bps total impact (70 bps price impact after 30 bps LP fee => dx <= R_quote * 70 / 9930)
    max_safe_100bps_usd = (
        (reserve_usd / Fraction(2, 1)) * Fraction(70, 9930) if reserve_usd > 0 else Fraction(0, 1)
    )

    return {
        "safety_score": clamped,
        "verdict": verdict,
        "headline": headline,
        "reasons": reasons,
        "slippage_bps": {
            "swap_100_usd": fmt_q(imp_100, 2),
            "swap_500_usd": fmt_q(imp_500, 2),
            "swap_2500_usd": fmt_q(imp_2500, 2),
            "max_clip_under_100bps_usd": fmt_q(max_safe_100bps_usd, 2),
        },
        "exact_rationals": {
            "reserve_usd_q": f"{reserve_usd.numerator}/{reserve_usd.denominator}",
            "swap_500_impact_bps_q": f"{imp_500.numerator}/{imp_500.denominator}",
        },
    }


def rfc6962_leaf_sha256(payload: dict[str, Any]) -> str:
    """RFC 6962 domain-separated Merkle leaf hash: SHA-256(0x00 || canonical_json_bytes)."""
    canonical = json.dumps(payload, sort_keys=True, separators=(",", ":"), ensure_ascii=True).encode("utf-8")
    return hashlib.sha256(b"\x00" + canonical).hexdigest()
