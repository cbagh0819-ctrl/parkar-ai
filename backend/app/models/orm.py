from __future__ import annotations

from datetime import datetime, timezone
from typing import Optional

from sqlalchemy import Boolean, DateTime, Float, ForeignKey, Integer, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from ..database.session import Base


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class CityORM(Base):
    __tablename__ = "cities"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    name: Mapped[str] = mapped_column(String, nullable=False)
    state: Mapped[str] = mapped_column(String, nullable=False)
    center_lat: Mapped[float] = mapped_column(Float, nullable=False)
    center_lng: Mapped[float] = mapped_column(Float, nullable=False)
    is_demo_data: Mapped[bool] = mapped_column(Boolean, default=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class RoadORM(Base):
    __tablename__ = "roads"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    city_id: Mapped[str] = mapped_column(String, ForeignKey("cities.id"), nullable=False)
    name: Mapped[str] = mapped_column(String, nullable=False)
    corridor: Mapped[str] = mapped_column(String, nullable=False)
    road_class: Mapped[str] = mapped_column(String, default="secondary")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class RoadSegmentORM(Base):
    __tablename__ = "road_segments"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    road_id: Mapped[Optional[str]] = mapped_column(String, ForeignKey("roads.id"), nullable=True)
    city_id: Mapped[str] = mapped_column(String, ForeignKey("cities.id"), nullable=False)
    name: Mapped[str] = mapped_column(String, nullable=False)
    is_main_road: Mapped[bool] = mapped_column(Boolean, default=False)
    points_json: Mapped[str] = mapped_column(Text, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class LaneEntranceORM(Base):
    __tablename__ = "lane_entrances"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    city_id: Mapped[str] = mapped_column(String, ForeignKey("cities.id"), nullable=False)
    corridor: Mapped[str] = mapped_column(String, nullable=False)
    name: Mapped[str] = mapped_column(String, nullable=False)
    lat: Mapped[float] = mapped_column(Float, nullable=False)
    lng: Mapped[float] = mapped_column(Float, nullable=False)
    heading_deg: Mapped[float] = mapped_column(Float, nullable=False)
    lane_width_m: Mapped[float] = mapped_column(Float, default=5.0)
    description: Mapped[str] = mapped_column(Text, default="")
    is_demo_data: Mapped[bool] = mapped_column(Boolean, default=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class ParkingZoneORM(Base):
    __tablename__ = "parking_zones"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    entrance_id: Mapped[str] = mapped_column(String, ForeignKey("lane_entrances.id"), nullable=False)
    city_id: Mapped[str] = mapped_column(String, ForeignKey("cities.id"), nullable=False)
    corridor: Mapped[str] = mapped_column(String, nullable=False)
    name: Mapped[str] = mapped_column(String, nullable=False)
    lat: Mapped[float] = mapped_column(Float, nullable=False)
    lng: Mapped[float] = mapped_column(Float, nullable=False)
    walk_back_minutes: Mapped[int] = mapped_column(Integer, default=1)
    total_capacity: Mapped[Optional[int]] = mapped_column(Integer, nullable=True)
    reported_occupied: Mapped[int] = mapped_column(Integer, default=0)
    reported_available: Mapped[int] = mapped_column(Integer, default=0)
    last_report_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)
    data_source: Mapped[str] = mapped_column(String, default="DEMO_FIXTURE")
    fee_label: Mapped[str] = mapped_column(String, default="Check signage")
    has_lighting_cctv: Mapped[bool] = mapped_column(Boolean, default=False)
    is_demo_fixture: Mapped[bool] = mapped_column(Boolean, default=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class ParkingRuleORM(Base):
    __tablename__ = "parking_rules"
    zone_id: Mapped[str] = mapped_column(String, ForeignKey("parking_zones.id"), primary_key=True)
    city_id: Mapped[str] = mapped_column(String, ForeignKey("cities.id"), nullable=False)
    is_legally_verified: Mapped[bool] = mapped_column(Boolean, default=False)
    is_explicit_no_parking: Mapped[bool] = mapped_column(Boolean, default=False)
    is_blocked: Mapped[bool] = mapped_column(Boolean, default=False)
    permitted_start_hour: Mapped[int] = mapped_column(Integer, default=0)
    permitted_end_hour: Mapped[int] = mapped_column(Integer, default=24)
    restrictions: Mapped[str] = mapped_column(Text, default="")
    authority_source: Mapped[str] = mapped_column(String, default="NONE_UNVERIFIED")
    last_verified_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)
    rule_expires_at: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class VehicleRuleORM(Base):
    __tablename__ = "vehicle_rules"
    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    zone_id: Mapped[str] = mapped_column(String, ForeignKey("parking_zones.id"), nullable=False)
    vehicle_category: Mapped[str] = mapped_column(String, nullable=False)
    is_allowed: Mapped[bool] = mapped_column(Boolean, default=True)


class UserORM(Base):
    __tablename__ = "users"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    name: Mapped[str] = mapped_column(String, nullable=False)
    email: Mapped[str] = mapped_column(String, unique=True, nullable=False)
    password_hash: Mapped[str] = mapped_column(String, nullable=False)
    role: Mapped[str] = mapped_column(String, default="DRIVER")
    preferred_vehicle: Mapped[str] = mapped_column(String, default="CAR")
    preferred_language: Mapped[str] = mapped_column(String, default="EN")
    city_id: Mapped[str] = mapped_column(String, default="nagpur")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class ShopkeeperORM(Base):
    __tablename__ = "shopkeepers"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    user_id: Mapped[str] = mapped_column(String, ForeignKey("users.id"), nullable=False)
    zone_id: Mapped[str] = mapped_column(String, ForeignKey("parking_zones.id"), nullable=False)
    shop_name: Mapped[str] = mapped_column(String, nullable=False)
    corridor: Mapped[str] = mapped_column(String, nullable=False)
    verified_partner: Mapped[bool] = mapped_column(Boolean, default=False)
    trust_score: Mapped[float] = mapped_column(Float, default=0.85)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class ParkingReportORM(Base):
    __tablename__ = "parking_reports"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    zone_id: Mapped[str] = mapped_column(String, ForeignKey("parking_zones.id"), nullable=False)
    user_id: Mapped[str] = mapped_column(String, nullable=False)
    reporter_type: Mapped[str] = mapped_column(String, default="DRIVER")
    report_type: Mapped[str] = mapped_column(String, default="FREE_SPACES")
    vehicle_category: Mapped[str] = mapped_column(String, default="CAR")
    reported_spaces: Mapped[Optional[int]] = mapped_column(Integer, nullable=True)
    note: Mapped[str] = mapped_column(Text, default="")
    photo_path: Mapped[Optional[str]] = mapped_column(String, nullable=True)
    location_lat: Mapped[Optional[float]] = mapped_column(Float, nullable=True)
    location_lng: Mapped[Optional[float]] = mapped_column(Float, nullable=True)
    confirmations: Mapped[int] = mapped_column(Integer, default=0)
    duplicate_flagged: Mapped[bool] = mapped_column(Boolean, default=False)
    status: Mapped[str] = mapped_column(String, default="ACTIVE")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class OccupancyEventORM(Base):
    __tablename__ = "occupancy_events"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    zone_id: Mapped[str] = mapped_column(String, ForeignKey("parking_zones.id"), nullable=False)
    event_type: Mapped[str] = mapped_column(String, nullable=False)
    delta_available: Mapped[int] = mapped_column(Integer, default=0)
    resulting_available: Mapped[int] = mapped_column(Integer, default=0)
    actor_id: Mapped[str] = mapped_column(String, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class PredictionORM(Base):
    __tablename__ = "predictions"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    zone_id: Mapped[str] = mapped_column(String, ForeignKey("parking_zones.id"), nullable=False)
    target_hour: Mapped[int] = mapped_column(Integer, nullable=False)
    day_of_week: Mapped[int] = mapped_column(Integer, nullable=False)
    expected_occupancy_pct: Mapped[float] = mapped_column(Float, nullable=False)
    estimated_available: Mapped[int] = mapped_column(Integer, nullable=False)
    confidence: Mapped[float] = mapped_column(Float, nullable=False)
    training_data_coverage: Mapped[int] = mapped_column(Integer, nullable=False)
    model_version: Mapped[str] = mapped_column(String, default="statistical_baseline_v1")
    status: Mapped[str] = mapped_column(String, default="PREDICTED")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class ParkingSessionORM(Base):
    __tablename__ = "parking_sessions"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    user_id: Mapped[str] = mapped_column(String, nullable=False)
    zone_id: Mapped[str] = mapped_column(String, ForeignKey("parking_zones.id"), nullable=False)
    vehicle_category: Mapped[str] = mapped_column(String, nullable=False)
    entry_time: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    exit_time: Mapped[Optional[datetime]] = mapped_column(DateTime(timezone=True), nullable=True)
    duration_minutes: Mapped[int] = mapped_column(Integer, default=0)
    legality_status: Mapped[str] = mapped_column(String, nullable=False)
    status: Mapped[str] = mapped_column(String, default="ACTIVE")
    deleted_by_user: Mapped[bool] = mapped_column(Boolean, default=False)


class AIObservationORM(Base):
    __tablename__ = "ai_observations"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    zone_id: Mapped[Optional[str]] = mapped_column(String, ForeignKey("parking_zones.id"), nullable=True)
    user_id: Mapped[str] = mapped_column(String, nullable=False)
    observation_kind: Mapped[str] = mapped_column(String, default="SCENE")  # SCENE, SIGN
    vehicle_count: Mapped[Optional[int]] = mapped_column(Integer, nullable=True)
    possible_empty_areas: Mapped[Optional[int]] = mapped_column(Integer, nullable=True)
    side_lane_candidate: Mapped[bool] = mapped_column(Boolean, default=False)
    visible_restriction_sign: Mapped[bool] = mapped_column(Boolean, default=False)
    detected_sign_category: Mapped[Optional[str]] = mapped_column(String, nullable=True)
    extracted_text: Mapped[Optional[str]] = mapped_column(Text, nullable=True)
    confidence: Mapped[float] = mapped_column(Float, default=0.0)
    analysis_status: Mapped[str] = mapped_column(String, default="CANDIDATE")
    summary: Mapped[str] = mapped_column(Text, default="")
    provider_name: Mapped[str] = mapped_column(String, default="gemini")
    model_version: Mapped[str] = mapped_column(String, default="unconfigured")
    photo_path: Mapped[Optional[str]] = mapped_column(String, nullable=True)
    consent_given: Mapped[bool] = mapped_column(Boolean, default=True)
    deleted_by_user: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class FeedbackORM(Base):
    __tablename__ = "feedback"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    user_id: Mapped[str] = mapped_column(String, nullable=False)
    zone_id: Mapped[Optional[str]] = mapped_column(String, ForeignKey("parking_zones.id"), nullable=True)
    search_time_minutes: Mapped[Optional[float]] = mapped_column(Float, nullable=True)
    rating: Mapped[Optional[int]] = mapped_column(Integer, nullable=True)
    comment: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class AuditLogORM(Base):
    __tablename__ = "audit_logs"
    id: Mapped[str] = mapped_column(String, primary_key=True)
    actor_id: Mapped[str] = mapped_column(String, nullable=False)
    actor_role: Mapped[str] = mapped_column(String, nullable=False)
    action: Mapped[str] = mapped_column(String, nullable=False)
    target_id: Mapped[str] = mapped_column(String, nullable=False)
    details: Mapped[str] = mapped_column(Text, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
