from __future__ import annotations

import asyncio
import io
import json
import secrets
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Set

from fastapi import (
    APIRouter,
    Depends,
    File,
    Form,
    HTTPException,
    Query,
    UploadFile,
    WebSocket,
    WebSocketDisconnect,
)
from fastapi.responses import PlainTextResponse
from PIL import Image
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from ..ai.ai_provider import get_ai_provider
from ..ai.parking_prediction import ParkingPredictionService
from ..ai.side_lane_analysis import SideLaneDiscoveryService
from ..ai.sign_recognition import ParkingSignAnalysisService
from ..ai.vision_service import analyze_parking_scene
from ..database.session import get_db
from ..models.orm import (
    AIObservationORM,
    AuditLogORM,
    CityORM,
    FeedbackORM,
    LaneEntranceORM,
    OccupancyEventORM,
    ParkingReportORM,
    ParkingRuleORM,
    ParkingSessionORM,
    ParkingZoneORM,
    UserORM,
    VehicleRuleORM,
)
from ..schemas.schemas import (
    AvailabilityOut,
    CityOut,
    LoginIn,
    ParkingConfirmIn,
    ParkingLeaveIn,
    ParkingReportIn,
    ParkingRuleOut,
    ParkingZoneOut,
    ProfileUpdateIn,
    RegisterIn,
    ReportReviewIn,
    RouteComputeIn,
    RuleUpdateIn,
    TokenOut,
    UserOut,
)
from ..services.auth import (
    create_access_token,
    get_current_user,
    get_optional_user,
    hash_password,
    require_admin,
    verify_password,
)
from ..services.parking_service import (
    DEFAULT_STALE_MINUTES,
    VEHICLE_COMPAT_MAP,
    evaluate_availability,
    evaluate_legality,
    export_municipal_csv,
    haversine_meters,
    upsert_osm_discovery,
    zone_to_dict,
)
from ..services.routing_service import (
    discover_osm_streets_and_candidates,
    fetch_configured_route,
    get_google_routes_key,
    get_osrm_base_url,
)

MAX_IMAGE_BYTES = 5 * 1024 * 1024
UPLOAD_DIR = Path(__file__).resolve().parents[2] / "uploads"
UPLOAD_DIR.mkdir(parents=True, exist_ok=True)


class LiveBroadcastManager:
    def __init__(self) -> None:
        self.connections: Set[WebSocket] = set()

    async def connect(self, ws: WebSocket) -> None:
        await ws.accept()
        self.connections.add(ws)

    def disconnect(self, ws: WebSocket) -> None:
        self.connections.discard(ws)

    async def broadcast(self, event_type: str, data: Dict[str, Any]) -> None:
        if not self.connections:
            return
        msg = json.dumps({"event": event_type, "data": data, "timestamp": datetime.now(timezone.utc).isoformat()})
        dead: List[WebSocket] = []
        for ws in list(self.connections):
            try:
                await ws.send_text(msg)
            except Exception:
                dead.append(ws)
        for ws in dead:
            self.disconnect(ws)


ws_manager = LiveBroadcastManager()
router = APIRouter(prefix="/api/v1")


def _allowed_for_zone(db: Session, zone_id: str) -> List[str]:
    rows = db.scalars(
        select(VehicleRuleORM.vehicle_category)
        .where(VehicleRuleORM.zone_id == zone_id)
        .where(VehicleRuleORM.is_allowed.is_(True))
    ).all()
    return list(rows)


def _user_out(u: UserORM) -> UserOut:
    return UserOut(
        id=u.id,
        name=u.name,
        email=u.email,
        role=u.role,  # type: ignore[arg-type]
        preferred_vehicle=u.preferred_vehicle,
        preferred_language=u.preferred_language,
        city_id=u.city_id,
    )


@router.websocket("/ws/live")
async def websocket_live(ws: WebSocket):
    await ws_manager.connect(ws)
    try:
        await ws.send_text(json.dumps({"event": "CONNECTED"}))
        while True:
            await ws.receive_text()
    except WebSocketDisconnect:
        ws_manager.disconnect(ws)
    except Exception:
        ws_manager.disconnect(ws)


@router.get("/health")
def health(db: Session = Depends(get_db)):
    provider = get_ai_provider()
    zones_count = db.scalar(select(func.count()).select_from(ParkingZoneORM)) or 0
    reports_count = db.scalar(select(func.count()).select_from(ParkingReportORM)) or 0
    live_zones = db.scalar(select(func.count()).select_from(ParkingZoneORM).where(ParkingZoneORM.is_demo_fixture.is_(False))) or 0
    return {
        "status": "ok",
        "service": "PARKAR AI Backend v3",
        "ai_enabled": provider.is_configured(),
        "ai_configured": provider.is_configured(),
        "ai_provider": provider.provider_name,
        "ai_model": provider.model_version,
        "google_routes_configured": bool(get_google_routes_key()),
        "osrm_configured": bool(get_osrm_base_url()),
        "total_zones": zones_count,
        "live_zones": live_zones,
        "total_reports": reports_count,
        "live_ws_clients": len(ws_manager.connections),
        "timestamp": datetime.now(timezone.utc).isoformat(),
    }


@router.get("/configuration")
async def runtime_configuration(verify_ai: bool = Query(default=False)):
    """Returns safe non-secret service capability status for Android/Dashboard."""
    provider = get_ai_provider()
    auth_status = await asyncio.to_thread(provider.validate_auth, verify_ai)
    return {
        "ai": {
            "configured": auth_status.configured,
            "provider": auth_status.provider,
            "model_version": auth_status.model_version,
            "auth_valid": auth_status.auth_valid,
            "status_detail": auth_status.status_detail,
            "checked_at": auth_status.checked_at,
            "usage": provider.usage_metrics(),
        },
        "routing": {
            "google_routes_configured": bool(get_google_routes_key()),
            "osrm_configured": bool(get_osrm_base_url()),
            "travel_modes": ["CAR", "BIKE", "CYCLE"],
        },
        "discovery": {
            "default_radius_m": 2000,
            "supported_radii_m": [500, 1000, 2000, 5000, 10000],
            "stale_report_minutes": DEFAULT_STALE_MINUTES,
        },
    }


