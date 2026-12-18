from __future__ import annotations

from typing import Any, Dict, List, Optional

from sqlalchemy import select
from sqlalchemy.orm import Session

from ..models.orm import AIObservationORM, LaneEntranceORM, ParkingRuleORM, ParkingZoneORM, VehicleRuleORM
from ..services.parking_service import evaluate_legality, haversine_meters, heading_diff_deg, initial_bearing_deg


class SideLaneDiscoveryService:
    """
    AI Feature 4 — Smart Side-Lane Discovery Service.
    Combines GPS location, compass heading, mapped lane entrances, road geometry,
    recent observations, and optional AI scene candidates.
    Marks unverified lanes honestly as CANDIDATE_UNVERIFIED without claiming X-ray street discovery.
    """

    @staticmethod
    def rank_candidates(
        db: Session,
        lat: float,
        lng: float,
        heading_deg: Optional[float],
        vehicle_category: str = "CAR",
        radius_m: float = 1500.0,
    ) -> List[Dict[str, Any]]:
        zones = db.scalars(select(ParkingZoneORM)).all()
        candidates: List[Dict[str, Any]] = []

        for z in zones:
            ent = db.get(LaneEntranceORM, z.entrance_id)
            if not ent:
                continue
            dist_m = haversine_meters(lat, lng, ent.lat, ent.lng)
            if dist_m > radius_m:
                continue

            bearing = initial_bearing_deg(lat, lng, ent.lat, ent.lng)
            heading_delta = heading_diff_deg(heading_deg, bearing) if heading_deg is not None else 45.0
            in_cone = heading_delta <= 42.0 if heading_deg is not None else False

            prox_score = max(0.0, 100.0 - (dist_m / max(1.0, radius_m)) * 100.0)
            align_score = max(0.0, 100.0 - (heading_delta / 180.0) * 100.0)

            recent_obs = db.scalar(
                select(AIObservationORM)
                .where(AIObservationORM.zone_id == z.id)
                .where(AIObservationORM.deleted_by_user.is_(False))
                .order_by(AIObservationORM.created_at.desc())
            )
            ai_bonus = 15.0 if (recent_obs and recent_obs.side_lane_candidate) else 0.0

            rule = db.get(ParkingRuleORM, z.id)
            allowed = db.scalars(
                select(VehicleRuleORM.vehicle_category)
                .where(VehicleRuleORM.zone_id == z.id)
                .where(VehicleRuleORM.is_allowed.is_(True))
            ).all()
            leg_status, leg_expl = evaluate_legality(rule, list(allowed), vehicle_category)
            verified_bonus = 20.0 if leg_status == "LEGAL_VERIFIED" else 0.0

            score = round(prox_score * 0.45 + align_score * 0.35 + ai_bonus + verified_bonus, 1)
            candidates.append(
                {
                    "zone_id": z.id,
                    "entrance_id": ent.id,
                    "name": ent.name,
                    "zone_name": z.name,
                    "corridor": z.corridor,
                    "distance_meters": int(round(dist_m)),
                    "bearing_deg": round(bearing, 1),
                    "heading_delta_deg": round(heading_delta, 1),
                    "in_view_cone": in_cone,
                    "discovery_status": "VERIFIED_MAPPED" if leg_status == "LEGAL_VERIFIED" else "CANDIDATE_UNVERIFIED",
                    "legality_status": leg_status,
                    "legality_explanation": leg_expl,
                    "has_ai_scene_support": bool(recent_obs and recent_obs.side_lane_candidate),
                    "match_score": min(100.0, score),
                }
            )

        candidates.sort(key=lambda c: (-c["match_score"], c["distance_meters"]))
        return candidates
