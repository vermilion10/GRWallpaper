import numpy as np

SAMPLE_RATE = 30
CURVES = {
    "near": (180.0, (0.0, 0.77, 1.55, 2.33, 3.12, 3.9, 4.68), (0.0, 0.178, 0.451, 0.693, 0.872, 0.976, 1.0)),
    "middle": (180.0, (0.0, 0.78, 1.58, 2.38, 3.18, 3.98, 4.78, 5.4), (0.0, 0.185, 0.505, 0.739, 0.885, 0.966, 0.998, 1.0)),
    "far": (180.0, (0.0, 0.82, 1.65, 2.48, 3.32, 4.15, 4.98, 5.82), (0.0, 0.121, 0.416, 0.674, 0.844, 0.942, 0.99, 1.0)),
    "windows": (19.0, (0.0, 0.98, 1.98, 2.98, 3.98, 4.98, 5.98), (0.0, 0.1, 0.418, 0.718, 0.892, 0.974, 1.0)),
}
TURNTABLES = {
    "14000016": {
        "names": ("Blossom", "Snowfall"),
        "blendSeconds": 2.5,
        "pivots": {
            "Background_A_Group": "near",
            "Background_B_Group": "near",
            "Mid01": "middle",
            "Mid02": "middle",
            "Background_Far": "far",
            "Background_Windows": "windows",
        },
        "states": {"Background_A_Group": 0, "GroupParticle_A": 0, "Background_B_Group": 1, "GroupParticle_B": 1},
    },
}
SWITCH_ANIMATIONS = ("switch0", "switch1")


def rotation(degrees):
    half = np.radians(degrees) / 2
    return np.array([0.0, np.sin(half), 0.0, np.cos(half)])


def sample(curve, turn):
    degrees, times, fractions = CURVES[curve]
    slopes = np.gradient(fractions, times)
    slopes[0] = slopes[-1] = 0.0
    seconds = np.arange(int(np.ceil(times[-1] * SAMPLE_RATE)) + 1) / SAMPLE_RATE
    index = np.clip(np.searchsorted(times, seconds, side="right") - 1, 0, len(times) - 2)
    start, end = np.take(times, index), np.take(times, index + 1)
    span = end - start
    t = np.clip((seconds - start) / span, 0, 1)
    values = (
        (2 * t**3 - 3 * t**2 + 1) * np.take(fractions, index)
        + (t**3 - 2 * t**2 + t) * span * slopes[index]
        + (3 * t**2 - 2 * t**3) * np.take(fractions, index + 1)
        + (t**3 - t**2) * span * slopes[index + 1]
    )
    return seconds, np.stack([rotation(degrees * (turn + value)) for value in values])
