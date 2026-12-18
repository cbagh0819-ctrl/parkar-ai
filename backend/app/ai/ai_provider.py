from __future__ import annotations

import base64
import json
import os
import re
import time
from collections import deque
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any, Deque, Dict, Optional

import httpx


def _redact(text: str, secret: str) -> str:
    if secret and len(secret) > 6:
        return text.replace(secret, "[REDACTED]")
    return text


def _extract_json_dict(raw_text: str) -> Optional[Dict[str, Any]]:
    raw = raw_text.strip()
    fence = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", raw, flags=re.DOTALL)
    if fence:
        raw = fence.group(1)
    else:
        brace = re.search(r"(\{.*\})", raw, flags=re.DOTALL)
        if brace:
            raw = brace.group(1)
    try:
        parsed = json.loads(raw)
        return parsed if isinstance(parsed, dict) else None
    except Exception:
        return None


@dataclass
class AIAuthStatus:
    configured: bool
    provider: str
    model_version: str
    auth_valid: Optional[bool]
    status_detail: str
    checked_at: str


class GeminiAIProvider:
    """
    Backend-only replaceable AI provider adapter (`ai_provider.py`).
    Supports Google AI Studio (`generativelanguage.googleapis.com`) and Vertex Express.
    Never logs, stores in code, or exposes `AI_PROVIDER_API_KEY`.
    """

    def __init__(self) -> None:
        self._req_timestamps: Deque[float] = deque()
        self._daily_count: int = 0
        self._daily_day: str = ""
        self._last_latency_ms: Optional[int] = None
        self._cached_auth: Optional[AIAuthStatus] = None
        self._cached_auth_ts: float = 0.0

    @property
    def provider_name(self) -> str:
        return os.getenv("AI_PROVIDER", "gemini").strip().lower() or "gemini"

    @property
    def model_version(self) -> str:
        return os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite").strip() or "gemini-3.5-flash-lite"

    def _api_key(self) -> str:
        return os.getenv("AI_PROVIDER_API_KEY", "").strip()

    def is_configured(self) -> bool:
        return bool(self._api_key())

    def _endpoint_for_generate(self) -> str:
        model = self.model_version
        if self.provider_name == "vertex_express":
            return f"https://aiplatform.googleapis.com/v1/publishers/google/models/{model}:generateContent"
        return f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"

    def _check_quota(self) -> Optional[str]:
        now = time.time()
        day_str = datetime.now(timezone.utc).strftime("%Y-%m-%d")
        if self._daily_day != day_str:
            self._daily_day = day_str
            self._daily_count = 0

        max_per_min = int(os.getenv("AI_MAX_REQ_PER_MIN", "25"))
        max_per_day = int(os.getenv("AI_MAX_REQ_PER_DAY", "500"))

        while self._req_timestamps and now - self._req_timestamps[0] > 60.0:
            self._req_timestamps.popleft()

        if len(self._req_timestamps) >= max_per_min:
            return f"AI rate limit reached ({max_per_min} req/min). Please retry shortly."
        if self._daily_count >= max_per_day:
            return f"Daily AI quota limit ({max_per_day}) reached."

        self._req_timestamps.append(now)
        self._daily_count += 1
        return None

    def validate_auth(self, force: bool = False) -> AIAuthStatus:
        now_ts = time.time()
        if not force and self._cached_auth is not None and (now_ts - self._cached_auth_ts) < 300.0:
            return self._cached_auth

        key = self._api_key()
        now_iso = datetime.now(timezone.utc).isoformat()
        if not key:
            st = AIAuthStatus(
                configured=False,
                provider=self.provider_name,
                model_version=self.model_version,
                auth_valid=False,
                status_detail="AI_PROVIDER_API_KEY not configured on backend (.env).",
                checked_at=now_iso,
            )
            self._cached_auth = st
            self._cached_auth_ts = now_ts
            return st

        try:
            url = (
                "https://generativelanguage.googleapis.com/v1beta/models"
                if self.provider_name != "vertex_express"
                else self._endpoint_for_generate()
            )
            if self.provider_name != "vertex_express":
                resp = httpx.get(url, headers={"x-goog-api-key": key}, timeout=8.0)
            else:
                resp = httpx.post(
                    url,
                    headers={"x-goog-api-key": key, "Content-Type": "application/json"},
                    json={"contents": [{"role": "user", "parts": [{"text": "ping"}]}]},
                    timeout=8.0,
                )
            ok = resp.status_code == 200
            detail = (
                f"Authenticated against {self.provider_name} ({self.model_version})."
                if ok
                else f"Provider rejected credential (HTTP {resp.status_code})."
            )
            st = AIAuthStatus(
                configured=True,
                provider=self.provider_name,
                model_version=self.model_version,
                auth_valid=ok,
                status_detail=detail,
                checked_at=now_iso,
            )
        except Exception as exc:
            st = AIAuthStatus(
                configured=True,
                provider=self.provider_name,
                model_version=self.model_version,
                auth_valid=None,
                status_detail=f"Auth check network error ({type(exc).__name__}).",
                checked_at=now_iso,
            )

        self._cached_auth = st
        self._cached_auth_ts = now_ts
        return st

    def usage_metrics(self) -> Dict[str, Any]:
        return {
            "provider": self.provider_name,
            "model_version": self.model_version,
            "configured": self.is_configured(),
            "daily_requests_used": self._daily_count,
            "last_latency_ms": self._last_latency_ms,
        }

    def analyze_image_json(self, prompt: str, jpeg_bytes: bytes) -> Dict[str, Any]:
        key = self._api_key()
        if not key:
            return {
                "ok": False,
                "error_code": "UNCONFIGURED",
                "message": "AI provider key is not configured on backend.",
                "provider": self.provider_name,
                "model_version": self.model_version,
                "data": None,
            }

        quota_err = self._check_quota()
        if quota_err:
            return {
                "ok": False,
                "error_code": "RATE_LIMITED",
                "message": quota_err,
                "provider": self.provider_name,
                "model_version": self.model_version,
                "data": None,
            }

        b64 = base64.b64encode(jpeg_bytes).decode("ascii")
        payload = {
            "contents": [
                {
                    "role": "user",
                    "parts": [
                        {"text": prompt},
                        {"inline_data": {"mime_type": "image/jpeg", "data": b64}},
                    ],
                }
            ],
            "generationConfig": {
                "temperature": 0.1,
                "maxOutputTokens": 1024,
                "responseMimeType": "application/json",
            },
        }

        t0 = time.perf_counter()
        try:
            resp = httpx.post(
                self._endpoint_for_generate(),
                headers={"x-goog-api-key": key, "Content-Type": "application/json"},
                json=payload,
                timeout=18.0,
            )
            self._last_latency_ms = int((time.perf_counter() - t0) * 1000)

            if resp.status_code == 429:
                return {
                    "ok": False,
                    "error_code": "UPSTREAM_QUOTA",
                    "message": "AI provider quota exceeded (HTTP 429).",
                    "provider": self.provider_name,
                    "model_version": self.model_version,
                    "data": None,
                }
            if resp.status_code in (401, 403):
                return {
                    "ok": False,
                    "error_code": "AUTH_FAILED",
                    "message": f"AI provider rejected credential (HTTP {resp.status_code}). Configure a valid AI_PROVIDER_API_KEY in .env.",
                    "provider": self.provider_name,
                    "model_version": self.model_version,
                    "data": None,
                }
            if resp.status_code >= 400:
                safe_msg = _redact(resp.text[:160], key)
                return {
                    "ok": False,
                    "error_code": f"HTTP_{resp.status_code}",
                    "message": f"AI service error ({resp.status_code}): {safe_msg}",
                    "provider": self.provider_name,
                    "model_version": self.model_version,
                    "data": None,
                }

            body = resp.json()
            candidates = body.get("candidates", [])
            parts = candidates[0].get("content", {}).get("parts", []) if candidates else []
            text_out = "\n".join(str(p.get("text", "")) for p in parts if isinstance(p, dict))
            parsed = _extract_json_dict(text_out)
            if not parsed:
                return {
                    "ok": False,
                    "error_code": "INVALID_JSON",
                    "message": "AI response did not contain valid JSON structure.",
                    "provider": self.provider_name,
                    "model_version": self.model_version,
                    "data": None,
                }
            return {
                "ok": True,
                "error_code": None,
                "message": "Analyzed cleanly.",
                "provider": self.provider_name,
                "model_version": self.model_version,
                "latency_ms": self._last_latency_ms,
                "data": parsed,
            }
        except httpx.TimeoutException:
            self._last_latency_ms = int((time.perf_counter() - t0) * 1000)
            return {
                "ok": False,
                "error_code": "TIMEOUT",
                "message": "AI vision request timed out after 18s.",
                "provider": self.provider_name,
                "model_version": self.model_version,
                "data": None,
            }
        except Exception as exc:
            self._last_latency_ms = int((time.perf_counter() - t0) * 1000)
            return {
                "ok": False,
                "error_code": "NETWORK_ERROR",
                "message": _redact(f"AI vision request error: {type(exc).__name__}", key),
                "provider": self.provider_name,
                "model_version": self.model_version,
                "data": None,
            }


_ai_provider = GeminiAIProvider()


def get_ai_provider() -> GeminiAIProvider:
    return _ai_provider
