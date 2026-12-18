# PARKAR AI — Map-First Smart Parking & Hybrid AI Navigation (`v3.0.0`)

> **"Find Parking. Navigate Smarter."**  
> Google Maps-style live parking discovery for **Car**, **Bike**, and **Cycle** across Nagpur (`Sitabuldi`, `Dharampeth`, `Sadar`), combining deterministic municipal legality verification, live polyline navigation, Google Routes / OSRM routing, ARCore fallback guidance, offline Room/WorkManager sync, and backend Gemini Vision & Sign Recognition.

---

## Folder Structure (`junction 2027/`)
- `android/` — Android Studio Jetpack Compose MVVM app (`Google Maps SDK + Compose`, `MapLibre` fallback, `ARCore`, `CameraX`, `FusedLocationProvider`, `Room`, `DataStore`, `WorkManager`, `Retrofit`).
- `backend/` — FastAPI + SQLAlchemy backend (`/api/v1/*`), Google Routes proxy, Gemini Vision / Sign / Occupancy Prediction services (`backend/app/ai/`), PyJWT RBAC, WebSocket broadcast.
- `municipal_dashboard/` — React + TypeScript + Tailwind `PARKAR MUNICIPAL INTELLIGENCE` admin console.
- `database/` — 16-table PostgreSQL + PostGIS schema & Nagpur demo seed scripts.
- `datasets/` — Clearly marked Nagpur `DEMO DATA` fixtures.
- `documentation/` — Setup guides for separated API keys, architecture, ARCore, field testing, and demos.
- `scripts/` — PowerShell helpers (`start_backend.ps1`, `start_dashboard.ps1`, `run_all_tests.ps1`, `build_apk.ps1`).

---

## Quick Start
1. **Configure Environment & Keys** (see [API_KEYS_GUIDE.md](documentation/API_KEYS_GUIDE.md)):
   - Backend `.env` (copied from `.env.example`, gitignored): `AI_PROVIDER=gemini`, `AI_PROVIDER_API_KEY=...`, optional `GOOGLE_ROUTES_API_KEY=...`.
   - Android `android/secrets.properties` (gitignored): `MAPS_ANDROID_API_KEY=...` restricted to package `com.parkar.ai`.
2. **Run Backend & Tests**:
   ```powershell
   .\.venv\Scripts\python.exe -m pytest backend\tests\test_backend.py -v
   .\.venv\Scripts\python.exe -m uvicorn backend.app.main:app --host 0.0.0.0 --port 8000 --reload
   ```
3. **Run Municipal Dashboard**:
   ```powershell
   cd municipal_dashboard
   npm run build
   npm run dev -- --port 5173
   ```
4. **Build Android APK & Unit Tests**:
   ```powershell
   cd android
   $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
   .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
   ```
5. **USB Physical Device Backend Link**:
   ```powershell
   adb reverse tcp:8000 tcp:8000
   adb install -r android\app\build\outputs\apk\debug\app-debug.apk
   ```
