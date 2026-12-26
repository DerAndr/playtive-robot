"""Run Circle & Arms with visual feedback from the Pixel's camera."""

import argparse
from datetime import datetime
import json
from pathlib import Path
import subprocess
import time
from xml.etree import ElementTree

import cv2
import numpy as np

from calibrate import PACKAGE, Calibration, Marker, Pixel, adb, normalize


def pose_record(pose):
    return {"x_mm": float(pose.center[0]), "y_mm": float(pose.center[1]),
            "heading_degrees": pose.heading}


def saved_arms_inversion():
    contents = adb("exec-out", "run-as", "app.robotremote", "cat", "shared_prefs/remote.xml")
    setting = ElementTree.fromstring(contents).find("./boolean[@name='arms_reversed']")
    return setting is None or setting.get("value") == "true"


class CircleAndArms(Calibration):
    def __init__(self, phone, marker, directory):
        super().__init__(phone, marker)
        self.directory = directory

    def stage(self, name, hold=0):
        pass

    def snapshot(self, filename):
        self.phone.send("PHOTO")
        data = self.phone.read("photo.jpg")
        image = cv2.imdecode(np.frombuffer(data, dtype=np.uint8), cv2.IMREAD_COLOR)
        if image is None or image.std() < 5:
            raise RuntimeError("The camera did not produce a usable color photo")
        (self.directory / filename).write_bytes(data)

    def pulse(self, action, duration):
        pose = super().pulse(action, duration)
        self.samples.append({"action": action, "duration_ms": duration, **pose_record(pose)})
        return pose

    def run(self, number, origin, side, invert_arms, torso):
        start = self.marker.pose()
        self.samples = [{"action": "START", **pose_record(start)}]
        corners = []
        print(f"Run {number}: camera-guided route", flush=True)
        self.stage("start", hold=1.35)
        if number == 1:
            self.snapshot("01-start.jpg")
        angle = np.deg2rad(origin.heading)
        forward = np.array([np.cos(angle), np.sin(angle)])
        right = np.array([-forward[1], forward[0]])
        offsets = (side * forward, side * (forward + right), side * right, np.zeros(2))
        self.stage("route")
        for index, offset in enumerate(offsets):
            course = normalize(origin.heading + 90 * index)
            target = origin.center + offset
            pose = self.move_to(target, course_heading=course)
            corners.append({"corner": index + 1, "error_mm": float(np.linalg.norm(target - pose.center)),
                            **pose_record(pose)})
            self.stage(f"corner_{index + 1}")
            if index == 1 and number == 1:
                self.snapshot("02-second-corner.jpg")
            self.turn_to(normalize(course + 90))

        finish = self.marker.pose()
        for _ in range(4):
            if np.linalg.norm(finish.center - origin.center) <= 11:
                break
            self.move_to(origin.center, tolerance=8, course_heading=origin.heading)
            finish = self.turn_to(origin.heading)
        return_offset = float(np.linalg.norm(finish.center - origin.center))
        return_heading = normalize(finish.heading - origin.heading)
        if return_offset > 11 or abs(return_heading) > 4:
            raise RuntimeError(f"Run {number}: return was {return_offset:.1f} mm, {return_heading:+.1f} deg")

        self.stage("returned", hold=1.45)
        if number == 1:
            self.snapshot("03-return-to-start.jpg")
        arm_actions = ("CLOSE", "OPEN") if invert_arms else ("OPEN", "CLOSE")
        self.stage("arms_open")
        self.pulse(arm_actions[0], 600)
        self.stage("arms_open_hold", hold=1.0)
        if number == 1:
            self.snapshot("04-arms-open.jpg")
        self.stage("arms_close")
        finish = self.pulse(arm_actions[1], 600)
        self.stage("arms_close_hold", hold=1.0)
        if number == 1:
            self.snapshot("05-arms-closed.jpg")
        after_arms = pose_record(finish)
        if torso:
            self.stage("torso_up")
            self.phone.send("RAISE", 650)
            self.samples.append({"action": "RAISE", "duration_ms": 650})
            time.sleep(0.45)
            self.stage("torso_up_hold", hold=1.1)
            print("Torso up. Wheels remain stopped.", flush=True)
            if number == 1:
                self.snapshot("06-torso-raised.jpg")
            self.stage("torso_down")
            finish = self.pulse("LOWER", 650)
            if number == 1:
                self.snapshot("07-torso-lowered.jpg")
        self.stage("finish", hold=1.55)
        self.stage("full_run_end")
        result = {
            "run": number, "start": pose_record(start), "corners": corners,
            "return_error_before_arms_mm": return_offset,
            "heading_error_before_arms_degrees": return_heading,
            "pose_after_arms": after_arms, "finish": pose_record(finish),
            "final_position_error_mm": float(np.linalg.norm(finish.center - origin.center)),
            "final_heading_error_degrees": normalize(finish.heading - origin.heading),
            "motion_samples": self.samples, "arm_movements": ["Open", "Close"],
            "torso_movements": ["Up", "Down"] if torso else [],
        }
        print(f"Run {number} complete: after final movements, {result['final_position_error_mm']:.1f} mm from start, "
              f"{result['final_heading_error_degrees']:+.1f} deg.", flush=True)
        return result


