import math

import numpy as np

CLOCKS = {
    "14000005": {
        "root": "Uimc_05ClockAni3",
        "hidden": ("Uimc_05ClockAni", "Uimc_05ClockAni2"),
        "hands": {"Bone001": "hour", "Bone005": "minute", "Bone003": "second"},
    },
}


def without_roll(rotation):
    x, y, z, w = rotation[0], -rotation[1], -rotation[2], rotation[3]
    pitch = math.asin(max(-1.0, min(1.0, 2 * (w * x - y * z)))) / 2
    yaw = math.atan2(2 * (x * z + w * y), 1 - 2 * (x * x + y * y)) / 2
    cx, sx, cy, sy = math.cos(pitch), math.sin(pitch), math.cos(yaw), math.sin(yaw)
    return [cy * sx, -sy * cx, sy * sx, cy * cx]


def pivot(world):
    axis = world[:3, 2] / np.linalg.norm(world[:3, 2])
    return {"center": [round(float(v), 5) for v in world[:3, 3]], "axis": [round(float(v), 6) for v in axis]}
