from __future__ import annotations

import io
import json
import os
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

ROOT_DIR = Path(__file__).resolve().parents[2]
if str(ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(ROOT_DIR))

from backend.app.database.session import SessionLocal
from backend.app.main import app
from backend.app.models.orm import ParkingZoneORM
from backend.app.services.parking_service import (
    compute_recommendation_score,
    ensure_seed_data,
    haversine_meters,
    heading_diff_deg,
    initial_bearing_deg,
)


@pytest.fixture(autouse=True)
def reset_db():
    with SessionLocal() as db:
        ensure_seed_data(db, reset=True)


def _sample_jpg() -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (64, 64), (120, 125, 130)).save(buf, format="JPEG")
    return buf.getvalue()


def _login(client: TestClient, email: str, password: str) -> str:
    r = client.post("/api/v1/auth/login", json={"email": email, "password": password})
    assert r.status_code == 200
    return r.json()["access_token"]


def test_health_configuration_and_secret_protection():
    with TestClient(app) as client:
        h = client.get("/api/v1/health")
        assert h.status_code == 200
        body = h.json()
        assert body["status"] == "ok"
        assert "ai_configured" in body
        assert "google_routes_configured" in body

        cfg = client.get("/api/v1/configuration")
        assert cfg.status_code == 200
        cfg_text = cfg.text
        secret = os.getenv("AI_PROVIDER_API_KEY", "").strip()
        if secret:
            assert secret not in cfg_text
            assert secret not in h.text

        cities = client.get("/api/v1/cities")
        assert cities.status_code == 200
        assert any(c["id"] == "nagpur" for c in cities.json())


def test_section8_math_and_ranking_weights():
    d = haversine_meters(21.1424, 79.0796, 21.1439, 79.0822)
    assert 250 < d < 400
    brg = initial_bearing_deg(21.1424, 79.0796, 21.1439, 79.0822)
    assert 40 < brg < 75
    assert heading_diff_deg(355.0, 5.0) == pytest.approx(10.0)

    # Fresh closer verified bay outranks distant/unknown bay
    best = compute_recommendation_score(120, 2, "AVAILABLE_REPORTED", 6.2, "SHOPKEEPER_LIVE")
    far_unknown = compute_recommendation_score(1600, None, "UNKNOWN", 4.5, "DEMO_FIXTURE")
    assert best > far_unknown


def test_progressive_recommendations_and_route_fallback(monkeypatch):
    monkeypatch.setenv("GOOGLE_ROUTES_API_KEY", "")
    monkeypatch.setenv("OSRM_BASE_URL", "")
    with TestClient(app) as client:
        # Nearby Sitabuldi for CAR excludes unverified alley and 2W-only alley
        r = client.get("/api/v1/parking/recommendations?lat=21.1424&lng=79.0796&vehicle=CAR&radius_m=2000&include_routes=true")
        assert r.status_code == 200
        data = r.json()
        assert data["best_recommendation"] is not None
        assert data["best_recommendation"]["legality_status"] == "LEGAL_VERIFIED"
        assert data["best_route"]["is_straight_line_approx"] is True
        assert data["best_route"]["routing_available"] is False

        # Out-of-range coordinates must explicitly state no verified parking found nearby
        empty_r = client.get("/api/v1/parking/recommendations?lat=19.0760&lng=72.8777&vehicle=CAR&radius_m=2000&include_routes=false")
        assert empty_r.status_code == 200
        assert empty_r.json()["best_recommendation"] is None
        assert empty_r.json()["message"] == "No verified parking found nearby."

        # Route compute supports BIKE / CYCLE vehicle modes cleanly
        rc = client.post(
            "/api/v1/routes/compute",
            json={"from_lat": 21.1424, "from_lng": 79.0796, "zone_id": "pkt_modi_1", "vehicle_category": "CYCLE"},
        )
        assert rc.status_code == 200
        assert rc.json()["travel_mode"] == "BICYCLE"
        assert rc.json()["is_straight_line_approx"] is True


def test_vision_missing_key_invalid_image_and_prediction(monkeypatch):
    with TestClient(app) as client:
        # Invalid image bytes rejected with 400
        bad = client.post(
            "/api/v1/vision/analyze",
            files={"image": ("corrupt.jpg", b"not_a_real_jpeg", "image/jpeg")},
        )
        assert bad.status_code == 400

        # Non-image content-type rejected with 400
        bad_mime = client.post(
            "/api/v1/vision/signs",
            files={"image": ("doc.txt", b"hello", "text/plain")},
        )
        assert bad_mime.status_code == 400

        # Missing AI key degrades gracefully without crashing or inventing detections
        monkeypatch.setenv("AI_PROVIDER_API_KEY", "")
        scene = client.post(
            "/api/v1/vision/analyze",
            data={"zone_id": "pkt_modi_1", "consent_given": "true"},
            files={"image": ("lane.jpg", _sample_jpg(), "image/jpeg")},
        )
        assert scene.status_code == 200
        s_json = scene.json()
        assert s_json["ai_configured"] is False
        assert s_json["analysis_status"] == "UNAVAILABLE"
        assert s_json["confidence"] == 0.0
        obs_id = s_json["observation_id"]

        # Consent photo deletion works cleanly
        del_obs = client.delete(f"/api/v1/vision/observations/{obs_id}")
        assert del_obs.status_code == 200
        assert del_obs.json()["deleted"] is True

        # Sign analysis with missing key returns UNVERIFIED
        sign = client.post(
            "/api/v1/vision/signs",
            files={"image": ("sign.jpg", _sample_jpg(), "image/jpeg")},
        )
        assert sign.status_code == 200
        assert sign.json()["suggested_verification_state"] == "UNVERIFIED"

        # Prediction service always labels PREDICTED with training coverage
        pred = client.get("/api/v1/predictions/pkt_modi_1?arrival_minutes=15")
        assert pred.status_code == 200
        p_json = pred.json()
        assert p_json["status"] == "PREDICTED"
        assert 0.0 <= p_json["expected_occupancy_pct"] <= 100.0
        assert p_json["training_data_coverage"] >= 0

        # Side-lane discovery service combines GPS, heading, and unverified status honestly
        sl = client.get("/api/v1/ai/side-lanes?lat=21.1436&lng=79.0808&heading_deg=80&vehicle=CAR")
        assert sl.status_code == 200
        assert sl.json()["count"] > 0