def open_camera_mode():
    temporary_ui = "/data/local/tmp/circle-arms-launcher.xml"
    try:
        # The same connection handoff used during the robot tests.
        adb("shell", "am", "start", "-W", "-n", "app.robotremote/.MainActivity")
        adb("shell", "uiautomator", "dump", temporary_ui)
        layout = ElementTree.fromstring(adb("exec-out", "cat", temporary_ui))
        button = layout.find(".//node[@resource-id='app.robotremote:id/connect']")
        if button is not None and button.get("text") in ("Connect", "Подключить"):
            bounds = [int(part) for part in button.get("bounds").replace("][", ",").strip("[]").split(",")]
            adb("shell", "input", "tap", str((bounds[0] + bounds[2]) // 2), str((bounds[1] + bounds[3]) // 2))
            time.sleep(3)
    finally:
        adb("shell", "rm", "-f", temporary_ui, check=False)
        adb("shell", "am", "start", "-W", "-n", "app.robotremote.calibration/app.robotremote.CalibrationActivity")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--open-camera-mode", action="store_true")
    parser.add_argument("--torso", action="store_true", help="Also raise and lower the torso at the finish")
    parser.add_argument("--runs", type=int, default=3, choices=range(1, 6))
    parser.add_argument("--side-mm", type=int, default=60, choices=range(30, 101))
    parser.add_argument("--output", type=Path, default=Path(__file__).with_name("showcase"))
    args = parser.parse_args()
    try:
        if args.open_camera_mode:
            open_camera_mode()
        run_session(args)
    finally:
        if args.open_camera_mode:
            adb("shell", "am", "force-stop", PACKAGE, check=False)
            adb("shell", "run-as", PACKAGE, "rm", "-f", "files/frame.pgm", "files/frame.pending",
                "files/photo.jpg", "files/photo.pending", check=False)


def run_session(args):
    directory = args.output / datetime.now().strftime("%Y%m%d-%H%M%S")
    directory.mkdir(parents=True)
    print(f"Output: {directory}", flush=True)

    phone = Pixel()
    marker = Marker(phone, 40)
    marker.set_origin()
    frame = phone.frame()
    side = args.side_mm
    points = np.float32([[[-20, 20], [side + 20, 20], [side + 20, -side - 20], [-20, -side - 20]]])
    projected = cv2.perspectiveTransform(points, np.linalg.inv(marker.transform))[0]
    if np.any(projected < 75) or np.any(projected > np.array(frame.shape[::-1]) - 75):
        raise RuntimeError("The route does not fit within the camera frame")
    invert_arms = saved_arms_inversion()
    phone.connect()
    controller = CircleAndArms(phone, marker, directory)
    report = {"route": "Circle & Arms", "side_mm": side, "marker_mm": 40, "torso": args.torso, "runs": []}
    try:
        origin = marker.pose()
        report["origin"] = pose_record(origin)
        phone.send("ARM")
        for number in range(1, args.runs + 1):
            report["runs"].append(controller.run(number, origin, side, invert_arms, args.torso))
            (directory / "measurements.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    finally:
        try:
            phone.send("STOP")
        except (RuntimeError, TimeoutError, subprocess.SubprocessError) as error:
            print(f"Explicit stop failed: {error}", flush=True)


if __name__ == "__main__":
    main()
