# PARKAR AI — System Architecture (`v3.0.0`)

## 1. Map-First Discovery & Navigation Architecture
1. **Map-First Home & 5-Tab Shell (`ParkarRootApp.kt`, `HomeDashboardScreen`)**: Opens directly onto the interactive dark Google Maps SDK (with OSM MapLibre + Offline Vector fallback), displays blue live GPS location, 4-color markers (`Green` verified open, `Grey` verified unknown occupancy, `Yellow` unverified/stale, `Red` restricted/incompatible/full), `Car`/`Bike`/`Cycle` quick toggles, radius selector (`500m..10km`), expandable best recommendation panel, and 1-tap `Navigate`.
2. **Discovery & Section 8 Ranking (`ParkingDiscoveryManager.kt`, `ParkingRecommendationEngine.kt`)**:
   - Mandatory legal filter: only `LEGAL_VERIFIED`, vehicle-compatible, open-hours, non-blocked zones qualify; unverified alleys are shown separately (`unverifiedAlternatives`).
   - Exact ranking weights: `40% route distance + 25% freshness + 20% availability confidence + 10% lane accessibility + 5% source reliability`.
3. **Live Google Maps-Style Navigation (`LiveNavigationManager.kt`, `RouteTrackingManager.kt`, `NavigationForegroundService.kt`)**:
   - Battery-aware GPS policy (`LocationTracker.kt`): balanced ~7s/8m idle vs ~2.5s/2m foreground service during active navigation (`FOREGROUND_SERVICE_LOCATION`).
   - Exact polyline point-to-segment snapping, remaining distance strictly along route segments, GPS jitter suppression (`> 45m` over 2 samples triggers `"Rerouting..."`), and arrival geofence (`<= 25m` with reliable GPS accuracy).

## 2. Backend Hybrid AI & Routing Proxy (`backend/app/`)
- **`ai/ai_provider.py`**: Replaceable provider adapter (`GeminiAIProvider`) reading `AI_PROVIDER_API_KEY` from `.env` ONLY, enforcing rate limits, timeouts, JSON validation, and zero secret logging.
- **`ai/vision_service.py`, `sign_recognition.py`, `parking_prediction.py`, `side_lane_analysis.py`**: Compressed JPEG analysis (1024px max), consent & evidence deletion (`DELETE /api/v1/vision/observations/{id}`), `UNVERIFIED` fallback for unclear signs, and empirical historical baseline occupancy predictions labeled `PREDICTED`. AI outputs never modify authoritative `parking_rules`.
- **`services/routing_service.py`**: Uses backend-only `GOOGLE_ROUTES_API_KEY` (`v2:computeRoutes` with `X-Goog-FieldMask` & `45s` cache), falls back cleanly to configured OSRM or labeled straight-line distance approximation without disguising approximate distances as route distances.
- **`database/migrations/001_initial_postgis_schema.sql`**: 16 PostgreSQL + PostGIS tables (`cities` .. `ai_observations`, `predictions`, `audit_logs`).
