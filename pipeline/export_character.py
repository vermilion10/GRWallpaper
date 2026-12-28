# /// script
# requires-python = ">=3.11"
# dependencies = ["UnityPy>=1.25", "numpy", "Pillow"]
# ///
import argparse
import copy
import json
import math
import pathlib
import sys
import zlib

import numpy as np
import UnityPy

import effects
import scene_state
from clips import ClipSampler
from export_scene import ARRAY_BUFFER, SceneExporter, key_of
from springs import CHAIN_SCRIPT, COLLIDER_SCRIPT, describe_chain, describe_collider

TRANSFORM_CLASS = 4
EFFECT_SHADERS = "XEffect/"
PARTICLE_SHADERS = ("XEffect/Effect", "XEffect/EffectNoBatching")
LIT_SHADERS = "XCharacter/"
GLOW_MASK_SHADER = "XTransparentBloomModify"
PASS_SHADERS = (GLOW_MASK_SHADER, "XCharacter/Character-", "XCharacter/EffectCharacter", *PARTICLE_SHADERS)
BRACELET = "bracelet"
BRACELET_TRIANGLES = 1000
LONGEST_TURNING = 8
LAMP = "braceletLight"
LIGHT_SCRIPT = "XSphereLight"
RIM_KEYWORD = "_RIM"
SKINNED_MESH_RENDERER_CLASS = 137
FACE_SHADOW_KEYWORD = "_SHADOW_OBJECT_SPACE_NORMAL_MAP"
MATERIAL_CURVE = 22
TINT_ALPHA = 0x7100F6C6
RIM_ALPHA = 0x7710EBF0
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


def describe_light(light):
    if light["OutterRadiusMode"] or light["LightIntensityMode"] or light["ColorControlMode"]:
        return None
    return {
        "node": LAMP,
        "color": [round(light["Color"][channel] * light["IntensityConstant"], 4) for channel in "rgb"],
        "radius": round(light["OutterRadiusConstant"], 4),
        "softness": round(light["shadowSmoothness"], 4),
    }


def piece_rotation(angles):
    x, y, z, w = euler_to_quaternion(*(math.degrees(angle) for angle in angles))
    return [x, -y, -z, w]


