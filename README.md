# Musa Video Studio

**Developer:** موسى حسن موسى سليمان

A standalone Android video editor. Media import, preview, editing, rendering and export are designed to run inside the application process using bundled native media libraries. The app must not launch Termux or another editor.

## Build
Open in Android Studio with JDK 17 and run `:app:assembleDebug`. GitHub Actions builds APKs for pushed branches.

## Rebuild branch
The `rebuild/standalone-editor` branch introduces a project edit-decision-list model, an FFmpeg render graph, an in-app render service, and SRT/VTT-to-ASS conversion for subtitle burn-in. These are foundational engine components; they are not yet fully connected to the editor interface.

## AV1 target profiles
- Donghua 1080p: SVT-AV1 preset 6, CRF 36, AAC 48k.
- Donghua 720p: SVT-AV1 preset 6, CRF 38, AAC 48k.
- Anime 1080p: SVT-AV1 preset 6, CRF 38, AAC 48k.
- Anime 720p: SVT-AV1 preset 6, CRF 40, AAC 48k.
- Custom height and CRF.
- Two-way and three-way parallel encoding, followed by validated concatenation.

## Required remaining work
Connect the project model to persistent project storage and the timeline UI; add font-file registration for libass; implement split exports, transitions, multi-track audio, and a bundled on-device background segmentation model; then test real media files on supported Android devices. A successful Gradle build alone does not certify runtime codec support or a working export.
