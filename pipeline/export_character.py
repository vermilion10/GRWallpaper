# /// script
# requires-python = ">=3.11"
# dependencies = ["UnityPy>=1.25", "numpy", "Pillow"]
# ///
import argparse
import json
import math
import pathlib
import struct
import sys
import zlib

import numpy as np
import UnityPy

import scene_state
from export_scene import ARRAY_BUFFER, SceneExporter, key_of
from springs import CHAIN_SCRIPT, COLLIDER_SCRIPT, describe_chain, describe_collider

TRANSFORM_CLASS = 4
SKINNED_MESH_RENDERER_CLASS = 137
FACE_SHADOW_KEYWORD = "_SHADOW_OBJECT_SPACE_NORMAL_MAP"
TRANSFORM_DIMENSIONS = {1: 3, 2: 4, 3: 3, 4: 3}


def convert_matrix(m):
    rows = [
        [m.e00, m.e01, m.e02, m.e03],
        [m.e10, m.e11, m.e12, m.e13],
        [m.e20, m.e21, m.e22, m.e23],
        [m.e30, m.e31, m.e32, m.e33],
    ]
    flip = np.diag([-1.0, 1.0, 1.0, 1.0])
    converted = flip @ np.asarray(rows, dtype=np.float64) @ flip
    return converted.T.reshape(-1).astype(np.float32)


def euler_to_quaternion(x, y, z):
    x, y, z = (math.radians(v) * 0.5 for v in (x, y, z))
    cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
    return (
        sx * cy * cz + cx * sy * sz,
        cx * sy * cz - sx * cy * sz,
        cx * cy * sz - sx * sy * cz,
        cx * cy * cz + sx * sy * sz,
    )


class StreamedCurves:
    def __init__(self, words, curve_count):
        raw = np.asarray(words, dtype=np.uint32).tobytes()
        keys = [[] for _ in range(curve_count)]
        offset = 0
        while offset + 8 <= len(raw):
            time, count = struct.unpack_from("<fi", raw, offset)
            offset += 8
            for _ in range(count):
                index, c0, c1, c2, c3 = struct.unpack_from("<i4f", raw, offset)
                offset += 20
                if 0 <= index < curve_count:
                    keys[index].append((time, c0, c1, c2, c3))
        self.curves = []
        for curve in keys:
            curve.sort(key=lambda k: k[0])
            self.curves.append(np.asarray(curve, dtype=np.float64).reshape(-1, 5))

    def sample(self, index, times):
        curve = self.curves[index]
        if curve.shape[0] == 0:
            return np.zeros_like(times)
        positions = np.searchsorted(curve[:, 0], times, side="right") - 1
        positions = np.clip(positions, 0, curve.shape[0] - 1)
        key = curve[positions]
        dt = np.where(np.isfinite(key[:, 0]), times - key[:, 0], 0.0)
        dt = np.maximum(dt, 0.0)
        return ((key[:, 1] * dt + key[:, 2]) * dt + key[:, 3]) * dt + key[:, 4]


class ClipSampler:
    def __init__(self, clip):
        data = clip.m_MuscleClip.m_Clip.data
        self.streamed_count = int(data.m_StreamedClip.curveCount)
        self.streamed = StreamedCurves(data.m_StreamedClip.data, self.streamed_count)
        self.dense = data.m_DenseClip
        self.dense_count = int(self.dense.m_CurveCount)
        self.dense_samples = np.asarray(self.dense.m_SampleArray, dtype=np.float64)
        if self.dense_count and self.dense.m_FrameCount:
            self.dense_samples = self.dense_samples.reshape(int(self.dense.m_FrameCount), self.dense_count)
        constant = data.m_ConstantClip.data if data.m_ConstantClip is not None else []
        self.constant = np.asarray(constant, dtype=np.float64)
        self.total = self.streamed_count + self.dense_count + len(self.constant)

    def sample(self, index, times):
        if index < self.streamed_count:
            return self.streamed.sample(index, times)
        index -= self.streamed_count
        if index < self.dense_count:
            frames = (times - self.dense.m_BeginTime) * self.dense.m_SampleRate
            frames = np.clip(frames, 0, self.dense_samples.shape[0] - 1)
            low = np.floor(frames).astype(int)
            high = np.minimum(low + 1, self.dense_samples.shape[0] - 1)
            blend = frames - low
            column = self.dense_samples[:, index]
            return column[low] * (1 - blend) + column[high] * blend
        index -= self.dense_count
        return np.full_like(times, self.constant[index])


