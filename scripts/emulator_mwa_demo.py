#!/usr/bin/env python3
"""
Automated Real Android Emulator + Official Solana Mobile FakeWallet (MWA 2.x) E2E Demo & Screenshot Recorder.
Drives `com.seeker_lens_mobile` (`Seeker Lens`) + `com.solana.mobilewalletadapter.fakewallet` on Android 14
via `adb` & `uiautomator`, capturing 5 native 1080x2400 PNG screenshots and a continuous MP4 screen recording.
"""

from __future__ import annotations

import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

OUT_DIR = Path("emulator_captures")
DOCS_DIR = OUT_DIR / "docs"
BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def sh(cmd: list[str], check: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, check=check, capture_output=True, text=True)


def dump_ui_nodes() -> list[dict[str, str]]:
    sh(["adb", "shell", "uiautomator", "dump", "/sdcard/window_dump.xml"], check=False)
    raw = sh(["adb", "shell", "cat", "/sdcard/window_dump.xml"], check=False).stdout
    idx = raw.find("<?xml")
    if idx < 0:
        return []
    try:
        root = ET.fromstring(raw[idx:])
    except Exception:
        return []
    nodes: list[dict[str, str]] = []
    for elem in root.iter("node"):
        nodes.append(dict(elem.attrib))
    return nodes


def find_and_tap(substrings: list[str], timeout_sec: float = 12.0, exact: bool = False) -> bool:
    deadline = time.time() + timeout_sec
    lowered = [s.lower() for s in substrings]
    while time.time() < deadline:
        nodes = dump_ui_nodes()
        for node in nodes:
            txt = (node.get("text") or "").strip().lower()
            desc = (node.get("content-desc") or "").strip().lower()
            matched = (
                any(txt == sub or desc == sub for sub in lowered)
                if exact
                else any(sub in txt or sub in desc for sub in lowered)
            )
            if matched:
                m = BOUNDS_RE.search(node.get("bounds") or "")
                if m:
                    x1, y1, x2, y2 = map(int, m.groups())
                    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
                    print(f"[TAP] Matched '{txt or desc}' at ({cx}, {cy})")
                    sh(["adb", "shell", "input", "tap", str(cx), str(cy)])
                    return True
        time.sleep(1.0)
    print(f"[WARN] Could not find UI element matching {substrings} (exact={exact})")
    return False


def screencap(filename: str) -> None:
    dest = DOCS_DIR / filename
    with open(dest, "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, check=True)
    print(f"[SCREENSHOT] Saved {dest} ({dest.stat().st_size} bytes)")


def main() -> None:
    DOCS_DIR.mkdir(parents=True, exist_ok=True)

    # Dismiss any system ANR / first-boot dialogs & disable animations for crisp video
    for setting in ["window_animation_scale", "transition_animation_scale", "animator_duration_scale"]:
        sh(["adb", "shell", "settings", "put", "global", setting, "0.5"], check=False)

    for perm in [
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.CAMERA",
    ]:
        sh(["adb", "shell", "pm", "grant", "com.seeker_lens_mobile", perm], check=False)

    # Warm up FakeWallet once so its keyRepository initializes cleanly
    sh(["adb", "shell", "monkey", "-p", "com.solana.mobilewalletadapter.fakewallet", "-c", "android.intent.category.LAUNCHER", "1"], check=False)
    time.sleep(3.0)

    # Launch Seeker Lens MainActivity & let initial WorkManager heads-up alert finish sliding away
    sh(["adb", "shell", "am", "start", "-n", "com.seeker_lens_mobile/.MainActivity"])
    time.sleep(8.0)

    # Dismiss any initial heads-up notification banner so Scene 1 top header is 100% visible
    sh(["adb", "shell", "input", "swipe", "540", "240", "540", "30", "150"], check=False)
    time.sleep(1.2)

    # Start continuous 1080p MP4 screen recording on Android device
    rec_proc = subprocess.Popen(
        ["adb", "shell", "screenrecord", "--bit-rate", "6000000", "--time-limit", "80", "/sdcard/seeker_demo.mp4"]
    )
    time.sleep(2.5)

    # Scene 1: Scan-Before-You-Buy HUD (BONK live CoinGecko + 82-byte SPL Mint + Solana Pay QR preset)
    screencap("01-scan-before-you-buy.png")
    find_and_tap(["$2500", "2500"], timeout_sec=5.0)
    time.sleep(1.5)
    find_and_tap(["solana pay qr"], timeout_sec=6.0)
    time.sleep(3.5)

    # Scene 2: Trending Solana Long-Tail DEX Radar (CoinGecko Onchain)
    find_and_tap(["radar"], timeout_sec=8.0)
    time.sleep(4.0)
    screencap("02-trending-dex-radar.png")

    # Scene 3: Pocket Price & Liquidity Alerts + Live Android Push Notification
    find_and_tap(["alerts"], timeout_sec=8.0)
    time.sleep(2.0)
    find_and_tap(["test push alert"], timeout_sec=8.0)
    time.sleep(3.0)
    screencap("03-push-alert-notification.png")

    # Scene 4: Seeker Connect & Mobile Wallet Adapter (FakeWallet Authorize + Sign Safety Receipt + Sign SPL Memo Tx)
    # Wait 5s for the heads-up push banner to retract, then tap exact bottom tab 'Seeker'
    time.sleep(4.5)
    if not find_and_tap(["seeker"], timeout_sec=8.0, exact=True):
        sh(["adb", "shell", "input", "tap", "945", "2211"])
    time.sleep(2.5)
    if find_and_tap(["connect with seeker"], timeout_sec=8.0):
        time.sleep(3.5)
        nodes_text = " ".join((n.get("text") or "").lower() for n in dump_ui_nodes())
        if "fake wallet" in nodes_text and "authorize" not in nodes_text:
            find_and_tap(["fake wallet"], timeout_sec=4.0)
            time.sleep(1.0)
            find_and_tap(["just once", "always"], timeout_sec=3.0)
            time.sleep(2.5)
        screencap("04-mwa-fakewallet-authorize.png")
        find_and_tap(["authorize"], timeout_sec=10.0, exact=True)
        time.sleep(4.0)

    # Sign RFC 6962 CoinGecko Safety Receipt via MWA signMessages
    if find_and_tap(["sign safety receipt"], timeout_sec=10.0):
        time.sleep(3.0)
        find_and_tap(["authorize"], timeout_sec=10.0, exact=True)
        time.sleep(3.5)

    # Sign wire-format SPL Memo v2 Transaction via MWA signTransactions
    if find_and_tap(["sign spl memo v2 tx"], timeout_sec=10.0):
        time.sleep(3.5)
        find_and_tap(["authorize"], timeout_sec=10.0, exact=True)
        time.sleep(4.0)

    screencap("05-mwa-signed-receipt-and-memo.png")
    time.sleep(2.5)

    # Stop screenrecord cleanly via SIGINT inside emulator so MP4 moov atom finalizes properly
    sh(["adb", "shell", "pkill", "-SIGINT", "screenrecord"], check=False)
    try:
        rec_proc.wait(timeout=10.0)
    except subprocess.TimeoutExpired:
        rec_proc.kill()
    time.sleep(2.0)

    mp4_dest = OUT_DIR / "seeker_emulator_mwa_demo.mp4"
    sh(["adb", "pull", "/sdcard/seeker_demo.mp4", str(mp4_dest)])
    print(f"[VIDEO] Pulled {mp4_dest} ({mp4_dest.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
