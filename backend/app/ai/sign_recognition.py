from __future__ import annotations

import secrets
from typing import Any, Dict

from .ai_provider import get_ai_provider
from .vision_service import compress_image_to_jpeg

VALID_SIGN_CATEGORIES = {
    "NO_PARKING",
    "PARKING_PERMITTED",
    "TIME_RESTRICTED",
    "VEHICLE_RESTRICTED",
    "DIRECTIONAL",
    "ROAD_MARKING",
    "UNCLEAR",
}

SIGN_ANALYSIS_PROMPT = """
You examine a photograph looking for Indian urban traffic/parking signage or curb markings.
Analyze visible signs only. Do not invent illegible text. If unclear or no clear parking sign is visible, set detected_category="UNCLEAR".

Respond ONLY with valid JSON containing these exact keys:
{
  "detected_category": "<NO_PARKING | PARKING_PERMITTED | TIME_RESTRICTED | VEHICLE_RESTRICTED | DIRECTIONAL | ROAD_MARKING | UNCLEAR>",
  "extracted_text": "<verbatim legible text on sign or ''>",
  "confidence": <float between 0.0 and 1.0>,
  "possible_restriction": "<short plain description of restriction/rule suggested by the sign or 'None detected'>"
}
""".strip()


class ParkingSignAnalysisService:
    """
    AI Feature 2 — Parking Sign Recognition Service.
    Never overwrites official municipal database rules; returns UNVERIFIED whenever uncertain.
    """

    @staticmethod
    def analyze_sign(raw_image_bytes: bytes) -> Dict[str, Any]:
        compressed = compress_image_to_jpeg(raw_image_bytes)
        provider = get_ai_provider()
        res = provider.analyze_image_json(SIGN_ANALYSIS_PROMPT, compressed)

        if not res["ok"]:
            return {
                "observation_id": f"sig_{secrets.token_hex(6)}",
                "ai_configured": provider.is_configured(),
                "provider": res["provider"],
                "model_version": res["model_version"],
                "detected_category": "UNCLEAR",
                "extracted_text": "",
                "confidence": 0.0,
                "possible_restriction": res["message"],
                "suggested_verification_state": "UNVERIFIED",
                "legal_notice": "Sign analysis unavailable; official municipal rules remain authoritative.",
                "compressed_bytes": compressed,
            }

        d = res["data"]
        cat = str(d.get("detected_category", "UNCLEAR")).upper()
        if cat not in VALID_SIGN_CATEGORIES:
            cat = "UNCLEAR"
        conf = float(min(1.0, max(0.0, float(d.get("confidence", 0.0)))))
        extracted = str(d.get("extracted_text", "")).strip()[:240]
        restriction = str(d.get("possible_restriction", "Check on-site municipal board.")).strip()[:240]

        if cat == "UNCLEAR" or conf < 0.70:
            suggested_state = "UNVERIFIED"
        else:
            suggested_state = "CANDIDATE_NEEDS_ADMIN_CONFIRMATION"

        return {
            "observation_id": f"sig_{secrets.token_hex(6)}",
            "ai_configured": True,
            "provider": res["provider"],
            "model_version": res["model_version"],
            "latency_ms": res.get("latency_ms"),
            "detected_category": cat,
            "extracted_text": extracted,
            "confidence": round(conf, 2),
            "possible_restriction": restriction,
            "suggested_verification_state": suggested_state,
            "legal_notice": "AI sign reading cannot overwrite official municipal parking_rules records.",
            "compressed_bytes": compressed,
        }
