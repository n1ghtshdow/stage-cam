# Changelog

## 1.3.0

- Added a 30 FPS default camera limit that skips world preparation and rendering between captures.
- Added reusable independent camera render targets, resolution presets and custom dimensions, and Fit, Fill and Stretch presentation.
- Kept server Title, Subtitle, Action Bar and Boss Bar settings. Active overlays use vanilla timing and resource-pack glyphs even between camera world passes.
- Added camera-only particle, cloud, entity range and shadow settings.
- Added optional OBS WebSocket 5 integration for source visibility and program scene switching, with authentication, reconnection, scene/source lookup and manual visibility checks.
- Added window geometry persistence, frameless modes, always on top and a stable capture title.
- Persisted Follow and FOV in the existing camera files and added a settings screen through F8 and optional Mod Menu, with English and Russian labels.
- Added `/stagecamstats` and a reproducible performance comparison procedure.

Supported game version remains Minecraft 26.2 on Fabric with Java 25.
