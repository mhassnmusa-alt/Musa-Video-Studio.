# All video

**Developer:** موسى حسن موسى سليمان

A new standalone Android video editor project with a distinct application identity and a CapCut-inspired editing workspace.

## Required editing scope
- Multi-track timeline for video, audio, image, text, subtitles and overlays.
- Frame-accurate preview, trim, split, reorder, crop, aspect ratios, transitions, speed and effects.
- Subtitle import/edit for SRT, ASS, SSA and VTT, font import from device, and real subtitle burn-in.
- Logo/image overlays, opacity/position/scale/animation and high-quality background removal with edge refinement.
- Persistent project save/restore, undo/redo, export progress and output management.

## Encoding compatibility contract
Do not change the established AV1 export method or its presets:
- Donghua 1080p: SVT-AV1, preset 6, CRF 36.
- Donghua 720p: SVT-AV1, preset 6, CRF 38.
- Anime 1080p: SVT-AV1, preset 6, CRF 38.
- Anime 720p: SVT-AV1, preset 6, CRF 40.
- Custom resolution/CRF.
- Parallel 2-part and 3-part encode followed by verified concat.
- AAC 128 kbps, 48 kHz.

## Verification policy
A feature is complete only after it is connected to the project model, preview and render pipeline and tested with a real exported file. UI controls alone are not completion. The current source is a starting point and is not yet a finished CapCut-equivalent editor. FFmpeg/SVT-AV1 availability and every render filter must be verified on Android before claiming successful export.

## Build
Android Studio, JDK 17. GitHub Actions builds a debug APK on pushes to `main` and `all-video-studio`.