def test_auth_rbac_and_municipal_admin_rules():
    with TestClient(app) as client:
        reg = client.post(
            "/api/v1/auth/register",
            json={"name": "Test User", "email": "newdriver@parkar.local", "password": "secret123", "role": "ADMIN"},
        )
        assert reg.status_code == 200
        assert reg.json()["user"]["role"] == "DRIVER"
        driver_tok = reg.json()["access_token"]

        denied = client.post(
            "/api/v1/municipal/rules/pkt_unverified_alley",
            headers={"Authorization": f"Bearer {driver_tok}"},
            json={"is_legally_verified": True, "allowed_vehicles": ["CAR"], "reason": "Unauthorized attempt"},
        )
        assert denied.status_code == 403

        admin_pw = os.getenv("PARKAR_ADMIN_PASSWORD", "admin123")
        admin_tok = _login(client, "admin@parkar.local", admin_pw)
        ok = client.post(
            "/api/v1/municipal/rules/pkt_unverified_alley",
            headers={"Authorization": f"Bearer {admin_tok}"},
            json={
                "is_legally_verified": True,
                "is_explicit_no_parking": False,
                "allowed_vehicles": ["CAR", "BIKE"],
                "restrictions": "Verified by Nagpur field audit",
                "reason": "Official verification completed",
            },
        )
        assert ok.status_code == 200
        assert ok.json()["pocket"]["legality_status"] == "LEGAL_VERIFIED"


def test_nearby_rules_and_availability_expiration():
    with TestClient(app) as client:
        nearby = client.get("/api/v1/parking/nearby?lat=21.1424&lng=79.0796&vehicle=CAR").json()
        by_id = {z["id"]: z for z in nearby}
        assert by_id["pkt_modi_1"]["legality_status"] == "LEGAL_VERIFIED"
        assert by_id["pkt_unverified_alley"]["legality_status"] == "UNVERIFIED"
        assert by_id["pkt_abhyankar_2w"]["legality_status"] == "VEHICLE_INCOMPATIBLE"

        with SessionLocal() as db:
            z = db.get(ParkingZoneORM, "pkt_modi_2")
            z.last_report_at = datetime.now(timezone.utc) - timedelta(minutes=25)
            db.commit()

        avail = client.get("/api/v1/parking/pkt_modi_2/availability")
        assert avail.status_code == 200
        assert avail.json()["is_stale"] is True
        assert avail.json()["status"] == "STALE"


def test_reports_duplicate_shopkeeper_upload_sessions_and_history():
    with TestClient(app) as client:
        driver_pw = os.getenv("PARKAR_DEV_DRIVER_PASSWORD", "driver123")
        dtok = _login(client, "driver@parkar.local", driver_pw)

        r1 = client.post(
            "/api/v1/parking/report",
            headers={"Authorization": f"Bearer {dtok}"},
            json={"zone_id": "pkt_modi_1", "report_type": "FREE_SPACES", "vehicle_category": "CAR", "reported_spaces": 6, "note": "6 open bays"},
        )
        assert r1.status_code == 200
        assert r1.json()["accepted"] is True

        r2 = client.post(
            "/api/v1/parking/report",
            headers={"Authorization": f"Bearer {dtok}"},
            json={"zone_id": "pkt_modi_1", "report_type": "FREE_SPACES", "vehicle_category": "CAR", "reported_spaces": 5},
        )
        assert r2.status_code == 200
        assert r2.json()["accepted"] is False

        shop_pw = os.getenv("PARKAR_DEV_SHOP_PASSWORD", "shop123")
        stok = _login(client, "shop@parkar.local", shop_pw)
        sr = client.post(
            "/api/v1/shopkeeper/report",
            headers={"Authorization": f"Bearer {stok}"},
            data={"zone_id": "pkt_modi_1", "reported_spaces": "4", "vehicle_category": "BIKE", "note": "Live curb check"},
            files={"photo": ("lane.jpg", _sample_jpg(), "image/jpeg")},
        )
        assert sr.status_code == 200
        assert sr.json()["photo_stored"] is True

        park = client.post(
            "/api/v1/parking/confirm",
            headers={"Authorization": f"Bearer {dtok}"},
            json={"zone_id": "pkt_modi_1", "vehicle_category": "CAR", "search_time_minutes": 4.5},
        )
        assert park.status_code == 200
        sid = park.json()["session_id"]

        dup_park = client.post(
            "/api/v1/parking/confirm",
            headers={"Authorization": f"Bearer {dtok}"},
            json={"zone_id": "pkt_modi_2", "vehicle_category": "CAR"},
        )
        assert dup_park.status_code == 409

        leave = client.post(
            "/api/v1/parking/leave",
            headers={"Authorization": f"Bearer {dtok}"},
            json={"session_id": sid},
        )
        assert leave.status_code == 200
        assert leave.json()["left"] is True

        del_r = client.delete(f"/api/v1/user/history/{sid}", headers={"Authorization": f"Bearer {dtok}"})
        assert del_r.status_code == 200

        csv_r = client.get("/api/v1/municipal/export.csv")
        assert csv_r.status_code == 200
        assert "pkt_modi_1" in csv_r.text