# ---------- AUTHENTICATION ----------

@router.post("/auth/register", response_model=TokenOut)
def register(payload: RegisterIn, db: Session = Depends(get_db)):
    email = payload.email.strip().lower()
    if db.scalar(select(UserORM).where(UserORM.email == email)):
        raise HTTPException(status_code=409, detail="Email already registered")
    role = payload.role if payload.role in ("DRIVER", "SHOPKEEPER") else "DRIVER"
    uid = f"usr_{secrets.token_hex(6)}"
    user = UserORM(
        id=uid,
        name=payload.name.strip(),
        email=email,
        password_hash=hash_password(payload.password),
        role=role,
        preferred_vehicle=VEHICLE_COMPAT_MAP.get(payload.preferred_vehicle, payload.preferred_vehicle),
        preferred_language=payload.preferred_language,
    )
    db.add(user)
    db.commit()
    return TokenOut(access_token=create_access_token(user), user=_user_out(user))


@router.post("/auth/login", response_model=TokenOut)
def login(payload: LoginIn, db: Session = Depends(get_db)):
    email = payload.email.strip().lower()
    user = db.scalar(select(UserORM).where(UserORM.email == email))
    if not user or not verify_password(payload.password, user.password_hash):
        raise HTTPException(status_code=401, detail="Invalid email or password")
    return TokenOut(access_token=create_access_token(user), user=_user_out(user))


@router.get("/auth/me", response_model=UserOut)
def auth_me(user: UserORM = Depends(get_current_user)):
    return _user_out(user)


@router.put("/auth/profile", response_model=UserOut)
def update_profile(payload: ProfileUpdateIn, user: UserORM = Depends(get_current_user), db: Session = Depends(get_db)):
    if payload.name is not None:
        user.name = payload.name.strip()
    if payload.preferred_vehicle is not None:
        user.preferred_vehicle = VEHICLE_COMPAT_MAP.get(payload.preferred_vehicle, payload.preferred_vehicle)
    if payload.preferred_language is not None:
        user.preferred_language = payload.preferred_language
    db.add(user)
    db.commit()
    return _user_out(user)


# ---------- CITIES & LIVE OSM DISCOVERY ----------

@router.get("/cities", response_model=List[CityOut])
def list_cities(db: Session = Depends(get_db)):
    rows = db.scalars(select(CityORM)).all()
    return [
        CityOut(
            id=c.id,
            name=c.name,
            state=c.state,
            center_lat=c.center_lat,
            center_lng=c.center_lng,
            is_demo_data=c.is_demo_data,
        )
        for c in rows
    ]


@router.get("/live/discover")
async def discover_live(
    lat: float = Query(..., ge=-90, le=90),
    lng: float = Query(..., ge=-180, le=180),
    radius_deg: float = Query(default=0.0065, ge=0.002, le=0.015),
    db: Session = Depends(get_db),
):
    discovery = await asyncio.to_thread(discover_osm_streets_and_candidates, lat, lng, radius_deg)
    summary = upsert_osm_discovery(db, discovery)
    await ws_manager.broadcast("ZONES_DISCOVERED", {"locality": discovery["locality"], **summary})
    return {
        "city": discovery["city"],
        "locality": discovery["locality"],
        "corridor": discovery["corridor"],
        "road_segments": discovery["road_segments"],
        "summary": summary,
    }


# ---------- PARKING QUERIES & PROGRESSIVE RECOMMENDATIONS ----------

@router.get("/parking/nearby", response_model=List[ParkingZoneOut])
def get_nearby_parking(
    lat: float = Query(default=21.1436, ge=-90, le=90),
    lng: float = Query(default=79.0808, ge=-180, le=180),
    radius_m: float = Query(default=5000.0, ge=50, le=50000),
    vehicle: str = Query(default="CAR"),
    corridor: Optional[str] = Query(default=None),
    status_filter: Optional[str] = Query(default=None),
    q: Optional[str] = Query(default=None),
    db: Session = Depends(get_db),
):
    zones = db.scalars(select(ParkingZoneORM)).all()
    results: List[Dict[str, Any]] = []
    for z in zones:
        if corridor and corridor.lower() not in ("all", "live gps") and z.corridor.lower() != corridor.lower():
            continue
        if q and q.strip().lower() not in z.name.lower() and q.strip().lower() not in z.corridor.lower():
            continue
        dist = haversine_meters(lat, lng, z.lat, z.lng)
        if dist > radius_m:
            continue

        ent = db.get(LaneEntranceORM, z.entrance_id)
        if not ent:
            continue
        rule = db.get(ParkingRuleORM, z.id)
        allowed = _allowed_for_zone(db, z.id)
        item = zone_to_dict(db, z, ent, rule, allowed, vehicle, lat, lng)

        if status_filter == "LEGAL_ONLY" and item["legality_status"] != "LEGAL_VERIFIED":
            continue
        if status_filter == "AVAILABLE" and (item["availability_status"] != "AVAILABLE_REPORTED" or item["legality_status"] != "LEGAL_VERIFIED"):
            continue
        if status_filter == "RESTRICTED" and item["legality_status"] not in ("ILLEGAL", "RESTRICTED_TIME", "BLOCKED", "VEHICLE_INCOMPATIBLE"):
            continue

        results.append(item)

    results.sort(key=lambda r: (r["recommendation_score"] is None, -(r["recommendation_score"] or 0.0), r["distance_meters"] or 999999))
    return [ParkingZoneOut(**r) for r in results]


