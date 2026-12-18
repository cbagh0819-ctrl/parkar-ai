import {
  AvailabilityState,
  CameraCandidateMatch,
  EntranceNode,
  EvaluatedZone,
  GeoPoint,
  LegalStatus,
  ParkingZone,
  VehicleCategory,
} from '../types';

const EARTH_R_M = 6371000;

export function haversineMeters(a: GeoPoint, b: GeoPoint): number {
  const dLat = ((b.lat - a.lat) * Math.PI) / 180;
  const dLng = ((b.lng - a.lng) * Math.PI) / 180;
  const lat1 = (a.lat * Math.PI) / 180;
  const lat2 = (b.lat * Math.PI) / 180;
  const s =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
  return 2 * EARTH_R_M * Math.atan2(Math.sqrt(s), Math.sqrt(1 - s));
}

export function initialBearingDeg(a: GeoPoint, b: GeoPoint): number {
  const lat1 = (a.lat * Math.PI) / 180;
  const lat2 = (b.lat * Math.PI) / 180;
  const dLng = ((b.lng - a.lng) * Math.PI) / 180;
  const y = Math.sin(dLng) * Math.cos(lat2);
  const x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLng);
  return ((Math.atan2(y, x) * 180) / Math.PI + 360) % 360;
}

export function angularDiffDeg(a: number, b: number): number {
  const d = Math.abs(a - b) % 360;
  return d > 180 ? 360 - d : d;
}

export function checkParkingLegality(
  zone: ParkingZone,
  vehicle: VehicleCategory,
  hourNow = new Date().getHours(),
): { status: LegalStatus; reason: string } {
  if (zone.isExplicitNoParking) {
    return { status: 'ILLEGAL', reason: `Explicit No-Parking restriction (${zone.authoritySource}).` };
  }
  if (zone.isBlocked) {
    return { status: 'BLOCKED', reason: 'Entrance currently flagged as physically blocked.' };
  }
  if (!zone.isLegallyVerified) {
    return {
      status: 'UNVERIFIED',
      reason: 'Visual/crowd gap without municipal rule on file — never marked as legal.',
    };
  }
  if (!zone.allowedVehicles.includes(vehicle)) {
    return {
      status: 'VEHICLE_INCOMPATIBLE',
      reason: `Permitted only for ${zone.allowedVehicles.join(', ')}.`,
    };
  }
  if (!(hourNow >= zone.permittedStartHour && hourNow < zone.permittedEndHour)) {
    return {
      status: 'RESTRICTED_TIME',
      reason: `Permitted ${zone.permittedStartHour}:00–${zone.permittedEndHour}:00.`,
    };
  }
  return {
    status: 'LEGAL_VERIFIED',
    reason: `Legally verified for ${vehicle.replace('_', '/')} (${zone.authoritySource}).`,
  };
}

export function evaluateAvailability(zone: ParkingZone): AvailabilityState {
  if (zone.ageMinutes === null) {
    return zone.totalCapacity ? 'PREDICTED_AVAILABLE' : 'UNKNOWN';
  }
  if (zone.ageMinutes > 15) return 'STALE';
  if (zone.reportedAvailable <= 0) return 'FULL_REPORTED';
  return 'AVAILABLE_REPORTED';
}

