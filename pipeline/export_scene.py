# /// script
# requires-python = ">=3.11"
# dependencies = ["UnityPy>=1.25", "numpy", "Pillow", "texture2ddecoder"]
# ///
import argparse
import json
import pathlib
import re
import sys

import numpy as np
import UnityPy
from PIL import Image
from UnityPy.helpers.MeshHelper import MeshHandler

import effects
import scene_state
import shapes
from motion import scene_motions
from timeline import StateTimelines

ARRAY_BUFFER = 34962
ELEMENT_ARRAY_BUFFER = 34963
FLOAT = 5126
UNSIGNED_INT = 5125
UNSIGNED_SHORT = 5123

REPEAT = 10497
CLAMP_TO_EDGE = 33071
MIRRORED_REPEAT = 33648
WRAP_MODES = {0: REPEAT, 1: CLAMP_TO_EDGE, 2: MIRRORED_REPEAT}
SAMPLER_WRAPS = [(REPEAT, REPEAT), (CLAMP_TO_EDGE, CLAMP_TO_EDGE)]
SAMPLER_WRAPS += [(s, t) for s in WRAP_MODES.values() for t in WRAP_MODES.values() if (s, t) not in SAMPLER_WRAPS]

SRGB = 1

SHADOWS_ONLY = 3
SCRIPT_EXTRAS = {
    "XUvController",
    "XCameraGyroController",
    "CinemachineVirtualCamera",
    "XSceneBillboard",
    "XCloudsGroup",
    "XSphereLight",
}


UNITY_BOOKKEEPING = {
    "m_GameObject",
    "m_Script",
    "m_ObjectHideFlags",
    "m_CorrespondingSourceObject",
    "m_PrefabInstance",
    "m_PrefabAsset",
    "m_EditorHideFlags",
    "m_EditorClassIdentifier",
}


def key_of(reader):
    return (reader.assets_file.name, reader.path_id)


def plain(value):
    if isinstance(value, dict):
        return {k: plain(v) for k, v in value.items() if k not in UNITY_BOOKKEEPING}
    if isinstance(value, list):
        return [plain(v) for v in value]
    if isinstance(value, float):
        return round(value, 6)
    return value


def unity_to_gltf_position(v):
    return [-v.x, v.y, v.z]


def unity_to_gltf_rotation(q):
    return [q.x, -q.y, -q.z, q.w]


def srgb_to_linear(value):
    return value / 12.92 if value <= 0.04045 else ((value + 0.055) / 1.055) ** 2.4


def linear_color(color):
    return [srgb_to_linear(color.r), srgb_to_linear(color.g), srgb_to_linear(color.b), color.a]


def is_two_pass_cutout(floats):
    return float(floats.get("_Mode", 0.0)) == 1.0 and float(floats.get("_ZWrite", 1.0)) == 0.0


def normal_image(image):
    pixels = np.asarray(image.convert("RGBA"), dtype=np.float32) / 255
    x = pixels[..., 0] * pixels[..., 3] * 2 - 1
    y = pixels[..., 1] * 2 - 1
    z = np.sqrt(1 - np.minimum(x * x + y * y, 1))
    encoded = (np.stack([x, y, z], axis=-1) * 0.5 + 0.5) * 255
    return Image.fromarray(np.rint(encoded).astype(np.uint8), "RGB")


class GltfBuilder:
    def __init__(self):
        self.doc = {
            "asset": {"version": "2.0", "generator": "GRWallpaper export_scene"},
            "scene": 0,
            "scenes": [{"nodes": []}],
            "nodes": [],
            "meshes": [],
            "materials": [],
            "textures": [],
            "images": [],
            "samplers": [{"magFilter": 9729, "minFilter": 9987, "wrapS": s, "wrapT": t} for s, t in SAMPLER_WRAPS],
            "accessors": [],
            "bufferViews": [],
            "buffers": [],
            "extensionsUsed": [],
        }
        self.blob = bytearray()

    def use_extension(self, name):
        if name not in self.doc["extensionsUsed"]:
            self.doc["extensionsUsed"].append(name)

    def add_view(self, data, target):
        while len(self.blob) % 4:
            self.blob.append(0)
        offset = len(self.blob)
        self.blob.extend(data)
        view = {"buffer": 0, "byteOffset": offset, "byteLength": len(data)}
        if target is not None:
            view["target"] = target
        self.doc["bufferViews"].append(view)
        return len(self.doc["bufferViews"]) - 1

    def add_accessor(self, array, kind, target, with_bounds=False):
        array = np.ascontiguousarray(array)
        component = {np.dtype(np.uint32): UNSIGNED_INT, np.dtype(np.uint16): UNSIGNED_SHORT}.get(array.dtype, FLOAT)
        view = self.add_view(array.tobytes(), target)
        accessor = {"bufferView": view, "componentType": component, "count": int(array.shape[0]), "type": kind}
        if with_bounds:
            accessor["min"] = array.min(axis=0).tolist()
            accessor["max"] = array.max(axis=0).tolist()
        self.doc["accessors"].append(accessor)
        return len(self.doc["accessors"]) - 1

    def write(self, out_dir, name):
        out_dir.mkdir(parents=True, exist_ok=True)
        bin_name = f"{name}.bin"
        (out_dir / bin_name).write_bytes(bytes(self.blob))
        self.doc["buffers"] = [{"uri": bin_name, "byteLength": len(self.blob)}]
        for key in ("extensionsUsed", "textures", "images", "materials", "meshes"):
            if not self.doc[key]:
                del self.doc[key]
        (out_dir / f"{name}.gltf").write_text(json.dumps(self.doc, indent=1), encoding="utf-8")


