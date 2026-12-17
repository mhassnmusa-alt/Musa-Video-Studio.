# Musa Video Studio
**المطور والمنتج:** موسى حسن موسى سليمان

Clean rebuild branch: `fresh-rebuild`. Earlier experiments remain on `main`.

The new Android foundation contains Media3 preview, document-based media import, subtitle text import/editing, persistent font-file storage, a project list prototype, and a bundled FFmpegKit GPL runtime dependency. The AV1 export path uses the requested scale filter, libsvtav1, preset 6, CRF presets, AAC and 48k audio.

**Honest status:** FFmpegKit 6.0-2 is an archived upstream distribution and its prebuilt binaries may not contain `libsvtav1`. The app checks the encoder list and blocks AV1 export if it is absent. A custom Android FFmpeg build with SVT-AV1 for supported ABIs is needed to guarantee the requested codec. Parallel split/encode/concat is intentionally not faked: it needs keyframe-safe segment boundaries and audio timestamp handling. Timeline trim/split/delete, subtitle burn-in and styling, logo alpha matting, effects, durable project serialization, and accurate percentage/ETA remain future implementation stages.