class CharacterExporter(SceneExporter):
    undrawn_layers = ()

    def __init__(self, env, out_dir):
        super().__init__(env, out_dir)
        self.node_by_object = {}
        self.game_objects = []
        self.pending_skins = []
        self.prop_materials = {}
        self.particle_materials = {}
        self.pass_materials = {}
        self.attaching = False
        self.wearing = False
        self.turning = []
        self.lamp = None
        self.weapons = {}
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
                elif component.type.name == "MonoBehaviour":
                    self.load_glow_flow(component, node["mesh"])
        return index

    def keeps_shape(self, material):
        return not self.attaching or self.wearing or self.is_solid_material(material, True)

    def export_piece(self, system, render, mesh_pointer, material, extras):
        piece = effects.lasting_piece(system, render, mesh_pointer) if self.wearing else None
        mesh = self.export_mesh(mesh_pointer, [material]) if piece else None
        if mesh is None:
            return False
        extras["piece"] = {**piece, "mesh": mesh}
        return True

    def place_piece(self, index, piece):
        nodes, meshes = self.gltf.doc["nodes"], self.gltf.doc["meshes"]
        primitives = [dict(p) for p in meshes[piece["mesh"]]["primitives"]]
        for primitive in primitives:
            if self.gltf.doc["materials"][primitive["material"]]["extras"]["shader"] in PARTICLE_SHADERS:
                primitive["attributes"] = {**primitive["attributes"], "COLOR_0": self.tinted_colors(primitive, piece["color"])}
        meshes.append({"primitives": primitives})
        nodes.append({
            "name": f"{nodes[index]['name']}Piece",
            "mesh": len(meshes) - 1,
            "scale": piece["size"],
            "rotation": piece_rotation(piece["angles"]),
        })
        nodes[index].setdefault("children", []).append(len(nodes) - 1)
        if piece["speeds"]:
            self.turning.append((len(nodes) - 1, piece["angles"], piece["speeds"]))
        return len(nodes) - 1

    def tinted_colors(self, primitive, tint):
        accessors, views = self.gltf.doc["accessors"], self.gltf.doc["bufferViews"]
        count = accessors[primitive["attributes"]["POSITION"]]["count"]
        colors = np.ones((count, 4), dtype=np.float32)
        if "COLOR_0" in primitive["attributes"]:
            accessor = accessors[primitive["attributes"]["COLOR_0"]]
            start = views[accessor["bufferView"]].get("byteOffset", 0) + accessor.get("byteOffset", 0)
            colors = np.frombuffer(bytes(self.gltf.blob[start:start + count * 16]), dtype=np.float32).reshape(-1, 4)
        return self.gltf.add_accessor(np.clip(colors * np.array(tint), 0, 1).astype(np.float32), "VEC4", ARRAY_BUFFER)

    def turn_pieces(self, frame_rate):
        animation = next(a for a in self.gltf.doc["animations"] if a["name"] == BRACELET)
        accessors = self.gltf.doc["accessors"]
        periods = [2 * math.pi / abs(speed) for _, _, speeds in self.turning for speed in speeds if speed]
        lengths = [max(periods) * count for count in range(1, LONGEST_TURNING + 1)]
        uneven = [max(abs(length / period - round(length / period)) / (length / period) for period in periods) for length in lengths]
        length = max((accessors[s["input"]]["max"][0] for s in animation["samplers"]), default=lengths[int(np.argmin(uneven))])
        for node, angles, speeds in self.turning:
            turns = [round(speed * length / (2 * math.pi)) for speed in speeds]
            times = np.linspace(0, length, max(round(length * frame_rate / 2), 2) + 1)
            keys = [piece_rotation([a + 2 * math.pi * t * time / length for a, t in zip(angles, turns)]) for time in times]
            for i in range(1, len(keys)):
                if np.dot(keys[i], keys[i - 1]) < 0:
                    keys[i] = [-v for v in keys[i]]
            sampler = self.add_sampler(animation, times, np.array(keys), "VEC4")
            animation["channels"].append({"sampler": sampler, "target": {"node": node, "path": "rotation"}})

    def describe_particles(self, system, render, mesh_pointer):
        if self.wearing:
            return effects.played_emitter(system, render, mesh_pointer, BRACELET_TRIANGLES)
        describe = effects.played_emitter if self.attaching else effects.emitter
        return describe(system, render, mesh_pointer)

    def extra_pass(self, material):
        if material is None or self.attaching:
            return None
        materials = self.gltf.doc["materials"]
        source = materials[material]
        shader = source["extras"]["shader"].replace("Variant/", "")
        glows = shader == GLOW_MASK_SHADER
        blends = glows or EFFECT_SHADERS in shader or source.get("alphaMode") == "BLEND"
        if not shader.startswith(PASS_SHADERS) or not blends:
            return None
        if material not in self.pass_materials:
            self.pass_materials[material] = len(materials)
            copied = copy.deepcopy(source)
            copied["name"] = f"{source['name']}{'Glow' if glows else 'Pass'}"
            if glows:
                copied["alphaMode"] = "BLEND"
            materials.append(copied)
        return self.pass_materials[material]

    def load_glow_flow(self, component, mesh):
        name, flow = self.script_name(component)
        if name != "XEmissionFlowController":
            return
        first, last = flow.Curve.m_Curve[0], flow.Curve.m_Curve[-1]
        rate = flow.Speed * (last.value - first.value) / max(last.time - first.time, 1e-3)
        for primitive in self.gltf.doc["meshes"][mesh]["primitives"]:
            material = self.gltf.doc["materials"][primitive["material"]]
            material["extras"]["glowFlow"] = [flow.SpeedX * rate, flow.SpeedY * rate]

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
        animation = {"name": clip.m_Name, "samplers": [], "channels": []}
        self.sample_clip(clip, nodes_by_hash, frame_rate, animation)
        if animation["channels"]:
            self.gltf.doc.setdefault("animations", []).append(animation)
            return True
        return False

    def sample_clip(self, clip, nodes_by_hash, frame_rate, animation):
        sampler = ClipSampler(clip)
        bindings = clip.m_ClipBindingConstant.genericBindings
        stop = float(clip.m_MuscleClip.m_StopTime)
        start = float(clip.m_MuscleClip.m_StartTime)
        frames = max(2, int(round((stop - start) * frame_rate)) + 1)
        times = np.linspace(start, stop, frames)
        floats = []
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
            if binding.customType == MATERIAL_CURVE:
                floats.append((binding.path, binding.attribute, times, sampler.sample(curve_indices[0], times)))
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
                curve = curves.get(zlib.crc32(name.encode("utf-8")))
                if curve is not None:
                    weights[:, target] = np.clip(curve / 100.0, 0.0, 1.0)
            index = self.add_sampler(animation, times, weights.reshape(-1, 1), "SCALAR")
            animation["channels"].append({"sampler": index, "target": {"node": node, "path": "weights"}})

        if cursor != sampler.total:
            print(f"clip {clip.m_Name}: bindings use {cursor} curves, clip has {sampler.total}", file=sys.stderr)
        return floats

    def find_clips(self, patterns, skipped=()):
        clips = {}
        for obj in self.env.objects:
            if obj.type.name != "AssetBundle":
                continue
            for path, info in obj.read().m_Container:
                lowered = path.lower()
                name = lowered.rsplit("/", 1)[-1]
                if not name.endswith(".anim") or any(s in name for s in skipped):
                    continue
                rank = max((i for i, p in enumerate(patterns) if p in lowered), default=None)
                if rank is not None and rank >= clips.get(name, (-1,))[0]:
                    clips[name] = (rank, path, info.asset.deref())
        return [(path, reader) for _, path, reader in sorted(clips.values(), key=lambda clip: clip[1])]

    def attach_effect(self, root_index, clip_name, case, needle):
        nodes = self.gltf.doc["nodes"]
        _, prefab = self.find_prefab(needle.lower())
        parent = next((i for i, node in enumerate(nodes) if node["name"] == case), None) if case else root_index
        if parent is None:
            raise SystemExit(f"No node named {case}")
        first_node = len(nodes)
        materials = self.gltf.doc["materials"]
        self.attaching = True
        nodes[parent].setdefault("children", []).append(self.export_node(prefab))
        self.attaching = False
        used = set()
        emitting = self.keep_emitters(nodes[parent]["children"][-1], clip_name)
        for index in self.subtree(nodes[parent]["children"][-1]):
            node = nodes[index]
            extras = node.pop("extras", {})
            if index in emitting:
                node["extras"] = {"emitter": emitting[index]}
            if "mesh" not in node or not self.is_solid(node, extras, bool(clip_name)):
                node.pop("mesh", None)
                continue
            used |= {p["material"] for p in self.gltf.doc["meshes"][node["mesh"]]["primitives"]}
        if clip_name:
            used = self.separate_prop_materials(used, first_node)
        self.pending_skins = [(i, r) for i, r in self.pending_skins if i < first_node or "mesh" in nodes[i]]
        for index in used if clip_name else ():
            materials[index]["extras"]["prop"] = True
        return {"animation": clip_name, "needle": needle, "first": first_node, "materials": sorted(used), "emits": bool(emitting)}

    def attach_bracelet(self, root_index, case, needle):
        nodes, meshes = self.gltf.doc["nodes"], self.gltf.doc["meshes"]
        _, prefab = self.find_prefab(needle.lower())
        parent = next((i for i, node in enumerate(nodes) if node["name"] == case), None)
        if parent is None:
            raise SystemExit(f"No node named {case}")
        first = len(nodes)
        self.attaching = self.wearing = True
        top = self.export_node(prefab)
        self.attaching = self.wearing = False
        nodes[parent].setdefault("children", []).append(top)
        shown = set(self.active_nodes(top))
        worn = []
        for index in list(self.subtree(top)):
            node = nodes[index]
            extras = node.pop("extras", {})
            emitter = extras.get("emitter")
            light = extras.get("scripts", {}).get(LIGHT_SCRIPT)
            if index in shown and light:
                node["name"] = LAMP
                self.lamp = describe_light(light)
            if index in shown and "piece" in extras:
                node = nodes[self.place_piece(index, extras["piece"])]
            if index in shown and emitter and self.is_worn(emitter["material"]):
                material = self.worn_material(emitter["material"], extras, len(worn))
                node["extras"] = {"emitter": {**emitter, "animation": BRACELET, "material": material}}
                worn.append(material)
            if "mesh" not in node:
                continue
            primitives = [p for p in meshes[node["mesh"]]["primitives"] if self.is_worn(p.get("material"))]
            if index not in shown or extras.get("rendererEnabled") is False or not primitives:
                node.pop("mesh")
                continue
            copied = []
            for primitive in primitives:
                worn.append(self.worn_material(primitive["material"], extras, len(worn)))
                copied.append({**primitive, "material": worn[-1]})
            node["mesh"] = len(meshes)
            meshes.append({"primitives": copied})
        return {"animation": BRACELET, "first": first, "last": len(nodes) - 1, "materials": worn}

    def attach_weapon(self, held):
        nodes, meshes, materials = (self.gltf.doc[key] for key in ("nodes", "meshes", "materials"))
        target, source = held.split("=", 1)
        clip_name, case = target.split("@", 1)
        needle, controller, pose = (source.split("|") + ["", ""])[:3]
        if (case, needle) not in self.weapons:
            _, prefab = self.find_prefab(needle)
            parent = next((i for i, node in enumerate(nodes) if node["name"] == case), None)
            if parent is None:
                raise SystemExit(f"No node named {case}")
            first_node = len(nodes)
            top = self.export_node(prefab)
            nodes[parent].setdefault("children", []).append(top)
            shown = set(self.active_nodes(top))
            used = {}
            for index in self.subtree(top):
                node = nodes[index]
                extras = node.pop("extras", {})
                if "mesh" not in node:
                    continue
                if index not in shown or not self.is_solid(node, extras, False):
                    node.pop("mesh")
                    continue
                copied = copy.deepcopy(meshes[node["mesh"]])
                for primitive in copied["primitives"]:
                    source = primitive["material"]
                    if source not in used:
                        used[source] = len(materials)
                        name = f"{materials[source]['name']}Weapon{len(self.weapons)}"
                        materials.append({**copy.deepcopy(materials[source]), "name": name})
                    primitive["material"] = used[source]
                node["mesh"] = len(meshes)
                meshes.append(copied)
            self.pending_skins = [(i, r) for i, r in self.pending_skins if i < first_node or "mesh" in nodes[i]]
            self.weapons[case, needle] = (top, sorted(used.values()))
        top, used = self.weapons[case, needle]
        return {"animation": clip_name, "top": top, "materials": used, "controller": controller, "pose": pose}

    def pose_weapon(self, weapon, frame_rate):
        if weapon["pose"]:
            animation = next(a for a in self.gltf.doc["animations"] if a["name"] == weapon["animation"])
            clip = next((c for c in self.controller_clips(weapon["controller"]) if c.m_Name.lower() == weapon["pose"].lower()), None)
            if clip:
                self.sample_clip(clip, self.path_hashes(weapon["top"]), frame_rate, animation)
        names = [self.gltf.doc["materials"][index]["name"] for index in weapon["materials"]]
        return {"animation": weapon["animation"], "materials": names, "fade": []}

    def controller_clips(self, needle):
        for obj in self.env.objects:
            if obj.type.name != "AssetBundle":
                continue
            for path, info in obj.read().m_Container:
                if path.lower() == needle:
                    return [pointer.deref().read() for pointer in info.asset.deref().read().m_AnimationClips]
        return []

    def active_nodes(self, index):
        node = self.gltf.doc["nodes"][index]
        if node.get("extras", {}).get("active") is False:
            return
        yield index
        for child in node.get("children", []):
            yield from self.active_nodes(child)

    def is_worn(self, index):
        shader = self.gltf.doc["materials"][index]["extras"]["shader"] if index is not None else ""
        return shader in PARTICLE_SHADERS or LIT_SHADERS in shader

    def worn_material(self, source, extras, number):
        materials = self.gltf.doc["materials"]
        copied = copy.deepcopy(materials[source])
        copied["name"] = f"{copied['name']}Bracelet{number}"
        copied["extras"].pop("prop", None)
        for entry in extras.get("scripts", {}).get("XUvController", {}).get("Scrollers", []):
            copied["extras"].setdefault("scroll", {})[entry["TextureName"]] = [entry["Speed"]["x"], entry["Speed"]["y"]]
            if entry.get("UseCustomScaleOffset"):
                placed = [entry["CustomScaleOffset"][axis] for axis in "xyzw"]
                copied["extras"].setdefault("textureTransforms", {})[entry["TextureName"]] = placed
        materials.append(copied)
        return len(materials) - 1

    def keep_emitters(self, index, clip_name):
        node = self.gltf.doc["nodes"][index]
        extras = node.get("extras", {})
        if not clip_name or extras.get("active") is False:
            return {}
        kept = {}
        for child in node.get("children", []):
            kept.update(self.keep_emitters(child, clip_name))
        emitter = extras.get("emitter")
        if emitter:
            shader = self.gltf.doc["materials"][emitter["material"]]["extras"]["shader"]
            if shader in PARTICLE_SHADERS or LIT_SHADERS in shader:
                kept[index] = {**emitter, "animation": clip_name, "material": self.particle_material(emitter["material"])}
        return kept

    def particle_material(self, source):
        materials = self.gltf.doc["materials"]
        if source not in self.particle_materials:
            self.particle_materials[source] = len(materials)
            materials.append({**copy.deepcopy(materials[source]), "name": f"{materials[source]['name']}Particles{source}"})
        return self.particle_materials[source]

    def separate_prop_materials(self, used, first_node):
        nodes, meshes, materials = (self.gltf.doc[key] for key in ("nodes", "meshes", "materials"))

        def worn(node):
            return {p["material"] for p in meshes[node["mesh"]]["primitives"] if "material" in p}

        body = set().union(*(worn(node) for node in nodes[:first_node] if "mesh" in node))
        for index in sorted(used & body):
            if index not in self.prop_materials and not materials[index]["extras"].get("prop"):
                self.prop_materials[index] = len(materials)
                materials.append({**copy.deepcopy(materials[index]), "name": f"{materials[index]['name']}Prop"})
        for node in nodes[first_node:]:
            if "mesh" not in node or not worn(node) & self.prop_materials.keys():
                continue
            mesh = copy.deepcopy(meshes[node["mesh"]])
            for primitive in mesh["primitives"]:
                primitive["material"] = self.prop_materials.get(primitive["material"], primitive["material"])
            node["mesh"] = len(meshes)
            meshes.append(mesh)
        return {self.prop_materials.get(index, index) for index in used}

    def is_solid(self, node, extras, allow_effects):
        if extras.get("active") is False or extras.get("rendererEnabled") is False or "particles" in extras:
            return False
        primitives = self.gltf.doc["meshes"][node["mesh"]]["primitives"]
        return all(self.is_solid_material(primitive.get("material"), allow_effects) for primitive in primitives)

    def is_solid_material(self, index, allow_effects):
        source = self.gltf.doc["materials"][index] if index is not None else {}
        material = source.get("extras", {})
        glows = any(RIM_KEYWORD in keyword for keyword in material.get("keywords", []))
        textured = "baseColorTexture" in source.get("pbrMetallicRoughness", {})
        covers = textured and material.get("floats", {}).get("_ZWrite") == 1
        return EFFECT_SHADERS not in material.get("shader", EFFECT_SHADERS) or (allow_effects and (glows or covers))

    def subtree(self, index):
        yield index
        for child in self.gltf.doc["nodes"][index].get("children", []):
            yield from self.subtree(child)

    def effect_clips(self, game_object):
        for component in self.components(game_object):
            if component.type.name != "Animator":
                continue
            controller = component.read().m_Controller
            if controller:
                yield from (pointer.deref().read() for pointer in controller.deref().read().m_AnimationClips)

    def animate_effect(self, effect, frame_rate):
        animation = next(a for a in self.gltf.doc["animations"] if a["name"] == effect["animation"])
        active = {}
        for index, game_object in self.game_objects:
            if index < effect["first"] or index > effect["last"]:
                continue
            for clip in self.effect_clips(game_object):
                active.setdefault(clip.m_Name, (clip, {}))[1].update(self.path_hashes(index))
        fade = []
        for clip, nodes_by_hash in active.values():
            sampled = self.sample_clip(clip, nodes_by_hash, frame_rate, animation)
            fade = fade or self.fade_curve(sampled, nodes_by_hash)
        names = [self.gltf.doc["materials"][index]["name"] for index in effect["materials"]]
        return {"animation": effect["animation"], "materials": names, "fade": fade}

    def fade_curve(self, floats, nodes_by_hash):
        nodes = self.gltf.doc["nodes"]
        shown = [(attribute, times, values) for path, attribute, times, values in floats if "mesh" in nodes[nodes_by_hash[path]]]
        tint = next(((t, v) for a, t, v in shown if a == TINT_ALPHA), None)
        rim = next((v for a, _, v in shown if a == RIM_ALPHA), None)
        if tint is None:
            return []
        times, tint = tint
        rim = np.ones_like(tint) if rim is None else rim
        keys = np.round(np.stack([times, tint, rim], axis=1), 3)
        changing = np.any(np.abs(np.diff(keys[:, 1:], axis=0)) > 0.0005, axis=1)
        kept = [i for i in range(len(keys)) if i in (0, len(keys) - 1) or changing[i - 1] or changing[i]]
        return keys[kept].tolist()

    def run_character(self, needle, name, clip_patterns, frame_rate, effects=(), skipped=(), bracelet=None, weapons=()):
        prefab_path, root = self.find_prefab(needle)
        root_index = self.export_node(root)
        attached = []
        for effect in effects:
            target, needle = effect.split("=", 1)
            clip_name, _, case = target.partition("@")
            attached.append(self.attach_effect(root_index, clip_name, case, needle))
            attached[-1]["last"] = len(self.gltf.doc["nodes"]) - 1
        worn = self.attach_bracelet(root_index, *bracelet.split("=", 1)) if bracelet else None
        clips = self.find_clips(clip_patterns, skipped)
        playable = {path.lower().rsplit("/", 1)[-1].removesuffix(".anim") for path, _ in clips}
        wielded = [self.attach_weapon(weapon) for weapon in weapons if weapon.split("@", 1)[0].lower() in playable]
        self.gltf.doc["scenes"][0]["nodes"] = [root_index]
        self.build_skins(root_index)
        nodes_by_hash = self.path_hashes(root_index)

        exported = []
        for _, reader in clips:
            clip = reader.read()
            if self.export_clip(clip, nodes_by_hash, frame_rate):
                exported.append(clip.m_Name)
        if not exported:
            raise SystemExit(f"No animation in the bundles matches {' or '.join(clip_patterns) or 'an empty --clips'}. The game may keep them in a shared bundle that is not decrypted yet; coatings.py finds it")
        shown = [e for e in attached if (e["materials"] or e["emits"]) and e["animation"] in exported]
        props = [prop for prop in [self.animate_effect(effect, frame_rate) for effect in shown] if prop["materials"]]
        props += [self.pose_weapon(weapon, frame_rate) for weapon in wielded if weapon["materials"]]
        if worn and worn["materials"]:
            self.gltf.doc["animations"].append({"name": BRACELET, "samplers": [], "channels": []})
            props.append({**self.animate_effect(worn, frame_rate), **({"light": self.lamp} if self.lamp else {})})
            if self.turning:
                self.turn_pieces(frame_rate)
            if not self.gltf.doc["animations"][-1]["channels"]:
                self.gltf.doc["animations"].pop()
        for node in self.gltf.doc["nodes"]:
            if node.get("extras", {}).get("emitter", {}).get("animation", exported[0]) not in (*exported, BRACELET):
                del node["extras"]["emitter"]
        springs = self.export_springs()
        self.gltf.doc["scenes"][0]["extras"] = {"source": prefab_path, "springs": springs, "props": props}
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
    parser.add_argument(
        "--effect",
        action="append",
        default=[],
        help="Object shown during one clip, or always without a clip, as [<clip>][@<node>]=<prefab path substring>",
    )
    parser.add_argument("--bracelet", help="Bracelet worn all the time, as <node>=<prefab path substring>")
    parser.add_argument(
        "--weapon",
        action="append",
        default=[],
        help="Weapon held during one clip, as <clip>@<node>=<prefab path>[|<controller path>|<pose>]. Repeatable",
    )
    parser.add_argument("--effects-from", type=pathlib.Path, action="append", default=[], help="Directories of decrypted bundles that hold the effects")
    parser.add_argument("--skip-clips", action="append", default=[], help="Substring of clip names to leave out")
    parser.add_argument("--fps", type=float, default=30.0)
    parser.add_argument("--output", type=pathlib.Path, required=True)
    parser.add_argument("--name", default="character")
    args = parser.parse_args()

    files = list({p.name: str(p) for folder in (args.bundles, *args.effects_from) for p in folder.rglob("*.ab")}.values())
    if not files:
        raise SystemExit(f"No .ab files under {args.bundles}")
    env = UnityPy.load(*files)
    exporter = CharacterExporter(env, args.output)
    clips = [c.lower() for c in args.clips]
    summary = exporter.run_character(args.prefab.lower(), args.name, clips, args.fps, args.effect, args.skip_clips, args.bracelet, args.weapon)
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
