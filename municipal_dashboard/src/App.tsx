import React, { useCallback, useEffect, useMemo, useState } from "react";
import {
  AlertTriangle,
  BarChart3,
  CheckCircle2,
  Download,
  Lock,
  LogOut,
  MapPin,
  RefreshCw,
  ShieldCheck,
  XCircle,
} from "lucide-react";
import type { AnalyticsResponse, AuthUser, ParkingPocketRow } from "./types";

const API_BASE =
  (import.meta as unknown as { env?: { VITE_API_BASE_URL?: string } }).env?.VITE_API_BASE_URL ?? "";

function statusTone(p: ParkingPocketRow): "green" | "yellow" | "red" {
  if (
    p.legality_status === "ILLEGAL" ||
    p.legality_status === "BLOCKED" ||
    p.legality_status === "VEHICLE_INCOMPATIBLE" ||
    p.availability_status === "FULL_REPORTED"
  ) {
    return "red";
  }
  if (p.legality_status === "LEGAL_VERIFIED" && p.availability_status === "AVAILABLE_REPORTED") {
    return "green";
  }
  return "yellow";
}

export default function App() {
  const [data, setData] = useState<AnalyticsResponse | null>(null);
  const [errorMsg, setErrorMsg] = useState<string>("");
  const [loading, setLoading] = useState<boolean>(true);
  const [corridorFilter, setCorridorFilter] = useState<string>("ALL");
  const [startDate, setStartDate] = useState<string>("");
  const [endDate, setEndDate] = useState<string>("");
  const [selectedPocketId, setSelectedPocketId] = useState<string>("");
  const [statusMessage, setStatusMessage] = useState<string>("");

  // Auth JWT state
  const [jwtToken, setJwtToken] = useState<string>("");
  const [authUser, setAuthUser] = useState<AuthUser | null>(null);
  const [loginEmail, setLoginEmail] = useState<string>("admin@parkar.local");
  const [loginPassword, setLoginPassword] = useState<string>("admin123");

  // Rule Editor form state
  const [editVerified, setEditVerified] = useState<boolean>(true);
  const [editNoParking, setEditNoParking] = useState<boolean>(false);
  const [editBlocked, setEditBlocked] = useState<boolean>(false);
  const [editStartHour, setEditStartHour] = useState<number>(6);
  const [editEndHour, setEditEndHour] = useState<number>(22);
  const [editAllowed, setEditAllowed] = useState<string[]>(["CAR", "TWO_WHEELER", "BICYCLE"]);
  const [editRestrictions, setEditRestrictions] = useState<string>("");
  const [editReason, setEditReason] = useState<string>("Municipal officer verification update");

  const loadAnalytics = useCallback(async () => {
    setLoading(true);
    setErrorMsg("");
    try {
      const qs = new URLSearchParams();
      if (corridorFilter !== "ALL") qs.set("corridor", corridorFilter);
      if (startDate) qs.set("start_date", startDate);
      if (endDate) qs.set("end_date", endDate);
      const res = await fetch(`${API_BASE}/api/v1/municipal/analytics?${qs.toString()}`);
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const payload: AnalyticsResponse = await res.json();
      setData(payload);
      if (payload.pockets.length > 0 && !selectedPocketId) {
        setSelectedPocketId(payload.pockets[0].id);
      }
    } catch (err) {
      setErrorMsg(`Backend unreachable (${String(err)}). Start FastAPI backend on port 8000.`);
    } finally {
      setLoading(false);
    }
  }, [corridorFilter, startDate, endDate, selectedPocketId]);

  useEffect(() => {
    loadAnalytics();
  }, [loadAnalytics]);

  useEffect(() => {
    const wsProto = window.location.protocol === "https:" ? "wss:" : "ws:";
    const wsHost = API_BASE ? API_BASE.replace(/^http/, "ws") : `${wsProto}//${window.location.host}`;
    let ws: WebSocket | null = null;
    try {
      ws = new WebSocket(`${wsHost}/api/v1/ws/live`);
      ws.onmessage = () => {
        loadAnalytics();
      };
    } catch {
      // silent if offline
    }
    return () => {
      ws?.close();
    };
  }, [loadAnalytics]);

  const selectedPocket = useMemo(
    () => data?.pockets.find((p) => p.id === selectedPocketId) ?? data?.pockets[0] ?? null,
    [data, selectedPocketId],
  );

  useEffect(() => {
    if (!selectedPocket) return;
    setEditVerified(selectedPocket.legality_status !== "UNVERIFIED");
    setEditNoParking(selectedPocket.legality_status === "ILLEGAL");
    setEditBlocked(selectedPocket.legality_status === "BLOCKED");
    setEditAllowed(selectedPocket.allowed_vehicles);
    setEditRestrictions(selectedPocket.restrictions);
    const hours = selectedPocket.permitted_hours.match(/(\d{2}):00–(\d{2}):00/);
    if (hours) {
      setEditStartHour(Number(hours[1]));
      setEditEndHour(Number(hours[2]));
    }
  }, [selectedPocket?.id]);

  async function handleLogin(e: React.FormEvent) {
    e.preventDefault();
    setStatusMessage("");
    try {
      const res = await fetch(`${API_BASE}/api/v1/auth/login`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ email: loginEmail, password: loginPassword }),
      });
      if (!res.ok) {
        const body = await res.json().catch(() => ({}));
        setStatusMessage(`Login failed: ${body.detail ?? res.statusText}`);
        return;
      }
      const out = await res.json();
      setJwtToken(out.access_token);
      setAuthUser(out.user);
      setStatusMessage(`Signed in as ${out.user.name} (${out.user.role}).`);
    } catch (err) {
      setStatusMessage(`Auth request failed: ${String(err)}`);
    }
  }

  async function handleUpdateRule() {
    if (!selectedPocket) return;
    if (!jwtToken || authUser?.role !== "ADMIN") {
      setStatusMessage("Admin JWT required to update official parking rules.");
      return;
    }
    try {
      const res = await fetch(`${API_BASE}/api/v1/municipal/rules/${selectedPocket.id}`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${jwtToken}`,
        },
        body: JSON.stringify({
          is_legally_verified: editVerified,
          is_explicit_no_parking: editNoParking,
          is_blocked: editBlocked,
          permitted_start_hour: editStartHour,
          permitted_end_hour: editEndHour,
          allowed_vehicles: editAllowed.length > 0 ? editAllowed : ["CAR"],
          restrictions: editRestrictions,
          reason: editReason,
        }),
      });
      if (!res.ok) {
        const body = await res.json().catch(() => ({}));
        setStatusMessage(`Rule update failed: ${body.detail ?? res.statusText}`);
        return;
      }
      setStatusMessage(`Updated official rule for ${selectedPocket.name}.`);
      await loadAnalytics();
    } catch (err) {
      setStatusMessage(`Rule update error: ${String(err)}`);
    }
  }

  async function handleReviewReport(reportId: string, action: "CONFIRM" | "DISMISS") {
    if (!jwtToken || authUser?.role !== "ADMIN") {
      setStatusMessage("Admin JWT required to moderate reports.");
      return;
    }
    try {
      const res = await fetch(`${API_BASE}/api/v1/municipal/reports/${reportId}/review`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${jwtToken}`,
        },
        body: JSON.stringify({ action, note: `Reviewed via dashboard (${action})` }),
      });
      if (!res.ok) {
        const body = await res.json().catch(() => ({}));
        setStatusMessage(`Review failed: ${body.detail ?? res.statusText}`);
        return;
      }
      setStatusMessage(`Report ${reportId} marked ${action}.`);
      await loadAnalytics();
    } catch (err) {
      setStatusMessage(`Review error: ${String(err)}`);
    }
  }

  function toggleVehicleAllowed(v: string) {
    setEditAllowed((prev) => (prev.includes(v) ? prev.filter((x) => x !== v) : [...prev, v]));
  }

  // Normalized coordinates for SVG zone map
  const bounds = useMemo(() => {
    const pts = data?.pockets ?? [];
    if (pts.length === 0) return { minLat: 21.13, maxLat: 21.16, minLng: 79.05, maxLng: 79.09 };
    const lats = pts.map((p) => p.lat);
    const lngs = pts.map((p) => p.lng);
    return {
      minLat: Math.min(...lats) - 0.002,
      maxLat: Math.max(...lats) + 0.002,
      minLng: Math.min(...lngs) - 0.002,
      maxLng: Math.max(...lngs) + 0.002,
    };
  }, [data?.pockets]);

  return (
    <div className="min-h-screen bg-[#071321] text-white font-sans p-4 md:p-6">
      <div className="max-w-7xl mx-auto space-y-5">
        {/* Header */}
        <header className="flex flex-wrap items-center justify-between gap-4 bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4">
          <div className="flex items-center gap-3">
            <div className="w-11 h-11 rounded-xl bg-[#B6FF24] text-[#071321] flex items-center justify-center font-black text-2xl">
              P
            </div>
            <div>
              <h1 className="text-xl font-black tracking-tight">PARKAR MUNICIPAL INTELLIGENCE</h1>
              <p className="text-xs text-[#A9B6C5]">
                Map-First Parking Governance, Live Ledger &amp; Verified Municipal Rule Console
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <a
              href={`${API_BASE}/api/v1/municipal/export.csv`}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#112438] border border-[#1E3752] text-xs font-bold text-[#B6FF24] hover:bg-[#18314b]"
            >
              <Download className="w-4 h-4" />
              Export CSV
            </a>
            <button
              onClick={loadAnalytics}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-[#B6FF24] text-[#071321] text-xs font-black hover:opacity-90"
            >
              <RefreshCw className={`w-4 h-4 ${loading ? "animate-spin" : ""}`} />
              Refresh
            </button>
          </div>
        </header>

        {/* Demo Data Banner */}
        {data?.is_demo_data && (
          <div className="flex items-center gap-3 bg-[#FFD43B]/15 border border-[#FFD43B]/60 rounded-xl px-4 py-3 text-xs text-[#FFD43B]">
            <AlertTriangle className="w-5 h-5 shrink-0" />
            <div>
              <span className="font-black mr-2 px-2 py-0.5 rounded bg-[#FFD43B] text-[#071321]">DEMO DATA</span>
              <span>{data.demo_banner}</span>
            </div>
          </div>
        )}

        {errorMsg && (
          <div className="bg-[#FF4D4D]/15 border border-[#FF4D4D] rounded-xl px-4 py-3 text-sm text-[#FF4D4D]">
            {errorMsg}
          </div>
        )}

        {statusMessage && (
          <div className="bg-[#36A9FF]/15 border border-[#36A9FF] rounded-xl px-4 py-2.5 text-xs font-semibold text-[#36A9FF] flex justify-between">
            <span>{statusMessage}</span>
            <button onClick={() => setStatusMessage("")} className="underline ml-4">
              Dismiss
            </button>
          </div>
        )}

        {/* Filters + JWT Admin Sign-In Bar */}
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-4">
          <div className="lg:col-span-7 bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4 flex flex-wrap items-end gap-3">
            <div>
              <label className="block text-[11px] text-[#A9B6C5] mb-1">Corridor</label>
              <select
                value={corridorFilter}
                onChange={(e) => setCorridorFilter(e.target.value)}
                className="bg-[#112438] border border-[#1E3752] rounded-lg px-3 py-1.5 text-xs text-white"
              >
                <option value="ALL">All Corridors</option>
                <option value="Sitabuldi">Sitabuldi</option>
                <option value="Dharampeth">Dharampeth</option>
                <option value="Sadar">Sadar</option>
              </select>
            </div>
            <div>
              <label className="block text-[11px] text-[#A9B6C5] mb-1">Start Date</label>
              <input
                type="date"
                value={startDate}
                onChange={(e) => setStartDate(e.target.value)}
                className="bg-[#112438] border border-[#1E3752] rounded-lg px-2.5 py-1.5 text-xs text-white"
              />
            </div>
            <div>
              <label className="block text-[11px] text-[#A9B6C5] mb-1">End Date</label>
              <input
                type="date"
                value={endDate}
                onChange={(e) => setEndDate(e.target.value)}
                className="bg-[#112438] border border-[#1E3752] rounded-lg px-2.5 py-1.5 text-xs text-white"
              />
            </div>
            {(startDate || endDate || corridorFilter !== "ALL") && (
              <button
                onClick={() => {
                  setCorridorFilter("ALL");
                  setStartDate("");
                  setEndDate("");
                }}
                className="text-xs text-[#36A9FF] underline py-1.5"
              >
                Reset Filters
              </button>
            )}
          </div>

          <div className="lg:col-span-5 bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4">
            {authUser ? (
              <div className="flex items-center justify-between">
                <div>
                  <div className="text-xs text-[#B6FF24] font-bold flex items-center gap-1.5">
                    <ShieldCheck className="w-4 h-4" />
                    {authUser.name} ({authUser.role})
                  </div>
                  <div className="text-[11px] text-[#A9B6C5]">{authUser.email}</div>
                </div>
                <button
                  onClick={() => {
                    setJwtToken("");
                    setAuthUser(null);
                  }}
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg bg-[#FF4D4D]/20 text-[#FF4D4D] text-xs font-bold"
                >
                  <LogOut className="w-3.5 h-3.5" /> Logout
                </button>
              </div>
            ) : (
              <form onSubmit={handleLogin} className="flex flex-wrap items-end gap-2">
                <div className="flex-1 min-w-[120px]">
                  <label className="block text-[10px] text-[#A9B6C5] mb-1">Admin Email</label>
                  <input
                    value={loginEmail}
                    onChange={(e) => setLoginEmail(e.target.value)}
                    className="w-full bg-[#112438] border border-[#1E3752] rounded-lg px-2.5 py-1.5 text-xs"
                  />
                </div>
                <div className="flex-1 min-w-[100px]">
                  <label className="block text-[10px] text-[#A9B6C5] mb-1">Password</label>
                  <input
                    type="password"
                    value={loginPassword}
                    onChange={(e) => setLoginPassword(e.target.value)}
                    className="w-full bg-[#112438] border border-[#1E3752] rounded-lg px-2.5 py-1.5 text-xs"
                  />
                </div>
                <button
                  type="submit"
                  className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg bg-[#36A9FF] text-[#071321] text-xs font-black"
                >
                  <Lock className="w-3.5 h-3.5" /> Admin Sign In
                </button>
              </form>
            )}
          </div>
        </div>

        {/* KPI Cards */}
        {data && (
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
            <KpiCard
              title="Mapped Parking Zones"
              value={String(data.summary.total_mapped_pockets)}
              sub={`${data.summary.legally_verified_pockets} legally verified • ${data.summary.stale_or_unverified_pockets} unverified/stale`}
              accent="#36A9FF"
            />
            <KpiCard
              title="Reported Open Spaces"
              value={String(data.summary.currently_reported_open)}
              sub={`Of ${data.summary.total_surveyed_capacity} surveyed bays`}
              accent="#22C55E"
            />
            <KpiCard
              title="Community & Shopkeeper Reports"
              value={String(data.summary.community_reports_count)}
              sub={`${data.summary.duplicate_reports_blocked} duplicate spam reports flagged`}
              accent="#FFD43B"
            />
            <KpiCard
              title="Driver Parking Sessions"
              value={String(data.summary.total_parking_sessions)}
              sub={
                data.summary.avg_user_reported_search_minutes != null
                  ? `Avg reported search: ${data.summary.avg_user_reported_search_minutes.toFixed(1)} min`
                  : "Search time: Not collected yet"
              }
              accent="#B6FF24"
            />
          </div>
        )}

        {/* Map + Corridor Bars + Official Rule Editor */}
        {data && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
            {/* Interactive Zone Map & Corridor Chart */}
            <div className="lg:col-span-7 space-y-5">
              <div className="bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4">
                <div className="flex items-center justify-between mb-3">
                  <h2 className="text-sm font-bold flex items-center gap-2">
                    <MapPin className="w-4 h-4 text-[#B6FF24]" /> City Parking Zone Map (Tap Marker to Inspect/Edit)
                  </h2>
                  <div className="flex gap-3 text-[11px] text-[#A9B6C5]">
                    <span className="flex items-center gap-1"><span className="w-2.5 h-2.5 rounded-full bg-[#22C55E]" /> Legal Open</span>
                    <span className="flex items-center gap-1"><span className="w-2.5 h-2.5 rounded-full bg-[#FFD43B]" /> Unverified / Stale</span>
                    <span className="flex items-center gap-1"><span className="w-2.5 h-2.5 rounded-full bg-[#FF4D4D]" /> Restricted / Full</span>
                  </div>
                </div>

                <svg viewBox="0 0 600 280" className="w-full h-64 bg-[#071321] rounded-xl border border-[#1E3752]">
                  {data.pockets.map((p) => {
                    const x = 40 + ((p.lng - bounds.minLng) / Math.max(0.0001, bounds.maxLng - bounds.minLng)) * 520;
                    const y = 240 - ((p.lat - bounds.minLat) / Math.max(0.0001, bounds.maxLat - bounds.minLat)) * 200;
                    const tone = statusTone(p);
                    const fill = tone === "green" ? "#22C55E" : tone === "red" ? "#FF4D4D" : "#FFD43B";
                    const selected = p.id === selectedPocket?.id;
                    return (
                      <g key={p.id} onClick={() => setSelectedPocketId(p.id)} className="cursor-pointer">
                        {selected && <circle cx={x} cy={y} r={16} fill={fill} fillOpacity={0.25} stroke={fill} strokeWidth={2} />}
                        <circle cx={x} cy={y} r={selected ? 9 : 7} fill={fill} stroke="#FFFFFF" strokeWidth={1.5} />
                        <text x={x + 11} y={y + 4} fill="#A9B6C5" fontSize="10">
                          {p.name.slice(0, 22)}
                        </text>
                      </g>
                    );
                  })}
                </svg>
              </div>

              {/* Corridor Utilization Breakdown (Strict Live DB Data) */}
              <div className="bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4">
                <h2 className="text-sm font-bold flex items-center gap-2 mb-3">
                  <BarChart3 className="w-4 h-4 text-[#36A9FF]" /> Corridor Side-Lane Utilization
                </h2>
                <div className="space-y-3">
                  {data.corridors.map((c) => (
                    <div key={c.corridor} className="bg-[#112438] rounded-xl p-3">
                      <div className="flex justify-between text-xs font-bold mb-1.5">
                        <span>
                          {c.corridor} {c.is_demo_only && <span className="text-[10px] text-[#FFD43B] ml-1">(DEMO)</span>}
                        </span>
                        <span className="text-[#B6FF24]">
                          {c.utilization_percent}% occupied • {c.open_spaces} open • {c.verified_pockets}/{c.pockets} verified
                        </span>
                      </div>
                      <div className="w-full h-2.5 bg-[#071321] rounded-full overflow-hidden">
                        <div
                          className="h-full bg-[#36A9FF] rounded-full"
                          style={{ width: `${Math.min(100, Math.max(4, c.utilization_percent))}%` }}
                        />
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            </div>

            {/* Official Municipal Rule Console (Admin JWT Protected) */}
            <div className="lg:col-span-5 bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4 space-y-4">
              <h2 className="text-sm font-bold flex items-center gap-2">
                <ShieldCheck className="w-4 h-4 text-[#B6FF24]" /> Official Parking Rules Administration
              </h2>
              {selectedPocket ? (
                <div className="space-y-3 text-xs">
                  <div className="bg-[#112438] rounded-xl p-3 border border-[#1E3752]">
                    <div className="font-bold text-sm">{selectedPocket.name}</div>
                    <div className="text-[#A9B6C5]">
                      {selectedPocket.corridor} • Status: {selectedPocket.legality_status} • Source: {selectedPocket.authority_source}
                    </div>
                  </div>

                  <div className="grid grid-cols-3 gap-2">
                    <label className="flex items-center gap-1.5 bg-[#112438] p-2 rounded-lg">
                      <input type="checkbox" checked={editVerified} onChange={(e) => setEditVerified(e.target.checked)} />
                      Verified Legal
                    </label>
                    <label className="flex items-center gap-1.5 bg-[#112438] p-2 rounded-lg text-[#FF4D4D]">
                      <input type="checkbox" checked={editNoParking} onChange={(e) => setEditNoParking(e.target.checked)} />
                      No Parking
                    </label>
                    <label className="flex items-center gap-1.5 bg-[#112438] p-2 rounded-lg text-[#FFD43B]">
                      <input type="checkbox" checked={editBlocked} onChange={(e) => setEditBlocked(e.target.checked)} />
                      Blocked
                    </label>
                  </div>

                  <div className="grid grid-cols-2 gap-3">
                    <div>
                      <label className="block text-[11px] text-[#A9B6C5] mb-1">Permitted Start Hour (0–23)</label>
                      <input
                        type="number"
                        min={0}
                        max={23}
                        value={editStartHour}
                        onChange={(e) => setEditStartHour(Number(e.target.value))}
                        className="w-full bg-[#112438] border border-[#1E3752] rounded-lg px-2.5 py-1.5"
                      />
                    </div>
                    <div>
                      <label className="block text-[11px] text-[#A9B6C5] mb-1">Permitted End Hour (1–24)</label>
                      <input
                        type="number"
                        min={1}
                        max={24}
                        value={editEndHour}
                        onChange={(e) => setEditEndHour(Number(e.target.value))}
                        className="w-full bg-[#112438] border border-[#1E3752] rounded-lg px-2.5 py-1.5"
                      />
                    </div>
                  </div>

                  <div>
                    <label className="block text-[11px] text-[#A9B6C5] mb-1">Allowed Vehicles</label>
                    <div className="flex gap-2">
                      {["CAR", "TWO_WHEELER", "BICYCLE"].map((v) => (
                        <button
                          key={v}
                          type="button"
                          onClick={() => toggleVehicleAllowed(v)}
                          className={`px-2.5 py-1 rounded-lg font-bold ${
                            editAllowed.includes(v) ? "bg-[#B6FF24] text-[#071321]" : "bg-[#112438] text-[#A9B6C5]"
                          }`}
                        >
                          {v}
                        </button>
                      ))}
                    </div>
                  </div>

                  <div>
                    <label className="block text-[11px] text-[#A9B6C5] mb-1">Official Restrictions Note</label>
                    <input
                      value={editRestrictions}
                      onChange={(e) => setEditRestrictions(e.target.value)}
                      className="w-full bg-[#112438] border border-[#1E3752] rounded-lg px-2.5 py-1.5"
                    />
                  </div>

                  <div>
                    <label className="block text-[11px] text-[#A9B6C5] mb-1">Audit Trail Reason (Mandatory)</label>
                    <input
                      value={editReason}
                      onChange={(e) => setEditReason(e.target.value)}
                      className="w-full bg-[#112438] border border-[#1E3752] rounded-lg px-2.5 py-1.5"
                    />
                  </div>

                  <button
                    type="button"
                    onClick={handleUpdateRule}
                    className="w-full py-2.5 rounded-xl bg-[#B6FF24] text-[#071321] font-black text-xs hover:opacity-90"
                  >
                    Save Official Rule (JWT Admin Only)
                  </button>
                </div>
              ) : (
                <p className="text-xs text-[#A9B6C5]">Select a parking zone to inspect rules.</p>
              )}
            </div>
          </div>
        )}

        {/* Recent Reports Moderation + Audit Trail */}
        {data && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
            <div className="lg:col-span-7 bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4">
              <h2 className="text-sm font-bold mb-3">Community & Shopkeeper Reports Moderation</h2>
              <div className="space-y-2.5 max-h-80 overflow-y-auto pr-1">
                {data.recent_reports.length === 0 ? (
                  <p className="text-xs text-[#A9B6C5]">No reports match the current filters.</p>
                ) : (
                  data.recent_reports.map((r) => (
                    <div key={r.id} className="bg-[#112438] border border-[#1E3752] rounded-xl p-3 flex flex-wrap justify-between items-center gap-2 text-xs">
                      <div>
                        <div className="font-bold">
                          {r.pocket_id} • {r.report_type} ({r.reporter_type})
                          {r.duplicate_flagged && <span className="ml-2 text-[#FFD43B]">[DUPLICATE FLAGGED]</span>}
                        </div>
                        <div className="text-[#A9B6C5]">
                          Vehicle: {r.vehicle_category} • Open: {r.available_spaces ?? "--"} • Status: {r.status} • {r.created_at}
                        </div>
                        {r.note && <div className="text-white mt-0.5">"{r.note}"</div>}
                        {r.photo_path && <div className="text-[#36A9FF] mt-0.5">Photo evidence stored: {r.photo_path}</div>}
                      </div>
                      <div className="flex gap-1.5">
                        <button
                          onClick={() => handleReviewReport(r.id, "CONFIRM")}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-[#22C55E]/20 text-[#22C55E] font-bold"
                        >
                          <CheckCircle2 className="w-3.5 h-3.5" /> Confirm
                        </button>
                        <button
                          onClick={() => handleReviewReport(r.id, "DISMISS")}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-[#FF4D4D]/20 text-[#FF4D4D] font-bold"
                        >
                          <XCircle className="w-3.5 h-3.5" /> Dismiss
                        </button>
                      </div>
                    </div>
                  ))
                )}
              </div>
            </div>

            <div className="lg:col-span-5 bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4">
              <h2 className="text-sm font-bold mb-3">Auditable Rule & Moderation Trail</h2>
              <div className="space-y-2 max-h-80 overflow-y-auto pr-1">
                {data.audit_logs.length === 0 ? (
                  <p className="text-xs text-[#A9B6C5]">No audit log entries recorded yet.</p>
                ) : (
                  data.audit_logs.map((a) => (
                    <div key={a.id} className="bg-[#112438] rounded-xl p-2.5 text-xs border border-[#1E3752]">
                      <div className="font-bold text-[#36A9FF]">
                        {a.action} → {a.target_id}
                      </div>
                      <div className="text-[#A9B6C5]">
                        By {a.actor_id} ({a.actor_role}) • {a.created_at}
                      </div>
                      <div className="text-white mt-0.5">{a.details}</div>
                    </div>
                  ))
                )}
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}

function KpiCard({ title, value, sub, accent }: { title: string; value: string; sub: string; accent: string }) {
  return (
    <div className="bg-[#0B1B2B] border border-[#1E3752] rounded-2xl p-4">
      <div className="text-[11px] font-bold text-[#A9B6C5]">{title}</div>
      <div className="text-3xl font-black mt-1" style={{ color: accent }}>
        {value}
      </div>
      <div className="text-[11px] text-[#A9B6C5] mt-1">{sub}</div>
    </div>
  );
}
