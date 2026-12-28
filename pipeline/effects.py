import math

import numpy as np
from UnityPy.helpers.MeshHelper import MeshHandler

import shapes

SAMPLES = 12
FINE_SAMPLES = 48
STEPS_PER_SAMPLE = 40
BILLBOARD_MODE = 0
MESH_MODE = 4
MAX_MESH_TRIANGLES = 160
MAX_SIMPLIFIED_TRIANGLES = 1000
FINEST_GRID = 40
MAX_BURST_CYCLES = 20
PAUSE_AT_END = 1
LOOP_LIFE = 2
QUAD_CORNERS = ((-0.5, -0.5), (0.5, -0.5), (0.5, 0.5), (-0.5, 0.5))
QUAD_TRIANGLES = ((0, 1, 2), (0, 2, 3))


def srgb_to_linear(value):
    return value / 12.92 if value <= 0.04045 else ((value + 0.055) / 1.055) ** 2.4


def evaluate_curve(curve, time):
    keys = curve["m_Curve"]
    if not keys:
        return 0.0
    if time <= keys[0]["time"]:
        return keys[0]["value"]
    for left, right in zip(keys, keys[1:]):
        if time > right["time"]:
            continue
        span = right["time"] - left["time"]
        if span <= 0:
            return right["value"]
        if not math.isfinite(left["outSlope"]) or not math.isfinite(right["inSlope"]):
            return left["value"]
        t = (time - left["time"]) / span
        t2, t3 = t * t, t * t * t
        return (
            (2 * t3 - 3 * t2 + 1) * left["value"]
            + (t3 - 2 * t2 + t) * left["outSlope"] * span
            + (3 * t2 - 2 * t3) * right["value"]
            + (t3 - t2) * right["inSlope"] * span
        )
    return keys[-1]["value"]


def samples_for(times):
    ordered = sorted(times)
    gaps = [right - left for left, right in zip(ordered, ordered[1:]) if right - left > 1e-5]
    return FINE_SAMPLES if gaps and min(gaps) < 1 / (SAMPLES - 1) else SAMPLES


def curve_samples(*curves):
    return max(samples_for([key["time"] for key in curve["m_Curve"]]) for curve in curves)


def sample_curve(curve, scale, count):
    return [round(evaluate_curve(curve, i / (count - 1)) * scale, 5) for i in range(count)]


def average_curve(curve, scale, count):
    steps = (count - 1) * STEPS_PER_SAMPLE
    values = np.array([evaluate_curve(curve, (i + 0.5) / steps) for i in range(steps)])
    nearest = (np.arange(steps) + 0.5) / STEPS_PER_SAMPLE
    bins = np.floor(nearest + 0.5).astype(int)
    return [round(float(v) * scale, 5) for v in np.bincount(bins, values) / np.bincount(bins)]


def value_range(source, sample=sample_curve):
    mode = source["minMaxState"]
    if mode == 0:
        return [[round(source["scalar"], 5)]] * 2
    if mode == 3:
        return [[round(source["minScalar"], 5)], [round(source["scalar"], 5)]]
    count = curve_samples(source["maxCurve"], *([source["minCurve"]] if mode == 2 else []))
    high = sample(source["maxCurve"], source["scalar"], count)
    low = sample(source["minCurve"], source["scalar"], count) if mode == 2 else high
    return [low, high]


def linear_rgba(color):
    return [round(srgb_to_linear(max(color[k], 0.0)), 5) for k in "rgb"] + [round(color["a"], 5)]


def stored_rgba(color):
    return [round(color[k], 5) for k in "rgba"]


def color_reader(render):
    return linear_rgba if render.get("m_ApplyActiveColorSpace", True) else stored_rgba


def gradient_value(keys, time):
    if time <= keys[0][0]:
        return keys[0][1]
    for (left_time, left), (right_time, right) in zip(keys, keys[1:]):
        if time <= right_time:
            amount = (time - left_time) / max(right_time - left_time, 1e-6)
            return [a + (b - a) * amount for a, b in zip(left, right)]
    return keys[-1][1]


def gradient_samples(*gradients):
    return max(
        samples_for([gradient[f"{kind}time{i}"] / 65535 for i in range(gradient[f"m_Num{name}Keys"])])
        for gradient in gradients
        for kind, name in (("c", "Color"), ("a", "Alpha"))
    )


