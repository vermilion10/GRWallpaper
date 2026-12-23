import sys
import zlib

import numpy as np

from clips import ClipSampler
from timeline import ACTIVE_ATTRIBUTE, GAME_OBJECT_CLASS, TRANSFORM_CLASS, TRANSFORM_DIMENSIONS

FAST_RATE = 30
SLOW_RATE = 10
SLOW_SECONDS = 8.0
MOVED = 1e-4
STILL = 1e-4
PATHS = {1: "translation", 2: "rotation", 3: "scale", 4: "euler"}


def euler_to_quaternions(degrees):
    half = np.radians(degrees) / 2
    (cx, cy, cz), (sx, sy, sz) = np.cos(half).T, np.sin(half).T
    return np.stack(
        [
            sx * cy * cz + cx * sy * sz,
            cx * sy * cz - sx * cy * sz,
            cx * cy * sz - sx * sy * cz,
            cx * cy * cz + sx * sy * sz,
        ],
        axis=1,
    )


def node_hashes(nodes, root):
    hashes = {}

    def walk(index, prefix):
        hashes[zlib.crc32(prefix.encode("utf-8"))] = index
        for child in nodes[index].get("children", []):
            name = nodes[child]["name"]
            walk(child, f"{prefix}/{name}" if prefix else name)

    walk(root, "")
    return hashes


def looping_clips(animator):
    controller = animator.read().m_Controller
    if not controller:
        return
    names = set()
    for pointer in controller.deref().read().m_AnimationClips:
        clip = pointer.deref().read()
        if clip.m_MuscleClip.m_LoopTime and clip.m_Name not in names:
            names.add(clip.m_Name)
            yield clip


def describe_motion(nodes, root, clip):
    sampler = ClipSampler(clip)
    start, stop = float(clip.m_MuscleClip.m_StartTime), float(clip.m_MuscleClip.m_StopTime)
    rate = SLOW_RATE if stop - start > SLOW_SECONDS else FAST_RATE
    times = np.linspace(start, stop, max(2, round((stop - start) * rate) + 1))
    hashes = node_hashes(nodes, root)
    tracks = []
    moving = False
    cursor = 0
    for binding in clip.m_ClipBindingConstant.genericBindings:
        if binding.isPPtrCurve:
            continue
        is_transform = binding.typeID == TRANSFORM_CLASS
        width = TRANSFORM_DIMENSIONS.get(binding.attribute, 1) if is_transform else 1
        columns = range(cursor, cursor + width)
        cursor += width
        node = hashes.get(binding.path)
        if node is None:
            continue
        if is_transform:
            path = PATHS[binding.attribute]
        elif binding.typeID == GAME_OBJECT_CLASS and binding.attribute == ACTIVE_ATTRIBUTE:
            path = "active"
        else:
            continue
        values = np.stack([sampler.sample(column, times) for column in columns], axis=1)
        moving = moving or bool((np.ptp(values, axis=0) > STILL).any())
        if path == "euler":
            path, values = "rotation", euler_to_quaternions(values)
        if path == "translation":
            values = values * (-1, 1, 1)
        elif path == "rotation":
            values = values * (1, -1, -1, 1)
        tracks.append({"node": node, "path": path, "values": np.round(values, 5).tolist()})
    if not moving:
        return None
    return {"name": clip.m_Name, "root": root, "times": np.round(times - start, 5).tolist(), "tracks": tracks}


def scene_motions(nodes, animators):
    motions = []
    for root, animator in animators:
        try:
            described = [describe_motion(nodes, root, clip) for clip in looping_clips(animator)]
        except Exception as error:
            print(f"animation of {nodes[root]['name']}: {error}", file=sys.stderr)
            continue
        motions += [motion for motion in described if motion]
    return motions


class MotionBaker:
    def __init__(self, nodes, parents, local_matrix, motions):
        self.nodes = nodes
        self.parents = parents
        self.local_matrix = local_matrix
        self.motions = motions
        self.tracks = []
        for motion in motions:
            by_node = {}
            for track in motion["tracks"]:
                by_node.setdefault(track["node"], {})[track["path"]] = np.array(track["values"])
            self.tracks.append(by_node)

    def moving(self, index):
        found = []
        for number, by_node in enumerate(self.tracks):
            node = index
            while node is not None:
                if node in by_node:
                    found.append(number)
                    break
                node = self.parents.get(node)
        return found

    def poses(self, number, index):
        count = len(self.motions[number]["times"])
        world = np.tile(np.eye(4), (count, 1, 1))
        shown = np.ones(count)
        node = index
        while node is not None:
            tracks = self.tracks[number].get(node, {})
            if tracks:
                source = self.nodes[node]
                still = {
                    "translation": source.get("translation", (0, 0, 0)),
                    "rotation": source.get("rotation", (0, 0, 0, 1)),
                    "scale": source.get("scale", (1, 1, 1)),
                }
                local = np.stack(
                    [
                        self.local_matrix({path: tracks[path][frame] if path in tracks else value for path, value in still.items()})
                        for frame in range(count)
                    ]
                )
                if "active" in tracks:
                    shown = shown * (tracks["active"][:, 0] > 0.5)
            else:
                local = self.local_matrix(self.nodes[node])
            world = local @ world
            node = self.parents.get(node)
        translation, rotation, scale = decompose(world)
        return translation, rotation, scale * np.maximum(shown, 1e-5)[:, None]


def decompose(matrices):
    basis = matrices[:, :3, :3]
    scale = np.linalg.norm(basis, axis=1)
    mirrored = np.linalg.det(basis) < 0
    scale[mirrored, 0] *= -1
    turned = basis / np.where(np.abs(scale) < 1e-8, 1, scale)[:, None, :]
    rotation = np.stack([quaternion(matrix) for matrix in turned])
    for frame in range(1, len(rotation)):
        if np.dot(rotation[frame], rotation[frame - 1]) < 0:
            rotation[frame] *= -1
    return matrices[:, :3, 3], rotation, scale


def quaternion(m):
    symmetric = np.array(
        [
            [m[0, 0] - m[1, 1] - m[2, 2], m[1, 0] + m[0, 1], m[2, 0] + m[0, 2], m[2, 1] - m[1, 2]],
            [m[1, 0] + m[0, 1], m[1, 1] - m[0, 0] - m[2, 2], m[2, 1] + m[1, 2], m[0, 2] - m[2, 0]],
            [m[2, 0] + m[0, 2], m[2, 1] + m[1, 2], m[2, 2] - m[0, 0] - m[1, 1], m[1, 0] - m[0, 1]],
            [m[2, 1] - m[1, 2], m[0, 2] - m[2, 0], m[1, 0] - m[0, 1], m[0, 0] + m[1, 1] + m[2, 2]],
        ]
    )
    values, vectors = np.linalg.eigh(symmetric)
    return vectors[:, np.argmax(values)]
