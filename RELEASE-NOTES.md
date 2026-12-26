# Version 1.11 · English demo

The English Android remote builds from the source in android-remote. It includes Bluetooth Low Energy steering, arm and torso control, LED face presets, a visual sequence editor, and the timed A Question and a Bow dance preset.

## Install on Android

1. On the GitHub release page, expand **Assets** and download `Playtive-Robot-Remote-1.11-English.apk` on your phone. The `.sha256` file is provided for optional integrity checking.
2. Open the downloaded APK. Android may ask you to allow app installation from the browser or file manager that opened it. Follow the Android and Play Protect prompts for the installation.
3. Open **Robot Remote**. For hardware control, switch the robot to mode B, tap **Connect**, and grant **Nearby devices** access when prompted.

The APK requires Android 12 (API 31) or later and Bluetooth Low Energy. The English release has the package ID `io.github.derandr.playtiverobot` and installs alongside the original Playtive app and earlier development builds. A computer, USB cable, and camera are unnecessary for everyday Bluetooth control.

The signed APK was downloaded in Chrome and installed through the Android package installer on a Pixel 9 Pro XL running Android 17. The installed APK matched the release checksum. The English interface opened and loaded the 21-block dance preset. This installation check did not connect to or move the robot.

Android's developer verification requirements depend on the device and region. See the [official Android developer verification guide](https://developer.android.com/developer-verification) for rollout details.

## Build

Run `./gradlew :app:assembleRelease` in `android-remote` with JDK 17 and Android SDK 36. The downloadable APK is a separately signed release build. Future updates to this package use the same release signing key.

This is an independent educational technology demonstration. It is intended for learning and experimentation with the Playtive programmable robot. The original 2019 vendor APK is outside this project.
