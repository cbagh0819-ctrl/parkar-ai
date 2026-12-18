# ARCore Device Tracking & Fallback Guide

1. **Zero Cloud AI Dependency**: Standard ARCore tracking, rendering, and local OpenGL ES 2.0 3D directional arrows work without any Google Cloud AI or VPS keys.
2. **Compatibility Verification (`ARSessionManager.kt`)**:
   - Checks `ArCoreApk.getInstance().checkAvailability(context)`.
   - When ARCore is installed and supported, `ARSessionManager` owns the camera session exclusively and renders live camera background + 3D green arrow via `ArDirectionGlSurfaceView`.
   - When unsupported or paused (`UNSUPPORTED_DEVICE`, `SUPPORTED_NEEDS_INSTALL`), `ARFallbackManager.kt` degrades gracefully to CameraX `PreviewView` + screen-space compass arrows or `DarkStreetMapCanvas` / MapLibre street navigation without crashing.
3. **Optional Map Tiles & OSRM Routing**:
   - Configure `TILE_SERVER_URL` and `OSRM_BASE_URL` in `.env` for production deployments instead of public demo endpoints.
