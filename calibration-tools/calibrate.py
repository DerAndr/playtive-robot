"""Track the Playtive robot's printed marker and control it over the Pixel's USB link."""

import argparse
from dataclasses import dataclass
import math
from pathlib import Path
import subprocess
import time

import cv2
import numpy as np


PACKAGE = "app.robotremote.calibration"
MARKER_ID = 23


@dataclass(frozen=True)
class Pose:
    center: np.ndarray
    heading: float


def normalize(angle):
    return (angle + 180) % 360 - 180


def heading_of(vector):
    return math.degrees(math.atan2(float(vector[1]), float(vector[0])))


def adb(*args, check=True, timeout=6):
    result = subprocess.run(
        ("adb", "-d", *args), capture_output=True, timeout=timeout, check=False
    )
    if check and result.returncode:
        raise RuntimeError(result.stderr.decode(errors="replace").strip() or "ADB failed")
    return result.stdout


class Pixel:
    def read(self, filename, check=True):
        return adb("exec-out", "run-as", PACKAGE, "cat", f"files/{filename}", check=check)

    def send(self, operation, milliseconds=0):
        ticket = str(time.time_ns())
        command = (
            f"run-as {PACKAGE} sh -c 'printf \"%s\" \"{ticket} {operation} {milliseconds}\" "
            "> files/command.pending && mv files/command.pending files/command'"
        )
        adb("shell", command)
        deadline = time.monotonic() + 4
        while time.monotonic() < deadline:
            response = self.read("result", check=False).decode(errors="replace").split()
            if response and response[0] == ticket:
                if response[1:] != ["DONE"]:
                    raise RuntimeError(f"Phone rejected {operation}: {' '.join(response[1:])}")
                return
            time.sleep(0.06)
        raise TimeoutError(f"Phone did not confirm {operation}")

    def connect(self):
        if self.read("link", check=False).strip() == b"READY":
            return
        self.send("CONNECT")
        deadline = time.monotonic() + 29
        while time.monotonic() < deadline:
            link = self.read("link", check=False).strip()
            if link == b"READY":
                return
            if link == b"ERROR":
                raise RuntimeError("The Android calibration app could not connect to BLE_ROBOT")
            time.sleep(0.3)
        raise TimeoutError("BLE_ROBOT did not connect")

    def frame(self):
        payload = self.read("frame.pgm", check=False)
        if not payload:
            return None
        return cv2.imdecode(np.frombuffer(payload, dtype=np.uint8), cv2.IMREAD_GRAYSCALE)


class Marker:
    def __init__(self, pixel, width_mm):
        self.pixel = pixel
        self.width_mm = width_mm
        options = cv2.aruco.DetectorParameters()
        options.cornerRefinementMethod = cv2.aruco.CORNER_REFINE_SUBPIX
        self.detector = cv2.aruco.ArucoDetector(
            cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_50), options
        )
        self.transform = None

    def detect(self, frame):
        corners, ids, _ = self.detector.detectMarkers(frame)
        if ids is None:
            return None
        matches = [c[0] for c, identifier in zip(corners, ids.ravel()) if identifier == MARKER_ID]
        if len(matches) != 1:
            return None
        points = matches[0]
        if np.min(np.linalg.norm(points - np.roll(points, 1, axis=0), axis=1)) < 22:
            raise RuntimeError("Marker is too small in the frame; move the phone closer")
        height, width = frame.shape
        if np.any(points < 35) or np.any(points > np.array([width, height]) - 35):
            raise RuntimeError("Marker is too close to the camera frame edge")
        return points

    def get_corners(self):
        deadline = time.monotonic() + 3
        while time.monotonic() < deadline:
            frame = self.pixel.frame()
            if frame is not None:
                corners = self.detect(frame)
                if corners is not None:
                    return corners
            time.sleep(0.13)
        raise RuntimeError("Marker not detected in the Pixel's camera")

    def set_origin(self):
        half = self.width_mm / 2
        target = np.float32([[-half, -half], [half, -half], [half, half], [-half, half]])
        self.transform = cv2.getPerspectiveTransform(self.get_corners(), target)

    def pose(self):
        corners = self.get_corners()
        points = cv2.perspectiveTransform(corners[None, :, :], self.transform)[0]
        center = points.mean(axis=0)
        forward = points[:2].mean(axis=0) - center
        if np.linalg.norm(center) > 250:
            raise RuntimeError("Robot is outside the calibration area")
        if abs(np.linalg.norm(forward) * 2 - self.width_mm) > 0.30 * self.width_mm:
            raise RuntimeError("Marker height or camera perspective changed during calibration")
        return Pose(center, heading_of(forward))


