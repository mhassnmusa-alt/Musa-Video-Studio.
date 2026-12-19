# video M

**Developer:** موسى حسن موسى سليمان

Android video editor project using Kotlin, Jetpack Compose, Media3 and the FFmpegKit runtime.

## Implemented in the current development branch

- Arabic dark editor workspace and project list.
- Video import, playback preview, full-screen preview and timeline seeking.
- Persisted project settings and media references using Android SharedPreferences and persisted document permissions.
- Start/end trimming and timeline split markers.
- Exporting split markers as separate MP4 files.
- Output aspect ratios: original, 16:9, 9:16, 1:1, 4:3 and 21:9.
- Video zoom/crop and X/Y repositioning in the FFmpeg render pipeline.
- Subtitle import and burn-in path for SRT, WebVTT and ASS; ASS dialogue parsing is also supported in the preview.
- Imported font file is passed to the FFmpeg subtitles filter through a dedicated fonts directory.
- Logo overlay with size, opacity and X/Y placement; optional chroma-key removal for a selected uniform background color.
- One additional picture-in-picture video layer with size, opacity, position and looping during export.
- Image adjustments in the export pipeline: brightness, contrast, saturation, blur, sharpen and sepia.
- Playback speed, video fade-in/fade-out and corresponding audio tempo/fades.
- Original audio gain/mute and imported external music track mixing with separate volume.
- AV1 export profiles with a runtime check for the actual `libsvtav1` encoder.
- Export progress reporting and publishing output into the app's Movies folder.

## Known limitations — not a complete CapCut replacement yet

- The app has not been tested on a physical Android device in this workflow; successful GitHub Actions builds verify compilation only.
- Preview currently does not reproduce every FFmpeg export effect in real time; color effects and some render settings are applied during export. The overlay preview uses a separate playback surface synchronized approximately to the main timeline.
- Imported custom font family matching, Arabic shaping, subtitle outline/position and all ASS styling need device-level verification.
- Chroma-key background removal works only for a selected uniform color; it is not AI object/background segmentation and may remove similar colors in the logo.
- External music mixing, speed changes, fade timing, and multi-segment exports require real media-file tests on Android.
- Additional stacked video layers beyond the single overlay, animated keyframes, transitions between independent clips, advanced masks, AI background removal, motion tracking, stabilization, denoise, and a full multi-track timeline are not implemented yet.
- Project state is stored locally as editor settings and persisted media URIs; it is not yet a portable project package with copied source media.
- Parallel AV1 export is available only for the basic no-effects path; composition settings are rejected rather than silently ignored.

## Build

Use Android Studio with JDK 17 and run `:app:assembleDebug`. GitHub Actions builds this branch and `main`.