class CharacterExporter(SceneExporter):
    def __init__(self, env, out_dir):
        super().__init__(env, out_dir)
        self.node_by_object = {}
        self.game_objects = []
        self.pending_skins = []
        self.skipped_bindings = 0

    def export_node(self, game_object_reader):
        game_object = game_object_reader.read()
        index = super().export_node(game_object_reader)
        self.node_by_object[key_of(game_object_reader)] = index
        self.game_objects.append((index, game_object))
        node = self.gltf.doc["nodes"][index]
        if "mesh" in node:
            for component in self.components(game_object):
                if component.type.name == "SkinnedMeshRenderer":
                    self.pending_skins.append((index, component.read()))
        return index

    def export_reflection(self, pointer):
        reader = pointer.deref()
        if reader.type.name != "Cubemap":
            return None
        key = key_of(reader)
        if self.texture_cache.get(key) is None:
            texture = reader.read()
            self.texture_cache[key] = (self.add_image(scene_state.reflection_atlas(texture), texture.m_Name),)
        return self.texture_cache[key]

    def ensure_weights(self, mesh_index):
        primitives = self.gltf.doc["meshes"][mesh_index]["primitives"]
        if all("JOINTS_0" in p["attributes"] for p in primitives):
            return
        count = self.gltf.doc["accessors"][primitives[0]["attributes"]["POSITION"]]["count"]
        joints = self.gltf.add_accessor(np.zeros((count, 4), dtype=np.uint16), "VEC4", ARRAY_BUFFER)
        weights = np.zeros((count, 4), dtype=np.float32)
        weights[:, 0] = 1.0
        weights = self.gltf.add_accessor(weights, "VEC4", ARRAY_BUFFER)
        for primitive in primitives:
            primitive["attributes"] = {**primitive["attributes"], "JOINTS_0": joints, "WEIGHTS_0": weights}

    def build_skins(self, root_index):
        skins = []
        for node_index, renderer in self.pending_skins:
            joints = []
            for bone in renderer.m_Bones:
                try:
                    transform = bone.deref().read()
                    joints.append(self.node_by_object.get(key_of(transform.m_GameObject.deref())))
                except Exception:
                    joints.append(None)
            if not joints or any(j is None for j in joints):
                print(f"skin on node {node_index}: unresolved bones", file=sys.stderr)
                continue
            self.ensure_weights(self.gltf.doc["nodes"][node_index]["mesh"])
            mesh = renderer.m_Mesh.deref().read()
            bind_poses = np.stack([convert_matrix(m) for m in mesh.m_BindPose]) if mesh.m_BindPose else None
            skin = {"joints": joints, "skeleton": root_index}
            facing = self.node_of(renderer.m_RootBone)
            if facing is not None:
                for primitive in self.gltf.doc["meshes"][self.gltf.doc["nodes"][node_index]["mesh"]]["primitives"]:
                    extras = self.gltf.doc["materials"][primitive["material"]]["extras"]
                    if FACE_SHADOW_KEYWORD in extras["keywords"]:
                        extras["facing"] = self.gltf.doc["nodes"][facing]["name"]
            if bind_poses is not None and len(bind_poses) == len(joints):
                skin["inverseBindMatrices"] = self.gltf.add_accessor(bind_poses, "MAT4", None)
            skins.append(skin)
            self.gltf.doc["nodes"][node_index]["skin"] = len(skins) - 1
        if skins:
            self.gltf.doc["skins"] = skins

    def node_of(self, pointer):
        if not pointer:
            return None
        return self.node_by_object.get(key_of(pointer.deref_parse_as_object().m_GameObject.deref()))

    def export_springs(self):
        nodes = self.gltf.doc["nodes"]
        colliders = []
        collider_index = {}
        chains = []
        for index, game_object in self.game_objects:
            for component in self.components(game_object):
                if component.type.name != "MonoBehaviour":
                    continue
                name, _ = self.script_name(component)
                if name == COLLIDER_SCRIPT:
                    collider_index[key_of(component)] = len(colliders)
                    colliders.append(describe_collider(nodes[index]["name"], component.read_typetree(check_read=False)))
                elif name == CHAIN_SCRIPT:
                    chains.append(component)
        described = []
        for component in chains:
            data = component.read_typetree(check_read=False)
            pointers = component.read_typetree(wrap=True, check_read=False)
            root = self.node_of(pointers.Root)
            if root is None or not data["m_Enabled"] or not pointers.BoneDataSO:
                continue
            settings = pointers.BoneDataSO.deref().read_typetree(check_read=False)
            touched = [collider_index.get(key_of(c.deref())) for c in pointers.Colliders if c]
            excluded = {self.node_of(e) for e in pointers.Exclusions}
            described.append(
                describe_chain(nodes, root, excluded, data, settings, [c for c in touched if c is not None])
            )
        return {"colliders": colliders, "chains": described} if described else None

    def node_paths(self, root_index):
        paths = {}

        def walk(index, prefix):
            paths[prefix] = index
            for child in self.gltf.doc["nodes"][index].get("children", []):
                name = self.gltf.doc["nodes"][child]["name"]
                walk(child, f"{prefix}/{name}" if prefix else name)

        walk(root_index, "")
        return paths

    def path_hashes(self, root_index):
        return {zlib.crc32(path.encode("utf-8")): index for path, index in self.node_paths(root_index).items()}

    def add_sampler(self, animation, times, values, kind):
        sampler = {
            "input": self.gltf.add_accessor(times.astype(np.float32).reshape(-1, 1), "SCALAR", None, with_bounds=True),
            "output": self.gltf.add_accessor(values.astype(np.float32), kind, None),
            "interpolation": "LINEAR",
        }
        animation["samplers"].append(sampler)
        return len(animation["samplers"]) - 1

    def export_clip(self, clip, nodes_by_hash, frame_rate):
        sampler = ClipSampler(clip)
        bindings = clip.m_ClipBindingConstant.genericBindings
        stop = float(clip.m_MuscleClip.m_StopTime)
        start = float(clip.m_MuscleClip.m_StartTime)
        frames = max(2, int(round((stop - start) * frame_rate)) + 1)
        times = np.linspace(start, stop, frames)
        animation = {"name": clip.m_Name, "samplers": [], "channels": []}
        morph_curves = {}
        cursor = 0

        for binding in bindings:
            type_id = binding.typeID if binding.typeID is not None else binding.classID
            if binding.isPPtrCurve:
                continue
            dimension = TRANSFORM_DIMENSIONS.get(binding.attribute, 1) if type_id == TRANSFORM_CLASS else 1
            curve_indices = list(range(cursor, cursor + dimension))
            cursor += dimension
            node = nodes_by_hash.get(binding.path)
            if node is None:
                self.skipped_bindings += 1
                continue
            if type_id == SKINNED_MESH_RENDERER_CLASS:
                morph_curves.setdefault(node, {})[binding.attribute] = sampler.sample(curve_indices[0], times)
                continue
            if type_id != TRANSFORM_CLASS:
                self.skipped_bindings += 1
                continue
            values = np.stack([sampler.sample(i, times) for i in curve_indices], axis=1)
            if binding.attribute == 1:
                values[:, 0] *= -1
                path, kind = "translation", "VEC3"
            elif binding.attribute == 2:
                values = values * np.array([1, -1, -1, 1])
                values /= np.maximum(np.linalg.norm(values, axis=1, keepdims=True), 1e-8)
                path, kind = "rotation", "VEC4"
            elif binding.attribute == 4:
                quats = np.asarray([euler_to_quaternion(*row) for row in values])
                values = quats * np.array([1, -1, -1, 1])
                path, kind = "rotation", "VEC4"
            else:
                path, kind = "scale", "VEC3"
            index = self.add_sampler(animation, times, values, kind)
            animation["channels"].append({"sampler": index, "target": {"node": node, "path": path}})

        for node, curves in morph_curves.items():
            mesh_index = self.gltf.doc["nodes"][node].get("mesh")
            if mesh_index is None:
                continue
            names = self.gltf.doc["meshes"][mesh_index].get("extras", {}).get("targetNames", [])
            if not names:
                continue
            weights = np.zeros((frames, len(names)))
            for target, name in enumerate(names):
                curve = curves.get(zlib.crc32(f"blendShape.{name}".encode("utf-8")))
                if curve is not None:
                    weights[:, target] = np.clip(curve / 100.0, 0.0, 1.0)
            index = self.add_sampler(animation, times, weights.reshape(-1, 1), "SCALAR")
            animation["channels"].append({"sampler": index, "target": {"node": node, "path": "weights"}})

        if cursor != sampler.total:
            print(f"clip {clip.m_Name}: bindings use {cursor} curves, clip has {sampler.total}", file=sys.stderr)
        if animation["channels"]:
            self.gltf.doc.setdefault("animations", []).append(animation)
            return True
        return False

    def find_clips(self, patterns):
        clips = []
        for obj in self.env.objects:
            if obj.type.name != "AssetBundle":
                continue
            for path, info in obj.read().m_Container:
                lowered = path.lower()
                if lowered.endswith(".anim") and any(p in lowered for p in patterns):
                    clips.append((path, info.asset.deref()))
        clips.sort(key=lambda item: item[0])
        return clips

    def run_character(self, needle, name, clip_patterns, frame_rate):
        prefab_path, root = self.find_prefab(needle)
        root_index = self.export_node(root)
        self.gltf.doc["scenes"][0]["nodes"] = [root_index]
        self.build_skins(root_index)
        nodes_by_hash = self.path_hashes(root_index)

        exported = []
        for path, reader in self.find_clips(clip_patterns):
            clip = reader.read()
            if self.export_clip(clip, nodes_by_hash, frame_rate):
                exported.append(clip.m_Name)
        springs = self.export_springs()
        self.gltf.doc["scenes"][0]["extras"] = {"source": prefab_path, "springs": springs}
        self.gltf.write(self.out_dir, name)
        return {
            "prefab": prefab_path,
            "nodes": len(self.gltf.doc["nodes"]),
            "meshes": len(self.gltf.doc.get("meshes", [])),
            "skins": len(self.gltf.doc.get("skins", [])),
            "materials": len(self.gltf.doc.get("materials", [])),
            "animations": exported,
            "springChains": len(springs["chains"]) if springs else 0,
            "unresolvedBindings": self.skipped_bindings,
            "binBytes": len(self.gltf.blob),
        }


def main():
    parser = argparse.ArgumentParser(description="Export a decrypted Unity character prefab with skin and clips to glTF")
    parser.add_argument("bundles", type=pathlib.Path, help="Directory of decrypted bundles")
    parser.add_argument("prefab", help="Substring of the prefab container path, e.g. r1luxiyamd010021.prefab")
    parser.add_argument("--clips", action="append", default=[], help="Substring of .anim container paths to include")
    parser.add_argument("--fps", type=float, default=30.0)
    parser.add_argument("--output", type=pathlib.Path, required=True)
    parser.add_argument("--name", default="character")
    args = parser.parse_args()

    files = [str(p) for p in args.bundles.rglob("*.ab")]
    if not files:
        raise SystemExit(f"No .ab files under {args.bundles}")
    env = UnityPy.load(*files)
    exporter = CharacterExporter(env, args.output)
    summary = exporter.run_character(args.prefab.lower(), args.name, [c.lower() for c in args.clips], args.fps)
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
