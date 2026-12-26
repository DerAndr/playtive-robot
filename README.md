# Playtive Robot Remote

My kid got a Playtive robot as a gift. Its 2019 Android app wouldn’t run on my Pixel. With Codex, I got the original app working, then built a Bluetooth remote that lets my kid program the robot with blocks.

## Watch on YouTube

<p>
  <a href="https://youtu.be/96Pru82UlwY"><img src="docs/assets/youtube-robot-story.jpg" width="75%" alt="Watch How I Rebuilt My Son’s Robot App With Codex on YouTube"></a><a href="https://www.youtube.com/shorts/5iKBnXJ6FOE"><img src="docs/assets/youtube-robot-dance.jpg" width="24%" alt="Watch the robot dance from the front and above on YouTube Shorts"></a>
</p>

[The full story — rebuilding the app with Codex](https://youtu.be/96Pru82UlwY) · [The dance — A Question and a Bow](https://www.youtube.com/shorts/5iKBnXJ6FOE)

## Setting up the robot for your child?

**[Open the step-by-step guide on your Android phone or tablet](https://derandr.github.io/playtive-robot/start/)**

If you’re reading this on a computer, scan the code with your phone’s camera. Tap the link, then **Download Robot Remote**. You don’t need a GitHub account.

<a href="https://derandr.github.io/playtive-robot/start/"><img src="docs/start/setup-qr.png" width="185" height="185" alt="Scan to open the setup guide for parents"></a>

[Print the parent guide (PDF, English / Deutsch)](https://derandr.github.io/playtive-robot/start/parent-guide.pdf)

## Downloads and project links

[Get the latest Android app](https://derandr.github.io/playtive-robot/start/) · [Latest release](https://github.com/DerAndr/playtive-robot/releases/latest) · [Watch the demos](https://derandr.github.io/playtive-robot/#four-panel) · [Example prompts](docs/prompts.md)

This independent project is an educational demonstration for people who want to experiment with a Playtive programmable robot.

## Try the remote

Use a phone or tablet with Android 11 or later and Bluetooth Low Energy. Tap the globe to switch between English, Deutsch and Русский. The interface and spoken phrases change together, and the app remembers your choice.

1. Install the signed APK and set the robot’s switch to **B**.
2. Open **Robot Remote**, tap **Connect** and allow access to nearby devices. On Android 11, allow location access while using the app for Bluetooth scanning. The robot advertises as `BLE_ROBOT`.
3. On **Remote**, drive the robot, open its arms or raise its torso. On **Face**, choose an LED expression.
4. On **Program**, add blocks, drag them into order and tap **Run**. Start with **Circle & Arms** or **A Question and a Bow**.
5. Tap **Voice** to play one of six greetings and prompts through the device speaker. Tap again to stop.
6. In **Dance**, choose **Robot Disco**, **Toy Parade** or **Space Waltz**. Tap **Listen** to preview the music offline. Give the robot room on the floor, then tap **Dance**. **Stop** ends both the movement and the music.

The [dance](https://derandr.github.io/playtive-robot/#dance) started with a question. If GPT had this robot’s body and could communicate only through dance, how would it show another species who it was? The robot looks around, comes closer, backs up a little and bows. You can edit all [21 blocks](docs/assets/dance-commands.json). The preset runs at speed 2 for 18.6 seconds using fixed timings.

## How the robot found its way back

Two turns of the same duration gave different results. I put a Pixel on a tripod and attached a printed ArUco marker to the robot. The phone sent images to a computer over USB. OpenCV estimated the robot’s position and heading after each move so the controller could adjust the next command.

On two runs around a 60 mm square, the camera measured final offsets of **4.7 mm** and **4.2 mm** after the arm and torso movements. These figures describe this robot, floor and camera setup. [See the setup](https://derandr.github.io/playtive-robot/#calibration) or [inspect the measurements](docs/assets/measured-results.json).

## Build the remote and repeat the camera experiment

Use JDK 17 and Android SDK 36. For the remote alone, build the first project. For the full camera demo, install both debug builds. The `circle_and_arms.py` script reads the arm direction setting from the debug remote (`app.robotremote`). The signed release uses a different package ID.

From the repository root, run these commands. On Windows, use `.\gradlew.bat` in place of `./gradlew`.

```sh
cd android-remote
./gradlew :app:assembleDebug
cd ../camera-companion
./gradlew :app:assembleDebug
cd ..
```

1. Install the debug apps with Android Studio or ADB. Open the debug remote, allow nearby devices and check **Swap arm directions**. Toggle it once and back to save your choice before the first full demo.
2. Print the [40 mm marker](docs/assets/marker-40mm.pdf) at actual size. Fix it flat on the robot with the arrow pointing forward. Set the robot to **B**.
3. Mount the phone above the route. Enable USB debugging, connect the phone to your computer and authorize it. Make sure `adb` is on your PATH and one USB device is connected.
4. Open **Robot Calibration** and grant camera and nearby-device permissions. Keep the marker visible throughout the route.

From the repository root, install the Python dependencies and check the marker while the robot is stationary.

```sh
cd calibration-tools
python -m pip install -r requirements.txt
python calibrate.py inspect
```

Once the marker is detected and the floor is clear, choose a motion test. The first command drives a square. The second runs the route twice and adds arm and torso movements. Tap **Stop** in the companion to disarm the controller.

```sh
python calibrate.py square --side-mm 60
python circle_and_arms.py --runs 2 --torso
```

## Project background

The [original Programmable Robot listing](https://play.google.com/store/apps/details?id=com.ihunuo.hmrobot&hl=en) showed a last update of August 13, 2019. The copy I inspected reported version 1.0.2 and target API 28. The English screenshots in the [walkthrough](https://derandr.github.io/playtive-robot/) come from a separate replay build. This repository distributes the new controller only.

In Codex, Astra 6.3 planned the work, the Lunas wrote the code and Sol reviewed it.
