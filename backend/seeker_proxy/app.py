"""FastAPI Entrypoint for Seeker Lens Zero-Key CoinGecko Proxy & Android Digital Asset Links."""

from __future__ import annotations

from typing import Any

from fastapi import FastAPI, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import Response
from pydantic import BaseModel, Field

from seeker_proxy.service import COINGECKO_ATTRIBUTION, SeekerPocketService

RELEASE_CERT_SHA256 = "23:34:F0:E3:63:8E:5D:4C:4F:35:44:46:5B:38:52:D6:2A:02:E4:74:19:1A:3E:FF:C0:16:C1:9A:74:55:2F:AA"
ANDROID_PACKAGE_NAME = "com.seeker_lens_mobile"

app = FastAPI(
    title="Seeker Lens — Zero-Key CoinGecko API & Solana Mobile Proxy",
    version="1.0.0",
    description=(
        "Zero-key backend proxy for the Seeker Lens native Android APK (Solana Seeker). "
        "Keeps CoinGecko API keys strictly on Cloud Run while serving Digital Asset Links for MWA DappIdentity."
    ),
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["*"],
)

service = SeekerPocketService()


class WatchRuleInput(BaseModel):
    rule_id: str | None = None
    mint: str = Field(..., min_length=2, max_length=64)
    price_above_usd: str | None = None
    price_below_usd: str | None = None
    min_reserve_usd: str | None = None


class WatchBatchRequest(BaseModel):
    rules: list[WatchRuleInput]


@app.get("/")
@app.get("/health")
async def health() -> dict[str, Any]:
    return {
        "status": "ok",
        "app": "Seeker Lens Zero-Key Proxy",
        "version": "1.0.0",
        "android_package": ANDROID_PACKAGE_NAME,
        "api_key_in_apk": False,
        "coingecko_tier": service.cg_tier,
        "digital_asset_links": "/.well-known/assetlinks.json",
        "attribution": COINGECKO_ATTRIBUTION,
    }


@app.get("/.well-known/assetlinks.json")
async def android_digital_asset_links() -> list[dict[str, Any]]:
    """Android Digital Asset Links so Solana Mobile MWA & Seeker Connect verify our DappIdentity domain."""
    return [
        {
            "relation": [
                "delegate_permission/common.handle_all_urls",
                "delegate_permission/common.get_login_creds",
            ],
            "target": {
                "namespace": "android_app",
                "package_name": ANDROID_PACKAGE_NAME,
                "sha256_cert_fingerprints": [RELEASE_CERT_SHA256],
            },
        }
    ]


@app.get("/favicon.ico")
async def dapp_icon() -> Response:
    svg = (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 128 128">'
        '<rect width="128" height="128" rx="28" fill="#071318"/>'
        '<circle cx="64" cy="64" r="40" fill="none" stroke="#14F195" stroke-width="8"/>'
        '<circle cx="64" cy="64" r="18" fill="#9945FF"/>'
        '<path d="M64 12v16M64 100v16M12 64h16M100 64h16" stroke="#14F195" stroke-width="6" stroke-linecap="round"/>'
        "</svg>"
    )
    return Response(content=svg, media_type="image/svg+xml")


@app.get("/api/v1/scan")
async def api_scan(q: str = Query("sol", min_length=1, max_length=512)) -> dict[str, Any]:
    try:
        return await service.scan_token(q)
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Pocket scan upstream error: {exc}") from exc


@app.get("/api/v1/radar")
async def api_radar() -> dict[str, Any]:
    try:
        return await service.trending_radar()
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Trending radar upstream error: {exc}") from exc


@app.post("/api/v1/alerts/evaluate")
async def api_evaluate_alerts(req: WatchBatchRequest) -> dict[str, Any]:
    try:
        return await service.evaluate_watch_rules([r.model_dump() for r in req.rules])
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Alert evaluation error: {exc}") from exc


@app.get("/api/v1/seeker-perks/{wallet_address}")
async def api_seeker_perks(wallet_address: str, network: str = Query("devnet")) -> dict[str, Any]:
    try:
        return await service.check_seeker_wallet_perks(wallet_address, network=network)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(status_code=502, detail=f"Solana RPC perks error: {exc}") from exc
