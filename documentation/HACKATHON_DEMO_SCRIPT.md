# Hackathon Demonstration Script (3–4 Minutes)

1. **Hook (30s)**: Highlight peak-hour main-road parking congestion in Sitabuldi, Dharampeth, and Sadar while adjacent side lanes remain hidden and empty.
2. **Android Walkthrough (90s)**:
   - Open **PARKAR AI** -> Select Vehicle (`Car` / `Two-Wheeler` / `Bicycle`, persisted via DataStore) -> Open **AR Street Scanner**.
   - Demonstrate live GPS + Compass bearing cone matching mapped side-lane entrances (zero fabricated camera AI) and switch to **Parking Result** (`LEGAL_VERIFIED` green vs `Market Cutout Alley — UNVERIFIED` yellow vs `Two-Wheeler Only` red).
   - Open **Side-Lane Discovery Map** (MapLibre + filter chips + search + legend) and **AR Navigation** (3D `#B6FF24` arrow pointing toward destination entrance + Map fallback).
3. **Shopkeeper & Offline Resilience (45s)**:
   - Open **Shopkeeper Mode**, step through selecting bay, capturing a live CameraX photo (evidence only), setting open bays, and submitting -> inspect **Community Updates** timestamp & 15-minute `STALE` guardrails -> tap **I Parked Here** & **Parking History**.
4. **Municipal Intelligence Dashboard (45s)**:
   - Open **PARKAR MUNICIPAL INTELLIGENCE**, point out the visible **DEMO DATA** banner, filter by corridor/date, sign in as `admin@parkar.local` (JWT RBAC), approve a community report or update a zone's permitted hours, and export the live CSV audit report.
