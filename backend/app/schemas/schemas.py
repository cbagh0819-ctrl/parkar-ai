from __future__ import annotations

from typing import List, Literal, Optional
from pydantic import BaseModel, Field

VehicleCategory = Literal["CAR", "BIKE", "CYCLE", "TWO_WHEELER", "BICYCLE"]
UserRole = Literal["DRIVER", "SHOPKEEPER", "ADMIN"]
LegalityStatus = Literal["LEGAL_VERIFIED", "ILLEGAL", "RESTRICTED_TIME", "VEHICLE_INCOMPATIBLE", "BLOCKED", "UNVERIFIED"]
AvailabilityStatus = Literal["AVAILABLE_REPORTED", "OCCUPIED_REPORTED", "FULL_REPORTED", "UNKNOWN", "STALE", "UNCERTAIN"]
ReportKind = Literal["FREE_SPACES", "OCCUPIED", "INCORRECT_DATA", "BLOCKED_ENTRANCE"]


class RegisterIn(BaseModel):
    name: str = Field(..., min_length=2, max_length=80)
    email: str = Field(..., min_length=4, max_length=120)
    password: str = Field(..., min_length=6, max_length=128)
    role: UserRole = "DRIVER"
    preferred_vehicle: VehicleCategory = "CAR"
    preferred_language: Literal["EN", "HI", "MR"] = "EN"


class LoginIn(BaseModel):
    email: str
    password: str


class ProfileUpdateIn(BaseModel):
    name: Optional[str] = Field(default=None, min_length=2, max_length=80)
    preferred_vehicle: Optional[VehicleCategory] = None
    preferred_language: Optional[Literal["EN", "HI", "MR"]] = None


class UserOut(BaseModel):
    id: str
    name: str
    email: str
    role: UserRole
    preferred_vehicle: str
    preferred_language: str
    city_id: str


class TokenOut(BaseModel):
    access_token: str
    token_type: str = "bearer"
    user: UserOut


class CityOut(BaseModel):
    id: str
    name: str
    state: str
    center_lat: float
    center_lng: float
    is_demo_data: bool = True


class ParkingRuleOut(BaseModel):
    zone_id: str
    city_id: str
    is_legally_verified: bool
    is_explicit_no_parking: bool
    is_blocked: bool
    permitted_start_hour: int
    permitted_end_hour: int
    allowed_vehicles: List[str]
    restrictions: str
    authority_source: str
    legality_status: LegalityStatus
    legality_explanation: str


class AvailabilityOut(BaseModel):
    zone_id: str
    status: AvailabilityStatus
    reported_available: int
    reported_occupied: int
    total_capacity: Optional[int]
    age_minutes: Optional[int]
    is_stale: bool
    is_conflicted: bool
    source: str
    last_report_at: Optional[str]


class ParkingZoneOut(BaseModel):
    id: str
    entrance_id: str
    city_id: str
    corridor: str
    name: str
    lat: float
    lng: float
    entrance_lat: float
    entrance_lng: float
    entrance_heading_deg: float
    walk_back_minutes: int
    total_capacity: Optional[int]
    reported_occupied: int
    reported_available: int
    age_minutes: Optional[int]
    data_source: str
    allowed_vehicles: List[str]
    legality_status: LegalityStatus
    legality_explanation: str
    availability_status: AvailabilityStatus
    restrictions: str
    permitted_hours: str
    authority_source: str
    fee_label: str
    has_lighting_cctv: bool
    is_demo_fixture: bool
    distance_meters: Optional[int] = None
    route_distance_meters: Optional[int] = None
    recommendation_score: Optional[float] = None
    recommendation_reason: Optional[str] = None


class RouteComputeIn(BaseModel):
    from_lat: float = Field(..., ge=-90, le=90)
    from_lng: float = Field(..., ge=-180, le=180)
    to_lat: Optional[float] = Field(default=None, ge=-90, le=90)
    to_lng: Optional[float] = Field(default=None, ge=-180, le=180)
    zone_id: Optional[str] = None
    vehicle_category: VehicleCategory = "CAR"


class ParkingReportIn(BaseModel):
    zone_id: str
    report_type: ReportKind = "FREE_SPACES"
    vehicle_category: VehicleCategory = "CAR"
    reported_spaces: Optional[int] = Field(default=None, ge=0, le=500)
    note: str = Field(default="", max_length=280)
    lat: Optional[float] = Field(default=None, ge=-90, le=90)
    lng: Optional[float] = Field(default=None, ge=-180, le=180)


class ParkingConfirmIn(BaseModel):
    zone_id: str
    vehicle_category: VehicleCategory = "CAR"
    search_time_minutes: Optional[float] = Field(default=None, ge=0, le=120)


class ParkingLeaveIn(BaseModel):
    session_id: Optional[str] = None
    zone_id: Optional[str] = None


class RuleUpdateIn(BaseModel):
    is_legally_verified: bool
    is_explicit_no_parking: bool = False
    is_blocked: bool = False
    permitted_start_hour: int = Field(default=0, ge=0, le=23)
    permitted_end_hour: int = Field(default=24, ge=1, le=24)
    allowed_vehicles: List[VehicleCategory]
    restrictions: str = Field(default="", max_length=240)
    reason: str = Field(..., min_length=3, max_length=240)


class ReportReviewIn(BaseModel):
    action: Literal["CONFIRM", "DISMISS"]
    note: str = Field(default="", max_length=200)
