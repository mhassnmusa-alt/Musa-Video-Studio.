# Musa Studio Complete — Standalone Android Editor

**Developer:** موسى حسن موسى سليمان

This branch is the clean standalone v2 workstream: `musa-studio-standalone`.

## Non-negotiable product rule
All editing, preview, project management, and rendering must run inside this Android application. It must not launch Termux, another editor, or an external encoder app. Media files may be selected through Android's system document picker; that is file access, not an external editing dependency.

## Architecture started
- Android Compose workspace and Media3 playback.
- Media3 Transformer/effect dependencies for in-process editing and rendering.
- DataStore dependency for app-private settings.
- A dedicated CI workflow builds this branch separately.

## Required features still under implementation
- Persistent multi-track timeline: trim, split, delete, reorder, crop, transform and transitions.
- Subtitle parsing/editing for SRT, ASS/SSA, VTT and text; font installation, numeric typography, preview and burn-in.
- Image/logo overlays, alpha-preserving watermark controls, audio/music tracks and effects.
- Persistent projects: create, save, reopen, duplicate and recover.
- Exact AV1 presets: Donghua 1080p CRF 36; Donghua 720p CRF 38; Anime 1080p CRF 38; Anime 720p CRF 40; custom; two-way and three-way concurrent segment encoding. SVT-AV1 preset 6, Lanczos scaling and AAC 48 kHz.
- Progress percentage to two decimals, elapsed time, ETA and cancellation.

## Important technical honesty
Media3 Transformer is an in-app Android editing/rendering foundation; it does not provide the requested SVT-AV1 encoder on its own. A separately compiled Android-native FFmpeg + SVT-AV1 runtime must be packaged inside this APK for the exact AV1 modes. Until that native runtime and the editor functions are implemented and tested, builds from this branch are development builds, not a completed editor.