OWN_LIGHT_DIRECTION = {"uimain3dxiahuo"}


def sunlight(light):
    color = light.m_Color
    return {"color": [color.r, color.g, color.b, 1.0], "intensity": light.m_Intensity}


class SceneExporter:
    undrawn_layers = (0,)

    def __init__(self, env, out_dir):
        self.env = env
        self.out_dir = out_dir
        self.gltf = GltfBuilder()
        self.mesh_cache = {}
        self.animators = []
        self.skinned = []
        self.nodes_by_key = {}
        self.material_cache = {}
        self.texture_cache = {}
        self.lightmap_by_renderer = {}
        self.lightmap_sets = []
        self.state_by_renderer = {}
        self.state_activity = {}
        self.post_process = None
        self.skipped = {"particles": 0, "missingMesh": 0, "badMesh": 0}

    def find_prefab(self, needle):
        for obj in self.env.objects:
            if obj.type.name != "AssetBundle":
                continue
            bundle = obj.read()
            for path, info in bundle.m_Container:
                if path.lower().endswith(".prefab") and needle in path.lower():
                    target = info.asset.deref()
                    if target.type.name == "GameObject":
                        return path, target
        raise SystemExit(f"No prefab matching '{needle}' found")

    def script_name(self, reader):
        try:
            data = reader.read_typetree(wrap=True, check_read=False)
            return data.m_Script.deref_parse_as_object().m_ClassName, data
        except Exception:
            return None, None

    def components(self, game_object):
        result = []
        for entry in game_object.m_Component:
            pointer = entry.component if hasattr(entry, "component") else entry[1]
            try:
                result.append(pointer.deref())
            except Exception:
                continue
        return result

    def export_texture(self, pointer, normal=False):
        if not pointer:
            return None
        try:
            reader = pointer.deref()
        except Exception:
            return None
        key = (key_of(reader), normal)
        if key in self.texture_cache:
            return self.texture_cache[key]
        texture = reader.read()
        if reader.type.name != "Texture2D":
            self.texture_cache[key] = None
            return None
        safe = re.sub(r"[^A-Za-z0-9_.-]", "_", texture.m_Name) or "texture"
        suffix = "_normal" if normal else ""
        file_name = f"textures/{safe}_{abs(reader.path_id) % 100000000}{suffix}.png"
        target = self.out_dir / file_name
        target.parent.mkdir(parents=True, exist_ok=True)
        try:
            image = normal_image(texture.image) if normal else texture.image
            image.save(target)
        except Exception as error:
            print(f"texture {texture.m_Name}: {error}", file=sys.stderr)
            self.texture_cache[key] = None
            return None
        self.gltf.doc["images"].append({"uri": file_name, "name": texture.m_Name})
        settings = texture.m_TextureSettings
        wraps = tuple(WRAP_MODES.get(int(mode), REPEAT) for mode in (settings.m_WrapU, settings.m_WrapV))
        self.gltf.doc["textures"].append({"source": len(self.gltf.doc["images"]) - 1, "sampler": SAMPLER_WRAPS.index(wraps), "extras": {"mipmapped": texture.m_MipCount > 1}})
        index = len(self.gltf.doc["textures"]) - 1
        self.texture_cache[key] = (index, file_name, str(texture.m_TextureFormat), int(texture.m_ColorSpace or 0) == SRGB)
        return self.texture_cache[key]

    def export_reflection(self, pointer):
        return None

    def export_own_reflection(self, reader):
        cubemap = reader.read()
        image, info = scene_state.environment_atlas(cubemap)
        name = f"reflection_{cubemap.m_Name}_{reader.path_id & 0xFFFFFFFF}.png"
        image.save(self.out_dir / name)
        return {"image": name, **info}

    def texture_info(self, envs, name, extra=None, normal=False):
        entry = envs.get(name)
        if entry is None:
            return None
        exported = self.export_texture(entry.m_Texture, normal)
        if exported is None:
            return None
        info = {"index": exported[0]}
        scale = [entry.m_Scale.x, entry.m_Scale.y]
        offset = [entry.m_Offset.x, entry.m_Offset.y]
        if scale != [1.0, 1.0] or offset != [0.0, 0.0]:
            self.gltf.use_extension("KHR_texture_transform")
            info["extensions"] = {
                "KHR_texture_transform": {"scale": scale, "offset": [offset[0], 1.0 - offset[1] - scale[1]]}
            }
        if extra:
            info.update(extra)
        return info

    def export_material(self, pointer):
        if not pointer:
            return None
        try:
            reader = pointer.deref()
        except Exception:
            return None
        key = key_of(reader)
        if key in self.material_cache:
            return self.material_cache[key]
        material = reader.read()
        try:
            shader = material.m_Shader.deref_parse_as_object().m_ParsedForm.m_Name
        except Exception:
            shader = ""
        saved = material.m_SavedProperties
        envs = {k: v for k, v in saved.m_TexEnvs}
        floats = {k: v for k, v in saved.m_Floats}
        colors = {k: v for k, v in saved.m_Colors}
        keywords = shader.split("-")[1:] if "Variant" in shader else []
        valid = getattr(material, "m_ValidKeywords", None) or []
        keywords = sorted(set(keywords) | set(valid))

        color = colors.get("_Color") or colors.get("_BaseColor")
        gltf_material = {
            "name": material.m_Name,
            "pbrMetallicRoughness": {
                "baseColorFactor": linear_color(color) if color else [1, 1, 1, 1],
                "metallicFactor": float(floats.get("_Metallic", 0.0)),
                "roughnessFactor": 1.0 - float(floats.get("_Smoothness", floats.get("_Glossiness", 0.5))),
            },
            "doubleSided": float(floats.get("_Cull", 2.0)) == 0.0,
        }
        base = self.texture_info(envs, "_MainTex") or self.texture_info(envs, "_BaseMap")
        if base:
            gltf_material["pbrMetallicRoughness"]["baseColorTexture"] = base
        normal = self.texture_info(envs, "_BumpMap", normal=True)
        if normal and ("XScenePBR" not in shader or "_XBUMP" in keywords):
            gltf_material["normalTexture"] = normal
        if "_ALPHATEST_ON" in keywords or ("XScenePBR" in shader and is_two_pass_cutout(floats)):
            gltf_material["alphaMode"] = "MASK"
            gltf_material["alphaCutoff"] = float(floats.get("_Cutoff", 0.5))
        elif "_ALPHABLEND_ON" in keywords:
            gltf_material["alphaMode"] = "BLEND"

        extra_textures = {}
        encoded = []
        for name, entry in envs.items():
            if name in ("_MainTex", "_BaseMap", "_BumpMap") or not entry.m_Texture:
                continue
            exported = self.export_texture(entry.m_Texture, normal=name.startswith("_BumpSplat")) or self.export_reflection(entry.m_Texture)
            if exported:
                extra_textures[name] = exported[0]
                if len(exported) > 3 and exported[3]:
                    encoded.append(name)
        gltf_material["extras"] = {
            "shader": shader,
            "keywords": keywords,
            "textures": extra_textures,
            "encodedTextures": encoded,
            "textureTransforms": {
                name: [entry.m_Scale.x, entry.m_Scale.y, entry.m_Offset.x, entry.m_Offset.y]
                for name, entry in envs.items()
                if entry.m_Texture
            },
            "floats": {k: round(float(v), 6) for k, v in floats.items()},
            "colors": {k: [round(c.r, 6), round(c.g, 6), round(c.b, 6), round(c.a, 6)] for k, c in colors.items()},
        }
        if (getattr(material, "m_CustomRenderQueue", -1) or -1) > 0:
            gltf_material["extras"]["renderQueue"] = material.m_CustomRenderQueue
        reflection = envs.get("_CubeMap")
        if "_CUSTOM_CUBETEX" in keywords and reflection is not None and reflection.m_Texture:
            try:
                gltf_material["extras"]["ownReflection"] = self.export_own_reflection(reflection.m_Texture.deref())
            except Exception as error:
                print(f"reflection of {material.m_Name}: {error}", file=sys.stderr)
        self.gltf.doc["materials"].append(gltf_material)
        index = len(self.gltf.doc["materials"]) - 1
        self.material_cache[key] = index
        return index

    def add_shape(self, shape, material_indices):
        positions, normals, uv, triangles = shape
        flip = np.array([-1, 1, 1], dtype=np.float32)
        uv = np.stack([uv[:, 0], 1.0 - uv[:, 1]], axis=1).astype(np.float32)
        indices = triangles[:, [0, 2, 1]].reshape(-1).astype(np.uint32)
        primitive = {
            "attributes": {
                "POSITION": self.gltf.add_accessor(positions.astype(np.float32) * flip, "VEC3", ARRAY_BUFFER, with_bounds=True),
                "NORMAL": self.gltf.add_accessor(normals.astype(np.float32) * flip, "VEC3", ARRAY_BUFFER),
                "TEXCOORD_0": self.gltf.add_accessor(uv, "VEC2", ARRAY_BUFFER),
            },
            "indices": self.gltf.add_accessor(indices, "SCALAR", ELEMENT_ARRAY_BUFFER),
        }
        if material_indices and material_indices[0] is not None:
            primitive["material"] = material_indices[0]
        self.gltf.doc["meshes"].append({"name": "Shape", "primitives": [primitive]})
        return len(self.gltf.doc["meshes"]) - 1

    def export_mesh(self, pointer, material_indices):
        shape = shapes.built_in(pointer)
        if shape is not None:
            return self.add_shape(shape, material_indices)
        reader = pointer.deref()
        key = (key_of(reader), tuple(material_indices))
        if key in self.mesh_cache:
            return self.mesh_cache[key]
        mesh = reader.read()
        handler = MeshHandler(mesh)
        handler.process()
        if not handler.m_Vertices:
            return None

        positions = np.asarray(handler.m_Vertices, dtype=np.float32)[:, :3].copy()
        positions[:, 0] *= -1
        attributes = {"POSITION": self.gltf.add_accessor(positions, "VEC3", ARRAY_BUFFER, with_bounds=True)}
        count = positions.shape[0]

        if handler.m_Normals and len(handler.m_Normals) == count:
            normals = np.asarray(handler.m_Normals, dtype=np.float32)[:, :3].copy()
            normals[:, 0] *= -1
            lengths = np.linalg.norm(normals, axis=1, keepdims=True)
            normals = np.where(lengths > 1e-8, normals / np.maximum(lengths, 1e-8), [0, 1, 0]).astype(np.float32)
            attributes["NORMAL"] = self.gltf.add_accessor(normals, "VEC3", ARRAY_BUFFER)
        if handler.m_Tangents and len(handler.m_Tangents) == count and "NORMAL" in attributes:
            tangents = np.asarray(handler.m_Tangents, dtype=np.float32)[:, :4].copy()
            tangents[:, 0] *= -1
            tangents[:, 3] = np.where(tangents[:, 3] < 0, 1.0, -1.0)
            lengths = np.linalg.norm(tangents[:, :3], axis=1, keepdims=True)
            tangents[:, :3] = np.where(lengths > 1e-8, tangents[:, :3] / np.maximum(lengths, 1e-8), [1, 0, 0])
            attributes["TANGENT"] = self.gltf.add_accessor(tangents, "VEC4", ARRAY_BUFFER)
        for slot, source in ((0, handler.m_UV0), (1, handler.m_UV1), (3, handler.m_UV2)):
            if source and len(source) == count:
                uv = np.asarray(source, dtype=np.float32)[:, :2].copy()
                uv[:, 1] = 1.0 - uv[:, 1]
                attributes[f"TEXCOORD_{slot}"] = self.gltf.add_accessor(uv, "VEC2", ARRAY_BUFFER)
                if slot == 1 and len(source[0]) == 4:
                    channels = np.asarray(source, dtype=np.float32)[:, 2:4].copy()
                    attributes["TEXCOORD_2"] = self.gltf.add_accessor(channels, "VEC2", ARRAY_BUFFER)
        if handler.m_Colors and len(handler.m_Colors) == count:
            colors = np.asarray(handler.m_Colors, dtype=np.float32)[:, :4]
            if colors.max() > 1.0:
                colors = colors / 255.0
            attributes["COLOR_0"] = self.gltf.add_accessor(colors.astype(np.float32), "VEC4", ARRAY_BUFFER)

        if handler.m_BoneIndices and len(handler.m_BoneIndices) == count:
            joints = np.zeros((count, 4), dtype=np.uint16)
            weights = np.zeros((count, 4), dtype=np.float32)
            source_joints = np.asarray(handler.m_BoneIndices, dtype=np.uint16).reshape(count, -1)[:, :4]
            source_weights = np.asarray(handler.m_BoneWeights or [1.0] * count, dtype=np.float32).reshape(count, -1)[:, :4]
            joints[:, : source_joints.shape[1]] = source_joints
            weights[:, : source_weights.shape[1]] = source_weights
            totals = weights.sum(axis=1, keepdims=True)
            weights = np.where(totals > 1e-8, weights / np.maximum(totals, 1e-8), [1, 0, 0, 0]).astype(np.float32)
            attributes["JOINTS_0"] = self.gltf.add_accessor(np.ascontiguousarray(joints), "VEC4", ARRAY_BUFFER)
            attributes["WEIGHTS_0"] = self.gltf.add_accessor(weights, "VEC4", ARRAY_BUFFER)
        targets, target_names = self.morph_targets(mesh, count)

        primitives = []
        for index, (submesh, triangles) in enumerate(zip(mesh.m_SubMeshes, handler.get_triangles())):
            if not triangles:
                continue
            base_vertex = getattr(submesh, "baseVertex", 0) or 0
            indices = np.asarray(triangles, dtype=np.uint32) + np.uint32(base_vertex)
            indices = indices[:, [0, 2, 1]].reshape(-1)
            primitive = {
                "attributes": attributes,
                "indices": self.gltf.add_accessor(indices, "SCALAR", ELEMENT_ARRAY_BUFFER),
            }
            material = material_indices[min(index, len(material_indices) - 1)] if material_indices else None
            if material is not None:
                primitive["material"] = material
            if targets:
                primitive["targets"] = targets
            primitives.append(primitive)
        if not primitives:
            return None
        passes = [self.extra_pass(index) for index in material_indices[len(mesh.m_SubMeshes) :]]
        primitives += [{**primitives[-1], "material": index} for index in passes if index is not None]
        gltf_mesh = {"name": mesh.m_Name, "primitives": primitives}
        if targets:
            gltf_mesh["weights"] = [0.0] * len(targets)
            gltf_mesh["extras"] = {"targetNames": target_names}
        self.gltf.doc["meshes"].append(gltf_mesh)
        result = len(self.gltf.doc["meshes"]) - 1
        self.mesh_cache[key] = result
        return result

    def extra_pass(self, material):
        return None

    def morph_targets(self, mesh, count):
        shapes = getattr(mesh, "m_Shapes", None)
        if shapes is None or not shapes.channels:
            return [], []
        targets = []
        names = []
        for channel in shapes.channels:
            if channel.frameCount <= 0:
                continue
            shape = shapes.shapes[channel.frameIndex + channel.frameCount - 1]
            positions = np.zeros((count, 3), dtype=np.float32)
            normals = np.zeros((count, 3), dtype=np.float32)
            for vertex in shapes.vertices[shape.firstVertex:shape.firstVertex + shape.vertexCount]:
                if vertex.index >= count:
                    continue
                positions[vertex.index] = (-vertex.vertex.x, vertex.vertex.y, vertex.vertex.z)
                if shape.hasNormals:
                    normals[vertex.index] = (-vertex.normal.x, vertex.normal.y, vertex.normal.z)
            target = {"POSITION": self.gltf.add_accessor(positions, "VEC3", ARRAY_BUFFER, with_bounds=True)}
            if shape.hasNormals:
                target["NORMAL"] = self.gltf.add_accessor(normals, "VEC3", ARRAY_BUFFER)
            targets.append(target)
            names.append(channel.name)
        return targets, names

    def load_lightmaps(self, root_components):
        for reader in root_components:
            if reader.type.name != "MonoBehaviour":
                continue
            name, data = self.script_name(reader)
            if name != "XCustomLightmap":
                continue
            for set_index, lightmap_set in enumerate(data.AllLightmaps):
                colors = [self.export_texture(p) for p in lightmap_set.Lightmaps]
                masks = [self.export_texture(p) for p in lightmap_set.Shadowmask]
                self.lightmap_sets.append(
                    {
                        "lightmaps": [c[0] if c else None for c in colors],
                        "shadowmasks": [m[0] if m else None for m in masks],
                        "formats": [c[2] if c else None for c in colors],
                    }
                )
                for info in lightmap_set.AllRendererInfos:
                    try:
                        renderer_key = key_of(info.Renderer.deref())
                    except Exception:
                        continue
                    so = info.LightmapScaleAndOffset
                    entry = {
                        "set": set_index,
                        "index": int(info.LightmapIndex),
                        "scaleOffset": [so.x, so.y, so.z, 1.0 - so.y - so.w],
                    }
                    self.lightmap_by_renderer.setdefault(renderer_key, []).append(entry)

    def load_prefab_lightmaps(self, root_components):
        for reader in root_components:
            if reader.type.name != "MonoBehaviour":
                continue
            name, data = self.script_name(reader)
            if name != "XPrefabLightmapData" or not any(data.LightmapColors):
                continue
            colors = [self.export_texture(p) if p else None for p in data.LightmapColors]
            masks = [self.export_texture(p) if p else None for p in data.LightmapShadowMasks]
            self.lightmap_sets.append(
                {
                    "lightmaps": [c[0] if c else None for c in colors],
                    "shadowmasks": [m[0] if m else None for m in masks],
                    "formats": [c[2] if c else None for c in colors],
                }
            )
            for info in data.RendererInfo:
                index = int(info.lightmapIndex)
                if not 0 <= index < len(colors) or not colors[index]:
                    continue
                try:
                    renderer_key = key_of(info.renderer.deref())
                except Exception:
                    continue
                so = info.lightmapOffsetScale
                entry = {"set": 0, "index": index, "scaleOffset": [so.x, so.y, so.z, 1.0 - so.y - so.w]}
                self.lightmap_by_renderer.setdefault(renderer_key, []).append(entry)
            return

    def scene_settings(self, root_components):
        for reader in root_components:
            if reader.type.name != "MonoBehaviour":
                continue
            name, _ = self.script_name(reader)
            if name == "XSceneSetting":
                info = reader.read_typetree(check_read=False).get("Info", {})
                return plain(info)
        return {}

    def export_particles(self, name, components, node, extras):
        system = next(c for c in components if c.type.name == "ParticleSystem").read_typetree(check_read=False)
        renderer = next((c for c in components if c.type.name == "ParticleSystemRenderer"), None)
        if renderer is None or system["InitialModule"]["maxNumParticles"] == 0:
            self.skipped["particles"] += 1
            return
        render = renderer.read_typetree(check_read=False)
        data = renderer.read()
        material = self.export_material(data.m_Materials[0]) if data.m_Materials else None
        if not render["m_Enabled"] or material is None:
            self.skipped["particles"] += 1
            return
        states = self.state_by_renderer.get(key_of(renderer))
        if states:
            extras["stateValues"] = states
        mesh_pointer = getattr(data, "m_Mesh", None)
        try:
            if effects.is_static(system, render) and self.keeps_shape(material):
                node["mesh"] = self.add_effect_mesh(name, effects.static_geometry(system, render, mesh_pointer), material)
                return
            if self.export_piece(system, render, mesh_pointer, material, extras):
                return
            description = self.describe_particles(system, render, mesh_pointer)
        except Exception as error:
            print(f"particles on {name}: {error}", file=sys.stderr)
            description = None
        if description is None:
            self.skipped["particles"] += 1
            return
        extras["emitter"] = {"material": material, **description}

    def keeps_shape(self, material):
        return True

    def export_piece(self, system, render, mesh_pointer, material, extras):
        return False

    def describe_particles(self, system, render, mesh_pointer):
        return effects.emitter(system, render, mesh_pointer)

    def add_effect_mesh(self, name, geometry, material):
        positions, uv, colors, triangles = geometry
        positions = positions.astype(np.float32) * np.array([-1, 1, 1], dtype=np.float32)
        uv = np.stack([uv[:, 0], 1.0 - uv[:, 1]], axis=1).astype(np.float32)
        attributes = {
            "POSITION": self.gltf.add_accessor(positions, "VEC3", ARRAY_BUFFER, with_bounds=True),
            "TEXCOORD_0": self.gltf.add_accessor(uv, "VEC2", ARRAY_BUFFER),
            "COLOR_0": self.gltf.add_accessor(np.clip(colors, 0, 1).astype(np.float32), "VEC4", ARRAY_BUFFER),
        }
        indices = triangles[:, [0, 2, 1]].reshape(-1).astype(np.uint32)
        primitive = {
            "attributes": attributes,
            "indices": self.gltf.add_accessor(indices, "SCALAR", ELEMENT_ARRAY_BUFFER),
            "material": material,
        }
        self.gltf.doc["meshes"].append({"name": name, "primitives": [primitive]})
        return len(self.gltf.doc["meshes"]) - 1

    def node_forward(self, game_object):
        rotation = np.eye(3)
        transform = next(c.read() for c in self.components(game_object) if c.type.name == "Transform")
        while transform is not None:
            x, y, z, w = unity_to_gltf_rotation(transform.m_LocalRotation)
            rotation = np.array(
                [
                    [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
                    [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
                    [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
                ]
            ) @ rotation
            transform = transform.m_Father.deref().read() if transform.m_Father else None
        return rotation[:, 2].tolist()

    def load_material_states(self, root_components):
        for reader in root_components:
            if reader.type.name != "MonoBehaviour":
                continue
            name, data = self.script_name(reader)
            if name != "XMaterialDisplayController":
                continue
            wrapped = [entry for group in data.shaderCollections for entry in group.renderPropertys]
            for (_, values), entry in zip(scene_state.state_groups(reader.read_typetree(check_read=False)), wrapped):
                for pointer in entry.Renderers:
                    try:
                        key = key_of(pointer.deref())
                    except Exception:
                        continue
                    self.state_by_renderer.setdefault(key, {}).update(values)

    def scene_states(self, root, root_components):
        settings = None
        atmosphere = None
        for reader in root_components:
            if reader.type.name == "MonoBehaviour" and self.script_name(reader)[0] == "XSceneSetting":
                settings = reader
        for name, reader in self.find_scripts(root, ("XSkyAtmosphere", "XPostProcessContainer")):
            if name == "XSkyAtmosphere":
                atmosphere = atmosphere or reader
            elif self.post_process is None:
                self.load_post_process(reader)
        if settings is None:
            return []
        wrapped = settings.read_typetree(wrap=True, check_read=False)
        sources = []
        for pointer in getattr(wrapped, "CustomGISOLists", None) or []:
            source = pointer.deref()
            sources.append((source.read_typetree(check_read=False), source.read_typetree(wrap=True, check_read=False)))
        if not sources:
            raw = settings.read_typetree(check_read=False)
            if atmosphere is not None:
                raw["SkyParams"] = atmosphere.read_typetree(check_read=False)["SkyParams"]
                wrapped.SkyParams = atmosphere.read_typetree(wrap=True, check_read=False).SkyParams
            sources.append((raw, wrapped))
        main = wrapped.Info.MainLight
        if root.read().m_Name.lower() in OWN_LIGHT_DIRECTION:
            main = None
        direction = self.toward_light(main.deref().read()) if main else None
        return [self.export_state(index, raw, data, direction) for index, (raw, data) in enumerate(sources)]

    def toward_light(self, light):
        forward = self.node_forward(light.m_GameObject.deref().read())
        return [-component for component in forward]

    def export_state(self, index, raw, data, direction):
        state = scene_state.lighting(raw["Info"])
        if direction:
            state["direction"] = direction
        if data.Info.MainLight:
            state.update(sunlight(data.Info.MainLight.deref().read()))
        state["fog"] = scene_state.fog(raw["Info"])
        state["snow"] = scene_state.snow(raw["Info"])
        if state["snow"]["intensity"] > 0:
            mask = self.export_texture(data.Info.Snow.Mask)
            state["snow"]["mask"] = mask[0] if mask else None
        environment = data.Info.XGlobalCubeMap
        if environment:
            image, info = scene_state.environment_atlas(environment.deref().read())
            name = f"environment_{index}.png"
            image.save(self.out_dir / name)
            state["environment"] = {"image": name, **info}
        if "SkyParams" in raw:
            state["sky"] = scene_state.sky(raw["SkyParams"])
            cubemap = data.SkyParams.Cubemap
            if cubemap:
                state["sky"]["texture"] = self.add_image(scene_state.sky_panorama(cubemap.deref().read()), f"sky_{index}")
            else:
                state["sky"].update(scene_state.night_sky(raw["SkyParams"]))
        return state

    def add_image(self, image, name):
        target = self.out_dir / f"textures/{name}.png"
        target.parent.mkdir(parents=True, exist_ok=True)
        image.save(target)
        self.gltf.doc["images"].append({"uri": f"textures/{name}.png", "name": name})
        self.gltf.doc["textures"].append({"source": len(self.gltf.doc["images"]) - 1, "sampler": 0})
        return len(self.gltf.doc["textures"]) - 1

    def load_post_process(self, reader):
        _, container = self.script_name(reader)
        try:
            profile = container.Data.deref()
            settings = scene_state.post_process(profile.read_typetree(check_read=False))
            table = profile.read_typetree(wrap=True, check_read=False).lutModel.m_Settings.lut.LutTex
        except Exception as error:
            print(f"post processing: {error}", file=sys.stderr)
            return
        if table:
            table.deref().read().image.convert("RGB").save(self.out_dir / "lut.png")
            settings["lut"] = "lut.png"
        self.post_process = settings

    def find_scripts(self, reader, names):
        game_object = reader.read()
        for component in self.components(game_object):
            if component.type.name == "MonoBehaviour":
                name, _ = self.script_name(component)
                if name in names:
                    yield name, component
            elif component.type.name == "Transform":
                for child in component.read().m_Children:
                    yield from self.find_scripts(child.deref().read().m_GameObject.deref(), names)

    def export_node(self, game_object_reader):
        game_object = game_object_reader.read()
        node = {"name": game_object.m_Name}
        extras = {}
        if not game_object.m_IsActive:
            extras["active"] = False
        activity = self.state_activity.get(key_of(game_object_reader))
        if activity:
            extras["stateActive"] = [activity.get(state, bool(game_object.m_IsActive)) for state in (0, 1)]

        components = self.components(game_object)
        transform = next((c for c in components if c.type.name in ("Transform", "RectTransform")), None)
        children = []
        if transform is not None:
            t = transform.read()
            translation = unity_to_gltf_position(t.m_LocalPosition)
            rotation = unity_to_gltf_rotation(t.m_LocalRotation)
            scale = [t.m_LocalScale.x, t.m_LocalScale.y, t.m_LocalScale.z]
            if translation != [0, 0, 0]:
                node["translation"] = translation
            if rotation != [0, 0, 0, 1]:
                node["rotation"] = rotation
            if scale != [1, 1, 1]:
                node["scale"] = scale
            for child in t.m_Children:
                try:
                    child_transform = child.deref().read()
                    children.append(self.export_node(child_transform.m_GameObject.deref()))
                except Exception as error:
                    print(f"child of {game_object.m_Name}: {error}", file=sys.stderr)

        mesh_filter = next((c for c in components if c.type.name == "MeshFilter"), None)
        renderer = next((c for c in components if c.type.name in ("MeshRenderer", "SkinnedMeshRenderer")), None)
        if any(c.type.name == "ParticleSystem" for c in components):
            self.export_particles(game_object.m_Name, components, node, extras)
        elif renderer is not None:
            data = renderer.read()
            mesh_pointer = data.m_Mesh if renderer.type.name == "SkinnedMeshRenderer" else (
                mesh_filter.read().m_Mesh if mesh_filter else None
            )
            if renderer.type.name == "SkinnedMeshRenderer":
                extras["skinned"] = True
                rigid = self.rigid_bone(data)
                if rigid:
                    extras["rigid"] = rigid
            if not data.m_Enabled or game_object.m_Layer in self.undrawn_layers:
                extras["rendererEnabled"] = False
            if mesh_pointer and data.m_CastShadows != SHADOWS_ONLY:
                materials = [self.export_material(p) for p in data.m_Materials]
                try:
                    mesh_index = self.export_mesh(mesh_pointer, materials)
                except Exception as error:
                    print(f"mesh on {game_object.m_Name}: {error}", file=sys.stderr)
                    mesh_index = None
                    self.skipped["badMesh"] += 1
                if mesh_index is not None:
                    node["mesh"] = mesh_index
                lightmaps = self.lightmap_by_renderer.get(key_of(renderer))
                if lightmaps:
                    extras["lightmaps"] = lightmaps
                states = self.state_by_renderer.get(key_of(renderer))
                if states:
                    extras["stateValues"] = states
            else:
                self.skipped["missingMesh"] += 1

        for component in components:
            if component.type.name == "Light":
                light = component.read()
                extras["light"] = {
                    "type": int(light.m_Type),
                    "color": [light.m_Color.r, light.m_Color.g, light.m_Color.b],
                    "intensity": float(light.m_Intensity),
                    "range": float(light.m_Range),
                    "spotAngle": float(light.m_SpotAngle),
                }
            elif component.type.name == "Animator":
                extras["animator"] = True
            elif component.type.name == "MonoBehaviour":
                name, _ = self.script_name(component)
                if name in SCRIPT_EXTRAS:
                    extras.setdefault("scripts", {})[name] = plain(component.read_typetree(check_read=False))

        if extras:
            node["extras"] = extras
        self.gltf.doc["nodes"].append(node)
        index = len(self.gltf.doc["nodes"]) - 1
        if children:
            node["children"] = children
        self.nodes_by_key[key_of(game_object_reader)] = index
        self.animators += [(index, c) for c in components if c.type.name == "Animator"]
        if "mesh" in node and renderer is not None and renderer.type.name == "SkinnedMeshRenderer":
            self.skinned.append((index, renderer))
        return index

    def describe_skins(self):
        flip = np.diag([-1.0, 1.0, 1.0, 1.0])
        for index, reader in self.skinned:
            renderer = reader.read()
            try:
                joints = [self.nodes_by_key[key_of(bone.deref().read().m_GameObject.deref())] for bone in renderer.m_Bones]
            except Exception as error:
                print(f"bones of {self.gltf.doc['nodes'][index]['name']}: {error!r}", file=sys.stderr)
                continue
            poses = renderer.m_Mesh.deref().read().m_BindPose
            if not joints or len(poses) != len(joints):
                continue
            binds = [[[getattr(pose, f"e{r}{c}") for c in range(4)] for r in range(4)] for pose in poses]
            binds = [(flip @ np.array(bind) @ flip).T.flatten().tolist() for bind in binds]
            self.gltf.doc["nodes"][index].setdefault("extras", {})["bones"] = {"joints": joints, "binds": binds}

    def rigid_bone(self, renderer):
        if len(renderer.m_Bones) != 1 or not renderer.m_Bones[0] or not renderer.m_Mesh:
            return None
        bind = renderer.m_Mesh.deref().read().m_BindPose
        if len(bind) != 1:
            return None
        flip = np.diag([-1.0, 1.0, 1.0, 1.0])
        rows = np.array([[getattr(bind[0], f"e{r}{c}") for c in range(4)] for r in range(4)], dtype=np.float64)
        bone = renderer.m_Bones[0].deref().read().m_GameObject.deref().read().m_Name
        return {"bone": bone, "bind": (flip @ rows @ flip).T.flatten().tolist()}

    def run(self, needle, name):
        prefab_path, root = self.find_prefab(needle)
        root_object = root.read()
        root_components = self.components(root_object)
        self.load_lightmaps(root_components)
        if not self.lightmap_sets:
            self.load_prefab_lightmaps(root_components)
        self.load_material_states(root_components)
        timelines = StateTimelines(root)
        self.state_activity = timelines.activity
        for key, values in timelines.renderers.items():
            self.state_by_renderer.setdefault(key, {}).update(values)
        self.out_dir.mkdir(parents=True, exist_ok=True)
        states = self.scene_states(root, root_components)
        settings = self.scene_settings(root_components)
        root_index = self.export_node(root)
        self.describe_skins()
        self.gltf.doc["scenes"][0]["nodes"] = [root_index]
        self.gltf.doc["scenes"][0]["extras"] = {
            "source": prefab_path,
            "lightmapSets": self.lightmap_sets,
            "sceneSettings": settings,
            "states": states,
            "postProcess": self.post_process,
            "motions": scene_motions(self.gltf.doc["nodes"], self.animators),
            "coordinateNote": "lightmaps[].scaleOffset applies to TEXCOORD_1: uv1 * xy + zw",
        }
        self.gltf.write(self.out_dir, name)
        return {
            "prefab": prefab_path,
            "nodes": len(self.gltf.doc["nodes"]),
            "meshes": len(self.gltf.doc.get("meshes", [])),
            "materials": len(self.gltf.doc.get("materials", [])),
            "textures": len(self.gltf.doc.get("textures", [])),
            "lightmapSets": len(self.lightmap_sets),
            "lightmappedRenderers": len(self.lightmap_by_renderer),
            "skipped": self.skipped,
            "binBytes": len(self.gltf.blob),
        }


def load_environment(bundles):
    files = [str(p) for p in pathlib.Path(bundles).rglob("*.ab")]
    if not files:
        raise SystemExit(f"No .ab files under {bundles}")
    return UnityPy.load(*files)


def main():
    parser = argparse.ArgumentParser(description="Export a decrypted Unity scene prefab to glTF with lightmap data")
    parser.add_argument("bundles", type=pathlib.Path, help="Directory of decrypted bundles")
    parser.add_argument("prefab", help="Substring of the prefab container path, e.g. uimain3dalpha01.prefab")
    parser.add_argument("--output", type=pathlib.Path, required=True)
    parser.add_argument("--name", default="scene")
    args = parser.parse_args()

    env = load_environment(args.bundles)
    summary = SceneExporter(env, args.output).run(args.prefab.lower(), args.name)
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
