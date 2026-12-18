from __future__ import annotations

import csv
import io
import json
import math
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from sqlalchemy import select
from sqlalchemy.orm import Session

from ..models.orm import (
    AuditLogORM,
    CityORM,
    LaneEntranceORM,
    ParkingReportORM,
    ParkingRuleORM,
    ParkingZoneORM,
    RoadSegmentORM,
    UserORM,
    VehicleRuleORM,
)
from .auth import hash_password

FIXTURE_PATH = Path(__file__).resolve().parents[3] / "datasets" / "nagpur_demo_fixtures.json"
DEFAULT_STALE_MINUTES = int(os.getenv("STALE_REPORT_MINUTES", "15"))

VEHICLE_COMPAT_MAP = {
    "CAR": "CAR",
    "BIKE": "TWO_WHEELER",
    "MOTORCYCLE_SCOOTER": "TWO_WHEELER",
    "TWO_WHEELER": "TWO_WHEELER",
    "CYCLE": "BICYCLE",
    "BICYCLE": "BICYCLE",
}


def haversine_meters(lat1: float, lng1: float, lat2: float, lng2: float) -> float:
    r = 6371000.0
    dlat = math.radians(lat2 - lat1)
    dlng = math.radians(lng2 - lng1)
    a = math.sin(dlat / 2) ** 2 + math.cos(math.radians(lat1)) * math.cos(math.radians(lat2)) * math.sin(dlng / 2) ** 2
    return 2 * r * math.asin(math.sqrt(a))


def initial_bearing_deg(lat1: float, lng1: float, lat2: float, lng2: float) -> float:
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    dlam = math.radians(lng2 - lng1)
    y = math.sin(dlam) * math.cos(phi2)
    x = math.cos(phi1) * math.sin(phi2) - math.sin(phi1) * math.cos(phi2) * math.cos(dlam)
    return (math.degrees(math.atan2(y, x)) + 360.0) % 360.0


def heading_diff_deg(a: float, b: float) -> float:
    d = abs(a - b) % 360.0
    return 360.0 - d if d > 180.0 else d


def ensure_seed_data(db: Session, reset: bool = False) -> None:
    if reset:
        from ..database.session import Base, engine
        Base.metadata.drop_all(bind=engine)
        Base.metadata.create_all(bind=engine)

    if db.get(CityORM, "nagpur") is not None:
        return

    raw = json.loads(FIXTURE_PATH.read_text(encoding="utf-8"))
    for c in raw["cities"]:
        db.add(
            CityORM(
                id=c["id"],
                name=c["name"],
                state=c["state"],
                center_lat=c["center"]["lat"],
                center_lng=c["center"]["lng"],
                is_demo_data=bool(c.get("is_demo_data", True)),
            )
        )

    for e in raw["entrances"]:
        db.add(
            LaneEntranceORM(
                id=e["id"],
                city_id=e["city_id"],
                corridor=e["corridor"],
                name=e["name"],
                lat=e["lat"],
                lng=e["lng"],
                heading_deg=e["heading_deg"],
                lane_width_m=e["lane_width_m"],
                description=e.get("visual_hint", ""),
                is_demo_data=bool(e.get("is_demo_data", True)),
            )
        )

    now = datetime.now(timezone.utc)
    for p in raw["pockets"]:
        age_m = p.get("age_minutes")
        last_at = (now - timedelta(minutes=int(age_m))) if age_m is not None else None
        db.add(
            ParkingZoneORM(
                id=p["id"],
                entrance_id=p["entrance_id"],
                city_id=p["city_id"],
                corridor=p["corridor"],
                name=p["name"],
                lat=p["lat"],
                lng=p["lng"],
                walk_back_minutes=p.get("walk_back_minutes", 1),
                total_capacity=p.get("total_capacity"),
                reported_occupied=p.get("reported_occupied", 0),
                reported_available=p.get("reported_available", 0),
                last_report_at=last_at,
                data_source=p.get("evidence_source", "DEMO_FIXTURE"),
                fee_label=p.get("fee_label", "Check signage"),
                has_lighting_cctv=bool(p.get("has_lighting_cctv", False)),
                is_demo_fixture=bool(p.get("is_demo_fixture", True)),
            )
        )
        is_ver = bool(p.get("is_legally_verified", False))
        db.add(
            ParkingRuleORM(
                zone_id=p["id"],
                city_id=p["city_id"],
                is_legally_verified=is_ver,
                is_explicit_no_parking=bool(p.get("is_explicit_no_parking", False)),
                is_blocked=bool(p.get("is_blocked", False)),
                permitted_start_hour=int(p.get("permitted_start_hour", 0)),
                permitted_end_hour=int(p.get("permitted_end_hour", 24)),
                restrictions="Marked curb bay (Demo fixture)" if is_ver else "Unverified side alley",
                authority_source=p.get("authority_source", "DEMO_NMC_FIXTURE"),
                last_verified_at=now if is_ver else None,
                rule_expires_at=(now + timedelta(days=90)) if is_ver else None,
            )
        )
        for v in p.get("allowed_vehicles", []):
            norm_v = VEHICLE_COMPAT_MAP.get(v, v)
            db.add(VehicleRuleORM(zone_id=p["id"], vehicle_category=norm_v, is_allowed=True))

    driver_pw = os.getenv("PARKAR_DEV_DRIVER_PASSWORD", "driver123")
    shop_pw = os.getenv("PARKAR_DEV_SHOP_PASSWORD", "shop123")
    admin_pw = os.getenv("PARKAR_ADMIN_PASSWORD", "admin123")

    db.add_all(
        [
            UserORM(
                id="usr_driver_1",
                name="Rohit Deshmukh",
                email="driver@parkar.local",
                password_hash=hash_password(driver_pw),
                role="DRIVER",
                preferred_vehicle="CAR",
                preferred_language="EN",
            ),
            UserORM(
                id="usr_shop_1",
                name="Modi Lane Partner",
                email="shop@parkar.local",
                password_hash=hash_password(shop_pw),
                role="SHOPKEEPER",
                preferred_vehicle="TWO_WHEELER",
                preferred_language="EN",
            ),
            UserORM(
                id="usr_admin_1",
                name="Nagpur Traffic Authority",
                email="admin@parkar.local",
                password_hash=hash_password(admin_pw),
                role="ADMIN",
                preferred_vehicle="CAR",
                preferred_language="EN",
            ),
        ]
    )

    db.add(
        AuditLogORM(
            id="audit_seed_1",
            actor_id="system",
            actor_role="SYSTEM",
            action="SEED_DEMO_NAGPUR",
            target_id="nagpur",
            details="Initialized Nagpur demonstration parking zones & verification rules.",
        )
    )
    db.commit()