export function evaluateAndRankZones(
  userLoc: GeoPoint,
  zones: ParkingZone[],
  vehicle: VehicleCategory,
  radiusMeters: number,
): {
  bestVerified: EvaluatedZone | null;
  evaluated: EvaluatedZone[];
  unverifiedNearby: EvaluatedZone[];
} {
  const hourNow = new Date().getHours();
  const speedMps = vehicle === 'CAR' ? 5.8 : vehicle === 'MOTORCYCLE_SCOOTER' ? 6.8 : 4.1;

  const evaluated: EvaluatedZone[] = zones.map((zone) => {
    const straightMeters = Math.round(haversineMeters(userLoc, { lat: zone.lat, lng: zone.lng }));
    // Street-grid multiplier approx ~1.28x straight line until OSRM fetches exact route
    const routeMeters = Math.max(45, Math.round(straightMeters * 1.28));
    const etaMinutes = Math.max(1, Math.round(routeMeters / (speedMps * 60)));

    const { status: legalStatus, reason: legalReason } = checkParkingLegality(zone, vehicle, hourNow);
    const availabilityState = evaluateAvailability(zone);

    let markerTone: 'GREEN' | 'YELLOW' | 'RED' | 'GREY' = 'GREY';
    if (legalStatus === 'ILLEGAL' || legalStatus === 'BLOCKED' || legalStatus === 'VEHICLE_INCOMPATIBLE' || legalStatus === 'RESTRICTED_TIME') {
      markerTone = 'RED';
    } else if (legalStatus === 'UNVERIFIED' || availabilityState === 'STALE' || availabilityState === 'FULL_REPORTED') {
      markerTone = 'YELLOW';
    } else if (availabilityState === 'AVAILABLE_REPORTED') {
      markerTone = 'GREEN';
    } else {
      markerTone = 'YELLOW';
    }

    const maxScale = Math.max(1200, radiusMeters);
    const distancePts = Number((Math.max(0, 1 - routeMeters / maxScale) * 40).toFixed(1));
    const freshnessPts =
      zone.ageMinutes === null
        ? 4
        : zone.ageMinutes <= 5
        ? 25
        : zone.ageMinutes <= 15
        ? 18
        : 6;
    const confidencePts = Number((zone.confidenceScore * 20).toFixed(1));
    const accessPts = zone.hasLightingCctv && zone.walkBackMinutes <= 2 ? 10 : 5;
    const reliabilityPts = zone.evidenceSource.toLowerCase().includes('shopkeeper')
      ? 5
      : zone.evidenceSource.toLowerCase().includes('driver')
      ? 3.8
      : 1.5;

    const rawScore = Number(
      (distancePts + freshnessPts + confidencePts + accessPts + reliabilityPts).toFixed(1),
    );
    const compositeScore = legalStatus === 'LEGAL_VERIFIED' ? rawScore : 0;

    const cap = zone.totalCapacity ?? 10;
    const occBase = zone.totalCapacity ? zone.reportedOccupied : 4;
    const predictedOccPct = Math.min(95, Math.max(18, Math.round((occBase / cap) * 100)));
    const predictedOpen = Math.max(1, Math.round((cap * (100 - predictedOccPct)) / 100));
    const predictionConfidence = zone.ageMinutes !== null && zone.ageMinutes <= 15 ? 74 : 52;

    const explanation =
      legalStatus === 'LEGAL_VERIFIED'
        ? `Recommended: ${legalReason} ${routeMeters}m route (${etaMinutes} min). ${
            availabilityState === 'AVAILABLE_REPORTED'
              ? `${zone.reportedAvailable} spaces reported open (${zone.ageMinutes}m ago).`
              : `Status ${availabilityState} — verify bay signage on arrival.`
          }`
        : `Excluded from auto-pick (${legalStatus}): ${legalReason}`;

    return {
      zone,
      legalStatus,
      legalReason,
      availabilityState,
      markerTone,
      straightMeters,
      routeMeters,
      etaMinutes,
      compositeScore,
      scoreBreakdown: {
        distancePts,
        freshnessPts,
        confidencePts,
        accessPts,
        reliabilityPts,
      },
      explanation,
      predictedOpen,
      predictedOccPct,
      predictionConfidence,
    };
  });

  const withinRadius = evaluated.filter((e) => e.straightMeters <= radiusMeters);
  const eligible = withinRadius
    .filter((e) => e.legalStatus === 'LEGAL_VERIFIED' && e.availabilityState !== 'FULL_REPORTED')
    .sort((a, b) => b.compositeScore - a.compositeScore);

  const unverifiedNearby = withinRadius
    .filter((e) => e.legalStatus === 'UNVERIFIED')
    .sort((a, b) => a.straightMeters - b.straightMeters);

  return {
    bestVerified: eligible[0] ?? null,
    evaluated: evaluated.sort((a, b) => a.straightMeters - b.straightMeters),
    unverifiedNearby,
  };
}