def sample_gradient(gradient, read, count):
    colors = [
        (gradient[f"ctime{i}"] / 65535, read(gradient[f"key{i}"])[:3])
        for i in range(gradient["m_NumColorKeys"])
    ]
    alphas = [
        (gradient[f"atime{i}"] / 65535, [gradient[f"key{i}"]["a"]])
        for i in range(gradient["m_NumAlphaKeys"])
    ]
    result = []
    for i in range(count):
        time = i / (count - 1)
        result.append([round(v, 5) for v in (*gradient_value(colors, time), *gradient_value(alphas, time))])
    return result


def color_range(source, read):
    mode = source["minMaxState"]
    if mode == 0:
        return [[read(source["maxColor"])]] * 2
    if mode == 2:
        return [[read(source["minColor"])], [read(source["maxColor"])]]
    count = gradient_samples(source["maxGradient"], *([source["minGradient"]] if mode == 3 else []))
    high = sample_gradient(source["maxGradient"], read, count)
    return [sample_gradient(source["minGradient"], read, count) if mode == 3 else high, high]


def vector(source):
    return [round(source[k], 5) for k in "xyz"]


def read_mesh(pointer):
    shape = shapes.built_in(pointer)
    if shape is not None:
        positions, _, uv, triangles = shape
        return positions, uv, np.ones((len(positions), 4)), triangles
    handler = MeshHandler(pointer.deref().read())
    handler.process()
    positions = np.asarray(handler.m_Vertices, dtype=np.float64)[:, :3]
    uv = np.asarray(handler.m_UV0, dtype=np.float64)[:, :2] if handler.m_UV0 else np.zeros((len(positions), 2))
    colors = np.ones((len(positions), 4))
    if handler.m_Colors and len(handler.m_Colors) == len(positions):
        colors = np.asarray(handler.m_Colors, dtype=np.float64)[:, :4]
        if colors.max() > 1.0:
            colors = colors / 255.0
    triangles = np.concatenate([np.asarray(t, dtype=np.int64).reshape(-1, 3) for t in handler.get_triangles() if len(t)])
    return positions, uv, colors, triangles


def simplify(positions, triangles, limit):
    low = positions.min(axis=0)
    longest = np.ptp(positions, axis=0).max()
    for cells in range(FINEST_GRID, 2, -1):
        grid = np.floor((positions - low) / longest * cells).astype(np.int64)
        _, group = np.unique(grid, axis=0, return_inverse=True)
        group = group.reshape(-1)
        counts = np.bincount(group)
        centers = np.stack([np.bincount(group, positions[:, axis]) / counts for axis in range(3)], axis=1)
        order = np.argsort(np.linalg.norm(positions - centers[group], axis=1), kind="stable")
        _, first = np.unique(group[order], return_index=True)
        merged = order[first][group][triangles]
        solid = (merged[:, 0] != merged[:, 1]) & (merged[:, 1] != merged[:, 2]) & (merged[:, 0] != merged[:, 2])
        merged = merged[solid]
        _, kept = np.unique(np.sort(merged, axis=1), axis=0, return_index=True)
        if len(kept) <= limit:
            return merged[np.sort(kept)]
    return merged


def quad_mesh():
    corners = np.array(QUAD_CORNERS)
    positions = np.concatenate([corners, np.zeros((4, 1))], axis=1)
    return positions, corners + 0.5, np.ones((4, 4)), np.array(QUAD_TRIANGLES)


def pivot(render):
    if render["m_RenderMode"] != BILLBOARD_MODE:
        return [0.0, 0.0, 0.0]
    return [render["m_Pivot"][axis] for axis in "xyz"]


def is_static(system, render):
    initial = system["InitialModule"]
    moving = initial["startSpeed"]["scalar"] != 0 or initial["gravityModifier"]["scalar"] != 0
    animated = any(
        system[name]["enabled"]
        for name in ("SizeModule", "RotationModule", "VelocityModule", "UVModule", "CustomDataModule", "NoiseModule")
    )
    local = render["m_RenderMode"] == MESH_MODE or render["m_RenderAlignment"] == 2
    return initial["maxNumParticles"] == 1 and local and not moving and not animated


def middle(source):
    low, high = source
    return (np.mean(np.array(low), axis=0) + np.mean(np.array(high), axis=0)) / 2