def evaluate_legality(
    rule: Optional[ParkingRuleORM],
    allowed_vehicles: List[str],
    vehicle_category: str,
    hour24: Optional[int] = None,
) -> Tuple[str, str]:
    if rule is None or not rule.is_legally_verified:
        return "UNVERIFIED", "No verified municipal parking rule on file — do not assume legal parking."
    if rule.rule_expires_at is not None:
        exp = rule.rule_expires_at.replace(tzinfo=timezone.utc) if rule.rule_expires_at.tzinfo is None else rule.rule_expires_at
        if exp < datetime.now(timezone.utc):
            return "UNVERIFIED", "Municipal rule verification expired — re-verification required."
    if rule.is_explicit_no_parking:
        return "ILLEGAL", "Explicit No-Parking / restriction active."
    if rule.is_blocked:
        return "BLOCKED", "Side-lane entrance or bay currently marked blocked."
    norm_v = VEHICLE_COMPAT_MAP.get(vehicle_category.upper(), vehicle_category.upper())
    if norm_v not in allowed_vehicles:
        return "VEHICLE_INCOMPATIBLE", f"Restricted to {', '.join(allowed_vehicles)}; incompatible with {norm_v}."

    hr = hour24 if hour24 is not None else datetime.now(timezone.utc).hour
    s_h = int(rule.permitted_start_hour)
    e_h = int(rule.permitted_end_hour)
    in_window = (s_h <= hr < e_h) if s_h <= e_h else (hr >= s_h or hr < e_h)
    if not in_window:
        return "RESTRICTED_TIME", f"Permitted strictly between {s_h:02d}:00 and {e_h:02d}:00."

    return "LEGAL_VERIFIED", f"Verified legal parking for {norm_v} ({s_h:02d}:00–{e_h:02d}:00)."


