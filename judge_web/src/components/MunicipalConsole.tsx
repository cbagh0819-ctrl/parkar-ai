import React, { useState } from 'react';
import { AlertTriangle, CheckCircle2, Lock, ShieldCheck, Unlock } from 'lucide-react';
import { AuditLogEntry, CommunityReport, EvaluatedZone, ParkingZone, VehicleCategory } from '../types';

interface MunicipalConsoleProps {
  evaluatedZones: EvaluatedZone[];
  reports: CommunityReport[];
  sessionsCount: number;
  auditLogs: AuditLogEntry[];
  onConfirmReport: (repId: string) => void;
  onDismissReport: (repId: string) => void;
  onSaveRule: (
    zoneId: string,
    patch: Partial<Pick<ParkingZone, 'isLegallyVerified' | 'isExplicitNoParking' | 'isBlocked' | 'allowedVehicles'>>,
    reason: string,
  ) => void;
}

export const MunicipalConsole: React.FC<MunicipalConsoleProps> = ({
  evaluatedZones,
  reports,
  sessionsCount,
  auditLogs,
  onConfirmReport,
  onDismissReport,
  onSaveRule,
}) => {
  const [selectedId, setSelectedId] = useState(evaluatedZones[0]?.zone.id ?? 'pkt_modi_1');
  const [corridorFilter, setCorridorFilter] = useState<string>('ALL');
  const [adminUnlocked, setAdminUnlocked] = useState(true);
  const [auditReason, setAuditReason] = useState('Nagpur traffic inspection verification update');

  const selected = evaluatedZones.find((e) => e.zone.id === selectedId)?.zone ?? evaluatedZones[0]?.zone;
  const visibleZones =
    corridorFilter === 'ALL'
      ? evaluatedZones
      : evaluatedZones.filter((e) => e.zone.corridor === corridorFilter);

  const verifiedCount = evaluatedZones.filter((e) => e.zone.isLegallyVerified).length;
  const openSpacesTotal = evaluatedZones.reduce((sum, e) => sum + e.zone.reportedAvailable, 0);

  const corridors = ['Sitabuldi', 'Dharampeth', 'Sadar'].map((c) => {
    const cz = evaluatedZones.filter((e) => e.zone.corridor === c);
    const cap = cz.reduce((s, e) => s + (e.zone.totalCapacity ?? 10), 0);
    const occ = cz.reduce((s, e) => s + e.zone.reportedOccupied, 0);
    const open = cz.reduce((s, e) => s + e.zone.reportedAvailable, 0);
    const pct = cap > 0 ? Math.round((occ / cap) * 100) : 0;
    return { name: c, pct, open, verified: cz.filter((e) => e.zone.isLegallyVerified).length, total: cz.length };
  });

  const toggleVehicle = (v: VehicleCategory) => {
    if (!selected || !adminUnlocked) return;
    const exists = selected.allowedVehicles.includes(v);
    const next = exists
      ? selected.allowedVehicles.filter((x) => x !== v)
      : [...selected.allowedVehicles, v];
    if (next.length === 0) return;
    onSaveRule(selected.id, { allowedVehicles: next }, auditReason);
  };

  return (
    <div className="space-y-4">
      {/* Header Banner */}
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-[#FFD43B]/40 bg-[#FFD43B]/10 px-4 py-3">
        <div className="flex items-center gap-2 text-xs text-[#FFD43B]">
          <AlertTriangle className="h-4 w-4 shrink-0" />
          <span>
            <b>LIVE SYNCED MUNICIPAL SANDBOX (DEMO DATA):</b> Any change you make here (marking a bay Blocked, No Parking, or verifying an unverified alley) updates the Phone Simulator immediately!
          </span>
        </div>
        <button
          type="button"
          onClick={() => setAdminUnlocked((x) => !x)}
          className={`flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-bold ${
            adminUnlocked ? 'bg-[#B6FF35] text-[#0B1420]' : 'border border-[#1F3A56] bg-[#112438] text-[#A5B1BE]'
          }`}
        >
          {adminUnlocked ? <Unlock className="h-3.5 w-3.5" /> : <Lock className="h-3.5 w-3.5" />}
          {adminUnlocked ? 'Officer JWT Role: ACTIVE (Judge Sandbox)' : 'Officer Edit Locked'}
        </button>
      </div>

      {/* KPI Row */}
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
          <div className="text-xs text-[#A5B1BE]">Mapped Parking Zones</div>
          <div className="mt-1 text-2xl font-black text-[#42A5F5]">{evaluatedZones.length}</div>
          <div className="text-[11px] text-[#A5B1BE]">
            {verifiedCount} verified • {evaluatedZones.length - verifiedCount} unverified
          </div>
        </div>
        <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
          <div className="text-xs text-[#A5B1BE]">Reported Open Spaces</div>
          <div className="mt-1 text-2xl font-black text-[#B6FF35]">{openSpacesTotal}</div>
          <div className="text-[11px] text-[#A5B1BE]">Updated live from Phone actions</div>
        </div>
        <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
          <div className="text-xs text-[#A5B1BE]">Crowd & Shopkeeper Ledger</div>
          <div className="mt-1 text-2xl font-black text-[#FFD43B]">{reports.length}</div>
          <div className="text-[11px] text-[#A5B1BE]">With anti-duplicate spam filter</div>
        </div>
        <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
          <div className="text-xs text-[#A5B1BE]">Driver Parking Sessions</div>
          <div className="mt-1 text-2xl font-black text-[#B6FF35]">{sessionsCount}</div>
          <div className="text-[11px] text-[#A5B1BE]">Live check-ins & departures</div>
        </div>
      </div>

      {/* Main Split: Corridor Utilization & Zone Table vs Official Rules Administration */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
        <div className="space-y-4 lg:col-span-7">
          <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
            <h4 className="mb-3 text-sm font-extrabold text-white">Corridor Side-Lane Utilization</h4>
            <div className="space-y-3">
              {corridors.map((c) => (
                <div key={c.name} className="rounded-xl bg-[#0B1420] p-3">
                  <div className="mb-1.5 flex items-center justify-between text-xs">
                    <span className="font-bold text-white">{c.name} (DEMO)</span>
                    <span className="font-semibold text-[#B6FF35]">
                      {c.pct}% occupied • {c.open} open • {c.verified}/{c.total} verified
                    </span>
                  </div>
                  <div className="h-2.5 w-full overflow-hidden rounded-full bg-[#112438]">
                    <div className="h-full rounded-full bg-[#42A5F5]" style={{ width: `${c.pct}%` }} />
                  </div>
                </div>
              ))}
            </div>
          </div>

          <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
            <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
              <h4 className="text-sm font-extrabold text-white">Inspect Parking Zones (Click to Edit Rule)</h4>
              <div className="flex gap-1">
                {['ALL', 'Sitabuldi', 'Dharampeth', 'Sadar'].map((c) => (
                  <button
                    key={c}
                    type="button"
                    onClick={() => setCorridorFilter(c)}
                    className={`rounded-lg px-2 py-1 text-[10px] font-bold ${
                      corridorFilter === c ? 'bg-[#42A5F5] text-[#0B1420]' : 'bg-[#0B1420] text-[#A5B1BE]'
                    }`}
                  >
                    {c}
                  </button>
                ))}
              </div>
            </div>
            <div className="grid max-h-60 grid-cols-1 gap-2 overflow-y-auto pr-1 sm:grid-cols-2">
              {visibleZones.map((e) => (
                <button
                  key={e.zone.id}
                  type="button"
                  onClick={() => setSelectedId(e.zone.id)}
                  className={`rounded-xl border p-2.5 text-left transition ${
                    selected?.id === e.zone.id
                      ? 'border-[#B6FF35] bg-[#0B1420]'
                      : 'border-[#1F3A56] bg-[#0B1420]/60 hover:border-[#42A5F5]'
                  }`}
                >
                  <div className="truncate text-xs font-bold text-white">{e.zone.name}</div>
                  <div className="mt-1 flex items-center justify-between text-[10px]">
                    <span
                      className={
                        e.zone.isExplicitNoParking || e.zone.isBlocked
                          ? 'text-[#FF4D4D]'
                          : e.zone.isLegallyVerified
                          ? 'text-[#B6FF35]'
                          : 'text-[#FFD43B]'
                      }
                    >
                      {e.legalStatus}
                    </span>
                    <span className="text-[#A5B1BE]">{e.zone.reportedAvailable} open</span>
                  </div>
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* Rule Console */}
        <div className="space-y-4 lg:col-span-5">
          {selected && (
            <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
              <div className="flex items-center gap-2 text-sm font-extrabold text-white">
                <ShieldCheck className="h-4 w-4 text-[#B6FF35]" /> Official Rules Administration
              </div>
              <div className="mt-3 rounded-xl border border-[#1F3A56] bg-[#0B1420] p-3">
                <div className="text-xs font-extrabold text-white">{selected.name}</div>
                <div className="text-[10px] text-[#A5B1BE]">
                  {selected.corridor} • Authority Source: {selected.authoritySource}
                </div>
              </div>

              <div className="mt-3 grid grid-cols-3 gap-2 text-[11px] font-bold">
                <button
                  type="button"
                  disabled={!adminUnlocked}
                  onClick={() =>
                    onSaveRule(
                      selected.id,
                      { isLegallyVerified: !selected.isLegallyVerified },
                      auditReason,
                    )
                  }
                  className={`rounded-xl border py-2 ${
                    selected.isLegallyVerified
                      ? 'border-[#B6FF35] bg-[#B6FF35]/15 text-[#B6FF35]'
                      : 'border-[#1F3A56] bg-[#0B1420] text-[#A5B1BE]'
                  }`}
                >
                  {selected.isLegallyVerified ? '✓ Verified' : 'Unverified'}
                </button>
                <button
                  type="button"
                  disabled={!adminUnlocked}
                  onClick={() =>
                    onSaveRule(
                      selected.id,
                      { isExplicitNoParking: !selected.isExplicitNoParking },
                      auditReason,
                    )
                  }
                  className={`rounded-xl border py-2 ${
                    selected.isExplicitNoParking
                      ? 'border-[#FF4D4D] bg-[#FF4D4D]/20 text-[#FF4D4D]'
                      : 'border-[#1F3A56] bg-[#0B1420] text-[#A5B1BE]'
                  }`}
                >
                  No Parking
                </button>
                <button
                  type="button"
                  disabled={!adminUnlocked}
                  onClick={() =>
                    onSaveRule(selected.id, { isBlocked: !selected.isBlocked }, auditReason)
                  }
                  className={`rounded-xl border py-2 ${
                    selected.isBlocked
                      ? 'border-[#FF4D4D] bg-[#FF4D4D]/20 text-[#FF4D4D]'
                      : 'border-[#1F3A56] bg-[#0B1420] text-[#A5B1BE]'
                  }`}
                >
                  Blocked
                </button>
              </div>

              <div className="mt-3">
                <div className="mb-1.5 text-[11px] font-bold text-[#A5B1BE]">Allowed Vehicles</div>
                <div className="flex flex-wrap gap-1.5">
                  {(['CAR', 'MOTORCYCLE_SCOOTER', 'BICYCLE'] as VehicleCategory[]).map((v) => (
                    <button
                      key={v}
                      type="button"
                      disabled={!adminUnlocked}
                      onClick={() => toggleVehicle(v)}
                      className={`rounded-lg px-2.5 py-1 text-[10px] font-extrabold ${
                        selected.allowedVehicles.includes(v)
                          ? 'bg-[#B6FF35] text-[#0B1420]'
                          : 'bg-[#0B1420] text-[#A5B1BE]'
                      }`}
                    >
                      {v}
                    </button>
                  ))}
                </div>
              </div>

              <div className="mt-3">
                <label className="mb-1 block text-[11px] font-bold text-[#A5B1BE]">Audit Trail Reason</label>
                <input
                  value={auditReason}
                  onChange={(e) => setAuditReason(e.target.value)}
                  className="w-full rounded-xl border border-[#1F3A56] bg-[#0B1420] px-3 py-2 text-xs text-white"
                />
              </div>
            </div>
          )}

          {/* Crowd Moderation + Audit Trail */}
          <div className="rounded-2xl border border-[#1F3A56] bg-[#112438] p-4">
            <h4 className="mb-2 text-sm font-extrabold text-white">Moderation Queue & Audit Log</h4>
            <div className="max-h-44 space-y-1.5 overflow-y-auto pr-1">
              {reports.map((r) => (
                <div key={r.id} className="flex items-center justify-between gap-2 rounded-xl bg-[#0B1420] p-2.5 text-[11px]">
                  <div className="min-w-0">
                    <div className="truncate font-bold text-white">{r.zoneName}</div>
                    <div className="text-[10px] text-[#A5B1BE]">
                      {r.contributorType} • {r.reportedOpenSpaces} open • {r.status}
                    </div>
                  </div>
                  <div className="flex shrink-0 gap-1">
                    <button
                      type="button"
                      onClick={() => onConfirmReport(r.id)}
                      className="rounded bg-[#B6FF35]/15 px-2 py-0.5 text-[10px] font-bold text-[#B6FF35]"
                    >
                      Confirm
                    </button>
                    <button
                      type="button"
                      onClick={() => onDismissReport(r.id)}
                      className="rounded bg-[#FF4D4D]/15 px-2 py-0.5 text-[10px] font-bold text-[#FF4D4D]"
                    >
                      Dismiss
                    </button>
                  </div>
                </div>
              ))}
            </div>

            <div className="mt-3 border-t border-[#1F3A56] pt-2">
              <div className="mb-1 text-[10px] font-bold uppercase tracking-wider text-[#42A5F5]">
                Auditable Change History ({auditLogs.length})
              </div>
              <div className="max-h-28 space-y-1 overflow-y-auto text-[10px] text-[#A5B1BE]">
                {auditLogs.slice(0, 6).map((log) => (
                  <div key={log.id} className="rounded bg-[#0B1420] px-2 py-1">
                    <span className="font-bold text-white">{log.action}</span> → {log.target}: {log.reason}
                  </div>
                ))}
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
