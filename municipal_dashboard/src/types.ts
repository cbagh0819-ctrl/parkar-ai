export type LegalityStatus =
  | "LEGAL_VERIFIED"
  | "ILLEGAL"
  | "RESTRICTED_TIME"
  | "VEHICLE_INCOMPATIBLE"
  | "BLOCKED"
  | "UNVERIFIED";

export type AvailabilityStatus =
  | "AVAILABLE_REPORTED"
  | "OCCUPIED_REPORTED"
  | "FULL_REPORTED"
  | "UNKNOWN"
  | "STALE"
  | "UNCERTAIN";

export interface AuthUser {
  id: string;
  name: string;
  email: string;
  role: "DRIVER" | "SHOPKEEPER" | "ADMIN";
}

export interface CorridorMetric {
  corridor: string;
  pockets: number;
  verified_pockets: number;
  open_spaces: number;
  utilization_percent: number;
  is_demo_only: boolean;
}

export interface ParkingPocketRow {
  id: string;
  entrance_id: string;
  city_id: string;
  corridor: string;
  name: string;
  lat: number;
  lng: number;
  total_capacity: number | null;
  reported_occupied: number;
  reported_available: number;
  age_minutes: number | null;
  data_source: string;
  allowed_vehicles: string[];
  legality_status: LegalityStatus;
  legality_explanation: string;
  availability_status: AvailabilityStatus;
  restrictions: string;
  permitted_hours: string;
  authority_source: string;
  fee_label: string;
  is_demo_fixture: boolean;
}

export interface RecentReportRow {
  id: string;
  pocket_id: string;
  reporter_type: string;
  report_type: string;
  vehicle_category: string;
  available_spaces: number | null;
  duplicate_flagged: boolean;
  confirmations: number;
  status: string;
  photo_path: string | null;
  note: string | null;
  created_at: string;
}

export interface AuditLogRow {
  id: string;
  actor_id: string;
  actor_role: string;
  action: string;
  target_id: string;
  details: string;
  created_at: string;
}

export interface AnalyticsSummary {
  total_mapped_pockets: number;
  legally_verified_pockets: number;
  stale_or_unverified_pockets: number;
  total_surveyed_capacity: number;
  currently_reported_open: number;
  community_reports_count: number;
  duplicate_reports_blocked: number;
  total_parking_sessions: number;
  avg_user_reported_search_minutes: number | null;
}

export interface AnalyticsResponse {
  is_demo_data: boolean;
  demo_banner: string;
  summary: AnalyticsSummary;
  corridors: CorridorMetric[];
  pockets: ParkingPocketRow[];
  recent_reports: RecentReportRow[];
  audit_logs: AuditLogRow[];
}
