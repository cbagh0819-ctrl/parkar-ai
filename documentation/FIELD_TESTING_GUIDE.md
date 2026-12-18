# Field Testing & Calibration Guide (Nagpur Pilot)

1. **Pre-Flight Check**:
   - Verify GPS accuracy is `<= 25m` outdoors before relying on AR bearing alignment. If accuracy is poor or indoors, use Map Pin mode (`Pin Location` button on Side-Lane Discovery Map).
   - Tap **Calibrate** inside **AR Street Scanner** and wave the phone in a figure-8 motion whenever compass accuracy drops (`LOW_NEEDS_FIGURE_8`).
2. **Safety Protocol**:
   - Never operate the AR scanner while driving. Speeds `> 2.2 m/s` trigger an automatic safety warning banner in the scanner HUD.
3. **Verifying AR vs Fallback**:
   - On ARCore-supported devices, confirm live AR camera frames render with the `#B6FF24` OpenGL ES 2.0 directional arrow.
   - On emulators or unsupported phones, confirm smooth CameraX preview or Map fallback without crashes.
4. **Replacing Demo Fixtures**:
   - Update official parking zones and permissions via JWT Admin authentication on the Municipal Dashboard (`/api/v1/municipal/rules/{zone_id}`) or replace `datasets/nagpur_demo_fixtures.json` before city-wide deployment.
