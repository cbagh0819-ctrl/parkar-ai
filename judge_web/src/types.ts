export type VehicleCategory = 'CAR' | 'MOTORCYCLE_SCOOTER' | 'BICYCLE';
export type AppLanguage = 'EN' | 'HI' | 'MR';

export type LegalStatus =
  | 'LEGAL_VERIFIED'
  | 'ILLEGAL'
  | 'RESTRICTED_TIME'
  | 'VEHICLE_INCOMPATIBLE'
  | 'BLOCKED'
  | 'UNVERIFIED';

export type AvailabilityState =
  | 'AVAILABLE_REPORTED'
  | 'OCCUPIED_REPORTED'
  | 'FULL_REPORTED'
  | 'PREDICTED_AVAILABLE'
  | 'STALE'
  | 'UNKNOWN';

export type PhoneScreenRoute =
  | 'onboarding'
  | 'home'
  | 'map'
  | 'navigation'
  | 'ar_scanner'
  | 'zone_details'
  | 'ai_vision'
  | 'activity'
  | 'community'
  | 'shopkeeper'
  | 'history'
  | 'profile';

export interface GeoPoint {
  lat: number;
  lng: number;
}

export interface EntranceNode {
  id: string;
  corridor: string;
  name: string;
  lat: number;
  lng: number;
  headingDeg: number;
  laneWidthM: number;
  visualHint: string;
}

export interface ParkingZone {
  id: string;
  entranceId: string;
  corridor: string;
  name: string;
  lat: number;
  lng: number;
  walkBackMinutes: number;
  totalCapacity: number | null;
  reportedOccupied: number;
  reportedAvailable: number;
  ageMinutes: number | null;
  evidenceSource: string;
  confidenceScore: number;
  allowedVehicles: VehicleCategory[];
  isLegallyVerified: boolean;
  isExplicitNoParking: boolean;
  isBlocked: boolean;
  permittedStartHour: number;
  permittedEndHour: number;
  authoritySource: string;
  hasLightingCctv: boolean;
  feeLabel: string;
  isDemoFixture: boolean;
}

export interface EvaluatedZone {
  zone: ParkingZone;
  legalStatus: LegalStatus;
  legalReason: string;
  availabilityState: AvailabilityState;
  markerTone: 'GREEN' | 'YELLOW' | 'RED' | 'GREY';
  straightMeters: number;
  routeMeters: number;
  etaMinutes: number;
  compositeScore: number;
  scoreBreakdown: {
    distancePts: number;
    freshnessPts: number;
    confidencePts: number;
    accessPts: number;
    reliabilityPts: number;
  };
  explanation: string;
  predictedOpen: number;
  predictedOccPct: number;
  predictionConfidence: number;
}

export interface CommunityReport {
  id: string;
  zoneId: string;
  zoneName: string;
  contributorType: 'DRIVER' | 'SHOPKEEPER';
  vehicle: VehicleCategory;
  reportType: 'FREE_SPACES' | 'FULL' | 'BLOCKED' | 'INCORRECT_DATA';
  reportedOpenSpaces: number;
  note: string;
  minutesAgo: number;
  confirmations: number;
  duplicateFlagged?: boolean;
  status: 'ACTIVE' | 'CONFIRMED' | 'DISMISSED';
  hasPhotoEvidence?: boolean;
}

export interface ParkingSession {
  id: string;
  zoneId: string;
  zoneName: string;
  vehicle: VehicleCategory;
  entryIso: string;
  exitIso: string | null;
  active: boolean;
}

export interface AuditLogEntry {
  id: string;
  action: string;
  actor: string;
  target: string;
  reason: string;
  timestampIso: string;
}

export interface CameraCandidateMatch {
  entrance: EntranceNode;
  distanceM: number;
  bearingDeg: number;
  headingDeltaDeg: number;
  gpsScore: number;
  headingScore: number;
  visualScore: number;
  geometryScore: number;
  matchScore: number;
}