export function matchCameraToCurbEntrances(
  userLoc: GeoPoint,
  cameraHeadingDeg: number,
  entrances: EntranceNode[],
): CameraCandidateMatch[] {
  return entrances
    .map((entrance) => {
      const distanceM = Math.round(haversineMeters(userLoc, { lat: entrance.lat, lng: entrance.lng }));
      const bearingDeg = Math.round(initialBearingDeg(userLoc, { lat: entrance.lat, lng: entrance.lng }));
      const headingDeltaDeg = Math.round(angularDiffDeg(cameraHeadingDeg, bearingDeg));

      const gpsScore = Math.max(0, Math.min(100, 100 - distanceM * 0.16));
      const headingScore = Math.max(0, Math.min(100, 100 - headingDeltaDeg * 1.15));
      const visualScore = Math.min(92, Math.max(38, 86 - distanceM * 0.08));
      const geometryScore = entrance.laneWidthM >= 5.5 ? 88 : 68;

      const matchScore = Number(
        (0.25 * gpsScore + 0.25 * headingScore + 0.3 * visualScore + 0.2 * geometryScore).toFixed(1),
      );

      return {
        entrance,
        distanceM,
        bearingDeg,
        headingDeltaDeg,
        gpsScore: Math.round(gpsScore),
        headingScore: Math.round(headingScore),
        visualScore: Math.round(visualScore),
        geometryScore: Math.round(geometryScore),
        matchScore,
      };
    })
    .filter((m) => m.distanceM <= 2600)
    .sort((a, b) => b.matchScore - a.matchScore);
}

export async function fetchOsrmOrFallbackRoute(
  origin: GeoPoint,
  dest: GeoPoint,
  vehicle: VehicleCategory,
): Promise<{
  waypoints: GeoPoint[];
  distanceMeters: number;
  etaMinutes: number;
  nextInstruction: string;
  isLiveOsrm: boolean;
}> {
  const profile = vehicle === 'BICYCLE' ? 'bike' : 'driving';
  const speedMps = vehicle === 'CAR' ? 5.8 : vehicle === 'MOTORCYCLE_SCOOTER' ? 6.8 : 4.1;
  try {
    const url = `https://router.project-osrm.org/route/v1/${profile}/${origin.lng},${origin.lat};${dest.lng},${dest.lat}?overview=full&geometries=geojson&steps=true`;
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), 3500);
    const res = await fetch(url, { signal: ctrl.signal });
    clearTimeout(timer);
    if (!res.ok) throw new Error('OSRM non-200');
    const data = await res.json();
    const route = data?.routes?.[0];
    const coords: [number, number][] | undefined = route?.geometry?.coordinates;
    if (coords && coords.length >= 2) {
      const dist = Math.round(route.distance ?? haversineMeters(origin, dest));
      const eta = Math.max(1, Math.round((route.duration ?? dist / speedMps) / 60));
      const step0 = route.legs?.[0]?.steps?.[0];
      const maneuver = step0?.maneuver?.modifier ? `Turn ${step0.maneuver.modifier} onto ${step0.name || 'Side Lane'}` : 'Follow highlighted route to side-lane entrance';
      return {
        waypoints: coords.map(([lng, lat]) => ({ lat, lng })),
        distanceMeters: dist,
        etaMinutes: eta,
        nextInstruction: maneuver,
        isLiveOsrm: true,
      };
    }
  } catch {
    // Fallback cleanly to geometric L-corridor route if OSRM is blocked or offline
  }

  const mid: GeoPoint = {
    lat: origin.lat + (dest.lat - origin.lat) * 0.58,
    lng: dest.lng,
  };
  const d = Math.round(haversineMeters(origin, mid) + haversineMeters(mid, dest));
  return {
    waypoints: [origin, mid, dest],
    distanceMeters: d,
    etaMinutes: Math.max(1, Math.round(d / (speedMps * 60))),
    nextInstruction: 'Proceed toward corridor cutout (Approx. street grid)',
    isLiveOsrm: false,
  };
}
