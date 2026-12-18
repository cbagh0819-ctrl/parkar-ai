from __future__ import annotations

import secrets
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, Optional

from sqlalchemy import select
from sqlalchemy.orm import Session

from ..models.orm import OccupancyEventORM, ParkingReportORM, ParkingZoneORM, PredictionORM


class ParkingPredictionService:
    """
    AI Feature 3 — Parking Availability Prediction Service.
    Uses empirical historical occupancy events and reports per zone/hour/day-of-week
    as a deterministic statistical baseline (extensible to LightGBM/XGBoost when sufficient
    historical observations accumulate). Never generates random numbers and ALWAYS labels predictions PREDICTED.
    """

    @staticmethod
    def predict_zone(
        db: Session,
        zone: ParkingZoneORM,
        arrival_minutes: int = 10,
    ) -> Dict[str, Any]:
        now = datetime.now(timezone.utc)
        target_dt = now + timedelta(minutes=max(0, min(240, arrival_minutes)))
        target_hour = target_dt.hour
        day_of_week = target_dt.weekday()

        events = db.scalars(
            select(OccupancyEventORM).where(OccupancyEventORM.zone_id == zone.id).order_by(OccupancyEventORM.created_at.desc()).limit(200)
        ).all()
        reports = db.scalars(
            select(ParkingReportORM)
            .where(ParkingReportORM.zone_id == zone.id)
            .where(ParkingReportORM.duplicate_flagged.is_(False))
            .order_by(ParkingReportORM.created_at.desc())
            .limit(100)
        ).all()

        cap = zone.total_capacity or max(1, zone.reported_available + zone.reported_occupied)
        samples = []

        # Collect actual historical occupancy percentages around the target arrival window
        for e in events:
            ts = e.created_at.replace(tzinfo=timezone.utc) if e.created_at.tzinfo is None else e.created_at
            hr_diff = min(abs(ts.hour - target_hour), 24 - abs(ts.hour - target_hour))
            if hr_diff <= 2 and cap > 0:
                occ_ratio = max(0.0, min(1.0, 1.0 - (e.resulting_available / float(cap))))
                samples.append(occ_ratio)

        for r in reports:
            if r.reported_spaces is not None and cap > 0:
                ts = r.created_at.replace(tzinfo=timezone.utc) if r.created_at.tzinfo is None else r.created_at
                hr_diff = min(abs(ts.hour - target_hour), 24 - abs(ts.hour - target_hour))
                if hr_diff <= 3:
                    occ_ratio = max(0.0, min(1.0, 1.0 - (r.reported_spaces / float(cap))))
                    samples.append(occ_ratio)

        coverage = len(events) + len(reports)
        current_occ = (zone.reported_occupied / float(cap)) if cap > 0 else 0.5

        if samples:
            hist_mean = sum(samples) / len(samples)
            # Blend 60% matching time-window observations + 40% current state
            expected_occ = hist_mean * 0.6 + current_occ * 0.4
            confidence = min(0.88, 0.35 + (len(samples) * 0.05))
            method = "historical_time_window_statistical_baseline"
        else:
            # Time-of-day commercial demand prior when zone has sparse historical records
            is_peak_market = 10 <= target_hour <= 13 or 17 <= target_hour <= 21
            prior_occ = min(0.95, current_occ + (0.12 if is_peak_market else -0.08))
            expected_occ = max(0.05, prior_occ)
            confidence = min(0.45, 0.20 + coverage * 0.03)
            method = "sparse_history_statistical_prior"

        expected_occ = max(0.0, min(1.0, expected_occ))
        expected_occ_pct = round(expected_occ * 100.0, 1)
        estimated_avail = max(0, min(cap, int(round((1.0 - expected_occ) * cap))))

        pred_id = f"pred_{secrets.token_hex(6)}"
        db.add(
            PredictionORM(
                id=pred_id,
                zone_id=zone.id,
                target_hour=target_hour,
                day_of_week=day_of_week,
                expected_occupancy_pct=expected_occ_pct,
                estimated_available=estimated_avail,
                confidence=round(confidence, 2),
                training_data_coverage=coverage,
                model_version=method,
                status="PREDICTED",
            )
        )
        db.commit()

        return {
            "prediction_id": pred_id,
            "zone_id": zone.id,
            "zone_name": zone.name,
            "status": "PREDICTED",
            "label": "PREDICTED — statistical estimate, not confirmed live bay count",
            "prediction_timestamp": now.isoformat(),
            "expected_arrival_time": target_dt.isoformat(),
            "expected_occupancy_pct": expected_occ_pct,
            "estimated_available": estimated_avail,
            "total_capacity": zone.total_capacity,
            "confidence": round(confidence, 2),
            "training_data_coverage": coverage,
            "model_version": method,
        }