def static_geometry(system, render, mesh_pointer):
    initial = system["InitialModule"]
    if render["m_RenderMode"] == MESH_MODE and mesh_pointer:
        positions, uv, colors, triangles = read_mesh(mesh_pointer)
    else:
        positions, uv, colors, triangles = quad_mesh()
    size_x = float(middle(value_range(initial["startSize"])))
    scale = [size_x] * 3
    if initial["size3D"]:
        scale = [size_x, float(middle(value_range(initial["startSizeY"]))), float(middle(value_range(initial["startSizeZ"])))]
    read = color_reader(render)
    color = middle(color_range(initial["startColor"], read))
    if system["ColorModule"]["enabled"]:
        color = color * middle(color_range(system["ColorModule"]["gradient"], read))
    return (positions + np.array(pivot(render))) * np.array(scale), uv, colors * color, triangles


def played_emitter(system, render, mesh_pointer, triangle_limit=MAX_MESH_TRIANGLES):
    result = emitter(system, render, mesh_pointer, triangle_limit)
    if result is None:
        return None
    result["bursts"] = [
        {"time": round(burst["time"] + repeat * burst["repeatInterval"], 4), "count": round(burst["countCurve"]["scalar"], 3)}
        for burst in system["EmissionModule"]["m_Bursts"]
        for repeat in range(min(max(burst["cycleCount"], 1), MAX_BURST_CYCLES))
    ]
    result["loops"] = bool(system["looping"])
    result["delay"] = round(float(np.mean(value_range(system["startDelay"]))), 4)
    lasting = np.max(result["life"]) if result["loops"] else min(np.max(result["life"]), result["duration"])
    if "keeps" in result:
        lasting = np.inf if result["loops"] and np.max(result["rate"]) > 0 else result["duration"]
    alive = sum(burst["count"] for burst in result["bursts"]) + (np.max(result["rate"]) * lasting if np.max(result["rate"]) > 0 else 0)
    result["maxParticles"] = int(min(result["maxParticles"], np.ceil(alive) + 1))
    return result if alive > 0 else None


def kept_life(system):
    mode = system.get("ringBufferMode", 0)
    if mode == LOOP_LIFE:
        span = system["ringBufferLoopRange"]
        return [round(span["x"], 4), round(span["y"], 4)]
    return [1.0, 1.0] if mode == PAUSE_AT_END else None


def lasting_piece(system, render, mesh_pointer):
    initial, emission = system["InitialModule"], system["EmissionModule"]
    changing = ("SizeModule", "ColorModule", "UVModule", "VelocityModule", "CustomDataModule", "NoiseModule", "ShapeModule", "ForceModule")
    kept = kept_life(system)
    if kept is None or system["looping"] or not mesh_pointer or shapes.built_in(mesh_pointer) is not None:
        return None
    if render["m_RenderMode"] != MESH_MODE or render["m_RenderAlignment"] != 2 or any(system[name]["enabled"] for name in changing):
        return None
    if initial["startSpeed"]["scalar"] or initial["gravityModifier"]["scalar"] or emission["rateOverTime"]["scalar"]:
        return None
    if sum(burst["countCurve"]["scalar"] * max(burst["cycleCount"], 1) for burst in emission["m_Bursts"]) != 1:
        return None
    turning = system["RotationModule"]
    speeds = [turning[axis] if turning["separateAxes"] or axis == "curve" else None for axis in ("x", "y", "curve")]
    speeds = [value_range(speed) if speed and turning["enabled"] else [[0.0], [0.0]] for speed in speeds]
    sizes = [value_range(initial[name]) for name in (("startSize", "startSizeY", "startSizeZ") if initial["size3D"] else ("startSize",) * 3)]
    if any(len(curve) != 1 for pair in (*speeds, *sizes) for curve in pair) or any(low != high for low, high in (*speeds, *sizes)):
        return None
    angles = [value_range(initial[name]) for name in ("startRotationX", "startRotationY", "startRotation")]
    angles = [high[0] if low == high and (initial["rotation3D"] or axis == 2) else 0.0 for axis, (low, high) in enumerate(angles)]
    speeds = [low[0] for low, _ in speeds]
    paused = kept[0] == kept[1]
    return {
        "size": [low[0] for low, _ in sizes],
        "angles": [angle + speed * initial["startLifetime"]["scalar"] if paused else angle for angle, speed in zip(angles, speeds)],
        "speeds": None if paused or not any(speeds) else [speed * system["simulationSpeed"] for speed in speeds],
        "color": middle(color_range(initial["startColor"], color_reader(render))).tolist(),
    }


