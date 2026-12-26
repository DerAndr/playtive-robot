# Playtive Robot Remote

An independent Android controller for a Playtive programmable toy robot. This project grew out of getting a 2019 companion app running on a Google Pixel and then building a controller we could change.


**Educational technology demonstration.** This is an independent project intended for learning and experimentation with a Playtive programmable robot.

In Codex, **Astra 6.3** planned the work, the **Lunas** wrote the code and **Sol** reviewed it.


## Android remote

The remote controls movement, turning, arms, torso and LED expressions over Bluetooth Low Energy. The program editor lets you assemble timed blocks, drag them into order and run the sequence. **Circle & Arms** and **A Question and a Bow** are built-in examples.

[Download the signed English APK](https://github.com/DerAndr/playtive-robot/releases/latest) and see the [Android installation instructions](RELEASE-NOTES.md). The release requires Android 12 or later and Bluetooth Low Energy.

Set the toy to mode B, open the remote, and connect to BLE_ROBOT. The Android project requires Android SDK 36 and JDK 17. To build the debug app from the android-remote directory:

    ./gradlew :app:assembleDebug

The app resources and program editor are in English. The debug build uses the development package required by the calibration scripts.

The Android dance preset is a timed reconstruction of the filmed choreography. It runs locally on the phone at speed 2 and lasts 18.6 seconds.

## Camera calibration

The camera experiment is a separate Android app plus a small Python controller on the computer. Put the Pixel on a fixed tripod, connect it via USB, grant camera and Bluetooth access, and place the supplied 40 mm marker flat on the robot with the arrow facing forward.

Build the second debug app from the camera-companion directory:

    ./gradlew :app:assembleDebug

Install both debug apps with Android Studio or ADB. Open the **Robot Calibration** companion and allow its camera and nearby-device permissions. On the computer, with ADB on your PATH and one USB Android device connected:

    cd calibration-tools
    python -m pip install -r requirements.txt
    python calibrate.py inspect
    python calibrate.py square --side-mm 60
    python circle_and_arms.py --runs 2 --torso

The phone captures frames and sends short Bluetooth commands. The Python controller uses OpenCV to locate the marker, estimates planar position and heading, and adjusts subsequent pulses. A stop command follows each movement. The stationary marker preview is checked before motion starts. Press **Stop** in the companion to disarm it.

In two documented 60 mm square runs with arm and torso gestures, the camera-estimated final offsets were 4.7 mm and 4.2 mm. These measurements describe this toy, floor and camera setup.

## Original app and replay evidence

The original Play Store app is **Programmable Robot**, package com.ihunuo.hmrobot. Its listing shows August 13, 2019 as the last update. A locally inspected copy reported version 1.0.2 and target API 28. The rebuilt controller is an independent app. English controller screenshots are from a separate replay build.

- [Original listing on Google Play](https://play.google.com/store/apps/details?id=com.ihunuo.hmrobot&hl=en)
- [Technical walkthrough and dance video](https://derandr.github.io/playtive-robot/)
- [Example prompts](docs/prompts.md)
- [Dance commands](docs/assets/dance-commands.json)

The walkthrough source is in [docs](docs/) and can also be opened locally.