def evaluate_availability(
    db: Session,
    zone: ParkingZoneORM,
    stale_minutes: int = DEFAULT_STALE_MINUTES,
) -> Tuple[str, Optional[int], bool, bool]:
    """
    Never converts UNKNOWN into AVAILABLE_REPORTED.
    Reports older than stale_minutes transition automatically to STALE.
    Conflicting reports in last 10 mins trigger UNCERTAIN.
    """
    if zone.last_report_at is None:
        return "UNKNOWN", None, False, False

    rep_dt = zone.last_report_at.replace(tzinfo=timezone.utc) if zone.last_report_at.tzinfo is None else zone.last_report_at
    age_mins = max(0, int((datetime.now(timezone.utc) - rep_dt).total_seconds() // 60))

    if age_mins > stale_minutes:
        return "STALE", age_mins, True, False

    recent_cutoff = datetime.now(timezone.utc) - timedelta(minutes=10)
    recent_reports = db.scalars(
        select(ParkingReportORM)
        .where(ParkingReportORM.zone_id == zone.id)
        .where(ParkingReportORM.status == "ACTIVE")
        .where(ParkingReportORM.duplicate_flagged.is_(False))
        .where(ParkingReportORM.created_at >= recent_cutoff)
    ).all()
    kinds = {r.report_type for r in recent_reports}
    if "FREE_SPACES" in kinds and ("OCCUPIED" in kinds or "BLOCKED_ENTRANCE" in kinds):
        return "UNCERTAIN", age_mins, False, True

    if zone.reported_available <= 0:
        return "FULL_REPORTED", age_mins, False, False
    return "AVAILABLE_REPORTED", age_mins, False, False


def compute_recommendation_score(
    route_distance_meters: int,
    age_minutes: Optional[int],
    avail_status: str,
    lane_width_meters: float,
    data_source: str,
    stale_minutes: int = DEFAULT_STALE_MINUTES,
) -> float:
    """
    Section 8 Exact Parking Recommendation Algorithm Weights:
    - 40% actual route distance
    - 25% availability evidence freshness
    - 20% availability confidence
    - 10% route accessibility
    -  5% source reliability
    """
    dist_score = max(5.0, min(100.0, 100.0 - (route_distance_meters / 2000.0) * 100.0))

    if age_minutes is None:
        freshness = 0.0
    elif age_minutes > stale_minutes:
        freshness = 10.0
    else:
        freshness = max(15.0, min(100.0, 100.0 - (age_minutes / max(1, stale_minutes)) * 85.0))

    if avail_status == "AVAILABLE_REPORTED":
        avail_conf = 95.0
    elif avail_status == "UNCERTAIN":
        avail_conf = 45.0
    elif avail_status == "STALE":
        avail_conf = 20.0
    else:  # UNKNOWN
        avail_conf = 10.0

    accessibility = min(100.0, max(35.0, (lane_width_meters / 6.5) * 100.0))

    src_up = data_source.upper()
    reliability = 95.0 if "SHOPKEEPER" in src_up else (80.0 if "DRIVER" in src_up else (65.0 if "DEMO" in src_up else 40.0))

    score = (
        dist_score * 0.40
        + freshness * 0.25
        + avail_conf * 0.20
        + accessibility * 0.10
        + reliability * 0.05
    )
    return round(score, 1)


def zone_to_dict(
    db: Session,
    zone: ParkingZoneORM,
    entrance: LaneEntranceORM,
    rule: Optional[ParkingRuleORM],
    allowed_vehicles: List[str],
    vehicle_category: str = "CAR",
    user_lat: Optional[float] = None,
    user_lng: Optional[float] = None,
    route_distance_meters: Optional[int] = None,
) -> Dict[str, Any]:
    leg_status, leg_expl = evaluate_legality(rule, allowed_vehicles, vehicle_category)
    avail_status, age_mins, _, _ = evaluate_availability(db, zone)
    straight_m = int(round(haversine_meters(user_lat, user_lng, zone.lat, zone.lng))) if (user_lat is not None and user_lng is not None) else None
    effective_dist = route_distance_meters if route_distance_meters is not None else straight_m

    score = None
    reason = None
    if effective_dist is not None and leg_status == "LEGAL_VERIFIED" and avail_status != "FULL_REPORTED":
        score = compute_recommendation_score(
            route_distance_meters=effective_dist,
            age_minutes=age_mins,
            avail_status=avail_status,
            lane_width_meters=entrance.lane_width_m,
            data_source=zone.data_source,
        )
        if avail_status == "AVAILABLE_REPORTED":
            avail_text = f"recently reported {zone.reported_available} open spaces ({age_mins}m ago)"
        elif avail_status == "STALE":
            avail_text = f"last report {age_mins}m ago (STALE)"
        elif avail_status == "UNCERTAIN":
            avail_text = "conflicting recent reports — verify on arrival"
        else:
            avail_text = "availability currently UNKNOWN"

        dist_tag = f"{route_distance_meters}m by road" if route_distance_meters is not None else f"~{straight_m}m straight-line"
        reason = f"Recommended because this is a legally verified {VEHICLE_COMPAT_MAP.get(vehicle_category.upper(), vehicle_category)} zone ({dist_tag}), with {avail_text}."

    return {
        "id": zone.id,
        "entrance_id": zone.entrance_id,
        "city_id": zone.city_id,
        "corridor": zone.corridor,
        "name": zone.name,
        "lat": zone.lat,
        "lng": zone.lng,
        "entrance_lat": entrance.lat,
        "entrance_lng": entrance.lng,
        "entrance_heading_deg": entrance.heading_deg,
        "walk_back_minutes": zone.walk_back_minutes,
        "total_capacity": zone.total_capacity,
        "reported_occupied": zone.reported_occupied,
        "reported_available": zone.reported_available,
        "age_minutes": age_mins,
        "data_source": zone.data_source,
        "allowed_vehicles": allowed_vehicles,
        "legality_status": leg_status,
        "legality_explanation": leg_expl,
        "availability_status": avail_status,
        "restrictions": rule.restrictions if rule else "",
        "permitted_hours": f"{rule.permitted_start_hour:02d}:00–{rule.permitted_end_hour:02d}:00" if rule else "Unknown",
        "authority_source": rule.authority_source if rule else "NONE_UNVERIFIED",
        "fee_label": zone.fee_label,
        "has_lighting_cctv": zone.has_lighting_cctv,
        "is_demo_fixture": zone.is_demo_fixture,
        "distance_meters": straight_m,
        "route_distance_meters": route_distance_meters,
        "recommendation_score": score,
        "recommendation_reason": reason,
    }


def upsert_osm_discovery(db: Session, discovery: Dict[str, Any]) -> Dict[str, int]:
    city_d = discovery["city"]
    if db.get(CityORM, city_d["id"]) is None:
        db.add(CityORM(**city_d))

    added_segs = 0
    for seg in discovery.get("road_segments", []):
        if db.get(RoadSegmentORM, seg["id"]) is None:
            db.add(
                RoadSegmentORM(
                    id=seg["id"],
                    city_id=seg["city_id"],
                    name=seg["name"],
                    is_main_road=bool(seg["is_main_road"]),
                    points_json=json.dumps(seg["points"]),
                )
            )
            added_segs += 1

    for ent in discovery.get("entrances", []):
        if db.get(LaneEntranceORM, ent["id"]) is None:
            db.add(LaneEntranceORM(**ent))

    added_zones = 0
    for z in discovery.get("zones", []):
        if db.get(ParkingZoneORM, z["id"]) is None:
            db.add(
                ParkingZoneORM(
                    id=z["id"],
                    entrance_id=z["entrance_id"],
                    city_id=z["city_id"],
                    corridor=z["corridor"],
                    name=z["name"],
                    lat=z["lat"],
                    lng=z["lng"],
                    walk_back_minutes=z["walk_back_minutes"],
                    total_capacity=z.get("total_capacity"),
                    reported_occupied=0,
                    reported_available=0,
                    last_report_at=None,
                    data_source=z["data_source"],
                    fee_label=z["fee_label"],
                    has_lighting_cctv=bool(z["has_lighting_cctv"]),
                    is_demo_fixture=False,
                )
            )
            db.add(
                ParkingRuleORM(
                    zone_id=z["id"],
                    city_id=z["city_id"],
                    is_legally_verified=False,
                    is_explicit_no_parking=bool(z.get("is_explicit_no_parking", False)),
                    is_blocked=False,
                    permitted_start_hour=0,
                    permitted_end_hour=24,
                    restrictions="Unverified OpenStreetMap side-lane geometry — check posted street signs.",
                    authority_source="OSM_UNVERIFIED",
                )
            )
            for v in z.get("allowed_vehicles", ["CAR", "TWO_WHEELER", "BICYCLE"]):
                db.add(VehicleRuleORM(zone_id=z["id"], vehicle_category=VEHICLE_COMPAT_MAP.get(v, v), is_allowed=True))
            added_zones += 1

    db.commit()
    return {"added_segments": added_segs, "added_zones": added_zones}


def export_municipal_csv(zones: List[Dict[str, Any]], reports: List[ParkingReportORM]) -> str:
    buf = io.StringIO()
    writer = csv.writer(buf)
    writer.writerow(["zone_id", "name", "corridor", "legality_status", "availability_status", "reported_available", "reported_occupied", "age_minutes", "authority_source", "is_demo_fixture"])
    for z in zones:
        writer.writerow([
            z["id"], z["name"], z["corridor"], z["legality_status"], z["availability_status"],
            z["reported_available"], z["reported_occupied"], z["age_minutes"] if z["age_minutes"] is not None else "N/A",
            z["authority_source"], z["is_demo_fixture"],
        ])
    writer.writerow([])
    writer.writerow(["report_id", "zone_id", "reporter_type", "report_type", "reported_spaces", "status", "created_at"])
    for r in reports:
        writer.writerow([r.id, r.zone_id, r.reporter_type, r.report_type, r.reported_spaces, r.status, r.created_at.isoformat()])
    return buf.getvalue()
