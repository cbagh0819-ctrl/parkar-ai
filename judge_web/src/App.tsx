import React, { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  Bike,
  Car,
  Compass,
  ExternalLink,
  Film,
  Layers,
  MapPin,
  Navigation,
  Play,
  RotateCcw,
  ShieldCheck,
  Smartphone,
  Store,
} from 'lucide-react';
import {
  CORRIDOR_PRESETS,
  INITIAL_AUDIT_LOGS,
  INITIAL_ENTRANCES,
  INITIAL_REPORTS,
  INITIAL_ZONES,
} from './data/nagpurFixtures';
import {
  evaluateAndRankZones,
  fetchOsrmOrFallbackRoute,
  haversineMeters,
  matchCameraToCurbEntrances,
} from './engine/parkingEngine';
import {
  AppLanguage,
  AuditLogEntry,
  CommunityReport,
  GeoPoint,
  ParkingSession,
  ParkingZone,
  PhoneScreenRoute,
  VehicleCategory,
} from './types';
import { PhoneSimulator } from './components/PhoneSimulator';
import { MunicipalConsole } from './components/MunicipalConsole';

type WorkspaceTab = 'simulator' | 'municipal' | 'video_arch';

export default function App() {
  const [workspaceTab, setWorkspaceTab] = useState<WorkspaceTab>('simulator');
  const [phoneRoute, setPhoneRoute] = useState<PhoneScreenRoute>('home');
  const [language, setLanguage] = useState<AppLanguage>('EN');
  const [vehicle, setVehicle] = useState<VehicleCategory>('CAR');
  const [radiusMeters, setRadiusMeters] = useState<number>(2000);
  const [userLocation, setUserLocation] = useState<GeoPoint>(CORRIDOR_PRESETS.Sitabuldi.point);
  const [corridorLabel, setCorridorLabel] = useState<string>(CORRIDOR_PRESETS.Sitabuldi.label);

  const [zones, setZones] = useState<ParkingZone[]>(INITIAL_ZONES);
  const [reports, setReports] = useState<CommunityReport[]>(INITIAL_REPORTS);
  const [sessions, setSessions] = useState<ParkingSession[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditLogEntry[]>(INITIAL_AUDIT_LOGS);
  const [selectedZoneId, setSelectedZoneId] = useState<string | null>(null);

  const [headingDeg, setHeadingDeg] = useState<number>(78);
  const [offlineMode, setOfflineMode] = useState<boolean>(false);

  const [routeWaypoints, setRouteWaypoints] = useState<GeoPoint[]>([]);
  const [navInfo, setNavInfo] = useState({
    active: false,
    distanceMeters: 0,
    etaMinutes: 1,
    nextInstruction: 'Select a verified parking bay',
    isLiveOsrm: false,
    progressPct: 0,
  });

  const [eventFeed, setEventFeed] = useState<string[]>([
    'Initialized PARKAR AI Judge Sandbox on Sitabuldi Variety Sq (DEMO DATA).',
  ]);

  const pushLog = (msg: string) => {
    const t = new Date().toLocaleTimeString();
    setEventFeed((prev) => [`[${t}] ${msg}`, ...prev].slice(0, 12));
  };

  const { bestVerified, evaluated, unverifiedNearby } = useMemo(
    () => evaluateAndRankZones(userLocation, zones, vehicle, radiusMeters),
    [userLocation, zones, vehicle, radiusMeters],
  );

  const selectedZoneEval = useMemo(() => {
    if (selectedZoneId) {
      const hit = evaluated.find((e) => e.zone.id === selectedZoneId);
      if (hit) return hit;
    }
    return bestVerified ?? evaluated[0] ?? null;
  }, [selectedZoneId, evaluated, bestVerified]);

  const cameraMatches = useMemo(
    () => matchCameraToCurbEntrances(userLocation, headingDeg, INITIAL_ENTRANCES),
    [userLocation, headingDeg],
  );

  const activeSession = useMemo(() => sessions.find((s) => s.active) ?? null, [sessions]);

  // Auto-compute route polyline when best/selected target or vehicle changes
  useEffect(() => {
    const target = selectedZoneEval?.zone;
    if (!target) {
      setRouteWaypoints([]);
      return;
    }
    let cancelled = false;
    (async () => {
      if (offlineMode) {
        const mid: GeoPoint = {
          lat: userLocation.lat + (target.lat - userLocation.lat) * 0.55,
          lng: target.lng,
        };
        const d = Math.round(
          haversineMeters(userLocation, mid) + haversineMeters(mid, { lat: target.lat, lng: target.lng }),
        );
        if (!cancelled) {
          setRouteWaypoints([userLocation, mid, { lat: target.lat, lng: target.lng }]);
          setNavInfo((prev) => ({
            ...prev,
            distanceMeters: d,
            etaMinutes: Math.max(1, Math.round(d / 320)),
            nextInstruction: 'Offline cached corridor path (approx grid)',
            isLiveOsrm: false,
          }));
        }
        return;
      }

      const r = await fetchOsrmOrFallbackRoute(
        userLocation,
        { lat: target.lat, lng: target.lng },
        vehicle,
      );
      if (!cancelled) {
        setRouteWaypoints(r.waypoints);
        setNavInfo((prev) => ({
          ...prev,
          distanceMeters: r.distanceMeters,
          etaMinutes: r.etaMinutes,
          nextInstruction: r.nextInstruction,
          isLiveOsrm: r.isLiveOsrm,
        }));
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [selectedZoneEval?.zone.id, userLocation.lat, userLocation.lng, vehicle, offlineMode]);

  const handleMoveUser = (pt: GeoPoint, label = 'Custom Map Pin (Nagpur)') => {
    setUserLocation(pt);
    setCorridorLabel(label);
    setNavInfo((prev) => ({ ...prev, progressPct: 0 }));
    pushLog(`Relocated user GPS to ${label} (${pt.lat.toFixed(4)}, ${pt.lng.toFixed(4)}).`);
  };

  const handleStartNav = (zoneId?: string) => {
    const id = zoneId ?? bestVerified?.zone.id ?? selectedZoneEval?.zone.id;
    const item = evaluated.find((e) => e.zone.id === id);
    if (!item || item.legalStatus !== 'LEGAL_VERIFIED') {
      pushLog('Blocked navigation start: target is unverified or incompatible.');
      return;
    }
    setSelectedZoneId(item.zone.id);
    setNavInfo((prev) => ({ ...prev, active: true, progressPct: 0 }));
    setPhoneRoute('navigation');
    pushLog(`Started active turn-by-turn navigation to ${item.zone.name}.`);
  };

  const handleAdvanceNav = () => {
    if (routeWaypoints.length < 2) return;
    const idx = Math.min(routeWaypoints.length - 1, Math.max(1, Math.floor(routeWaypoints.length * 0.4)));
    const nextPt = routeWaypoints[idx];
    const remaining = Math.round(
      haversineMeters(nextPt, routeWaypoints[routeWaypoints.length - 1]),
    );
    const pct = Math.min(100, navInfo.progressPct + 25);
    setUserLocation(nextPt);
    setNavInfo((prev) => ({
      ...prev,
      progressPct: pct,
      distanceMeters: remaining,
      etaMinutes: Math.max(1, Math.round(remaining / 300)),
      nextInstruction:
        remaining <= 40 ? 'Arrived at parking bay entrance!' : 'Turn into side-lane bay entrance ahead',
    }));
    pushLog(
      remaining <= 40
        ? 'Arrived at parking entrance geofence (<40m).'
        : `Advanced along street polyline — ${remaining}m remaining.`,
    );
  };

  const handleExitNav = () => {
    setNavInfo((prev) => ({ ...prev, active: false }));
    setPhoneRoute('home');
    pushLog('Stopped foreground navigation service.');
  };

  const handleSubmitReport = (
    zoneId: string,
    contributor: 'DRIVER' | 'SHOPKEEPER',
    type: CommunityReport['reportType'],
    spaces: number,
    note: string,
  ): { ok: boolean; msg: string } => {
    const z = zones.find((item) => item.id === zoneId);
    if (!z) return { ok: false, msg: 'Zone not found' };

    // Anti-duplicate guard
    const dup = reports.some(
      (r) => r.zoneId === zoneId && r.contributorType === contributor && r.minutesAgo < 2 && r.status === 'ACTIVE',
    );
    if (dup) {
      pushLog(`Anti-spam throttled duplicate ${contributor} report for ${z.name}.`);
      return {
        ok: false,
        msg: 'Duplicate throttled: A fresh report from the same role was submitted recently.',
      };
    }

    const newRep: CommunityReport = {
      id: `rep_${Date.now()}`,
      zoneId,
      zoneName: z.name,
      contributorType: contributor,
      vehicle,
      reportType: type,
      reportedOpenSpaces: spaces,
      note,
      minutesAgo: 0,
      confirmations: 1,
      status: 'ACTIVE',
      hasPhotoEvidence: contributor === 'SHOPKEEPER',
    };
    setReports((prev) => [newRep, ...prev]);
    setZones((prev) =>
      prev.map((item) =>
        item.id === zoneId
          ? {
              ...item,
              reportedAvailable: spaces,
              reportedOccupied: item.totalCapacity ? Math.max(0, item.totalCapacity - spaces) : item.reportedOccupied,
              ageMinutes: 0,
              evidenceSource: contributor === 'SHOPKEEPER' ? 'Shopkeeper Live Update' : 'Driver Report',
            }
          : item,
      ),
    );
    pushLog(`${contributor} updated ${z.name}: ${spaces} open spaces (synced to Municipal Console).`);
    return { ok: true, msg: `Updated live: ${spaces} open bays reported. Synced to Municipal Dashboard.` };
  };

  const handleConfirmReport = (repId: string) => {
    setReports((prev) =>
      prev.map((r) => (r.id === repId ? { ...r, confirmations: r.confirmations + 1, status: 'CONFIRMED' } : r)),
    );
    pushLog(`Confirmed crowd report ${repId}.`);
  };

  const handleDismissReport = (repId: string) => {
    setReports((prev) => prev.map((r) => (r.id === repId ? { ...r, status: 'DISMISSED' } : r)));
    pushLog(`Municipal officer dismissed report ${repId}.`);
  };

  const handleParkHere = (zoneId: string) => {
    if (activeSession) return;
    const z = zones.find((item) => item.id === zoneId);
    if (!z) return;
    const ses: ParkingSession = {
      id: `ses_${Date.now()}`,
      zoneId,
      zoneName: z.name,
      vehicle,
      entryIso: new Date().toISOString(),
      exitIso: null,
      active: true,
    };
    setSessions((prev) => [ses, ...prev]);
    setZones((prev) =>
      prev.map((item) =>
        item.id === zoneId
          ? {
              ...item,
              reportedAvailable: Math.max(0, item.reportedAvailable - 1),
              reportedOccupied: item.reportedOccupied + 1,
              ageMinutes: 0,
              evidenceSource: 'Driver Session Check-in',
            }
          : item,
      ),
    );
    pushLog(`Checked in ("I Parked Here") at ${z.name} — available bays decremented by 1.`);
  };

  const handleLeaveParking = () => {
    if (!activeSession) return;
    setSessions((prev) =>
      prev.map((s) => (s.id === activeSession.id ? { ...s, active: false, exitIso: new Date().toISOString() } : s)),
    );
    setZones((prev) =>
      prev.map((item) =>
        item.id === activeSession.zoneId
          ? {
              ...item,
              reportedAvailable: item.reportedAvailable + 1,
              reportedOccupied: Math.max(0, item.reportedOccupied - 1),
              ageMinutes: 0,
              evidenceSource: 'Driver Departure Event',
            }
          : item,
      ),
    );
    pushLog(`Closed parking session ("I Left Spot") at ${activeSession.zoneName}.`);
  };

  const handleSaveRule = (
    zoneId: string,
    patch: Partial<Pick<ParkingZone, 'isLegallyVerified' | 'isExplicitNoParking' | 'isBlocked' | 'allowedVehicles'>>,
    reason: string,
  ) => {
    setZones((prev) =>
      prev.map((z) =>
        z.id === zoneId
          ? {
              ...z,
              ...patch,
              authoritySource: patch.isLegallyVerified === false ? 'REVOKED_BY_OFFICER' : 'NMC_OFFICER_ADMIN',
            }
          : z,
      ),
    );
    const zName = zones.find((z) => z.id === zoneId)?.name ?? zoneId;
    setAuditLogs((prev) => [
      {
        id: `aud_${Date.now()}`,
        action: 'UPDATE_OFFICIAL_RULE',
        actor: 'officer@nagpur.gov (Sandbox)',
        target: zName,
        reason,
        timestampIso: new Date().toISOString(),
      },
      ...prev,
    ]);
    pushLog(`Municipal rule updated for ${zName}: ${reason}`);
  };

  const handleResetDemo = () => {
    setZones(INITIAL_ZONES);
    setReports(INITIAL_REPORTS);
    setSessions([]);
    setAuditLogs(INITIAL_AUDIT_LOGS);
    setVehicle('CAR');
    setRadiusMeters(2000);
    setSelectedZoneId(null);
    setOfflineMode(false);
    setUserLocation(CORRIDOR_PRESETS.Sitabuldi.point);
    setCorridorLabel(CORRIDOR_PRESETS.Sitabuldi.label);
    setPhoneRoute('home');
    setNavInfo((p) => ({ ...p, active: false, progressPct: 0 }));
    pushLog('Reset sandbox to fresh Sitabuldi Nagpur pilot fixtures.');
  };

  const handleUseBrowserGps = () => {
    if (!navigator.geolocation) {
      pushLog('Browser geolocation unavailable; keep using Nagpur corridor pins.');
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const pt = { lat: pos.coords.latitude, lng: pos.coords.longitude };
        handleMoveUser(pt, 'Live Browser GPS Fix');
        setRadiusMeters(5000);
      },
      () => pushLog('Location permission denied or unavailable; staying on Nagpur corridor.'),
      { enableHighAccuracy: true, timeout: 4000 },
    );
  };

  return (
    <div className="min-h-screen bg-[#0B1420] text-white">
      {/* Top Bar */}
      <header className="sticky top-0 z-30 border-b border-[#1F3A56] bg-[#071321]/95 backdrop-blur">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-3 px-4 py-3">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#B6FF35] text-lg font-black text-[#0B1420]">
              P
            </div>
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-base font-black tracking-tight text-white">PARKAR AI</h1>
                <span className="rounded-full border border-[#FFD43B]/40 bg-[#FFD43B]/10 px-2 py-0.5 text-[10px] font-bold text-[#FFD43B]">
                  INTERACTIVE JUDGE TRYOUT (DEMO DATA)
                </span>
              </div>
              <p className="text-xs text-[#A5B1BE]">
                See Hidden Parking. Navigate Smarter. — Zero-Download Browser Sandbox
              </p>
            </div>
          </div>

          {/* Main Workspace Tabs */}
          <div className="flex flex-wrap items-center gap-1.5">
            <button
              type="button"
              onClick={() => setWorkspaceTab('simulator')}
              className={`flex items-center gap-1.5 rounded-xl px-3 py-2 text-xs font-bold transition ${
                workspaceTab === 'simulator'
                  ? 'bg-[#B6FF35] text-[#0B1420]'
                  : 'border border-[#1F3A56] bg-[#112438] text-white hover:border-[#42A5F5]'
              }`}
            >
              <Smartphone className="h-3.5 w-3.5" />
              Try App Live
            </button>
            <button
              type="button"
              onClick={() => setWorkspaceTab('municipal')}
              className={`flex items-center gap-1.5 rounded-xl px-3 py-2 text-xs font-bold transition ${
                workspaceTab === 'municipal'
                  ? 'bg-[#42A5F5] text-[#0B1420]'
                  : 'border border-[#1F3A56] bg-[#112438] text-white hover:border-[#42A5F5]'
              }`}
            >
              <Layers className="h-3.5 w-3.5" />
              Municipal Dashboard
            </button>
            <button
              type="button"
              onClick={() => setWorkspaceTab('video_arch')}
              className={`flex items-center gap-1.5 rounded-xl px-3 py-2 text-xs font-bold transition ${
                workspaceTab === 'video_arch'
                  ? 'bg-[#FFD43B] text-[#0B1420]'
                  : 'border border-[#1F3A56] bg-[#112438] text-white hover:border-[#42A5F5]'
              }`}
            >
              <Film className="h-3.5 w-3.5" />
              Demo Video & Architecture
            </button>
            <a
              href="https://github.com/cbagh0819-ctrl/parkar-ai"
              target="_blank"
              rel="noreferrer"
              className="flex items-center gap-1 rounded-xl border border-[#1F3A56] bg-[#112438] px-3 py-2 text-xs font-bold text-[#A5B1BE] hover:text-white"
            >
              GitHub <ExternalLink className="h-3 w-3" />
            </a>
            <button
              type="button"
              onClick={handleResetDemo}
              className="flex items-center gap-1 rounded-xl border border-[#1F3A56] bg-[#112438] px-2.5 py-2 text-xs font-semibold text-[#A5B1BE] hover:text-white"
              title="Reset sandbox state"
            >
              <RotateCcw className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-7xl px-4 py-6">
        {workspaceTab === 'simulator' && (
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
            {/* Phone Viewport Column */}
            <div className="flex flex-col items-center lg:col-span-5">
              <PhoneSimulator
                route={phoneRoute}
                onChangeRoute={setPhoneRoute}
                language={language}
                onChangeLanguage={(l) => {
                  setLanguage(l);
                  pushLog(`Switched interface language to ${l}.`);
                }}
                vehicle={vehicle}
                onChangeVehicle={(v) => {
                  setVehicle(v);
                  setSelectedZoneId(null);
                  pushLog(`Switched vehicle profile to ${v}; re-ranked legal parking.`);
                }}
                radiusMeters={radiusMeters}
                onChangeRadius={setRadiusMeters}
                userLocation={userLocation}
                activeCorridorLabel={corridorLabel}
                onMoveUser={handleMoveUser}
                evaluatedZones={evaluated}
                bestVerified={bestVerified}
                selectedZoneEval={selectedZoneEval}
                onSelectZone={(id) => {
                  setSelectedZoneId(id);
                  pushLog(`Inspecting bay ${id}.`);
                }}
                routeWaypoints={routeWaypoints}
                navInfo={navInfo}
                onStartNav={handleStartNav}
                onAdvanceNav={handleAdvanceNav}
                onExitNav={handleExitNav}
                headingDeg={headingDeg}
                onChangeHeading={setHeadingDeg}
                cameraMatches={cameraMatches}
                reports={reports}
                onSubmitReport={handleSubmitReport}
                onConfirmReport={handleConfirmReport}
                activeSession={activeSession}
                sessions={sessions}
                onParkHere={handleParkHere}
                onLeaveParking={handleLeaveParking}
                offlineMode={offlineMode}
                onToggleOffline={() => {
                  setOfflineMode((o) => !o);
                  pushLog(`Toggled Offline Mode ${!offlineMode ? 'ON' : 'OFF'}.`);
                }}
              />
              <p className="mt-3 text-center text-[11px] text-[#A5B1BE]">
                Tip: Click anywhere on the phone map above to relocate the GPS pin, or switch tabs on the bottom bar.
              </p>
            </div>

            {/* Judge Guided Scenarios & Live Telemetry Engine Inspector */}
            <div className="space-y-4 lg:col-span-7">
              {/* Guided One-Click Scenarios */}
              <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
                <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                  <h2 className="text-sm font-extrabold text-white">
                    Quick Judge Walkthroughs (1-Click Interactive Scenarios)
                  </h2>
                  <button
                    type="button"
                    onClick={handleUseBrowserGps}
                    className="flex items-center gap-1 rounded-lg border border-[#42A5F5]/40 bg-[#0B1420] px-2.5 py-1 text-[11px] font-bold text-[#42A5F5] hover:bg-[#42A5F5]/10"
                  >
                    <MapPin className="h-3 w-3" /> Use My Real Browser GPS
                  </button>
                </div>

                <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                  <button
                    type="button"
                    onClick={() => {
                      handleMoveUser(CORRIDOR_PRESETS.Sitabuldi.point, CORRIDOR_PRESETS.Sitabuldi.label);
                      setVehicle((v) => (v === 'CAR' ? 'MOTORCYCLE_SCOOTER' : 'CAR'));
                      setSelectedZoneId('pkt_abhyankar_2w');
                      setPhoneRoute('home');
                    }}
                    className="flex items-start gap-2.5 rounded-xl border border-[#1F3A56] bg-[#0B1420] p-3 text-left hover:border-[#B6FF35]"
                  >
                    {vehicle === 'CAR' ? (
                      <Bike className="mt-0.5 h-4 w-4 shrink-0 text-[#B6FF35]" />
                    ) : (
                      <Car className="mt-0.5 h-4 w-4 shrink-0 text-[#B6FF35]" />
                    )}
                    <div>
                      <div className="text-xs font-bold text-white">
                        1. Test Car vs Bike Legality Gate
                      </div>
                      <div className="text-[11px] text-[#A5B1BE]">
                        Watch Abhyankar Galli reject Car (`RED`) and unlock for Two-Wheeler (`GREEN`).
                      </div>
                    </div>
                  </button>

                  <button
                    type="button"
                    onClick={() => {
                      handleMoveUser(CORRIDOR_PRESETS.Sitabuldi.point, CORRIDOR_PRESETS.Sitabuldi.label);
                      handleStartNav('pkt_modi_1');
                    }}
                    className="flex items-start gap-2.5 rounded-xl border border-[#1F3A56] bg-[#0B1420] p-3 text-left hover:border-[#42A5F5]"
                  >
                    <Navigation className="mt-0.5 h-4 w-4 shrink-0 text-[#42A5F5]" />
                    <div>
                      <div className="text-xs font-bold text-white">
                        2. Launch Live Street Route & Park
                      </div>
                      <div className="text-[11px] text-[#A5B1BE]">
                        Draws real OSRM corridor polyline, steps toward bay, and logs &ldquo;I Parked Here&rdquo;.
                      </div>
                    </div>
                  </button>

                  <button
                    type="button"
                    onClick={() => {
                      setPhoneRoute('ar_scanner');
                      setHeadingDeg(78);
                    }}
                    className="flex items-start gap-2.5 rounded-xl border border-[#1F3A56] bg-[#0B1420] p-3 text-left hover:border-[#B6FF35]"
                  >
                    <Compass className="mt-0.5 h-4 w-4 shrink-0 text-[#B6FF35]" />
                    <div>
                      <div className="text-xs font-bold text-white">
                        3. Try AR Compass & Curb Match
                      </div>
                      <div className="text-[11px] text-[#A5B1BE]">
                        Sweep compass heading to see real-time 0.25 GPS + 0.25 Heading + 0.30 Visual scores.
                      </div>
                    </div>
                  </button>

                  <button
                    type="button"
                    onClick={() => {
                      setPhoneRoute('shopkeeper');
                      pushLog('Opened Shopkeeper Mode: submit an update, then open Municipal Dashboard tab.');
                    }}
                    className="flex items-start gap-2.5 rounded-xl border border-[#1F3A56] bg-[#0B1420] p-3 text-left hover:border-[#FFD43B]"
                  >
                    <Store className="mt-0.5 h-4 w-4 shrink-0 text-[#FFD43B]" />
                    <div>
                      <div className="text-xs font-bold text-white">
                        4. Shopkeeper Update → Municipal Audit
                      </div>
                      <div className="text-[11px] text-[#A5B1BE]">
                        Submit open bays in Phone & inspect synced utilization in the Dashboard tab.
                      </div>
                    </div>
                  </button>
                </div>
              </div>

              {/* Jump Between Nagpur Corridors */}
              <div className="flex flex-wrap items-center gap-2 rounded-2xl border border-[#1F3A56] bg-[#112438] px-4 py-3">
                <span className="text-xs font-bold text-[#A5B1BE]">Jump Nagpur Corridor:</span>
                {Object.entries(CORRIDOR_PRESETS).map(([k, p]) => (
                  <button
                    key={k}
                    type="button"
                    onClick={() => handleMoveUser(p.point, p.label)}
                    className={`rounded-full px-3 py-1 text-xs font-bold ${
                      corridorLabel === p.label
                        ? 'bg-[#B6FF35] text-[#0B1420]'
                        : 'border border-[#1F3A56] bg-[#0B1420] text-white hover:border-[#42A5F5]'
                    }`}
                  >
                    {p.label}
                  </button>
                ))}
              </div>

              {/* Real-Time Deterministic Decision Engine Breakdown */}
              <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
                <div className="mb-2 flex items-center justify-between">
                  <h3 className="flex items-center gap-1.5 text-sm font-extrabold text-white">
                    <ShieldCheck className="h-4 w-4 text-[#B6FF35]" />
                    Deterministic Parking Recommendation & Legality Engine
                  </h3>
                  <span className="text-[11px] font-semibold text-[#A5B1BE]">
                    40% Route • 25% Freshness • 20% Conf • 10% Access • 5% Source
                  </span>
                </div>

                <div className="overflow-x-auto">
                  <table className="w-full text-left text-[11px]">
                    <thead>
                      <tr className="border-b border-[#1F3A56] text-[#A5B1BE]">
                        <th className="pb-2">Parking Zone</th>
                        <th className="pb-2">Legal Rule</th>
                        <th className="pb-2">Freshness</th>
                        <th className="pb-2">Route</th>
                        <th className="pb-2 text-right">Rank Score</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#1F3A56]/60">
                      {evaluated.slice(0, 6).map((item) => (
                        <tr
                          key={item.zone.id}
                          onClick={() => setSelectedZoneId(item.zone.id)}
                          className={`cursor-pointer transition hover:bg-[#0B1420]/70 ${
                            selectedZoneEval?.zone.id === item.zone.id ? 'bg-[#0B1420]/90' : ''
                          }`}
                        >
                          <td className="py-2 pr-2 font-bold text-white">{item.zone.name}</td>
                          <td className="py-2 pr-2">
                            <span
                              className={`font-bold ${
                                item.legalStatus === 'LEGAL_VERIFIED'
                                  ? 'text-[#B6FF35]'
                                  : item.legalStatus === 'UNVERIFIED'
                                  ? 'text-[#FFD43B]'
                                  : 'text-[#FF4D4D]'
                              }`}
                            >
                              {item.legalStatus}
                            </span>
                          </td>
                          <td className="py-2 pr-2 text-[#A5B1BE]">{item.availabilityState}</td>
                          <td className="py-2 pr-2 text-[#42A5F5]">{item.routeMeters}m</td>
                          <td className="py-2 text-right font-extrabold text-white">
                            {item.compositeScore > 0 ? `${item.compositeScore}/100` : 'GUARDED (0)'}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>

                {unverifiedNearby.length > 0 && (
                  <p className="mt-2 text-[11px] text-[#FFD43B]">
                    Safety Enforcement: {unverifiedNearby[0].zone.name} ({unverifiedNearby[0].routeMeters}m) is excluded from auto-selection because visual gaps never override official municipal rules.
                  </p>
                )}
              </div>

              {/* Camera-to-Curb Match Score Live Readout + Event Feed */}
              <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
                <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
                  <div className="mb-2 flex items-center justify-between text-xs font-extrabold text-white">
                    <span>Camera-to-Curb Heading ({Math.round(headingDeg)}°)</span>
                    <span className="text-[#B6FF35]">Live Match Formula</span>
                  </div>
                  <div className="space-y-2 text-[11px]">
                    {cameraMatches.slice(0, 3).map((m) => (
                      <div key={m.entrance.id} className="rounded-xl bg-[#0B1420] p-2">
                        <div className="flex justify-between font-bold text-white">
                          <span className="truncate">{m.entrance.name}</span>
                          <span className="text-[#B6FF35]">{m.matchScore}%</span>
                        </div>
                        <div className="mt-0.5 text-[10px] text-[#A5B1BE]">
                          GPS {m.gpsScore} • Heading {m.headingScore} • Visual {m.visualScore} • Road {m.geometryScore}
                        </div>
                      </div>
                    ))}
                  </div>
                </div>

                <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
                  <div className="mb-2 flex items-center gap-1.5 text-xs font-extrabold text-white">
                    <Activity className="h-3.5 w-3.5 text-[#42A5F5]" /> Live Sandbox Event Stream
                  </div>
                  <div className="max-h-36 space-y-1 overflow-y-auto text-[10px] text-[#A5B1BE]">
                    {eventFeed.map((e, i) => (
                      <div key={i} className="rounded bg-[#0B1420] px-2 py-1 font-mono">
                        {e}
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            </div>
          </div>
        )}

        {workspaceTab === 'municipal' && (
          <MunicipalConsole
            evaluatedZones={evaluated}
            reports={reports}
            sessionsCount={sessions.length + 1}
            auditLogs={auditLogs}
            onConfirmReport={handleConfirmReport}
            onDismissReport={handleDismissReport}
            onSaveRule={handleSaveRule}
          />
        )}

        {workspaceTab === 'video_arch' && (
          <div className="mx-auto max-w-4xl space-y-5">
            <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-6">
              <h2 className="text-xl font-black text-white">
                PARKAR AI — Architecture, Guardrails & Walkthrough Video
              </h2>
              <p className="mt-2 text-sm text-[#A5B1BE]">
                This hosted interactive simulator executes the exact deterministic Parking Legality Rules, Section 8 Recommendation Ranking, Camera-to-Curb Spatial Matching, and Real OSRM Street Routing designed for Nagpur&apos;s Sitabuldi, Dharampeth, and Sadar corridors — right in the browser with zero installation.
              </p>

              <div className="mt-4 flex flex-wrap gap-3">
                <a
                  href="https://github.com/cbagh0819-ctrl/parkar-ai/raw/main/demo/PARKAR_AI_Demo_Video.mp4"
                  target="_blank"
                  rel="noreferrer"
                  className="flex items-center gap-2 rounded-xl bg-[#B6FF35] px-4 py-2.5 text-xs font-extrabold text-[#0B1420]"
                >
                  <Play className="h-4 w-4" /> Watch / Download 1080p Narrated Demo Video
                </a>
                <a
                  href="https://github.com/cbagh0819-ctrl/parkar-ai"
                  target="_blank"
                  rel="noreferrer"
                  className="flex items-center gap-2 rounded-xl border border-[#42A5F5] bg-[#0B1420] px-4 py-2.5 text-xs font-bold text-[#42A5F5]"
                >
                  Explore Source Code & Tests on GitHub <ExternalLink className="h-3.5 w-3.5" />
                </a>
              </div>
            </div>

            <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
              <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
                <h3 className="text-sm font-extrabold text-[#B6FF35]">Core Modules in Repo</h3>
                <ul className="mt-2 space-y-1.5 text-xs text-[#A5B1BE]">
                  <li>• <b className="text-white">Android App:</b> Kotlin Jetpack Compose, Google Maps SDK / MapLibre OSM Vector, ARCore + Compass Fallback, Room Offline Cache + WorkManager.</li>
                  <li>• <b className="text-white">Backend:</b> Python FastAPI, 16-Table PostGIS Spatial Schema, Google Routes / OSRM Proxy, Gemini Vision & Sign OCR Adapter.</li>
                  <li>• <b className="text-white">Dashboard:</b> React + TypeScript + Tailwind Municipal Intelligence Console behind PyJWT RBAC.</li>
                </ul>
              </div>
              <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
                <h3 className="text-sm font-extrabold text-[#FFD43B]">Safety & Data Truth Rules</h3>
                <ul className="mt-2 space-y-1.5 text-xs text-[#A5B1BE]">
                  <li>• Unverified alleys and raw visual gaps NEVER claim legal parking permission.</li>
                  <li>• Crowd updates expire cleanly to <code className="text-[#FFD43B]">STALE</code> after 15 minutes with duplicate throttling.</li>
                  <li>• Statistical arrival estimates are explicitly marked <code className="text-[#42A5F5]">PREDICTED</code>.</li>
                  <li>• All mobile API keys/secrets kept strictly server-side or gitignored.</li>
                </ul>
              </div>
            </div>
          </div>
        )}
      </main>
    </div>
  );
}
