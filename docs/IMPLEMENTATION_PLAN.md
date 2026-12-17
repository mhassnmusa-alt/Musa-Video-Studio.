# Implementation plan — Musa Video Studio

Developer / Product: موسى حسن موسى سليمان

## Requirements
- Persistent font library: import TTF/OTF and other supported font files into app-private storage.
- Numeric typography controls: family, size, weight, italic, color, outline, shadow, spacing, alignment and position.
- Subtitle import/edit: SRT, VTT, ASS/SSA and text; preserve timestamps; style presets; transitions; apply to selected cue or all.
- Video import and decoder capability checks with clear unsupported-format errors.
- Crop/transform: free crop, aspect presets, draggable preview and numeric offsets.
- Canvas sizes: landscape, portrait, square and custom ratios with repositioning.
- Watermark: alpha-preserving PNG/WebP overlays, size and X/Y controls; background removal requires a dedicated matting stage.
- Subtitle editor with standard baseline and manual position override.
- Export progress: elapsed time, ETA, percent to two decimals, cancellation and error reporting.
- Persistent projects, duplicate, split/delete, effects, image layers, music and source audio.
- Non-destructive editing: retain source media and edit instructions; render only on export.

## Exact requested AV1 preset values
- Donghua 1080p: scale=-2:1080:flags=lanczos; libsvtav1; preset 6; CRF 36; AAC 48k.
- Donghua 720p: scale=-2:720:flags=lanczos; libsvtav1; preset 6; CRF 38; AAC 48k.
- Anime 1080p: scale=-2:1080:flags=lanczos; libsvtav1; preset 6; CRF 38; AAC 48k.
- Anime 720p: scale=-2:720:flags=lanczos; libsvtav1; preset 6; CRF 40; AAC 48k.
- Custom: user-provided output height and CRF, same encoder/preset/audio settings.

## Parallel export design
Two-way and three-way modes must split by exact timeline duration, encode segments concurrently, then concatenate compatible segments and verify final duration/audio. Segment boundaries must be keyframe-safe. Running the full-file command multiple times is not parallel segment encoding.

## Critical encoder requirement
Android does not include FFmpeg or SVT-AV1 by default. A native FFmpeg build containing libsvtav1 for supported Android ABIs must be packaged and checked at runtime. If absent, show a clear error and never silently substitute another encoder. The initial app foundation does not yet execute FFmpeg exports or claim full editor functionality.

## Milestones
- M1: Android project foundation, Arabic RTL workspace, media pickers, subtitle text import/edit, project session controls.
- M2: persistent project model, media preview, subtitle parsing/rendering and font library.
- M3: crop/transform canvas, watermark compositing, timeline split/delete, audio/effects.
- M4: validated FFmpeg/SVT-AV1 integration, exact presets, progress/ETA/cancel, two-way/three-way segment export.
- M5: device testing, crash recovery, performance profiling, release APK and app icon.