import numpy as np
from PIL import Image

WATER_SHADER_PREFIX = "XWater/"
WATER_FLOATS = (
    "_BaseReflectFraction",
    "_DeepWaterHeight",
    "_DepthColorPower",
    "_EdgeRange",
    "_FoamRange",
    "_FoamTransition",
    "_FoamTranslucent",
    "_FoamWidth",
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
    "_FoamColor",
    "_FresnelColor",
    "_SpecularColor",
    "_WaterLightDir",
)
RIPPLE_SLOTS = {"_BumpMap1": "normalTexture", "_BumpMap2": "metallicRoughnessTexture"}
MIRROR_KEYWORD = "_XMIRROR_ON"
DEPTH_SIZE = 1024
DEPTH_AREA = 128.0
DEPTH_RANGE = 4.0
VIEW_WIDTH = 2048
VIEW_HEIGHT = 1024
VIEW_SPREAD = 2.0
VIEW_NEAR = 0.1
EMPTY = -1e9
LEVEL = 0.95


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


def to_grid(triangles, origin):
    grid = triangles.copy()
    grid[..., [0, 2]] = (triangles[..., [0, 2]] - origin) * DEPTH_SIZE / DEPTH_AREA - 0.5
    return grid


def rasterize(heights, triangles):
    x, z = triangles[:, :, 0], triangles[:, :, 2]
    last_row, last_column = heights.shape[0] - 1, heights.shape[1] - 1
    inside = (x.max(1) >= 0) & (x.min(1) <= last_column) & (z.max(1) >= 0) & (z.min(1) <= last_row)
    for u, v, y in zip(x[inside], z[inside], triangles[inside][:, :, 1]):
        area = (u[1] - u[0]) * (v[2] - v[0]) - (u[2] - u[0]) * (v[1] - v[0])
        if abs(area) < 1e-9:
            continue
        left, right = max(int(np.ceil(u.min())), 0), min(int(u.max()), last_column)
        top, bottom = max(int(np.ceil(v.min())), 0), min(int(v.max()), last_row)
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


def level_plane(camera, triangles):
    normals = np.cross(triangles[:, 1] - triangles[:, 0], triangles[:, 2] - triangles[:, 0])
    areas = np.linalg.norm(normals, axis=1)
    heights = triangles[:, :, 1].mean(1)
    level = (np.abs(normals[:, 1]) > LEVEL * np.maximum(areas, 1e-12)) & (heights < camera["position"][1])
    if not level.any():
        return None
    order = np.argsort(heights[level])
    covered = np.cumsum(areas[level][order])
    height = heights[level][order][np.searchsorted(covered, covered[-1] / 2)]
    return [0.0, 1.0, 0.0, round(-float(height), 6)]


def clip(triangles, distance):
    clipped = []
    for triangle, side in zip(triangles, distance(triangles)):
        corners = []
        for k in range(3):
            here, there = side[k], side[(k + 1) % 3]
            if here >= 0:
                corners.append(triangle[k])
            if (here >= 0) != (there >= 0):
                corners.append(triangle[k] + (triangle[(k + 1) % 3] - triangle[k]) * here / (here - there))
        clipped.extend((corners[0], corners[k], corners[k + 1]) for k in range(1, len(corners) - 1))
    return np.array(clipped, dtype=np.float64).reshape(-1, 3, 3)


def submerged(triangles, height, eye, forward):
    def below(points):
        return height - points[..., 1]

    def ahead(points):
        return (points[..., [0, 2]] - eye[[0, 2]]) @ forward - VIEW_NEAR

    for distance in (below, ahead):
        sides = distance(triangles)
        inside = (sides >= 0).all(1)
        crossing = (sides >= 0).any(1) & ~inside
        triangles = np.concatenate([triangles[inside], clip(triangles[crossing], distance)])
    return triangles


def view_depth(camera, height, solids):
    eye = np.array(camera["position"], dtype=np.float64)
    forward = np.array([camera["forward"][0], camera["forward"][2]], dtype=np.float64)
    forward /= np.linalg.norm(forward)
    right = np.array([-forward[1], forward[0]])
    nearness = np.zeros((VIEW_HEIGHT, VIEW_WIDTH))
    for triangles in solids:
        seen = submerged(triangles.astype(np.float64), height, eye, forward) - eye
        ahead = seen[..., [0, 2]] @ forward
        x = (seen[..., [0, 2]] @ right / ahead / VIEW_SPREAD * 0.5 + 0.5) * VIEW_WIDTH - 0.5
        y = -seen[..., 1] / ahead * VIEW_HEIGHT - 0.5
        rasterize(nearness, np.stack([x, 1 / ahead, y], axis=2))
    drop = (np.arange(VIEW_HEIGHT)[:, None] + 0.5) / VIEW_HEIGHT
    depth = np.full(nearness.shape, DEPTH_RANGE)
    hit = nearness > 0
    depth[hit] = (drop / np.maximum(nearness, 1e-9) - (eye[1] - height))[hit]
    return depth, [float(forward[0]), float(forward[1]), 0.5 / VIEW_SPREAD, DEPTH_RANGE]


def describe_water(camera, water, solids):
    origin = depth_area(camera)
    surface = np.full((DEPTH_SIZE, DEPTH_SIZE), EMPTY)
    visible = water[water[:, :, 1].max(1) < camera["position"][1]]
    rasterize(surface, to_grid(visible, origin))
    plane = fit_plane(surface, origin)
    if plane is None:
        return None, None
    height = float(np.median(surface[surface > EMPTY]))
    depth, view = view_depth(camera, height, solids)
    image = Image.fromarray(np.round(np.clip(depth / DEPTH_RANGE, 0, 1) * 255).astype(np.uint8))
    return {"plane": [round(v, 6) for v in plane], "depthView": view}, image
