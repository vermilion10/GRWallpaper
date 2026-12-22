import numpy as np
from PIL import Image

WATER_SHADER_PREFIX = "XWater/"
WATER_FLOATS = (
    "_BaseReflectFraction",
    "_DeepWaterHeight",
    "_DepthColorPower",
    "_EdgeRange",
    "_FresnelBase",
    "_Mirror_NormalDistortionStrength",
    "_Mirror_Reflection",
    "_Roughness",
    "_ShallowWaterHeight",
    "_SpecularIntensity",
    "_TranslucentStrength",
)
WATER_COLORS = (
    "_BumpIntensity",
    "_BumpSpeed1",
    "_BumpSpeed2",
    "_Color",
    "_DepthColor",
    "_FresnelColor",
    "_SpecularColor",
    "_WaterLightDir",
)
RIPPLE_SLOTS = {"_BumpMap1": "normalTexture", "_BumpMap2": "metallicRoughnessTexture"}
MIRROR_KEYWORD = "_XMIRROR_ON"
DEPTH_SIZE = 1024
DEPTH_AREA = 128.0
DEPTH_RANGE = 4.0
EMPTY = -1e9


def is_water(material):
    return material.get("extras", {}).get("shader", "").startswith(WATER_SHADER_PREFIX)


def ripple_image(source, target):
    red, green, _, alpha = Image.open(source).convert("RGBA").split()
    slope = np.asarray(red, dtype=np.uint16) * np.asarray(alpha, dtype=np.uint16) // 255
    Image.merge("RGB", (Image.fromarray(slope.astype(np.uint8)), green, Image.new("L", green.size, 255))).save(target)


def depth_area(camera):
    forward = np.array([camera["forward"][0], camera["forward"][2]], dtype=np.float64)
    forward /= max(np.linalg.norm(forward), 1e-6)
    center = np.array([camera["position"][0], camera["position"][2]]) + forward * (DEPTH_AREA / 2 - 4)
    return center - DEPTH_AREA / 2


def rasterize(heights, triangles, origin):
    step = DEPTH_AREA / DEPTH_SIZE
    x = (triangles[:, :, 0] - origin[0]) / step - 0.5
    z = (triangles[:, :, 2] - origin[1]) / step - 0.5
    inside = (x.max(1) >= 0) & (x.min(1) <= DEPTH_SIZE - 1) & (z.max(1) >= 0) & (z.min(1) <= DEPTH_SIZE - 1)
    for u, v, y in zip(x[inside], z[inside], triangles[inside][:, :, 1]):
        area = (u[1] - u[0]) * (v[2] - v[0]) - (u[2] - u[0]) * (v[1] - v[0])
        if abs(area) < 1e-9:
            continue
        left, right = max(int(np.ceil(u.min())), 0), min(int(u.max()), DEPTH_SIZE - 1)
        top, bottom = max(int(np.ceil(v.min())), 0), min(int(v.max()), DEPTH_SIZE - 1)
        if left > right or top > bottom:
            continue
        columns, rows = np.meshgrid(np.arange(left, right + 1), np.arange(top, bottom + 1))
        second = ((columns - u[0]) * (v[2] - v[0]) - (u[2] - u[0]) * (rows - v[0])) / area
        third = ((u[1] - u[0]) * (rows - v[0]) - (columns - u[0]) * (v[1] - v[0])) / area
        covered = (second >= -1e-3) & (third >= -1e-3) & (second + third <= 1.001)
        height = y[0] + second * (y[1] - y[0]) + third * (y[2] - y[0])
        window = heights[top : bottom + 1, left : right + 1]
        window[covered] = np.maximum(window[covered], height[covered])


def fit_plane(surface, origin):
    rows, columns = np.nonzero(surface > EMPTY)
    if len(rows) == 0:
        return None
    step = DEPTH_AREA / DEPTH_SIZE
    x = origin[0] + (columns + 0.5) * step
    z = origin[1] + (rows + 0.5) * step
    y = surface[rows, columns]
    slope_x, slope_z, offset = np.linalg.lstsq(np.stack([x, z, np.ones_like(x)], axis=1), y, rcond=None)[0]
    normal = np.array([-slope_x, 1.0, -slope_z])
    length = np.linalg.norm(normal)
    return [*(normal / length).tolist(), float(-offset / length)]


def describe_water(camera, water, solids):
    origin = depth_area(camera)
    surface = np.full((DEPTH_SIZE, DEPTH_SIZE), EMPTY)
    visible = water[water[:, :, 1].max(1) < camera["position"][1]]
    rasterize(surface, visible, origin)
    plane = fit_plane(surface, origin)
    if plane is None:
        return None, None
    ground = np.full((DEPTH_SIZE, DEPTH_SIZE), EMPTY)
    highest = surface.max()
    for triangles in solids:
        rasterize(ground, triangles[triangles[:, :, 1].min(1) < highest], origin)
    depth = np.where(surface > EMPTY, surface - ground, DEPTH_RANGE)
    image = Image.fromarray(np.round(np.clip(depth / DEPTH_RANGE, 0, 1) * 255).astype(np.uint8))
    area = [float(origin[0]), float(origin[1]), 1.0 / DEPTH_AREA, DEPTH_RANGE]
    return {"plane": [round(v, 6) for v in plane], "depthArea": area}, image
