# Video Splitter

Replaces the previous voice-recorder app with the Android video splitter implementation supplied in the [Google Drive source folder](https://drive.google.com/drive/folders/1O3LBRue1WdGTb1vJE_76dVpVlj6-kf2W).

## Features

- Select a video using Android's document picker.
- Split it into sequential clips of up to 240 seconds (`part_001.mp4`, `part_002.mp4`, …).
- Scale portrait and landscape video so its shorter side is 720 pixels, preserving aspect ratio.
- Encode H.264 video and AAC audio, targeting about 41 MB per four-minute clip and setting an FFmpeg VBV maximum rate to leave margin below 43 MB.
- Save clips to `Movies/VideoSplitter` in the device's Movies library.

The bitrate limit is an encoding target, not a mathematical hard file-size ceiling: container overhead, audio, and device encoder behavior can cause small variations. Shorter final clips use a higher computed bitrate up to the app's configured maximum.

## Build

```sh
./gradlew assembleDebug
```

The app uses the maintained LGPL FFmpegKit-compatible `dev.ffmpegkit-maintained:ffmpeg-kit-full:7.1.6` Android artifact from Maven Central and Android's hardware `h264_mediacodec` encoder. It intentionally does not use the GPL-only x264 artifact.

## Source

The main activity, manifest, and app requirements are adapted from the user's Drive folder. The Android application ID is retained from the prior repository so the new app keeps its existing package identity.