@router.get("/parking/recommendations")
async def get_parking_recommendations(
    lat: float = Query(..., ge=-90, le=90),
    lng: float = Query(..., ge=-180, le=180),
    vehicle: str = Query(default="CAR"),
    radius_m: int = Query(default=2000, ge=250, le=20000),
    include_routes: bool = Query(default=True),
    db: Session = Depends(get_db),
):
    """
    Automatic nearest parking discovery & Section 8 ranking:
    Progressive search expansion up to `radius_m`, separating legally verified options from unverified alternatives.
    """
    zones = db.scalars(select(ParkingZoneORM)).all()
    radii_steps = [r for r in (500, 1000, 2000, 5000, 10000) if r <= max(radius_m, 2000)]
    if radius_m not in radii_steps:
        radii_steps.append(radius_m)
    radii_steps = sorted(set(radii_steps))

    verified_raw: List[tuple] = []
    unverified_raw: List[Dict[str, Any]] = []
    searched_radius_m = radius_m

    for step_r in radii_steps:
        if step_r > radius_m:
            continue
        searched_radius_m = step_r
        verified_raw.clear()
        unverified_raw.clear()
        for z in zones:
            ent = db.get(LaneEntranceORM, z.entrance_id)
            if not ent:
                continue
            dist = haversine_meters(lat, lng, ent.lat, ent.lng)
            if dist > step_r:
                continue
            rule = db.get(ParkingRuleORM, z.id)
            allowed = _allowed_for_zone(db, z.id)
            item = zone_to_dict(db, z, ent, rule, allowed, vehicle, lat, lng)
            if item["legality_status"] == "LEGAL_VERIFIED" and item["availability_status"] != "FULL_REPORTED":
                verified_raw.append((dist, z, ent, rule, allowed))
            elif item["legality_status"] == "UNVERIFIED":
                unverified_raw.append(item)
        if verified_raw:
            break

    verified_raw.sort(key=lambda t: t[0])
    ranked_verified: List[Dict[str, Any]] = []
    top_route: Optional[Dict[str, Any]] = None

    for idx, (straight_d, z, ent, rule, allowed) in enumerate(verified_raw):
        route_dist: Optional[int] = None
        if include_routes and idx < 3:
            r_out = await asyncio.to_thread(fetch_configured_route, lat, lng, ent.lat, ent.lng, vehicle)
            if r_out.get("routing_available"):
                route_dist = int(r_out["distance_meters"])
            if idx == 0:
                top_route = r_out
        ranked_verified.append(
            zone_to_dict(db, z, ent, rule, allowed, vehicle, lat, lng, route_distance_meters=route_dist)
        )

    ranked_verified.sort(key=lambda x: (-(x["recommendation_score"] or 0.0), x["route_distance_meters"] or x["distance_meters"] or 999999))
    unverified_raw.sort(key=lambda x: x["distance_meters"] or 999999)

    best = ranked_verified[0] if ranked_verified else None
    msg = (
        f"Recommended: {best['name']}"
        if best
        else "No verified parking found nearby."
    )
    return {
        "vehicle": vehicle,
        "searched_radius_m": searched_radius_m,
        "verified_count": len(ranked_verified),
        "best_recommendation": best,
        "best_route": top_route,
        "alternatives": ranked_verified[1:6],
        "unverified_alternatives": unverified_raw[:5],
        "message": msg,
    }


