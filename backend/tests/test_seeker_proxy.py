"""Unit & API Contract Tests for Seeker Lens Zero-Key CoinGecko Proxy."""

from __future__ import annotations

import base64
import struct
from fractions import Fraction

from fastapi.testclient import TestClient

from seeker_proxy.app import ANDROID_PACKAGE_NAME, RELEASE_CERT_SHA256, app
from seeker_proxy.rational_guard import (
    USDC_SOL_MINT,
    WRAPPED_SOL_MINT,
    b58decode_32,
    compute_pocket_amm_impact_bps,
    decode_spl_mint_82,
    evaluate_pocket_safety,
    parse_pocket_scan_input,
    rfc6962_leaf_sha256,
)


def test_parse_solana_pay_and_dex_qr_inputs() -> None:
    bonk = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
    merchant = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
    qr = f"solana:{merchant}?amount=42.5&spl-token={bonk}&label=Seeker%20Cafe"
    parsed = parse_pocket_scan_input(qr)
    assert parsed["source_kind"] == "solana_pay_qr"
    assert parsed["resolved_mint"] == bonk
    assert parsed["solana_pay"]["recipient"] == merchant
    assert parsed["solana_pay"]["amount"] == "42.5"
    assert parsed["solana_pay"]["label"] == "Seeker Cafe"

    native_qr = f"solana:{merchant}?amount=0.25&label=Espresso"
    parsed_sol = parse_pocket_scan_input(native_qr)
    assert parsed_sol["source_kind"] == "solana_pay_qr"
    assert parsed_sol["resolved_mint"] == WRAPPED_SOL_MINT

    gt_url = f"https://www.geckoterminal.com/solana/tokens/{bonk}"
    parsed_url = parse_pocket_scan_input(gt_url)
    assert parsed_url["source_kind"] == "dex_url_qr"
    assert parsed_url["resolved_mint"] == bonk


def test_decode_82_byte_spl_mint_freeze_honeypot() -> None:
    freeze_key = b58decode_32("9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM")
    mint_key = b"\x00" * 32
    raw = (
        struct.pack("<I", 0)
        + mint_key
        + struct.pack("<Q", 1_000_000_000_000)
        + bytes([6, 1])
        + struct.pack("<I", 1)
        + freeze_key
    )
    assert len(raw) == 82
    decoded = decode_spl_mint_82(base64.b64encode(raw).decode("ascii"))
    assert decoded["mint_authority_active"] is False
    assert decoded["freeze_authority_active"] is True
    assert decoded["freeze_authority"] == "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
    assert decoded["decimals"] == 6


def test_exact_rational_amm_impact_and_safety_verdicts() -> None:
    # Reserve = $200,000 => quote side = $100,000. $500 swap => 500 / 100500 * 10000 + 30 bps
    impact = compute_pocket_amm_impact_bps(Fraction(200_000, 1), Fraction(500, 1), lp_fee_bps=30)
    assert impact == Fraction(500, 100_500) * 10_000 + 30

    honeypot = evaluate_pocket_safety(
        mint="DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
        reserve_usd=Fraction(500_000, 1),
        volume_24h_usd=Fraction(120_000, 1),
        fdv_usd=Fraction(5_000_000, 1),
        freeze_active=True,
        mint_active=False,
        has_t22_extensions=False,
        top10_holder_pct=Fraction(22, 1),
    )
    assert honeypot["verdict"] == "DANGER_DO_NOT_SWAP"
    assert honeypot["safety_score"] <= 45

    usdc_ok = evaluate_pocket_safety(
        mint=USDC_SOL_MINT,
        reserve_usd=Fraction(50_000_000, 1),
        volume_24h_usd=Fraction(90_000_000, 1),
        fdv_usd=Fraction(10_000_000_000, 1),
        freeze_active=True,
        mint_active=True,
        has_t22_extensions=False,
        top10_holder_pct=Fraction(35, 1),
    )
    assert usdc_ok["verdict"] == "SAFE_LIQUID_POOL"
    assert usdc_ok["safety_score"] >= 85


def test_rfc6962_leaf_domain_separation_and_assetlinks() -> None:
    d1 = rfc6962_leaf_sha256({"b": 2, "a": 1})
    d2 = rfc6962_leaf_sha256({"a": 1, "b": 2})
    assert d1 == d2 and len(d1) == 64

    client = TestClient(app)
    h = client.get("/health")
    assert h.status_code == 200
    body = h.json()
    assert body["api_key_in_apk"] is False
    assert body["attribution"]["text"] == "Data Powered by CoinGecko API"

    al = client.get("/.well-known/assetlinks.json")
    assert al.status_code == 200
    links = al.json()
    assert links[0]["target"]["package_name"] == ANDROID_PACKAGE_NAME
    assert RELEASE_CERT_SHA256 in links[0]["target"]["sha256_cert_fingerprints"]