class Calibration:
    def __init__(self, phone, marker):
        self.phone = phone
        self.marker = marker
        self.turn_rate = 0.034
        self.drive_rate = 0.074

    def pulse(self, action, duration):
        self.phone.send(action, duration)
        time.sleep(0.35)
        pose = self.marker.pose()
        print(f"{action} {duration} ms -> ({pose.center[0]:.1f}, {pose.center[1]:.1f}) mm, "
              f"{pose.heading:.1f} deg", flush=True)
        return pose

    def turn_to(self, target, tolerance=4):
        for _ in range(13):
            pose = self.marker.pose()
            error = normalize(target - pose.heading)
            if abs(error) <= tolerance:
                return pose
            duration = round(np.clip(abs(error) / self.turn_rate * 0.86, 145, 1450))
            action = "RIGHT" if error > 0 else "LEFT"
            current = self.pulse(action, duration)
            delta = normalize(current.heading - pose.heading)
            if delta * error < -20:
                raise RuntimeError("The robot rotated in the opposite direction")
            if delta * error > 0 and abs(delta) >= 3:
                estimate = float(np.clip(abs(delta) / duration, 0.013, 0.085))
                self.turn_rate = 0.4 * estimate + 0.6 * self.turn_rate
        raise RuntimeError("Could not reach the target heading within the pulse limit")

    def move_to(self, target, tolerance=9, course_heading=None):
        for _ in range(14):
            pose = self.marker.pose()
            remaining = target - pose.center
            if np.linalg.norm(remaining) <= tolerance:
                return pose
            heading = heading_of(remaining)
            reference = pose.heading if course_heading is None else course_heading
            reverse = abs(normalize(heading - reference)) > 95
            direction = normalize(heading + 180) if reverse else heading
            aligned = self.turn_to(direction, tolerance=6)

            # The tracks can translate the robot during a turn. Measure both position and heading again.
            remaining = target - aligned.center
            if np.linalg.norm(remaining) <= tolerance:
                return aligned
            angle = math.radians(aligned.heading)
            drive_vector = np.array([math.cos(angle), math.sin(angle)]) * (-1 if reverse else 1)
            forward_error = float(np.dot(remaining, drive_vector))
            lateral_error = float(np.linalg.norm(remaining - forward_error * drive_vector))
            if forward_error <= 2 or (lateral_error > tolerance and forward_error < tolerance):
                continue

            duration = round(np.clip((forward_error - 0.38 * tolerance) / self.drive_rate, 105, 920))
            current = self.pulse("REVERSE" if reverse else "FORWARD", duration)
            progress = float(np.dot(current.center - aligned.center, drive_vector))
            if progress < -10:
                raise RuntimeError("The robot moved in the opposite direction to the command")
            if progress >= 4:
                estimate = float(np.clip(progress / duration, 0.025, 0.14))
                self.drive_rate = 0.25 * estimate + 0.75 * self.drive_rate
        raise RuntimeError("Could not reach the target position within the pulse limit")

    def square(self, side):
        start = self.marker.pose()
        angle = math.radians(start.heading)
        forward = np.array([math.cos(angle), math.sin(angle)])
        right = np.array([-forward[1], forward[0]])
        offsets = (side * forward, side * (forward + right), side * right, np.zeros(2))
        for index, offset in enumerate(offsets):
            course = normalize(start.heading + 90 * index)
            pose = self.move_to(start.center + offset, course_heading=course)
            print(f"Corner {index + 1}: {np.linalg.norm(start.center + offset - pose.center):.1f} mm "
                  "from target", flush=True)
            self.turn_to(normalize(course + 90))
        finish = self.marker.pose()
        for _ in range(2):
            if np.linalg.norm(finish.center - start.center) <= 9:
                break
            self.move_to(start.center, course_heading=start.heading)
            finish = self.turn_to(start.heading)
        print(f"Return offset: {np.linalg.norm(finish.center - start.center):.1f} mm; "
              f"heading error: {normalize(finish.heading - start.heading):+.1f} deg", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("task", choices=("inspect", "turn", "square"))
    parser.add_argument("--marker-mm", type=float, default=40)
    parser.add_argument("--side-mm", type=float, default=60)
    parser.add_argument("--save-frame", type=Path)
    args = parser.parse_args()
    if not 25 <= args.marker_mm <= 120 or not 30 <= args.side_mm <= 100:
        parser.error("The marker must be 25–120 mm and the square side 30–100 mm")

    phone = Pixel()
    marker = Marker(phone, args.marker_mm)
    if args.save_frame is not None:
        frame = phone.frame()
        if frame is None:
            raise RuntimeError("The Pixel has not published a camera frame")
        if not cv2.imwrite(str(args.save_frame), frame):
            raise RuntimeError("Could not save the requested preview")
    marker.set_origin()
    start = marker.pose()
    print(f"Marker {MARKER_ID} detected; heading {start.heading:.1f} deg", flush=True)
    if args.task == "inspect":
        return

    phone.connect()
    controller = Calibration(phone, marker)
    try:
        # Check framing again after connecting, before the first motor command.
        marker.set_origin()
        start = marker.pose()
        phone.send("ARM")
        if args.task == "turn":
            finish = controller.turn_to(normalize(start.heading + 90))
            print(f"Measured turn: {normalize(finish.heading - start.heading):.1f} deg", flush=True)
        else:
            controller.square(args.side_mm)
    finally:
        try:
            phone.send("STOP")
        except (RuntimeError, TimeoutError, subprocess.SubprocessError) as error:
            print(f"Explicit stop failed: {error}", flush=True)


if __name__ == "__main__":
    main()