def emitter(system, render, mesh_pointer, triangle_limit=MAX_MESH_TRIANGLES):
    initial = system["InitialModule"]
    emission = system["EmissionModule"]
    shape = system["ShapeModule"]
    read = color_reader(render)
    result = {
        "duration": system["lengthInSec"],
        "speed": system["simulationSpeed"],
        "worldSpace": system["moveWithTransform"] == 1,
        "scaling": system["scalingMode"],
        "maxParticles": initial["maxNumParticles"],
        "life": value_range(initial["startLifetime"]),
        "startSpeed": value_range(initial["startSpeed"]),
        "size": value_range(initial["startSize"]),
        "color": color_range(initial["startColor"], read),
        "gravity": value_range(initial["gravityModifier"]),
        "rate": value_range(emission["rateOverTime"]),
        "bursts": [
            {"time": b["time"], "count": round(b["countCurve"]["scalar"], 3)} for b in emission["m_Bursts"]
        ],
        "render": {
            "mode": render["m_RenderMode"],
            "alignment": render["m_RenderAlignment"],
            "lengthScale": render["m_LengthScale"],
            "velocityScale": render["m_VelocityScale"],
        },
    }
    if kept_life(system):
        result["keeps"] = kept_life(system)
    if any(pivot(render)):
        result["render"]["pivot"] = pivot(render)
    if initial["size3D"]:
        result["sizeY"] = value_range(initial["startSizeY"])
        if render["m_RenderMode"] == MESH_MODE:
            result["sizeZ"] = value_range(initial["startSizeZ"])
    if initial["rotation3D"]:
        result["rotation"] = [value_range(initial[k]) for k in ("startRotationX", "startRotationY", "startRotation")]
    else:
        zero = [[0.0], [0.0]]
        result["rotation"] = [zero, zero, value_range(initial["startRotation"])]
    if shape["enabled"]:
        result["shape"] = {
            "type": shape["type"],
            "angle": shape["angle"],
            "length": shape["length"],
            "radius": shape["radius"]["value"],
            "thickness": shape["radiusThickness"],
            "position": vector(shape["m_Position"]),
            "rotation": vector(shape["m_Rotation"]),
            "scale": vector(shape["m_Scale"]),
        }
    if system["SizeModule"]["enabled"]:
        module = system["SizeModule"]
        result["sizeOverLife"] = value_range(module["curve"])
        if module["separateAxes"]:
            result["sizeYOverLife"] = value_range(module["y"])
    if system["ColorModule"]["enabled"]:
        result["colorOverLife"] = color_range(system["ColorModule"]["gradient"], read)
    if system["RotationModule"]["enabled"]:
        module = system["RotationModule"]
        zero = [[0.0], [0.0]]
        separate = module["separateAxes"]
        result["spin"] = [
            value_range(module["x"]) if separate else zero,
            value_range(module["y"]) if separate else zero,
            value_range(module["curve"]),
        ]
    if system["VelocityModule"]["enabled"]:
        module = system["VelocityModule"]
        result["velocity"] = [value_range(module[k], average_curve) for k in "xyz"]
        result["velocityInWorld"] = bool(module["inWorldSpace"])
    if system["ClampVelocityModule"]["enabled"]:
        module = system["ClampVelocityModule"]
        if not module["separateAxis"]:
            result["speedLimit"] = value_range(module["magnitude"])
            result["dampen"] = module["dampen"]
    if system["UVModule"]["enabled"] and system["UVModule"]["mode"] == 0:
        module = system["UVModule"]
        result["sheet"] = {
            "columns": module["tilesX"],
            "rows": module["tilesY"],
            "cycles": module["cycles"],
            "frame": value_range(module["frameOverTime"]),
            "start": value_range(module["startFrame"]),
        }
    if render["m_RenderMode"] == MESH_MODE:
        if not mesh_pointer:
            return None
        positions, uv, colors, triangles = read_mesh(mesh_pointer)
        if len(triangles) > MAX_SIMPLIFIED_TRIANGLES and triangle_limit == MAX_MESH_TRIANGLES:
            return None
        if len(triangles) > triangle_limit:
            triangles = simplify(positions, triangles, triangle_limit)
        corners = triangles.reshape(-1)
        result["mesh"] = {
            "positions": [round(float(v), 4) for v in positions[corners].reshape(-1)],
            "uv": [round(float(v), 4) for v in uv[corners].reshape(-1)],
        }
        if (colors < 0.999).any():
            result["mesh"]["colors"] = [round(float(v), 3) for v in colors[corners].reshape(-1)]
    return result
