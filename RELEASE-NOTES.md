# Robot Remote 1.11 · English edition

[Download the signed APK](https://github.com/DerAndr/playtive-robot/releases/download/v1.11/Playtive-Robot-Remote-1.11-English.apk) · [Release files and SHA-256 checksum](https://github.com/DerAndr/playtive-robot/releases/tag/v1.11)

You’ll need Android 12 (API 31) or later and Bluetooth Low Energy. The phone controls the robot directly. The optional [camera experiment](README.md#build-the-remote-and-repeat-the-camera-experiment) uses separate debug builds and a computer.

## Install on Android

1. Download `Playtive-Robot-Remote-1.11-English.apk` on your phone. You can also find it under **Assets** on the release page.
2. Open the APK and follow the Android installer and Play Protect prompts. Android may ask for permission to install apps from your browser or file manager.
3. Switch the robot to **B**. Open **Robot Remote**, tap **Connect** and grant **Nearby devices** access when prompted.

The release package is `io.github.derandr.playtiverobot`. It can sit alongside the original Playtive app and the development builds.

## Try a program

Open **Program** and select **A Question and a Bow** to see how the 21 blocks fit together. Change a duration or reorder the moves. When the robot has room to move, tap **Run**.

## Installation test

I downloaded the signed APK in Chrome and installed it on a Pixel 9 Pro XL running Android 17. The installed APK matched the release checksum. I verified that the English interface opened and loaded the dance preset. This check covered installation and the editor only.

Android developer verification requirements vary by device and region. See the [Android developer verification guide](https://developer.android.com/developer-verification).

## Build from source

With JDK 17 and Android SDK 36 installed, run `./gradlew :app:assembleRelease` from `android-remote`. The published APK is signed separately with the project’s release key.

This independent app is an educational demonstration for people experimenting with the Playtive programmable robot.
