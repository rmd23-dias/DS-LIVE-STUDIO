# DS LIVE STUDIO

Android live-production studio by **DS GAME – RMD**.

## Current Android development build: 0.7.1

### Implemented in source
- CameraX local camera preview with front/back switching.
- Scene controls for HOST, ARENA, VS PLAYER, MATCH, break, and results.
- Player photo/name overlay and hide-overlay control.
- Local player profile and match list stored on the Fold3.
- Select a saved match and load its player names/photos into the broadcast overlay.
- Two independent remote preview slots (CAMERA 2 and CAMERA 3) over the local Wi-Fi.
- Camera readiness check based on recent received frames, not only a remembered connection flag.
- Reconnect attempts for remote sources and fallback to the other remote source in REMOTE_SINGLE layout.
- Pre-live warning when Fold3 or either remote camera is not ready; operator can inspect cameras or explicitly continue with available sources.
- Adaptive DeX side-panel widths and fixed 16:9 program output.
- Existing RTMP encoder and local recording features retained.

### iPhone companion sender added
- Native SwiftUI iPhone sender source is now in `ios/DSCameraSender`.
- It uses AVFoundation for camera capture and Network.framework for a local TCP HTTP server.
- It exposes `GET /health` and `GET /snapshot` on port 8765, matching the existing studio receiver protocol.
- It provides a live camera preview, front/back camera switching, and a visible LAN address.
- Build instructions are in `ios/DSCameraSender/README.md` (Xcode 15+ and XcodeGen required).

### Use a phone as CAMERA 2 or CAMERA 3
- Android: install the DS LIVE STUDIO APK on the spare Android phone, open it, tap KAMERA HP INI, allow camera access, and copy the displayed LAN IP.
- iPhone: build and run DS CAMERA from ios/DSCameraSender, tap MULAI KAMERA, allow Camera and Local Network access, and copy the displayed LAN IP.
- In the Fold3 studio, connect CAMERA 2 or CAMERA 3 and enter that phone's IP. Port 8765 is filled in by the studio.
- To change brands later, stop the old sender, start the new phone's sender, and replace the IP in the same camera slot.

### Remote camera sender compatibility
The Android receiver expects each remote device to provide a JPEG snapshot endpoint:
- Same local Wi-Fi network as the Fold3.
- http://DEVICE_IP:8765/snapshot
- HTTP response must be a fresh image/jpeg frame.

The built-in KAMERA HP INI sender is for an Android companion device. A native iPhone sender source has now been added and implements the same /snapshot endpoint. However, the iPhone app has not yet been built with Xcode or tested on a physical iPhone; do not treat iPhone camera support as verified until that test succeeds. The two receiver slots are implemented, so the intended setup is Android + iPhone or two iPhones, one source per slot.

### Not yet verified / remaining
- Build and runtime verification of this development revision.
- Compatible iPhone sender application and two-iPhone end-to-end test.
- QR-based pairing.
- Camera battery telemetry and detailed Wi-Fi signal/bitrate metrics (the app can currently detect fresh/stale video frames).
- Full automated scene switching for every camera failure case.
- Physical Samsung DeX and YouTube private-stream test.

## Build APK
Open the Actions tab and select the latest successful Build DS LIVE STUDIO APK workflow run. Download artifact DS-LIVE-STUDIO-debug.

## Target
Android 8.0+; primary control device: Samsung Galaxy Z Fold3 with Samsung DeX. No paid VPS is required for the direct YouTube RTMP workflow.
