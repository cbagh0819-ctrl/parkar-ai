# PARKAR AI — Map-First Smart Parking & Hybrid AI Navigation (`v3.0.0`)

> **"Find Parking. Navigate Smarter."**  
> Google Maps-style live parking discovery for **Car**, **Bike**, and **Cycle** across Nagpur (`Sitabuldi`, `Dharampeth`, `Sadar`), combining deterministic municipal legality verification, live polyline navigation, Google Routes / OSRM routing, ARCore fallback guidance, offline Room/WorkManager sync, and backend Gemini Vision & Sign Recognition.

---

## Try It Live (Zero-Download Interactive Judge Sandbox)

- **Live Hosted App & Municipal Console (GitHub Pages):** **[https://cbagh0819-ctrl.github.io/parkar-ai/](https://cbagh0819-ctrl.github.io/parkar-ai/)**
  - Interactive in-browser Phone Simulator (`Car` / `Bike` / `Cycle` legality engine, OpenStreetMap dark vector map, live OSRM street routes, AR compass heading scanner, Hindi/Marathi switcher, Shopkeeper updates) synced live to the Municipal Intelligence Dashboard (`docs/` + source in `judge_web/`).

---

## Demo Video

- **[Watch Edited 1080p Demo Video (`PARKAR_AI_Demo_Video.mp4`)](demo/PARKAR_AI_Demo_Video.mp4)** — 2m34s Full HD walkthrough with neural voice explanation (`en-IN-NeerjaNeural`) and burned-in captions ([SRT](demo/PARKAR_AI_Demo.srt) / [ASS](demo/PARKAR_AI_Demo.ass)).

---

## Screenshots

### Android Application (`screenshots/app/`)

| Map-First Home (`Car`) | Vehicle Switch (`Bike`) | Side-Lane Discovery Map | Live Turn-by-Turn Nav |
| :---: | :---: | :---: | :---: |
| <img src="screenshots/app/03_map_first_home_car.png" width="210" alt="Map-First Home Car" /> | <img src="screenshots/app/04_map_first_home_bike.png" width="210" alt="Map-First Home Bike" /> | <img src="screenshots/app/05_side_lane_discovery_map.png" width="210" alt="Side-Lane Discovery Map" /> | <img src="screenshots/app/06_live_navigation.png" width="210" alt="Live Navigation" /> |

| AR Street Scanner | Legal & AI Details | Gemini Vision & OCR | Profile & Multilingual |
| :---: | :---: | :---: | :---: |
| <img src="screenshots/app/07_ar_street_scanner.png" width="210" alt="AR Street Scanner" /> | <img src="screenshots/app/12_parking_zone_details.png" width="210" alt="Parking Zone Details" /> | <img src="screenshots/app/09_ai_vision_sign_ocr.png" width="210" alt="AI Parking and Sign Analysis" /> | <img src="screenshots/app/13_profile_settings.png" width="210" alt="Profile and Settings" /> |

| Onboarding | Permissions | Activity Hub | Community Updates | Shopkeeper Mode |
| :---: | :---: | :---: | :---: | :---: |
| <img src="screenshots/app/01_onboarding.png" width="165" alt="Onboarding" /> | <img src="screenshots/app/02_permissions.png" width="165" alt="Permissions" /> | <img src="screenshots/app/08_activity_hub.png" width="165" alt="Activity Hub" /> | <img src="screenshots/app/10_community_updates.png" width="165" alt="Community Updates" /> | <img src="screenshots/app/11_shopkeeper_mode.png" width="165" alt="Shopkeeper Mode" /> |

### Municipal Intelligence Dashboard (`screenshots/dashboard/`)

| City Parking Map & Official Rules Administration |
| :---: |
| <img src="screenshots/dashboard/01_municipal_overview_and_map.png" width="880" alt="PARKAR Municipal Intelligence Dashboard Overview and Map" /> |

| Corridor Side-Lane Utilization, Reports Moderation & Audit Trail |
| :---: |
| <img src="screenshots/dashboard/02_corridor_analytics_and_reports.png" width="880" alt="Corridor Side-Lane Utilization and Reports Moderation" /> |

- Full-page dashboard capture: [`03_municipal_dashboard_full.png`](screenshots/dashboard/03_municipal_dashboard_full.png)

---

## Folder Structure (`junction 2027/`)
- `android/` — Android Studio Jetpack Compose MVVM app (`Google Maps SDK + Compose`, `MapLibre` fallback, `ARCore`, `CameraX`, `FusedLocationProvider`, `Room`, `DataStore`, `WorkManager`, `Retrofit`).
- `backend/` — FastAPI + SQLAlchemy backend (`/api/v1/*`), Google Routes proxy, Gemini Vision / Sign / Occupancy Prediction services (`backend/app/ai/`), PyJWT RBAC, WebSocket broadcast.
- `municipal_dashboard/` — React + TypeScript + Tailwind `PARKAR MUNICIPAL INTELLIGENCE` admin console.
- `screenshots/` — Organized Android application (`screenshots/app/`) and Municipal Dashboard (`screenshots/dashboard/`) UI captures.
- `demo/` — Edited demo video (`PARKAR_AI_Demo_Video.mp4`), captions, and capture/render scripts.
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
