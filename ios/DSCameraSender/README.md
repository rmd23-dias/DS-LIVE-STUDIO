# DS CAMERA — iPhone sender

A native iOS companion app for DS LIVE STUDIO. It serves the latest camera JPEG on the same LAN protocol already used by the Android studio receiver.

## Build
1. Install Xcode 15 or newer on a Mac.
2. Install XcodeGen (brew install xcodegen).
3. From this folder run: xcodegen generate
4. Open DSCameraSender.xcodeproj, select an iPhone, set your Apple Developer signing team, and build/run.

## Use
1. Connect the iPhone and Fold3 to the same Wi-Fi network (avoid guest Wi-Fi/client isolation).
2. Open DS CAMERA on iPhone and tap MULAI KAMERA.
3. Allow Camera and Local Network access.
4. Copy the displayed iPhone IP address.
5. In DS LIVE STUDIO tap CAMERA 2 or CAMERA 3 and enter that IP (port 8765 is automatic).
6. The studio should show a fresh camera frame; check camera readiness before going live.

## Protocol
- GET /health returns DS CAMERA READY.
- GET /snapshot returns image/jpeg, no-store.
- TCP port 8765, same Wi-Fi LAN.
- Approximately 10 JPEG frames per second at 640x480; this is a lightweight preview sender, not a high-bitrate video transport.

## Notes
- This folder is an iOS source project. It is not included in the Android APK.
- iPhone build, camera permission, Local Network permission, Wi-Fi reachability and end-to-end studio decoding still require a real Mac/Xcode and iPhone test.
- For long unattended use, iOS may suspend background activity. Keep DS CAMERA in the foreground and prevent the iPhone from auto-locking during the broadcast.
