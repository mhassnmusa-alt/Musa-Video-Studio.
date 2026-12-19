# video M

**Developer:** موسى حسن موسى سليمان

Android video editor built with Kotlin, Jetpack Compose, Media3 and the FFmpegKit runtime already referenced by the project.

## Current phase — video-m-editor-phase1
- Arabic dark editor workspace and project list.
- Video import and Media3 playback preview.
- Full-screen playback preview.
- Preview-only video zoom/crop and X/Y repositioning controls.
- Subtitle file import and basic SRT/VTT-style cue preview.
- Logo import with preview size and X/Y position controls.
- Timeline seek, trim markers, aspect-ratio selection and split markers.
- AV1 export profiles remain guarded by a runtime check for the actual `libsvtav1` encoder.

## Important limitations — not yet a complete CapCut replacement
The current editing adjustments for crop/reposition and logo placement are preview-only; they are not yet included in the export render graph. Font selection is not yet connected to subtitle rendering. Subtitle burn-in, audio tracks/mixing, transitions, effects, background removal, multi-layer timeline editing, persistent full project state, and verified 2-/3-way segmented export still require implementation and device testing. The repository must not be described as complete until those features are implemented and tested.

## Build
Use Android Studio with JDK 17 and build `:app:assembleDebug`. GitHub Actions builds this branch as well as `main`.
