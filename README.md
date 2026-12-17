# Musa Video Studio
**Developer & Product:** موسى حسن موسى سليمان

Android video-editing application foundation built with Kotlin and Jetpack Compose.

## Build
Open this repository in Android Studio (JDK 17), allow Gradle sync, then run the `:app` configuration.

## Current foundation
- Arabic RTL Compose interface and project workspace
- Android Storage Access Framework import pickers for video, subtitles, fonts, audio, and images
- Editable subtitle text and SRT cue parsing
- Per-project settings and duplicate-project action
- Export preset definitions matching the requested AV1 parameters

## Important implementation note
The requested `libsvtav1` encoder is not part of Android's standard media stack. A compatible FFmpeg build containing **libsvtav1** must be bundled for the exact AV1 commands to execute on-device. The app must verify encoder availability before starting export; it must never silently substitute another codec. Parallel segment encoding also requires a segment/mux pipeline and validation for audio, timestamps, and keyframes.

This repository is the first buildable application foundation, not a claim that every advanced editing/export feature is already complete.
