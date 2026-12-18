import React, { useState } from 'react';
import {
  Bike,
  Camera,
  Car,
  CheckCircle2,
  Compass,
  FileText,
  History,
  Home,
  Map as MapIcon,
  MapPin,
  Navigation,
  ScanLine,
  ShieldCheck,
  Sparkles,
  Store,
  User,
  Users,
  AlertTriangle,
  ArrowLeft,
} from 'lucide-react';
import { InteractiveMap } from './InteractiveMap';
import {
  AppLanguage,
  CameraCandidateMatch,
  CommunityReport,
  EvaluatedZone,
  GeoPoint,
  ParkingSession,
  PhoneScreenRoute,
  VehicleCategory,
} from '../types';
import { CORRIDOR_PRESETS, UI_STRINGS } from '../data/nagpurFixtures';
import { angularDiffDeg, haversineMeters, initialBearingDeg } from '../engine/parkingEngine';

interface PhoneSimulatorProps {
  route: PhoneScreenRoute;
  onChangeRoute: (r: PhoneScreenRoute) => void;
  language: AppLanguage;
  onChangeLanguage: (l: AppLanguage) => void;
  vehicle: VehicleCategory;
  onChangeVehicle: (v: VehicleCategory) => void;
  radiusMeters: number;
  onChangeRadius: (r: number) => void;
  userLocation: GeoPoint;
  activeCorridorLabel: string;
  onMoveUser: (pt: GeoPoint, label?: string) => void;
  evaluatedZones: EvaluatedZone[];
  bestVerified: EvaluatedZone | null;
  selectedZoneEval: EvaluatedZone | null;
  onSelectZone: (id: string) => void;
  routeWaypoints: GeoPoint[];
  navInfo: {
    active: boolean;
    distanceMeters: number;
    etaMinutes: number;
    nextInstruction: string;
    isLiveOsrm: boolean;
    progressPct: number;
  };
  onStartNav: (zoneId?: string) => void;
  onAdvanceNav: () => void;
  onExitNav: () => void;
  headingDeg: number;
  onChangeHeading: (h: number) => void;
  cameraMatches: CameraCandidateMatch[];
  reports: CommunityReport[];
  onSubmitReport: (
    zoneId: string,
    contributor: 'DRIVER' | 'SHOPKEEPER',
    type: CommunityReport['reportType'],
    spaces: number,
    note: string,
  ) => { ok: boolean; msg: string };
  onConfirmReport: (repId: string) => void;
  activeSession: ParkingSession | null;
  sessions: ParkingSession[];
  onParkHere: (zoneId: string) => void;
  onLeaveParking: () => void;
  offlineMode: boolean;
  onToggleOffline: () => void;
}

