# PARKAR AI — API Keys & Secret Separation Guide

**CRITICAL SECURITY RULE**: Never commit `.env`, `secrets.properties`, `local.properties`, or real credentials into Git or paste them into code, logs, or README files. Keep separate credentials per Google/AI service:

---

## 1. Backend Keys (`.env` — Gitignored, Backend Only)
Copy `.env.example` to `.env` inside `junction 2027`:

| Variable | Provider / Scope | Where Used | Notes |
|---|---|---|---|
| `AI_PROVIDER` | `gemini` | FastAPI backend (`backend/app/ai/ai_provider.py`) | Supports Gemini Developer API (`generativelanguage.googleapis.com`) |
| `AI_PROVIDER_API_KEY` | Google AI Studio / Gemini API Key | FastAPI backend ONLY | **Never put in Android APK**. Powers `/api/v1/vision/analyze` and `/api/v1/vision/signs`. |
| `GEMINI_MODEL` | Active vision model (`gemini-3.5-flash-lite`) | Backend `ai_provider.py` | Verified active multimodal JSON endpoint |
| `GOOGLE_ROUTES_API_KEY` | Google Maps Platform Web Service Key | FastAPI backend (`routing_service.py`) | Calls `routes.googleapis.com/directions/v2:computeRoutes` (`DRIVE`, `TWO_WHEELER`, `BICYCLE`). Falls back cleanly to `OSRM_BASE_URL` or straight-line labeled approx when omitted. |
| `PARKAR_JWT_SECRET` | HS256 random secret (32+ chars) | FastAPI `services/auth.py` | Secures Driver / Shopkeeper / Admin JWT tokens |
| `DATABASE_URL` | PostgreSQL + PostGIS URI | FastAPI `database/session.py` | Defaults locally to SQLite if unset |

---

## 2. Android Maps SDK Key (`android/secrets.properties` — Gitignored)
Loaded automatically via Google Secrets Gradle Plugin (`2.0.1`) into `AndroidManifest.xml` (`${MAPS_ANDROID_API_KEY}`) and `BuildConfig.MAPS_ANDROID_API_KEY`:

1. Create an **Android-restricted** API key (`AIza...`) in Google Cloud Console with **Maps SDK for Android** enabled.
2. Restrict it strictly to:
   - Package name: `com.parkar.ai`
   - Debug SHA-1 fingerprint on this workstation: `5D:BF:C1:32:D2:FA:BD:40:6F:55:80:61:77:57:FC:CA:E6:AC:3B:EA`
3. Put `MAPS_ANDROID_API_KEY=<your_android_restricted_key>` inside `android/secrets.properties`.
4. When `MAPS_ANDROID_API_KEY` is blank, PARKAR AI seamlessly switches its interactive map view to OSM MapLibre / Offline Vector Street Canvas without crashing.
