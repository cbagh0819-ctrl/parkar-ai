-- PARKAR AI — PostgreSQL + PostGIS Schema (Map-First + Live Nav + Hybrid AI)
-- Complete 16-table relational + spatial architecture.

CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE IF NOT EXISTS cities (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    state TEXT NOT NULL,
    center_lat DOUBLE PRECISION NOT NULL,
    center_lng DOUBLE PRECISION NOT NULL,
    center_geom GEOMETRY(Point, 4326),
    is_demo_data BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS roads (
    id TEXT PRIMARY KEY,
    city_id TEXT NOT NULL REFERENCES cities(id),
    name TEXT NOT NULL,
    corridor TEXT NOT NULL,
    road_class TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS road_segments (
    id TEXT PRIMARY KEY,
    road_id TEXT REFERENCES roads(id),
    city_id TEXT NOT NULL REFERENCES cities(id),
    name TEXT NOT NULL,
    is_main_road BOOLEAN NOT NULL DEFAULT FALSE,
    points_json TEXT NOT NULL,
    geom GEOMETRY(LineString, 4326),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS lane_entrances (
    id TEXT PRIMARY KEY,
    city_id TEXT NOT NULL REFERENCES cities(id),
    corridor TEXT NOT NULL,
    name TEXT NOT NULL,
    lat DOUBLE PRECISION NOT NULL,
    lng DOUBLE PRECISION NOT NULL,
    geom GEOMETRY(Point, 4326),
    heading_deg DOUBLE PRECISION NOT NULL,
    lane_width_m DOUBLE PRECISION NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    is_demo_data BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_lane_entrances_geom ON lane_entrances USING GIST(geom);

CREATE TABLE IF NOT EXISTS parking_zones (
    id TEXT PRIMARY KEY,
    entrance_id TEXT NOT NULL REFERENCES lane_entrances(id),
    city_id TEXT NOT NULL REFERENCES cities(id),
    corridor TEXT NOT NULL,
    name TEXT NOT NULL,
    lat DOUBLE PRECISION NOT NULL,
    lng DOUBLE PRECISION NOT NULL,
    geom GEOMETRY(Point, 4326),
    walk_back_minutes INTEGER NOT NULL DEFAULT 1,
    total_capacity INTEGER,
    reported_occupied INTEGER NOT NULL DEFAULT 0,
    reported_available INTEGER NOT NULL DEFAULT 0,
    last_report_at TIMESTAMPTZ,
    data_source TEXT NOT NULL DEFAULT 'DEMO_FIXTURE',
    fee_label TEXT NOT NULL DEFAULT 'Check signage',
    has_lighting_cctv BOOLEAN NOT NULL DEFAULT FALSE,
    is_demo_fixture BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_parking_zones_geom ON parking_zones USING GIST(geom);

CREATE TABLE IF NOT EXISTS parking_rules (
    zone_id TEXT PRIMARY KEY REFERENCES parking_zones(id) ON DELETE CASCADE,
    city_id TEXT NOT NULL REFERENCES cities(id),
    is_legally_verified BOOLEAN NOT NULL DEFAULT FALSE,
    is_explicit_no_parking BOOLEAN NOT NULL DEFAULT FALSE,
    is_blocked BOOLEAN NOT NULL DEFAULT FALSE,
    permitted_start_hour INTEGER NOT NULL DEFAULT 0,
    permitted_end_hour INTEGER NOT NULL DEFAULT 24,
    restrictions TEXT NOT NULL DEFAULT '',
    authority_source TEXT NOT NULL DEFAULT 'NONE_UNVERIFIED',
    last_verified_at TIMESTAMPTZ,
    rule_expires_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS vehicle_rules (
    id SERIAL PRIMARY KEY,
    zone_id TEXT NOT NULL REFERENCES parking_zones(id) ON DELETE CASCADE,
    vehicle_category TEXT NOT NULL CHECK (vehicle_category IN ('CAR', 'TWO_WHEELER', 'BICYCLE', 'BIKE', 'CYCLE', 'COMMERCIAL')),
    is_allowed BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    email TEXT UNIQUE NOT NULL,
    password_hash TEXT NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('DRIVER', 'SHOPKEEPER', 'ADMIN')),
    preferred_vehicle TEXT NOT NULL DEFAULT 'CAR',
    preferred_language TEXT NOT NULL DEFAULT 'EN',
    city_id TEXT NOT NULL DEFAULT 'nagpur',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS shopkeepers (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES users(id),
    zone_id TEXT NOT NULL REFERENCES parking_zones(id),
    shop_name TEXT NOT NULL,
    corridor TEXT NOT NULL,
    verified_partner BOOLEAN NOT NULL DEFAULT FALSE,
    trust_score DOUBLE PRECISION NOT NULL DEFAULT 0.85,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS parking_reports (
    id TEXT PRIMARY KEY,
    zone_id TEXT NOT NULL REFERENCES parking_zones(id),
    user_id TEXT NOT NULL,
    reporter_type TEXT NOT NULL CHECK (reporter_type IN ('DRIVER', 'SHOPKEEPER', 'SYSTEM')),
    report_type TEXT NOT NULL CHECK (report_type IN ('FREE_SPACES', 'OCCUPIED', 'INCORRECT_DATA', 'BLOCKED_ENTRANCE')),
    vehicle_category TEXT NOT NULL,
    reported_spaces INTEGER,
    note TEXT NOT NULL DEFAULT '',
    photo_path TEXT,
    location_lat DOUBLE PRECISION,
    location_lng DOUBLE PRECISION,
    confirmations INTEGER NOT NULL DEFAULT 0,
    duplicate_flagged BOOLEAN NOT NULL DEFAULT FALSE,
    status TEXT NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS occupancy_events (
    id TEXT PRIMARY KEY,
    zone_id TEXT NOT NULL REFERENCES parking_zones(id),
    event_type TEXT NOT NULL,
    delta_available INTEGER NOT NULL,
    resulting_available INTEGER NOT NULL,
    actor_id TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS predictions (
    id TEXT PRIMARY KEY,
    zone_id TEXT NOT NULL REFERENCES parking_zones(id),
    target_hour INTEGER NOT NULL,
    day_of_week INTEGER NOT NULL,
    expected_occupancy_pct DOUBLE PRECISION NOT NULL,
    estimated_available INTEGER NOT NULL,
    confidence DOUBLE PRECISION NOT NULL,
    training_data_coverage INTEGER NOT NULL,
    model_version TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PREDICTED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS parking_sessions (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    zone_id TEXT NOT NULL REFERENCES parking_zones(id),
    vehicle_category TEXT NOT NULL,
    entry_time TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    exit_time TIMESTAMPTZ,
    duration_minutes INTEGER NOT NULL DEFAULT 0,
    legality_status TEXT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('ACTIVE', 'COMPLETED')),
    deleted_by_user BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS ai_observations (
    id TEXT PRIMARY KEY,
    zone_id TEXT REFERENCES parking_zones(id),
    user_id TEXT NOT NULL,
    observation_kind TEXT NOT NULL CHECK (observation_kind IN ('SCENE', 'SIGN')),
    vehicle_count INTEGER,
    possible_empty_areas INTEGER,
    side_lane_candidate BOOLEAN DEFAULT FALSE,
    visible_restriction_sign BOOLEAN DEFAULT FALSE,
    detected_sign_category TEXT,
    extracted_text TEXT,
    confidence DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    analysis_status TEXT NOT NULL DEFAULT 'CANDIDATE',
    summary TEXT NOT NULL DEFAULT '',
    provider_name TEXT NOT NULL,
    model_version TEXT NOT NULL,
    photo_path TEXT,
    consent_given BOOLEAN NOT NULL DEFAULT TRUE,
    deleted_by_user BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS feedback (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    zone_id TEXT REFERENCES parking_zones(id),
    search_time_minutes DOUBLE PRECISION,
    rating INTEGER,
    comment TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS audit_logs (
    id TEXT PRIMARY KEY,
    actor_id TEXT NOT NULL,
    actor_role TEXT NOT NULL,
    action TEXT NOT NULL,
    target_id TEXT NOT NULL,
    details TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
