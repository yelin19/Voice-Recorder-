# Video Splitter

Replaces the previous voice-recorder app with the Android video splitter implementation supplied in the [Google Drive source folder](https://drive.google.com/drive/folders/1O3LBRue1WdGTb1vJE_76dVpVlj6-kf2W).

## Features

- Select a video using Android's document picker.
- Split it into sequential clips of up to 240 seconds (`part_001.mp4`, `part_002.mp4`, …).
- Scale portrait and landscape video so its shorter side is 544 pixels, preserving aspect ratio.
- Encode H.264 video and AAC audio, targeting about 39 MB per four-minute clip.
- Check each encoded part before saving; if it exceeds 43,000,000 bytes, retry with a lower video bitrate up to three times. Oversized parts are not saved if they still exceed the cap.
- Save clips to `Movies/VideoSplitter` in the device's Movies library.

Shorter final clips use a higher computed bitrate up to the app's configured maximum. Retry performance and codec support depend on the phone's MediaCodec implementation.

## Build

```sh
./gradlew testDebugUnitTest assembleRelease
```

The app uses AndroidX Media3 Transformer (hardware H.264/AAC via MediaCodec). No FFmpeg dependency.

## Source

The main activity, manifest, and app requirements are adapted from the user's Drive folder. The Android application ID is retained from the prior repository so the new app keeps its existing package identity.