export const PhoneSimulator: React.FC<PhoneSimulatorProps> = ({
  route,
  onChangeRoute,
  language,
  onChangeLanguage,
  vehicle,
  onChangeVehicle,
  radiusMeters,
  onChangeRadius,
  userLocation,
  activeCorridorLabel,
  onMoveUser,
  evaluatedZones,
  bestVerified,
  selectedZoneEval,
  onSelectZone,
  routeWaypoints,
  navInfo,
  onStartNav,
  onAdvanceNav,
  onExitNav,
  headingDeg,
  onChangeHeading,
  cameraMatches,
  reports,
  onSubmitReport,
  onConfirmReport,
  activeSession,
  sessions,
  onParkHere,
  onLeaveParking,
  offlineMode,
  onToggleOffline,
}) => {
  const s = UI_STRINGS[language];
  const [mapFilter, setMapFilter] = useState<'ALL' | 'LEGAL' | 'OPEN' | 'RESTRICTED'>('ALL');
  const [aiTab, setAiTab] = useState<'scene' | 'sign'>('scene');
  const [aiSampleIdx, setAiSampleIdx] = useState(0);
  const [shopZoneId, setShopZoneId] = useState(evaluatedZones[0]?.zone.id ?? 'pkt_modi_1');
  const [shopSpaces, setShopSpaces] = useState(4);
  const [shopStatusMsg, setShopStatusMsg] = useState<string | null>(null);
  const [reportFeedback, setReportFeedback] = useState<string | null>(null);

  const displayedEval = selectedZoneEval ?? bestVerified ?? evaluatedZones[0] ?? null;

  const filteredMapZones = evaluatedZones.filter((e) => {
    if (mapFilter === 'LEGAL') return e.legalStatus === 'LEGAL_VERIFIED';
    if (mapFilter === 'OPEN') return e.availabilityState === 'AVAILABLE_REPORTED';
    if (mapFilter === 'RESTRICTED') return e.markerTone === 'RED' || e.markerTone === 'YELLOW';
    return true;
  });

  const targetBearing = displayedEval
    ? initialBearingDeg(userLocation, { lat: displayedEval.zone.lat, lng: displayedEval.zone.lng })
    : 0;
  const arrowTurnDeg = ((targetBearing - headingDeg + 540) % 360) - 180;
  const targetStraightM = displayedEval
    ? Math.round(haversineMeters(userLocation, { lat: displayedEval.zone.lat, lng: displayedEval.zone.lng }))
    : 0;

  const aiSamples =
    aiTab === 'scene'
      ? [
          {
            title: 'Sitabuldi Modi Lane Curb Frame',
            vehicle_count: 6,
            possible_empty_areas: 3,
            side_lane_candidate: true,
            visible_restriction_sign: false,
            confidence: 0.84,
            analysis_status: 'CANDIDATE',
            note: 'Visual gap found along kerb; verified against municipal zone pkt_modi_1 before showing GREEN.',
          },
          {
            title: 'Market Cutout Unmapped Alley',
            vehicle_count: 2,
            possible_empty_areas: 2,
            side_lane_candidate: true,
            visible_restriction_sign: false,
            confidence: 0.72,
            analysis_status: 'UNVERIFIED_CANDIDATE',
            note: 'Open road space detected visually, but municipal legal DB marks this UNVERIFIED (shown YELLOW).',
          },
        ]
      : [
          {
            title: '2W Parking Sign — Abhyankar Galli',
            vehicle_count: 4,
            possible_empty_areas: 5,
            side_lane_candidate: false,
            visible_restriction_sign: true,
            confidence: 0.91,
            analysis_status: 'TWO_WHEELER_SIGN_DETECTED',
            note: 'OCR read: "2-WHEELER ONLY 08:00-22:00". Never overrides official DB without officer sign-off.',
          },
        ];
  const aiPayload = aiSamples[aiSampleIdx % aiSamples.length];

  const toneBadgeColor = (tone: EvaluatedZone['markerTone']) => {
    if (tone === 'GREEN') return 'border-[#B6FF35]/50 bg-[#B6FF35]/15 text-[#B6FF35]';
    if (tone === 'RED') return 'border-[#FF4D4D]/50 bg-[#FF4D4D]/15 text-[#FF4D4D]';
    return 'border-[#FFD43B]/50 bg-[#FFD43B]/15 text-[#FFD43B]';
  };

  return (
    <div className="relative mx-auto flex h-[740px] w-[364px] flex-col overflow-hidden rounded-[40px] border-[6px] border-[#1F3A56] bg-[#0B1420] shadow-[0_24px_70px_rgba(0,0,0,0.75)]">
      {/* Status bar */}
      <div className="flex shrink-0 items-center justify-between bg-[#071321] px-6 pb-1.5 pt-2.5 text-[10px] font-semibold text-[#A5B1BE]">
        <span>09:48</span>
        <div className="h-3.5 w-20 rounded-full bg-black/80" />
        <span className={offlineMode ? 'text-[#FFD43B]' : 'text-[#B6FF35]'}>
          {offlineMode ? 'OFFLINE' : 'GPS ±4m'}
        </span>
      </div>

      {/* Screen Content */}
      <div className="relative flex-1 overflow-y-auto overflow-x-hidden">
        {route === 'home' && (
          <div className="relative h-full w-full">
            <InteractiveMap
              userLocation={userLocation}
              evaluatedZones={evaluatedZones}
              selectedZoneId={displayedEval?.zone.id ?? null}
              routeWaypoints={routeWaypoints}
              onSelectZone={onSelectZone}
              onMapClickLocation={(pt) => onMoveUser(pt, 'Custom Map Pin (Nagpur)')}
              compact
            />

            {/* Floating Top Header & Vehicle/Radius Pills */}
            <div className="pointer-events-none absolute inset-x-2 top-2 z-20 flex flex-col gap-1.5">
              <div className="pointer-events-auto flex items-center gap-2 rounded-xl border border-[#1F3A56] bg-[#0B1420]/95 px-2.5 py-2 shadow-lg">
                <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-[#B6FF35] text-xs font-black text-[#0B1420]">
                  P
                </div>
                <div className="min-w-0 flex-1">
                  <div className="truncate text-xs font-bold text-white">{activeCorridorLabel}</div>
                  <div className="truncate text-[10px] text-[#A5B1BE]">
                    {offlineMode
                      ? 'Offline Room Cache Active'
                      : `Live GPS ±4m • ${evaluatedZones.length} mapped zones`}
                  </div>
                </div>
                <div className="flex gap-0.5">
                  {(['EN', 'HI', 'MR'] as AppLanguage[]).map((l) => (
                    <button
                      key={l}
                      type="button"
                      onClick={() => onChangeLanguage(l)}
                      className={`rounded px-1.5 py-0.5 text-[9px] font-bold ${
                        language === l ? 'bg-[#B6FF35] text-[#0B1420]' : 'bg-[#112438] text-[#A5B1BE]'
                      }`}
                    >
                      {l}
                    </button>
                  ))}
                </div>
              </div>

              <div className="pointer-events-auto flex items-center gap-1 overflow-x-auto pb-0.5">
                {([
                  { id: 'CAR', label: s.car, Icon: Car },
                  { id: 'MOTORCYCLE_SCOOTER', label: s.bike, Icon: Bike },
                  { id: 'BICYCLE', label: s.cycle, Icon: Bike },
                ] as const).map(({ id, label, Icon }) => (
                  <button
                    key={id}
                    type="button"
                    onClick={() => onChangeVehicle(id)}
                    className={`flex shrink-0 items-center gap-1 rounded-full px-2.5 py-1 text-[10px] font-bold transition ${
                      vehicle === id
                        ? 'bg-[#B6FF35] text-[#0B1420]'
                        : 'border border-[#1F3A56] bg-[#0B1420]/90 text-white'
                    }`}
                  >
                    <Icon className="h-3 w-3" />
                    {label}
                  </button>
                ))}
                {[500, 1000, 2000, 5000].map((r) => (
                  <button
                    key={r}
                    type="button"
                    onClick={() => onChangeRadius(r)}
                    className={`shrink-0 rounded-full px-2 py-1 text-[10px] font-bold ${
                      radiusMeters === r
                        ? 'bg-[#42A5F5] text-[#0B1420]'
                        : 'border border-[#1F3A56] bg-[#0B1420]/90 text-[#A5B1BE]'
                    }`}
                  >
                    {r >= 1000 ? `${r / 1000}km` : `${r}m`}
                  </button>
                ))}
              </div>
            </div>

            {/* Bottom Recommendation Sheet */}
            <div className="absolute inset-x-2 bottom-2 z-20 rounded-2xl border border-[#1F3A56] bg-[#0B1420]/95 p-3 shadow-2xl">
              {bestVerified ? (
                <>
                  <div className="mb-1 flex items-center justify-between gap-2">
                    <span className="rounded-md border border-[#B6FF35]/50 bg-[#B6FF35]/15 px-2 py-0.5 text-[9px] font-extrabold text-[#B6FF35]">
                      {s.bestVerified} ({vehicle === 'CAR' ? 'CAR' : vehicle === 'BICYCLE' ? 'CYCLE' : 'BIKE'})
                    </span>
                    <span className="text-[10px] text-[#A5B1BE]">
                      Score {displayedEval?.compositeScore}/100
                    </span>
                  </div>
                  <div className="truncate text-sm font-extrabold text-white">{displayedEval?.zone.name}</div>
                  <div className="mt-0.5 flex items-center gap-1.5 text-[11px] font-semibold text-[#42A5F5]">
                    <span>{displayedEval?.routeMeters}m route</span>
                    <span>•</span>
                    <span>{displayedEval?.etaMinutes} min</span>
                    <span>•</span>
                    <span className="truncate text-[#A5B1BE]">{displayedEval?.availabilityState}</span>
                  </div>
                  <p className="mt-1 line-clamp-2 text-[10px] leading-snug text-[#A5B1BE]">
                    {displayedEval?.explanation}
                  </p>
                </>
              ) : (
                <div className="py-1 text-xs font-bold text-[#FFD43B]">
                  {s.noVerified} ({radiusMeters}m) — expand radius above.
                </div>
              )}

              <div className="mt-2.5 flex items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => onChangeRoute('zone_details')}
                  className="rounded-xl border border-[#1F3A56] bg-[#112438] px-2.5 py-2 text-[11px] font-bold text-white hover:border-[#42A5F5]"
                >
                  {s.details}
                </button>
                <button
                  type="button"
                  onClick={() => onChangeRoute('ai_vision')}
                  className="flex items-center gap-1 rounded-xl border border-[#1F3A56] bg-[#112438] px-2.5 py-2 text-[11px] font-bold text-[#B6FF35] hover:border-[#B6FF35]"
                >
                  <Camera className="h-3.5 w-3.5" />
                  {s.aiCam}
                </button>
                <button
                  type="button"
                  disabled={!displayedEval || displayedEval.legalStatus !== 'LEGAL_VERIFIED'}
                  onClick={() => onStartNav(displayedEval?.zone.id)}
                  className="flex flex-1 items-center justify-center gap-1 rounded-xl bg-[#B6FF35] px-3 py-2 text-xs font-extrabold text-[#0B1420] disabled:opacity-40"
                >
                  <Navigation className="h-3.5 w-3.5" />
                  {s.navigate}
                </button>
              </div>
            </div>
          </div>
        )}

        {route === 'map' && (
          <div className="flex h-full flex-col gap-2.5 p-3">
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-extrabold text-white">Side-Lane Discovery Map</h3>
              <span className="rounded bg-[#112438] px-2 py-0.5 text-[10px] font-bold text-[#FFD43B]">
                DEMO + LIVE
              </span>
            </div>

            <div className="flex gap-1 overflow-x-auto pb-1">
              {Object.entries(CORRIDOR_PRESETS).map(([k, p]) => (
                <button
                  key={k}
                  type="button"
                  onClick={() => onMoveUser(p.point, p.label)}
                  className="shrink-0 rounded-full border border-[#1F3A56] bg-[#112438] px-2.5 py-1 text-[10px] font-semibold text-white hover:border-[#B6FF35]"
                >
                  {k}
                </button>
              ))}
            </div>

            <div className="flex gap-1">
              {(['ALL', 'LEGAL', 'OPEN', 'RESTRICTED'] as const).map((f) => (
                <button
                  key={f}
                  type="button"
                  onClick={() => setMapFilter(f)}
                  className={`flex-1 rounded-lg py-1 text-[10px] font-bold ${
                    mapFilter === f ? 'bg-[#42A5F5] text-[#0B1420]' : 'bg-[#112438] text-[#A5B1BE]'
                  }`}
                >
                  {f}
                </button>
              ))}
            </div>

            <div className="h-44 shrink-0 overflow-hidden rounded-2xl border border-[#1F3A56]">
              <InteractiveMap
                userLocation={userLocation}
                evaluatedZones={filteredMapZones}
                selectedZoneId={displayedEval?.zone.id ?? null}
                routeWaypoints={routeWaypoints}
                onSelectZone={onSelectZone}
                onMapClickLocation={(pt) => onMoveUser(pt, 'Manual Pin')}
                compact
              />
            </div>

            <div className="space-y-1.5 overflow-y-auto pr-0.5">
              {filteredMapZones.map((item) => (
                <button
                  key={item.zone.id}
                  type="button"
                  onClick={() => {
                    onSelectZone(item.zone.id);
                    onChangeRoute('zone_details');
                  }}
                  className="w-full rounded-xl border border-[#1F3A56] bg-[#112438] p-2.5 text-left hover:border-[#42A5F5]"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="truncate text-xs font-bold text-white">{item.zone.name}</span>
                    <span className={`shrink-0 rounded border px-1.5 py-0.5 text-[9px] font-bold ${toneBadgeColor(item.markerTone)}`}>
                      {item.legalStatus}
                    </span>
                  </div>
                  <div className="mt-1 flex items-center justify-between text-[10px] text-[#A5B1BE]">
                    <span>
                      {item.routeMeters}m • {item.zone.corridor}
                    </span>
                    <span>
                      {item.zone.reportedAvailable} open ({item.zone.ageMinutes ?? 'hist'}m)
                    </span>
                  </div>
                </button>
              ))}
            </div>
          </div>
        )}

        {route === 'navigation' && (
          <div className="relative flex h-full flex-col">
            <div className="relative flex-1">
              <InteractiveMap
                userLocation={userLocation}
                evaluatedZones={evaluatedZones}
                selectedZoneId={displayedEval?.zone.id ?? null}
                routeWaypoints={routeWaypoints}
                onSelectZone={onSelectZone}
                compact
              />
              <div className="absolute inset-x-2 top-2 z-20 flex items-center justify-between gap-2 rounded-2xl border border-[#B6FF35] bg-[#0B1420]/95 p-3">
                <div className="min-w-0">
                  <div className="truncate text-xs font-extrabold text-white">
                    {navInfo.nextInstruction}
                  </div>
                  <div className="text-[11px] font-bold text-[#B6FF35]">
                    {navInfo.distanceMeters}m left • {navInfo.etaMinutes} min{' '}
                    {navInfo.isLiveOsrm ? '(OSRM Live)' : '(Approx Grid)'}
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => onChangeRoute('ar_scanner')}
                  className="shrink-0 rounded-xl border border-[#42A5F5] bg-[#112438] px-2.5 py-1.5 text-[11px] font-bold text-[#42A5F5]"
                >
                  AR View
                </button>
              </div>
            </div>

            <div className="space-y-2 border-t border-[#1F3A56] bg-[#0B1420] p-3">
              <div className="flex items-center justify-between text-[11px]">
                <span className="font-bold text-white truncate">{displayedEval?.zone.name}</span>
                <span className="text-[#42A5F5] font-semibold">Progress {navInfo.progressPct}%</span>
              </div>
              <div className="grid grid-cols-2 gap-2">
                <button
                  type="button"
                  onClick={onAdvanceNav}
                  className="rounded-xl border border-[#42A5F5] bg-[#112438] py-2 text-[11px] font-bold text-[#42A5F5]"
                >
                  Step Along Route (+25%)
                </button>
                <button
                  type="button"
                  onClick={onExitNav}
                  className="rounded-xl border border-[#FF4D4D]/50 bg-[#112438] py-2 text-[11px] font-bold text-[#FF4D4D]"
                >
                  Exit Nav
                </button>
              </div>
              {activeSession ? (
                <button
                  type="button"
                  onClick={onLeaveParking}
                  className="w-full rounded-xl bg-[#FFD43B] py-2.5 text-xs font-extrabold text-[#0B1420]"
                >
                  {s.iLeft}
                </button>
              ) : (
                <button
                  type="button"
                  onClick={() => displayedEval && onParkHere(displayedEval.zone.id)}
                  className="w-full rounded-xl bg-[#B6FF35] py-2.5 text-xs font-extrabold text-[#0B1420]"
                >
                  {s.iParkedHere}
                </button>
              )}
            </div>
          </div>
        )}

        {route === 'ar_scanner' && (
          <div className="flex h-full flex-col justify-between bg-gradient-to-b from-[#08131E] via-[#0E1E30] to-[#0B1420] p-3">
            <div className="rounded-2xl border border-[#1F3A56] bg-[#112438]/95 p-3">
              <div className="flex items-center justify-between text-xs font-bold">
                <span className="flex items-center gap-1 text-[#B6FF35]">
                  <Compass className="h-4 w-4" /> AR & Compass Scanner
                </span>
                <span className="text-[#42A5F5]">{Math.round(headingDeg)}° Heading</span>
              </div>
              <p className="mt-1 text-[10px] text-[#A5B1BE]">
                Sensor heading alignment to nearest side-lane entrance (never fabricates legal rules).
              </p>
              <input
                type="range"
                min={0}
                max={359}
                value={headingDeg}
                onChange={(e) => onChangeHeading(Number(e.target.value))}
                className="mt-2 w-full accent-[#B6FF35]"
              />
            </div>

            {/* Dynamic 3D-style AR Arrow */}
            <div className="flex flex-col items-center justify-center py-4">
              <div
                className="flex h-28 w-28 items-center justify-center rounded-full border-2 border-[#B6FF35]/50 bg-[#112438]/70 shadow-[0_0_40px_rgba(182,255,53,0.18)] transition-transform duration-150"
                style={{ transform: `rotate(${arrowTurnDeg}deg)` }}
              >
                <Navigation className="h-14 w-14 text-[#B6FF35]" />
              </div>
              <div className="mt-3 text-center">
                <div className="text-sm font-extrabold text-white">
                  {displayedEval?.zone.name ?? 'Modi Lane Entrance'}
                </div>
                <div className="text-xs font-semibold text-[#42A5F5]">
                  {targetStraightM}m ahead • Turn delta {Math.round(arrowTurnDeg)}°
                </div>
              </div>
            </div>

            <div className="space-y-1.5 rounded-2xl border border-[#1F3A56] bg-[#0B1420]/95 p-2.5">
              <div className="flex items-center justify-between text-[10px] font-bold text-[#A5B1BE]">
                <span>CAMERA-TO-CURB MATCHES</span>
                <button
                  type="button"
                  onClick={() => onChangeRoute('navigation')}
                  className="text-[#42A5F5]"
                >
                  Map Fallback
                </button>
              </div>
              {cameraMatches.slice(0, 3).map((m) => (
                <div
                  key={m.entrance.id}
                  className="flex items-center justify-between rounded-lg bg-[#112438] px-2.5 py-1.5 text-[10px]"
                >
                  <div className="min-w-0">
                    <div className="truncate font-bold text-white">{m.entrance.name}</div>
                    <div className="text-[#A5B1BE]">
                      {m.distanceM}m • Bearing {m.bearingDeg}° (Δ{m.headingDeltaDeg}°)
                    </div>
                  </div>
                  <span className="ml-2 shrink-0 rounded bg-[#B6FF35]/15 px-1.5 py-0.5 font-extrabold text-[#B6FF35]">
                    {m.matchScore}%
                  </span>
                </div>
              ))}
            </div>
          </div>
        )}

        {route === 'zone_details' && displayedEval && (
          <div className="space-y-2.5 p-3">
            <button
              type="button"
              onClick={() => onChangeRoute('home')}
              className="flex items-center gap-1 text-xs font-bold text-[#42A5F5]"
            >
              <ArrowLeft className="h-3.5 w-3.5" /> Back to Map
            </button>

            <div className={`rounded-2xl border p-3 ${toneBadgeColor(displayedEval.markerTone)}`}>
              <div className="flex items-center justify-between text-[10px] font-extrabold">
                <span>{displayedEval.legalStatus}</span>
                <span>{displayedEval.zone.corridor} • DEMO DATA</span>
              </div>
              <div className="mt-1 text-sm font-extrabold text-white">{displayedEval.zone.name}</div>
              <div className="mt-0.5 text-[11px] text-[#A5B1BE]">
                {displayedEval.routeMeters}m route • {displayedEval.zone.feeLabel}
              </div>
            </div>

            <div className="rounded-xl border border-[#1F3A56] bg-[#112438] p-3 text-xs">
              <div className="font-bold text-white">Deterministic Legal Rule Engine</div>
              <p className="mt-1 text-[11px] text-[#A5B1BE]">{displayedEval.legalReason}</p>
            </div>

            <div className="rounded-xl border border-[#1F3A56] bg-[#112438] p-3 text-xs">
              <div className="font-bold text-white">Availability & Freshness Ledger</div>
              <div className="mt-1 text-[11px] font-bold text-[#FFD43B]">
                {displayedEval.availabilityState} —{' '}
                {displayedEval.zone.ageMinutes !== null
                  ? `${displayedEval.zone.reportedAvailable} open (${displayedEval.zone.ageMinutes}m ago)`
                  : 'No recent crowd report'}
              </div>
              <div className="mt-0.5 text-[10px] text-[#A5B1BE]">
                Source: {displayedEval.zone.evidenceSource}
              </div>
            </div>

            <div className="rounded-xl border border-[#1F3A56] bg-[#112438] p-3 text-xs">
              <div className="font-bold text-white">Arrival Prediction (PREDICTED)</div>
              <div className="mt-1 text-[11px] font-bold text-[#42A5F5]">
                ~{displayedEval.predictedOpen} est. open ({displayedEval.predictedOccPct}% occupied)
              </div>
              <div className="mt-0.5 text-[10px] text-[#A5B1BE]">
                Confidence {displayedEval.predictionConfidence}% (statistical historical baseline, not live confirmation)
              </div>
            </div>

            <button
              type="button"
              disabled={displayedEval.legalStatus !== 'LEGAL_VERIFIED'}
              onClick={() => onStartNav(displayedEval.zone.id)}
              className="w-full rounded-xl bg-[#B6FF35] py-2.5 text-xs font-extrabold text-[#0B1420] disabled:opacity-40"
            >
              {displayedEval.legalStatus === 'LEGAL_VERIFIED'
                ? `${s.navigate} (${displayedEval.routeMeters}m)`
                : 'Blocked / Unverified — Navigation Guarded'}
            </button>
          </div>
        )}

        {route === 'ai_vision' && (
          <div className="space-y-2.5 p-3">
            <div className="flex items-center justify-between">
              <button
                type="button"
                onClick={() => onChangeRoute('home')}
                className="flex items-center gap-1 text-xs font-bold text-[#42A5F5]"
              >
                <ArrowLeft className="h-3.5 w-3.5" /> Back
              </button>
              <span className="rounded border border-[#B6FF35]/40 bg-[#B6FF35]/10 px-2 py-0.5 text-[10px] font-bold text-[#B6FF35]">
                Gemini Vision Sandbox
              </span>
            </div>

            <div className="grid grid-cols-2 gap-1.5">
              <button
                type="button"
                onClick={() => setAiTab('scene')}
                className={`rounded-xl py-2 text-[11px] font-bold ${
                  aiTab === 'scene' ? 'bg-[#B6FF35] text-[#0B1420]' : 'bg-[#112438] text-[#A5B1BE]'
                }`}
              >
                Scene Gap Scan
              </button>
              <button
                type="button"
                onClick={() => setAiTab('sign')}
                className={`rounded-xl py-2 text-[11px] font-bold ${
                  aiTab === 'sign' ? 'bg-[#B6FF35] text-[#0B1420]' : 'bg-[#112438] text-[#A5B1BE]'
                }`}
              >
                Sign Reader OCR
              </button>
            </div>

            <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-3">
              <div className="flex items-center justify-between">
                <span className="text-xs font-extrabold text-white">{aiPayload.title}</span>
                <Sparkles className="h-4 w-4 text-[#B6FF35]" />
              </div>
              <pre className="mt-2 overflow-x-auto rounded-xl bg-[#071321] p-2.5 text-[10px] text-[#B6FF35]">
                {JSON.stringify(
                  {
                    vehicle_count: aiPayload.vehicle_count,
                    possible_empty_areas: aiPayload.possible_empty_areas,
                    side_lane_candidate: aiPayload.side_lane_candidate,
                    visible_restriction_sign: aiPayload.visible_restriction_sign,
                    confidence: aiPayload.confidence,
                    analysis_status: aiPayload.analysis_status,
                  },
                  null,
                  2,
                )}
              </pre>
              <p className="mt-2 text-[10px] text-[#FFD43B]">{aiPayload.note}</p>
            </div>

            <button
              type="button"
              onClick={() => setAiSampleIdx((x) => x + 1)}
              className="w-full rounded-xl bg-[#42A5F5] py-2.5 text-xs font-extrabold text-[#0B1420]"
            >
              Simulate Next Street Photo Capture
            </button>
          </div>
        )}

        {route === 'activity' && (
          <div className="space-y-2 p-3">
            <h3 className="text-sm font-extrabold text-white">Activity & Scanners</h3>
            {[
              { r: 'ai_vision' as PhoneScreenRoute, title: 'AI Parking & Sign Analysis', sub: 'On-demand Gemini Vision gap & sign OCR', Icon: Sparkles, col: 'text-[#B6FF35]' },
              { r: 'ar_scanner' as PhoneScreenRoute, title: 'AR & Compass Street Scanner', sub: 'Live heading alignment & camera-to-curb matching', Icon: ScanLine, col: 'text-[#42A5F5]' },
              { r: 'community' as PhoneScreenRoute, title: 'Community Updates', sub: `${reports.length} live driver & shopkeeper updates`, Icon: Users, col: 'text-[#FFD43B]' },
              { r: 'shopkeeper' as PhoneScreenRoute, title: 'Shopkeeper Mode', sub: 'Log shopfront lane open spaces in 1 tap', Icon: Store, col: 'text-[#B6FF35]' },
              { r: 'history' as PhoneScreenRoute, title: 'Parking History', sub: `${sessions.length} logged sessions`, Icon: History, col: 'text-[#42A5F5]' },
            ].map(({ r, title, sub, Icon, col }) => (
              <button
                key={r}
                type="button"
                onClick={() => onChangeRoute(r)}
                className="flex w-full items-center gap-3 rounded-2xl border border-[#1F3A56] bg-[#112438] p-3 text-left hover:border-[#42A5F5]"
              >
                <Icon className={`h-5 w-5 shrink-0 ${col}`} />
                <div className="min-w-0">
                  <div className="text-xs font-bold text-white">{title}</div>
                  <div className="truncate text-[10px] text-[#A5B1BE]">{sub}</div>
                </div>
              </button>
            ))}
          </div>
        )}

        {route === 'community' && (
          <div className="space-y-2 p-3">
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-extrabold text-white">Community Updates</h3>
              <button
                type="button"
                onClick={() => {
                  const target = displayedEval?.zone.id ?? 'pkt_modi_1';
                  const res = onSubmitReport(target, 'DRIVER', 'FREE_SPACES', 4, 'Judge simulated driver spot check');
                  setReportFeedback(res.msg);
                }}
                className="rounded-lg bg-[#B6FF35] px-2.5 py-1 text-[10px] font-extrabold text-[#0B1420]"
              >
                + Driver Report
              </button>
            </div>
            {reportFeedback && (
              <div className="rounded-lg border border-[#42A5F5]/40 bg-[#42A5F5]/10 px-2.5 py-1 text-[10px] text-[#42A5F5]">
                {reportFeedback}
              </div>
            )}
            {reports.map((rep) => (
              <div key={rep.id} className="rounded-xl border border-[#1F3A56] bg-[#112438] p-2.5 text-xs">
                <div className="flex items-center justify-between">
                  <span className="truncate font-bold text-white">{rep.zoneName}</span>
                  <span className="text-[10px] text-[#A5B1BE]">{rep.minutesAgo}m ago</span>
                </div>
                <div className="mt-0.5 text-[10px] text-[#B6FF35]">
                  {rep.contributorType} • {rep.reportedOpenSpaces} open • {rep.reportType}
                </div>
                <div className="mt-1 flex items-center justify-between text-[10px] text-[#A5B1BE]">
                  <span className="truncate">"{rep.note}"</span>
                  <button
                    type="button"
                    onClick={() => onConfirmReport(rep.id)}
                    className="ml-2 shrink-0 rounded border border-[#B6FF35]/40 px-2 py-0.5 font-bold text-[#B6FF35]"
                  >
                    Confirm ({rep.confirmations})
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}

        {route === 'shopkeeper' && (
          <div className="space-y-2.5 p-3">
            <h3 className="flex items-center gap-1.5 text-sm font-extrabold text-white">
              <Store className="h-4 w-4 text-[#B6FF35]" /> Shopkeeper Mode
            </h3>
            <p className="text-[10px] text-[#A5B1BE]">
              Syncs live to Community Reports & the Municipal Dashboard. Never modifies official legal rules.
            </p>
            <label className="block text-[10px] font-bold text-[#A5B1BE]">Select Curb Pocket</label>
            <select
              value={shopZoneId}
              onChange={(e) => setShopZoneId(e.target.value)}
              className="w-full rounded-xl border border-[#1F3A56] bg-[#112438] px-2.5 py-2 text-xs text-white"
            >
              {evaluatedZones.map((e) => (
                <option key={e.zone.id} value={e.zone.id}>
                  {e.zone.name}
                </option>
              ))}
            </select>

            <div className="flex items-center justify-between rounded-xl border border-[#1F3A56] bg-[#112438] p-3">
              <span className="text-xs font-bold text-white">Open Bays Count</span>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setShopSpaces((x) => Math.max(0, x - 1))}
                  className="h-7 w-7 rounded-lg bg-[#0B1420] text-sm font-bold text-white"
                >
                  -
                </button>
                <span className="w-5 text-center text-sm font-extrabold text-[#B6FF35]">{shopSpaces}</span>
                <button
                  type="button"
                  onClick={() => setShopSpaces((x) => x + 1)}
                  className="h-7 w-7 rounded-lg bg-[#0B1420] text-sm font-bold text-white"
                >
                  +
                </button>
              </div>
            </div>

            <button
              type="button"
              onClick={() => {
                const res = onSubmitReport(
                  shopZoneId,
                  'SHOPKEEPER',
                  shopSpaces > 0 ? 'FREE_SPACES' : 'FULL',
                  shopSpaces,
                  `Shopfront visual check (${shopSpaces} bays open)`,
                );
                setShopStatusMsg(res.msg);
              }}
              className="w-full rounded-xl bg-[#B6FF35] py-2.5 text-xs font-extrabold text-[#0B1420]"
            >
              Submit Shopkeeper Update
            </button>

            {shopStatusMsg && (
              <div className="rounded-xl border border-[#B6FF35]/40 bg-[#B6FF35]/10 p-2 text-[11px] font-semibold text-[#B6FF35]">
                {shopStatusMsg}
              </div>
            )}
          </div>
        )}

        {route === 'history' && (
          <div className="space-y-2 p-3">
            <h3 className="text-sm font-extrabold text-white">Parking Sessions</h3>
            {sessions.length === 0 ? (
              <div className="rounded-xl border border-[#1F3A56] bg-[#112438] p-3 text-xs text-[#A5B1BE]">
                Tap <b>Navigate</b> and press <b>I Parked Here</b> to record a live session.
              </div>
            ) : (
              sessions.map((ses) => (
                <div key={ses.id} className="rounded-xl border border-[#1F3A56] bg-[#112438] p-2.5 text-xs">
                  <div className="flex items-center justify-between">
                    <span className="truncate font-bold text-white">{ses.zoneName}</span>
                    <span className={ses.active ? 'font-bold text-[#B6FF35]' : 'text-[#A5B1BE]'}>
                      {ses.active ? 'ACTIVE' : 'CLOSED'}
                    </span>
                  </div>
                  <div className="mt-1 text-[10px] text-[#A5B1BE]">
                    {ses.vehicle} • Entry {new Date(ses.entryIso).toLocaleTimeString()}
                  </div>
                </div>
              ))
            )}
          </div>
        )}

        {route === 'profile' && (
          <div className="space-y-2.5 p-3">
            <h3 className="text-sm font-extrabold text-white">Profile & Settings</h3>
            <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-3">
              <div className="text-xs font-bold text-white">Judge Evaluator Session</div>
              <div className="text-[10px] text-[#A5B1BE]">In-Browser Interactive Build • PARKAR AI v3.0</div>
            </div>
            <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-3">
              <div className="mb-2 text-xs font-bold text-white">Language / भाषा / भाषा निवडा</div>
              <div className="grid grid-cols-3 gap-1.5">
                {(['EN', 'HI', 'MR'] as AppLanguage[]).map((l) => (
                  <button
                    key={l}
                    type="button"
                    onClick={() => onChangeLanguage(l)}
                    className={`rounded-lg py-1.5 text-xs font-bold ${
                      language === l ? 'bg-[#B6FF35] text-[#0B1420]' : 'bg-[#0B1420] text-[#A5B1BE]'
                    }`}
                  >
                    {l === 'EN' ? 'English' : l === 'HI' ? 'हिंदी' : 'मराठी'}
                  </button>
                ))}
              </div>
            </div>
            <button
              type="button"
              onClick={onToggleOffline}
              className="flex w-full items-center justify-between rounded-2xl border border-[#1F3A56] bg-[#112438] p-3 text-xs font-bold text-white"
            >
              <span>Simulate Offline Mode (Room Cache)</span>
              <span className={offlineMode ? 'text-[#FFD43B]' : 'text-[#A5B1BE]'}>
                {offlineMode ? 'ON' : 'OFF'}
              </span>
            </button>
          </div>
        )}
      </div>

      {/* Bottom 5-Tab Navigation Bar */}
      <div className="flex shrink-0 items-center justify-around border-t border-[#1F3A56] bg-[#071321] px-2 pb-3 pt-2">
        <button
          type="button"
          onClick={() => onChangeRoute('home')}
          className={`flex flex-col items-center gap-0.5 text-[10px] font-semibold ${
            route === 'home' ? 'text-[#B6FF35]' : 'text-[#A5B1BE]'
          }`}
        >
          <Home className="h-4 w-4" />
          <span>{s.navHome}</span>
        </button>
        <button
          type="button"
          onClick={() => onChangeRoute('map')}
          className={`flex flex-col items-center gap-0.5 text-[10px] font-semibold ${
            route === 'map' ? 'text-[#B6FF35]' : 'text-[#A5B1BE]'
          }`}
        >
          <MapIcon className="h-4 w-4" />
          <span>{s.navMap}</span>
        </button>
        <button
          type="button"
          onClick={() => onStartNav(displayedEval?.zone.id)}
          className="-mt-4 flex h-11 w-11 items-center justify-center rounded-full bg-[#B6FF35] text-[#0B1420] shadow-lg shadow-[#B6FF35]/25"
          title={s.navNav}
        >
          <Navigation className="h-5 w-5" />
        </button>
        <button
          type="button"
          onClick={() => onChangeRoute('activity')}
          className={`flex flex-col items-center gap-0.5 text-[10px] font-semibold ${
            ['activity', 'community', 'shopkeeper', 'history', 'ai_vision', 'ar_scanner'].includes(route)
              ? 'text-[#B6FF35]'
              : 'text-[#A5B1BE]'
          }`}
        >
          <History className="h-4 w-4" />
          <span>{s.navAct}</span>
        </button>
        <button
          type="button"
          onClick={() => onChangeRoute('profile')}
          className={`flex flex-col items-center gap-0.5 text-[10px] font-semibold ${
            route === 'profile' ? 'text-[#B6FF35]' : 'text-[#A5B1BE]'
          }`}
        >
          <User className="h-4 w-4" />
          <span>{s.navProfile}</span>
        </button>
      </div>
    </div>
  );
};