@router.get("/parking/{zone_id}", response_model=ParkingZoneOut)
def get_parking_detail(
    zone_id: str,
    vehicle: str = Query(default="CAR"),
    lat: Optional[float] = Query(default=None),
    lng: Optional[float] = Query(default=None),
    db: Session = Depends(get_db),
):
    z = db.get(ParkingZoneORM, zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    ent = db.get(LaneEntranceORM, z.entrance_id)
    if not ent:
        raise HTTPException(status_code=404, detail="Zone entrance missing")
    rule = db.get(ParkingRuleORM, z.id)
    allowed = _allowed_for_zone(db, z.id)
    return ParkingZoneOut(**zone_to_dict(db, z, ent, rule, allowed, vehicle, lat, lng))


@router.get("/parking/{zone_id}/rules", response_model=ParkingRuleOut)
def get_parking_rules(zone_id: str, vehicle: str = Query(default="CAR"), db: Session = Depends(get_db)):
    z = db.get(ParkingZoneORM, zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    rule = db.get(ParkingRuleORM, zone_id)
    allowed = _allowed_for_zone(db, zone_id)
    leg_status, leg_expl = evaluate_legality(rule, allowed, vehicle)
    return ParkingRuleOut(
        zone_id=zone_id,
        city_id=z.city_id,
        is_legally_verified=rule.is_legally_verified if rule else False,
        is_explicit_no_parking=rule.is_explicit_no_parking if rule else False,
        is_blocked=rule.is_blocked if rule else False,
        permitted_start_hour=rule.permitted_start_hour if rule else 0,
        permitted_end_hour=rule.permitted_end_hour if rule else 24,
        allowed_vehicles=allowed,
        restrictions=rule.restrictions if rule else "No verified rules",
        authority_source=rule.authority_source if rule else "NONE_UNVERIFIED",
        legality_status=leg_status,  # type: ignore[arg-type]
        legality_explanation=leg_expl,
    )


@router.get("/parking/{zone_id}/availability", response_model=AvailabilityOut)
def get_parking_availability(zone_id: str, db: Session = Depends(get_db)):
    z = db.get(ParkingZoneORM, zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    avail_status, age_mins, is_stale, is_conflicted = evaluate_availability(db, z)
    return AvailabilityOut(
        zone_id=zone_id,
        status=avail_status,  # type: ignore[arg-type]
        reported_available=0 if is_stale else z.reported_available,
        reported_occupied=z.reported_occupied,
        total_capacity=z.total_capacity,
        age_minutes=age_mins,
        is_stale=is_stale,
        is_conflicted=is_conflicted,
        source=z.data_source,
        last_report_at=z.last_report_at.isoformat() if z.last_report_at else None,
    )


# ---------- AI VISUAL ANALYSIS, SIGN RECOGNITION, PREDICTION & SIDE-LANE DISCOVERY ----------

@router.post("/vision/analyze")
async def vision_analyze_parking(
    image: UploadFile = File(...),
    zone_id: Optional[str] = Form(default=None),
    consent_given: bool = Form(default=True),
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    """
    AI Feature 1 — Visual Parking Area Analysis via backend AI adapter.
    Never exposes cloud AI key to Android; never marks legal permission from camera vision.
    """
    if not (image.content_type or "").startswith("image/"):
        raise HTTPException(status_code=400, detail="Uploaded file must be an image.")
    raw = await image.read()
    if not raw or len(raw) > MAX_IMAGE_BYTES:
        raise HTTPException(status_code=413 if len(raw) > MAX_IMAGE_BYTES else 400, detail="Image missing or exceeds 5 MB cap.")

    try:
        res = await asyncio.to_thread(analyze_parking_scene, raw)
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid or corrupted image file.")

    compressed = res.pop("compressed_bytes", None)
    obs_id = res["observation_id"]
    photo_rel: Optional[str] = None
    if consent_given and compressed:
        fname = f"ai_scene_{int(time.time())}_{secrets.token_hex(4)}.jpg"
        (UPLOAD_DIR / fname).write_bytes(compressed)
        photo_rel = f"uploads/{fname}"

    if zone_id and db.get(ParkingZoneORM, zone_id) is None:
        zone_id = None

    uid = user.id if user else "anonymous_driver"
    db.add(
        AIObservationORM(
            id=obs_id,
            zone_id=zone_id,
            user_id=uid,
            observation_kind="SCENE",
            vehicle_count=res.get("vehicle_count"),
            possible_empty_areas=res.get("possible_empty_areas"),
            side_lane_candidate=bool(res.get("side_lane_candidate", False)),
            visible_restriction_sign=bool(res.get("visible_restriction_sign", False)),
            confidence=float(res.get("confidence", 0.0)),
            analysis_status=res.get("analysis_status", "UNCERTAIN"),
            summary=res.get("summary", ""),
            provider_name=res.get("provider", "gemini"),
            model_version=res.get("model_version", "unknown"),
            photo_path=photo_rel,
            consent_given=consent_given,
        )
    )
    db.commit()
    return {**res, "photo_stored": photo_rel is not None}


@router.post("/vision/signs")
async def vision_analyze_sign(
    image: UploadFile = File(...),
    zone_id: Optional[str] = Form(default=None),
    consent_given: bool = Form(default=True),
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    """
    AI Feature 2 — Parking Sign Recognition Service.
    Returns UNVERIFIED if unclear and never modifies official municipal rules.
    """
    if not (image.content_type or "").startswith("image/"):
        raise HTTPException(status_code=400, detail="Uploaded file must be an image.")
    raw = await image.read()
    if not raw or len(raw) > MAX_IMAGE_BYTES:
        raise HTTPException(status_code=413 if len(raw) > MAX_IMAGE_BYTES else 400, detail="Image missing or exceeds 5 MB cap.")

    try:
        res = await asyncio.to_thread(ParkingSignAnalysisService.analyze_sign, raw)
    except Exception:
        raise HTTPException(status_code=400, detail="Invalid or corrupted image file.")

    compressed = res.pop("compressed_bytes", None)
    obs_id = res["observation_id"]
    photo_rel: Optional[str] = None
    if consent_given and compressed:
        fname = f"ai_sign_{int(time.time())}_{secrets.token_hex(4)}.jpg"
        (UPLOAD_DIR / fname).write_bytes(compressed)
        photo_rel = f"uploads/{fname}"

    if zone_id and db.get(ParkingZoneORM, zone_id) is None:
        zone_id = None

    uid = user.id if user else "anonymous_driver"
    db.add(
        AIObservationORM(
            id=obs_id,
            zone_id=zone_id,
            user_id=uid,
            observation_kind="SIGN",
            visible_restriction_sign=res.get("detected_category") == "NO_PARKING",
            detected_sign_category=res.get("detected_category"),
            extracted_text=res.get("extracted_text"),
            confidence=float(res.get("confidence", 0.0)),
            analysis_status=res.get("suggested_verification_state", "UNVERIFIED"),
            summary=res.get("possible_restriction", ""),
            provider_name=res.get("provider", "gemini"),
            model_version=res.get("model_version", "unknown"),
            photo_path=photo_rel,
            consent_given=consent_given,
        )
    )
    db.commit()
    return {**res, "photo_stored": photo_rel is not None}


@router.delete("/vision/observations/{observation_id}")
def delete_ai_observation(
    observation_id: str,
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    obs = db.get(AIObservationORM, observation_id)
    if not obs or obs.deleted_by_user:
        raise HTTPException(status_code=404, detail="Observation not found")
    if user and obs.user_id not in (user.id, "anonymous_driver") and user.role != "ADMIN":
        raise HTTPException(status_code=403, detail="Cannot delete another user's image observation")
    if obs.photo_path:
        fpath = Path(__file__).resolve().parents[2] / obs.photo_path
        if fpath.exists():
            fpath.unlink(missing_ok=True)
        obs.photo_path = None
    obs.deleted_by_user = True
    db.commit()
    return {"deleted": True, "observation_id": observation_id}


@router.get("/predictions/{zone_id}")
def get_parking_prediction(
    zone_id: str,
    arrival_minutes: int = Query(default=10, ge=0, le=240),
    db: Session = Depends(get_db),
):
    z = db.get(ParkingZoneORM, zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    return ParkingPredictionService.predict_zone(db, z, arrival_minutes=arrival_minutes)


@router.get("/ai/side-lanes")
def discover_side_lanes(
    lat: float = Query(..., ge=-90, le=90),
    lng: float = Query(..., ge=-180, le=180),
    heading_deg: Optional[float] = Query(default=None),
    vehicle: str = Query(default="CAR"),
    radius_m: float = Query(default=1500.0, ge=100, le=10000),
    db: Session = Depends(get_db),
):
    candidates = SideLaneDiscoveryService.rank_candidates(db, lat, lng, heading_deg, vehicle, radius_m)
    return {"count": len(candidates), "candidates": candidates}


# ---------- ROUTING & NAVIGATION ----------

@router.post("/routes/compute")
async def compute_route(payload: RouteComputeIn, db: Session = Depends(get_db)):
    t_lat = payload.to_lat
    t_lng = payload.to_lng
    dest_name = "Custom Destination"
    if payload.zone_id:
        z = db.get(ParkingZoneORM, payload.zone_id)
        if not z:
            raise HTTPException(status_code=404, detail="Parking zone not found")
        ent = db.get(LaneEntranceORM, z.entrance_id)
        t_lat = ent.lat if ent else z.lat
        t_lng = ent.lng if ent else z.lng
        dest_name = ent.name if ent else z.name

    if t_lat is None or t_lng is None:
        raise HTTPException(status_code=400, detail="Provide either zone_id or both to_lat & to_lng.")

    route = await asyncio.to_thread(
        fetch_configured_route,
        payload.from_lat,
        payload.from_lng,
        float(t_lat),
        float(t_lng),
        payload.vehicle_category,
    )
    return {
        "destination_name": dest_name,
        "destination_lat": float(t_lat),
        "destination_lng": float(t_lng),
        "zone_id": payload.zone_id,
        **route,
    }


@router.get("/navigation/{zone_id}")
async def get_navigation_to_zone(
    zone_id: str,
    from_lat: float = Query(..., ge=-90, le=90),
    from_lng: float = Query(..., ge=-180, le=180),
    vehicle: str = Query(default="CAR"),
    db: Session = Depends(get_db),
):
    z = db.get(ParkingZoneORM, zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    ent = db.get(LaneEntranceORM, z.entrance_id)
    t_lat = ent.lat if ent else z.lat
    t_lng = ent.lng if ent else z.lng
    route = await asyncio.to_thread(fetch_configured_route, from_lat, from_lng, t_lat, t_lng, vehicle)
    return {
        "parking_id": z.id,
        "zone_name": z.name,
        "entrance_name": ent.name if ent else z.name,
        "entrance_lat": t_lat,
        "entrance_lng": t_lng,
        "pocket_lat": z.lat,
        "pocket_lng": z.lng,
        **route,
    }


# ---------- REPORTS, SHOPKEEPER EVIDENCE & SESSIONS ----------

@router.post("/parking/report")
async def submit_parking_report(
    payload: ParkingReportIn,
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    z = db.get(ParkingZoneORM, payload.zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    if payload.reported_spaces is not None and z.total_capacity is not None and payload.reported_spaces > z.total_capacity:
        raise HTTPException(status_code=400, detail=f"Reported spaces ({payload.reported_spaces}) exceed zone capacity ({z.total_capacity}).")

    uid = user.id if user else "anonymous_driver"
    rtype_user = user.role if (user and user.role in ("DRIVER", "SHOPKEEPER")) else "DRIVER"

    cutoff = datetime.now(timezone.utc) - timedelta(minutes=3)
    dup = db.scalar(
        select(ParkingReportORM)
        .where(ParkingReportORM.zone_id == z.id)
        .where(ParkingReportORM.user_id == uid)
        .where(ParkingReportORM.created_at >= cutoff)
        .where(ParkingReportORM.duplicate_flagged.is_(False))
    )

    rep_id = f"rep_{secrets.token_hex(6)}"
    is_dup = dup is not None
    norm_v = VEHICLE_COMPAT_MAP.get(payload.vehicle_category, payload.vehicle_category)
    rep = ParkingReportORM(
        id=rep_id,
        zone_id=z.id,
        user_id=uid,
        reporter_type=rtype_user,
        report_type=payload.report_type,
        vehicle_category=norm_v,
        reported_spaces=payload.reported_spaces,
        note=payload.note,
        location_lat=payload.lat,
        location_lng=payload.lng,
        duplicate_flagged=is_dup,
    )
    db.add(rep)

    if is_dup:
        db.commit()
        return {"accepted": False, "message": "Duplicate report throttled to protect data quality.", "report_id": rep_id}

    if payload.report_type == "FREE_SPACES" and payload.reported_spaces is not None:
        z.reported_available = payload.reported_spaces
        if z.total_capacity is not None:
            z.reported_occupied = max(0, z.total_capacity - payload.reported_spaces)
        z.last_report_at = datetime.now(timezone.utc)
        z.data_source = f"{rtype_user}_LIVE_REPORT"
    elif payload.report_type == "OCCUPIED":
        spaces = payload.reported_spaces if payload.reported_spaces is not None else max(0, z.reported_available - 1)
        z.reported_available = spaces
        if z.total_capacity is not None:
            z.reported_occupied = max(0, z.total_capacity - spaces)
        z.last_report_at = datetime.now(timezone.utc)
        z.data_source = f"{rtype_user}_LIVE_REPORT"

    db.add(
        OccupancyEventORM(
            id=f"evt_{secrets.token_hex(6)}",
            zone_id=z.id,
            event_type="REPORT",
            delta_available=0,
            resulting_available=z.reported_available,
            actor_id=uid,
        )
    )
    db.commit()
    await ws_manager.broadcast("REPORT_ADDED", {"zone_id": z.id, "report_type": payload.report_type, "available": z.reported_available})
    return {"accepted": True, "message": "Report saved to database.", "report_id": rep_id, "available_spaces": z.reported_available}


@router.post("/parking/report/{report_id}/confirm")
async def confirm_existing_report(report_id: str, db: Session = Depends(get_db)):
    rep = db.get(ParkingReportORM, report_id)
    if not rep:
        raise HTTPException(status_code=404, detail="Report not found")
    rep.confirmations += 1
    db.commit()
    await ws_manager.broadcast("REPORT_CONFIRMED", {"report_id": report_id, "confirmations": rep.confirmations})
    return {"report_id": report_id, "confirmations": rep.confirmations}


@router.post("/shopkeeper/report")
async def shopkeeper_report_update(
    zone_id: str = Form(...),
    reported_spaces: int = Form(..., ge=0, le=500),
    vehicle_category: str = Form(default="CAR"),
    note: str = Form(default=""),
    photo: Optional[UploadFile] = File(default=None),
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    z = db.get(ParkingZoneORM, zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    if z.total_capacity is not None and reported_spaces > z.total_capacity:
        raise HTTPException(status_code=400, detail=f"Spaces ({reported_spaces}) exceed zone capacity ({z.total_capacity}).")

    photo_rel_path: Optional[str] = None
    if photo is not None:
        if not (photo.content_type or "").startswith("image/"):
            raise HTTPException(status_code=400, detail="Evidence file must be an image")
        raw = await photo.read()
        if len(raw) > MAX_IMAGE_BYTES:
            raise HTTPException(status_code=413, detail="Photo exceeds 5 MB upload cap")
        try:
            Image.open(io.BytesIO(raw)).verify()
        except Exception:
            raise HTTPException(status_code=400, detail="Invalid or corrupted image file")
        fname = f"evidence_{int(time.time())}_{secrets.token_hex(4)}.jpg"
        (UPLOAD_DIR / fname).write_bytes(raw)
        photo_rel_path = f"uploads/{fname}"

    actor_id = user.id if user else "shopkeeper_partner"
    rep_id = f"rep_{secrets.token_hex(6)}"
    rep = ParkingReportORM(
        id=rep_id,
        zone_id=z.id,
        user_id=actor_id,
        reporter_type="SHOPKEEPER",
        report_type="FREE_SPACES" if reported_spaces > 0 else "OCCUPIED",
        vehicle_category=VEHICLE_COMPAT_MAP.get(vehicle_category.upper(), "CAR"),
        reported_spaces=reported_spaces,
        note=note,
        photo_path=photo_rel_path,
    )
    db.add(rep)

    z.reported_available = reported_spaces
    if z.total_capacity is not None:
        z.reported_occupied = max(0, z.total_capacity - reported_spaces)
    z.last_report_at = datetime.now(timezone.utc)
    z.data_source = "SHOPKEEPER_EVIDENCE_PHOTO" if photo_rel_path else "SHOPKEEPER_LIVE"

    db.add(
        OccupancyEventORM(
            id=f"evt_{secrets.token_hex(6)}",
            zone_id=z.id,
            event_type="SHOPKEEPER_REPORT",
            delta_available=0,
            resulting_available=z.reported_available,
            actor_id=actor_id,
        )
    )
    db.commit()
    await ws_manager.broadcast("REPORT_ADDED", {"zone_id": z.id, "reporter_type": "SHOPKEEPER", "available": reported_spaces})
    return {"accepted": True, "report_id": rep_id, "photo_stored": photo_rel_path is not None, "available_spaces": reported_spaces}


@router.post("/parking/confirm")
async def confirm_parked_session(
    payload: ParkingConfirmIn,
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    z = db.get(ParkingZoneORM, payload.zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    rule = db.get(ParkingRuleORM, z.id)
    allowed = _allowed_for_zone(db, z.id)
    leg_status, leg_expl = evaluate_legality(rule, allowed, payload.vehicle_category)
    if leg_status != "LEGAL_VERIFIED":
        raise HTTPException(status_code=400, detail=f"Cannot confirm non-verified zone: {leg_expl}")

    uid = user.id if user else "usr_driver_1"
    active = db.scalar(
        select(ParkingSessionORM)
        .where(ParkingSessionORM.user_id == uid)
        .where(ParkingSessionORM.status == "ACTIVE")
        .where(ParkingSessionORM.deleted_by_user.is_(False))
    )
    if active:
        raise HTTPException(status_code=409, detail=f"Active parking session already open at zone {active.zone_id}. Tap 'I Left' first.")

    sess = ParkingSessionORM(
        id=f"sess_{secrets.token_hex(6)}",
        user_id=uid,
        zone_id=z.id,
        vehicle_category=VEHICLE_COMPAT_MAP.get(payload.vehicle_category.upper(), "CAR"),
        legality_status=leg_status,
        status="ACTIVE",
    )
    db.add(sess)

    z.reported_available = max(0, z.reported_available - 1)
    z.reported_occupied = z.reported_occupied + 1
    z.last_report_at = datetime.now(timezone.utc)
    z.data_source = "DRIVER_SESSION_ACTIVE"

    db.add(
        OccupancyEventORM(
            id=f"evt_{secrets.token_hex(6)}",
            zone_id=z.id,
            event_type="CONFIRM_PARK",
            delta_available=-1,
            resulting_available=z.reported_available,
            actor_id=uid,
        )
    )
    if payload.search_time_minutes is not None:
        db.add(
            FeedbackORM(
                id=f"fb_{secrets.token_hex(6)}",
                user_id=uid,
                zone_id=z.id,
                search_time_minutes=payload.search_time_minutes,
                comment="User-reported search duration at check-in.",
            )
        )
    db.commit()
    await ws_manager.broadcast("SESSION_STARTED", {"zone_id": z.id, "available": z.reported_available})
    return {
        "confirmed": True,
        "session_id": sess.id,
        "zone_id": z.id,
        "zone_name": z.name,
        "entry_time": sess.entry_time.isoformat(),
        "reported_available": z.reported_available,
    }


@router.post("/parking/leave")
async def leave_parked_session(
    payload: ParkingLeaveIn,
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    uid = user.id if user else "usr_driver_1"
    sess: Optional[ParkingSessionORM] = None
    if payload.session_id:
        sess = db.get(ParkingSessionORM, payload.session_id)
    else:
        stmt = select(ParkingSessionORM).where(ParkingSessionORM.user_id == uid).where(ParkingSessionORM.status == "ACTIVE")
        if payload.zone_id:
            stmt = stmt.where(ParkingSessionORM.zone_id == payload.zone_id)
        sess = db.scalar(stmt)

    if not sess or sess.status != "ACTIVE":
        raise HTTPException(status_code=404, detail="No active parking session found")

    now = datetime.now(timezone.utc)
    ent_dt = sess.entry_time.replace(tzinfo=timezone.utc) if sess.entry_time.tzinfo is None else sess.entry_time
    dur_mins = max(1, int(round((now - ent_dt).total_seconds() / 60.0)))
    sess.exit_time = now
    sess.duration_minutes = dur_mins
    sess.status = "COMPLETED"

    z = db.get(ParkingZoneORM, sess.zone_id)
    if z:
        cap = z.total_capacity or 999
        z.reported_available = min(cap, z.reported_available + 1)
        z.reported_occupied = max(0, z.reported_occupied - 1)
        z.last_report_at = now
        z.data_source = "DRIVER_SESSION_LEFT"
        db.add(
            OccupancyEventORM(
                id=f"evt_{secrets.token_hex(6)}",
                zone_id=z.id,
                event_type="LEAVE_PARK",
                delta_available=1,
                resulting_available=z.reported_available,
                actor_id=uid,
            )
        )
    db.commit()
    await ws_manager.broadcast("SESSION_ENDED", {"zone_id": sess.zone_id})
    return {
        "left": True,
        "session_id": sess.id,
        "zone_id": sess.zone_id,
        "exit_time": now.isoformat(),
        "duration_minutes": dur_mins,
    }


@router.get("/user/history")
def get_user_history(
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    uid = user.id if user else "usr_driver_1"
    rows = db.scalars(
        select(ParkingSessionORM)
        .where(ParkingSessionORM.user_id == uid)
        .where(ParkingSessionORM.deleted_by_user.is_(False))
        .order_by(ParkingSessionORM.entry_time.desc())
        .limit(50)
    ).all()
    out = []
    for s in rows:
        z = db.get(ParkingZoneORM, s.zone_id)
        out.append(
            {
                "id": s.id,
                "zone_id": s.zone_id,
                "zone_name": z.name if z else s.zone_id,
                "corridor": z.corridor if z else "",
                "vehicle_category": s.vehicle_category,
                "entry_time": s.entry_time.isoformat(),
                "exit_time": s.exit_time.isoformat() if s.exit_time else None,
                "duration_minutes": s.duration_minutes,
                "legality_status": s.legality_status,
                "status": s.status,
            }
        )
    return out


@router.delete("/user/history/{session_id}")
def delete_user_history_item(
    session_id: str,
    user: Optional[UserORM] = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    uid = user.id if user else "usr_driver_1"
    sess = db.get(ParkingSessionORM, session_id)
    if not sess or sess.user_id != uid or sess.deleted_by_user:
        raise HTTPException(status_code=404, detail="Session not found")
    if sess.status == "ACTIVE":
        raise HTTPException(status_code=400, detail="End active session ('I Left') before deleting.")
    sess.deleted_by_user = True
    db.commit()
    return {"deleted": True, "session_id": session_id}


# ---------- MUNICIPAL ANALYTICS, EXPORT & PROTECTED RULE ADMIN ----------

@router.get("/municipal/analytics")
def municipal_analytics(
    corridor: Optional[str] = Query(default=None),
    start_date: Optional[str] = Query(default=None),
    end_date: Optional[str] = Query(default=None),
    db: Session = Depends(get_db),
):
    zones = db.scalars(select(ParkingZoneORM)).all()
    zones_out = []
    for z in zones:
        if corridor and corridor.lower() != "all" and z.corridor.lower() != corridor.lower():
            continue
        ent = db.get(LaneEntranceORM, z.entrance_id)
        if not ent:
            continue
        rule = db.get(ParkingRuleORM, z.id)
        allowed = _allowed_for_zone(db, z.id)
        zones_out.append(zone_to_dict(db, z, ent, rule, allowed))

    report_q = select(ParkingReportORM).order_by(ParkingReportORM.created_at.desc())
    if start_date:
        try:
            sd = datetime.fromisoformat(start_date).replace(tzinfo=timezone.utc)
            report_q = report_q.where(ParkingReportORM.created_at >= sd)
        except ValueError:
            pass
    if end_date:
        try:
            ed = datetime.fromisoformat(end_date).replace(tzinfo=timezone.utc) + timedelta(days=1)
            report_q = report_q.where(ParkingReportORM.created_at < ed)
        except ValueError:
            pass

    reports = db.scalars(report_q.limit(50)).all()
    sessions_count = db.scalar(select(func.count()).select_from(ParkingSessionORM)) or 0
    avg_search = db.scalar(select(func.avg(FeedbackORM.search_time_minutes)))

    corridors_seen: List[str] = []
    for zo in zones_out:
        if zo["corridor"] not in corridors_seen:
            corridors_seen.append(zo["corridor"])

    corridor_breakdown = []
    for c_name in corridors_seen:
        sub = [zo for zo in zones_out if zo["corridor"] == c_name]
        cap = sum(s["total_capacity"] or 0 for s in sub)
        occ = sum(s["reported_occupied"] for s in sub)
        util_pct = round((occ / cap) * 100, 1) if cap > 0 else 0.0
        corridor_breakdown.append(
            {
                "corridor": c_name,
                "pockets": len(sub),
                "verified_pockets": sum(1 for s in sub if s["legality_status"] == "LEGAL_VERIFIED"),
                "open_spaces": sum(s["reported_available"] for s in sub if s["legality_status"] == "LEGAL_VERIFIED"),
                "utilization_percent": util_pct,
                "is_demo_only": all(s["is_demo_fixture"] for s in sub),
            }
        )

    verified_cnt = sum(1 for z in zones_out if z["legality_status"] == "LEGAL_VERIFIED")
    stale_cnt = sum(1 for z in zones_out if z["availability_status"] in ("STALE", "UNKNOWN", "UNCERTAIN"))
    total_cap = sum(z["total_capacity"] or 0 for z in zones_out)
    open_avail = sum(z["reported_available"] for z in zones_out if z["legality_status"] == "LEGAL_VERIFIED")
    has_demo = any(z["is_demo_fixture"] for z in zones_out)
    audits = db.scalars(select(AuditLogORM).order_by(AuditLogORM.created_at.desc()).limit(30)).all()

    return {
        "is_demo_data": has_demo,
        "demo_banner": (
            "DEMO DATA INCLUDED — Demonstration Nagpur fixtures are clearly labelled; live user reports & OSM scans update separately."
            if has_demo
            else "LIVE DATABASE RECORDS"
        ),
        "summary": {
            "total_mapped_pockets": len(zones_out),
            "legally_verified_pockets": verified_cnt,
            "stale_or_unverified_pockets": stale_cnt,
            "total_surveyed_capacity": total_cap,
            "currently_reported_open": open_avail,
            "community_reports_count": len(reports),
            "duplicate_reports_blocked": sum(1 for r in reports if r.duplicate_flagged),
            "total_parking_sessions": sessions_count,
            "avg_user_reported_search_minutes": round(float(avg_search), 1) if avg_search is not None else None,
        },
        "corridors": corridor_breakdown,
        "pockets": zones_out,
        "recent_reports": [
            {
                "id": r.id,
                "pocket_id": r.zone_id,
                "reporter_type": r.reporter_type,
                "report_type": r.report_type,
                "vehicle_category": r.vehicle_category,
                "available_spaces": r.reported_spaces,
                "duplicate_flagged": r.duplicate_flagged,
                "confirmations": r.confirmations,
                "status": r.status,
                "photo_path": r.photo_path,
                "note": r.note,
                "created_at": r.created_at.isoformat(),
            }
            for r in reports
        ],
        "audit_logs": [
            {
                "id": a.id,
                "actor_id": a.actor_id,
                "actor_role": a.actor_role,
                "action": a.action,
                "target_id": a.target_id,
                "details": a.details,
                "created_at": a.created_at.isoformat(),
            }
            for a in audits
        ],
    }


@router.get("/municipal/export.csv")
def export_analytics_csv(db: Session = Depends(get_db)):
    zones = db.scalars(select(ParkingZoneORM)).all()
    zones_out = []
    for z in zones:
        ent = db.get(LaneEntranceORM, z.entrance_id)
        if not ent:
            continue
        rule = db.get(ParkingRuleORM, z.id)
        allowed = _allowed_for_zone(db, z.id)
        zones_out.append(zone_to_dict(db, z, ent, rule, allowed))
    reports = db.scalars(select(ParkingReportORM).order_by(ParkingReportORM.created_at.desc()).limit(200)).all()
    csv_text = export_municipal_csv(zones_out, list(reports))
    return PlainTextResponse(
        content=csv_text,
        media_type="text/csv",
        headers={"Content-Disposition": "attachment; filename=parkar_municipal_report.csv"},
    )


@router.post("/municipal/rules/{zone_id}")
async def update_parking_rule(
    zone_id: str,
    payload: RuleUpdateIn,
    admin: UserORM = Depends(require_admin),
    db: Session = Depends(get_db),
):
    z = db.get(ParkingZoneORM, zone_id)
    if not z:
        raise HTTPException(status_code=404, detail="Parking zone not found")
    rule = db.get(ParkingRuleORM, zone_id)
    now = datetime.now(timezone.utc)
    if rule is None:
        rule = ParkingRuleORM(zone_id=zone_id, city_id=z.city_id)
        db.add(rule)

    rule.is_legally_verified = payload.is_legally_verified
    rule.is_explicit_no_parking = payload.is_explicit_no_parking
    rule.is_blocked = payload.is_blocked
    rule.permitted_start_hour = payload.permitted_start_hour
    rule.permitted_end_hour = payload.permitted_end_hour
    rule.restrictions = payload.restrictions
    rule.authority_source = "MUNICIPAL_ADMIN_JWT"
    rule.last_verified_at = now if payload.is_legally_verified else None
    rule.rule_expires_at = (now + timedelta(days=90)) if payload.is_legally_verified else None
    rule.updated_at = now
    z.is_demo_fixture = False

    for vr in db.scalars(select(VehicleRuleORM).where(VehicleRuleORM.zone_id == zone_id)).all():
        db.delete(vr)
    norm_vehicles = [VEHICLE_COMPAT_MAP.get(v, v) for v in payload.allowed_vehicles]
    for v in norm_vehicles:
        db.add(VehicleRuleORM(zone_id=zone_id, vehicle_category=v, is_allowed=True))

    db.add(
        AuditLogORM(
            id=f"audit_{secrets.token_hex(6)}",
            actor_id=admin.email,
            actor_role=admin.role,
            action="RULE_UPDATED",
            target_id=zone_id,
            details=payload.reason,
        )
    )
    db.commit()

    ent = db.get(LaneEntranceORM, z.entrance_id)
    detail = zone_to_dict(db, z, ent, rule, norm_vehicles) if ent else {}
    await ws_manager.broadcast("RULE_UPDATED", {"zone_id": zone_id, "legality_status": detail.get("legality_status")})
    return {"updated": True, "pocket": detail}


@router.post("/municipal/reports/{report_id}/review")
async def review_report(
    report_id: str,
    payload: ReportReviewIn,
    admin: UserORM = Depends(require_admin),
    db: Session = Depends(get_db),
):
    rep = db.get(ParkingReportORM, report_id)
    if not rep:
        raise HTTPException(status_code=404, detail="Report not found")
    rep.status = "CONFIRMED" if payload.action == "CONFIRM" else "DISMISSED"
    db.add(
        AuditLogORM(
            id=f"audit_{secrets.token_hex(6)}",
            actor_id=admin.email,
            actor_role=admin.role,
            action=f"REPORT_{rep.status}",
            target_id=report_id,
            details=payload.note or f"Admin {rep.status.lower()} user report.",
        )
    )
    db.commit()
    await ws_manager.broadcast("REPORT_REVIEWED", {"report_id": report_id, "status": rep.status})
    return {"updated": True, "report_id": report_id, "status": rep.status}
