# Musa Video Studio

**Developer:** موسى حسن موسى سليمان

An Android video-editing project built with Kotlin, Jetpack Compose and Media3. The current branch contains a new Arabic RTL editor workspace, media preview, a horizontal timeline/scrubber, subtitle text import and preview, font/logo file selection, crop/aspect controls, split markers, project list, and the seven requested AV1 export profiles.

## Build
Open in Android Studio with JDK 17 and run the `:app` configuration. GitHub Actions builds a debug APK on pushes to `main`.

## Honest implementation status
This is an incremental editor build, not yet a finished CapCut-equivalent application. Media3 provides playback/preview. The current build does **not** yet bundle an FFmpeg executable with `libsvtav1`; export therefore performs a prerequisite check and does not create a fake/partial output or silently substitute another codec.

The next engine milestone is to build and bundle FFmpeg + SVT-AV1 for Android ABIs, then implement validated render graphs for trims, aspect ratios, subtitle burn-in, fonts, alpha-preserving logo overlays, transitions, and two-/three-way segmented encoding with concat and audio/timestamp verification.

## Requested AV1 profiles
- Donghua 1080p: `scale=-2:1080:flags=lanczos`, `libsvtav1`, preset 6, CRF 36, AAC 48k.
- Donghua 720p: `scale=-2:720:flags=lanczos`, preset 6, CRF 38, AAC 48k.
- Anime 1080p: `scale=-2:1080:flags=lanczos`, preset 6, CRF 38, AAC 48k.
- Anime 720p: `scale=-2:720:flags=lanczos`, preset 6, CRF 40, AAC 48k.
- Custom: user-selected output height and CRF.
- Parallel 2-way and 3-way: requested UI profiles; segmented encode/concat engine remains a required next milestone.

## App identity
Name: Musa Video Studio  
Developer: موسى حسن موسى سليمان  
Visual direction: white full moon in a deep blue night sky.
