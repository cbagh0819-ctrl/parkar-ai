from __future__ import annotations

import io
import secrets
from typing import Any, Dict, Optional

from PIL import Image, ImageOps

from .ai_provider import get_ai_provider

VISION_SCENE_PROMPT = """
You inspect a single street/parking area photo for urban parking assistance in India.
NEVER decide whether parking is legally permitted — return strictly visual observations only.
If something is unclear or obscured, set analysis_status="UNCERTAIN" and lower confidence accordingly.

Respond ONLY with valid JSON containing these exact keys:
{
  "vehicle_count": <non-negative integer>,
  "possible_empty_areas": <non-negative integer>,
  "side_lane_candidate": <boolean>,
  "road_surface_visible": <boolean>,
  "visible_restriction_sign": <boolean>,
  "obstructions": [<list of short strings, empty if none>],
  "road_markings": "<short string describing painted bays/lines or 'none observed'>",
  "confidence": <float between 0.0 and 1.0>,
  "analysis_status": "<CANDIDATE or UNCERTAIN>",
  "summary": "<concise 1-sentence factual observation without claiming legality>"
}
""".strip()


def compress_image_to_jpeg(raw_bytes: bytes, max_edge: int = 1024, quality: int = 78) -> bytes:
    """Validate & resize incoming street/sign photo before upstream transmission."""
    with Image.open(io.BytesIO(raw_bytes)) as img:
        img.verify()
    with Image.open(io.BytesIO(raw_bytes)) as img2:
        img2 = ImageOps.exif_transpose(img2).convert("RGB")
        w, h = img2.size
        if max(w, h) > max_edge:
            scale = max_edge / float(max(w, h))
            img2 = img2.resize((max(1, int(w * scale)), max(1, int(h * scale))), Image.Resampling.LANCZOS)
        out = io.BytesIO()
        img2.save(out, format="JPEG", quality=quality, optimize=True)
        return out.getvalue()


def analyze_parking_scene(raw_image_bytes: bytes) -> Dict[str, Any]:
    """
    Visual Parking Analysis (AI Feature 1).
    Returns honest unconfigured/error state when credentials are missing or invalid — never fabricates detections.
    """
    compressed = compress_image_to_jpeg(raw_image_bytes)
    provider = get_ai_provider()
    res = provider.analyze_image_json(VISION_SCENE_PROMPT, compressed)

    if not res["ok"]:
        return {
            "observation_id": f"obs_{secrets.token_hex(6)}",
            "ai_configured": provider.is_configured(),
            "provider": res["provider"],
            "model_version": res["model_version"],
            "vehicle_count": None,
            "possible_empty_areas": None,
            "side_lane_candidate": False,
            "road_surface_visible": False,
            "visible_restriction_sign": False,
            "obstructions": [],
            "road_markings": "unavailable",
            "confidence": 0.0,
            "analysis_status": "UNAVAILABLE" if not provider.is_configured() else f"ERROR_{res['error_code']}",
            "summary": res["message"],
            "legal_notice": "Visual observation only; parking legality is governed strictly by verified municipal rules.",
            "compressed_bytes": compressed,
        }

    d = res["data"]
    conf = float(min(1.0, max(0.0, float(d.get("confidence", 0.5)))))
    raw_status = str(d.get("analysis_status", "CANDIDATE")).upper()
    status = "UNCERTAIN" if (conf < 0.45 or raw_status not in ("CANDIDATE", "UNCERTAIN")) else raw_status

    return {
        "observation_id": f"obs_{secrets.token_hex(6)}",
        "ai_configured": True,
        "provider": res["provider"],
        "model_version": res["model_version"],
        "latency_ms": res.get("latency_ms"),
        "vehicle_count": max(0, int(d.get("vehicle_count", 0))),
        "possible_empty_areas": max(0, int(d.get("possible_empty_areas", 0))),
        "side_lane_candidate": bool(d.get("side_lane_candidate", False)),
        "road_surface_visible": bool(d.get("road_surface_visible", True)),
        "visible_restriction_sign": bool(d.get("visible_restriction_sign", False)),
        "obstructions": [str(x)[:80] for x in (d.get("obstructions") or [])][:6],
        "road_markings": str(d.get("road_markings", "none observed"))[:120],
        "confidence": round(conf, 2),
        "analysis_status": status,
        "summary": str(d.get("summary", "Visual scene analyzed."))[:260],
        "legal_notice": "AI visual observation CANNOT independently authorize legal parking. Check municipal verification.",
        "compressed_bytes": compressed,
    }
