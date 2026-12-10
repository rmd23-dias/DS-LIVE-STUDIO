# DS LIVE STUDIO

Android studio app by **DS GAME – RMD**.

## Current build (0.2.0)
- Live camera preview (front/back switch)
- Local MP4 recording to Movies/DS Live Studio
- Requests FHD quality first, then falls back to HD/SD when unsupported
- Dark touch-friendly dashboard

## Build APK
Open the **Actions** tab. The workflow builds a debug APK on every push to `main`. When it completes, download the artifact named `DS-LIVE-STUDIO-debug` from the workflow run.

## Device target
Designed for Android 8.0+ and adaptive phone/foldable layouts. Test on Samsung Galaxy A52s 5G and Galaxy Z Fold3.

## Not implemented yet
RTMP live streaming, Android screen capture, USB UVC HDMI capture, scene switching, overlays, and audio mixer are future milestones. FHD recording/streaming depends on device encoder, temperature, and available resources.
