# Robot Remote 1.13

[Download the signed APK](https://github.com/DerAndr/playtive-robot/releases/download/v1.13/Playtive-Robot-Remote-1.13.apk) · [SHA-256 checksum](https://github.com/DerAndr/playtive-robot/releases/download/v1.13/Playtive-Robot-Remote-1.13.apk.sha256)

One APK includes English, German and Russian. Tap the globe in the top right to change the language. The app remembers your choice.

## Install on a phone or tablet

1. Use Android 11 or later with Bluetooth Low Energy. Download and open `Playtive-Robot-Remote-1.13.apk`. Follow the Android installer prompts.
2. Set the robot’s switch to **B**. Open the remote and tap **Connect**.
3. On Android 12 or later, allow access to nearby devices. On Android 11, turn on Location and allow location access while using the app so Bluetooth can find the robot. The app does not read coordinates.

The package ID is `io.github.derandr.playtiverobot`. Version 1.13 uses the same signing certificate as 1.11.

## Voice and dance

**Voice** plays six short phrases in the selected language. Tap a phrase again to stop it. **Dance** offers Robot Disco, Toy Parade and Space Waltz. Press **Listen** to hear a track without connecting the robot. Both features play audio on the phone or tablet and work offline.

To start a dance, connect the robot and place it on the floor with space to move. Choose a dance and tap **Dance**. The music switch controls the soundtrack during the dance. **Stop** ends the movement and music together. The editable **A Question and a Bow** sequence is still available in **Program**.

## Verification and build

The signed APK was installed on a Fire HD 8 running Fire OS 8. Checks covered language switching, spoken greetings, program localization and language persistence after restarting. Dance timing and stop behavior were checked with simulated robot output. Physical movement was not verified for this release.

Build with JDK 17 and Android SDK 36 by running `./gradlew :app:assembleRelease` from `android-remote`. The published APK is signed separately with the project’s release key. The [camera experiment](https://github.com/DerAndr/playtive-robot#build-the-remote-and-repeat-the-camera-experiment) uses separate debug builds.

This independent app is an educational demonstration for people experimenting with the Playtive programmable robot.
