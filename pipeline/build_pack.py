# /// script
# requires-python = ">=3.11"
# dependencies = ["Pillow", "numpy", "moderngl"]
# ///
import argparse
import copy
import csv
import json
import pathlib
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

import numpy as np
from PIL import Image

from clock import CLOCKS, pivot, without_roll
from modes import MODES
from motion import MOVED, MotionBaker, decompose
from turntable import SWITCH_ANIMATIONS, TURNTABLES, sample
from visibility import visible
from water import MIRROR_KEYWORD, RIPPLE_SLOTS, WATER_COLORS, WATER_FLOATS, describe_water, is_water, level_plane, ripple_image

FORMAT_VERSION = 2
LANGUAGE_COLUMNS = {"ja": 0, "zh": 1, "ca": 2, "en": 3}
MASK_TEXTURES = ("_MaskMap", "_MaskTex")
RAMP_TEXTURES = ("_SkinRamp", "_MatCapTex")
MAX_LIGHTMAP_SETS = 2
THUMB_BACKGROUND = (43, 40, 48, 255)
MAX_STATES = 2
HIDDEN_HEIGHT = -5000.0
STATE_PROPERTIES = {
    "_Color",
    "_EmissionColor",
    "_EmissionIntensity",
    "_EmissionBloomFactor",
    "_SpecularIntensity",
    "_CubemapColor",
    "_CubemapIntensity",
    "_SpecularColor",
    "_BloomFactor",
    "_BloomModColor",
    "_BloomModIntensity",
    "_MetallicMapScale",
    "_RoughnessMapScale",
    "_Wind_WindFrequency",
    "_Wind_BlendScalar",
    "_Cutoff",
}
EFFECT_STATE_PROPERTIES = {
    "_MainTexColor",
    "_TintColor",
    "_SecondColor",
    "_DissolutionColor",
    "_EffectBrightness",
    "_DissolutionThreshold",
    "_FlowSpeed",
    "_FlowIntensity",
}
STAGE_CAMERA = "CamNearMain"
STATE_TRANSITION = {"transitionSeconds": 6.0, "blendDelaySeconds": 1.0, "blendSeconds": 1.5}
PLACEMENT_SCREENS = {"landscape": "UiPhotograph", "portrait": "UiPhotographPortrait"}
UNSUPPORTED_SHADERS = ("XSkybox/XSun", "XSkybox/XMoon")
EFFECT_SHADER = "XEffect/Effect"
LINEAR_FILTER = 9729
UNBATCHED_EFFECT_SHADER = "XEffect/EffectNoBatching"
CLOCK_SCENE = "2"
BATTERY_SCENE = "1"
LOW_BATTERY = 0.2
CLOCK_KEYS = (("BackgroundChangeTimeEnd", "6:00:00"), ("BackgroundChangeTimeStr", "18:00:00"))
EFFECT_SLOTS = {"_FlowTex": "normalTexture", "_MaskTex": "metallicRoughnessTexture", "_SecondTex": "emissiveTexture", "_DissolutionTex": "occlusionTexture"}
EFFECT_FLOATS = (
    "_ColorMask",
    "IF_MainTexFlowMap",
    "IF_MaskFlowMapKeyword",
    "IF_DissolutionFlowMap",
    "_FlowIntensity",
    "_EffectBrightness",
    "_EffectBrightnessR",
    "_EffectBrightnessG",
    "_EffectBrightnessB",
    "_DissolutionThreshold",
    "_DissolutionSoftness",
    "_CustomAlpha",
    "_DstBlend",
    "_RimRange",
    "_RimUseAdvance",
    "_RimSharpness",
    "_RimInverse",
)
EFFECT_COLORS = (
    "_MainTexColor",
    "_TintColor",
    "_SecondColor",
    "_DissolutionColor",
    "_FlowSpeed",
    "_FlowIntensityToMultiMap",
    "_MainTexRemap",
    "_MainTexAlphaSelectorParams",
    "_MainRotationParams",
    "_SecondRotationParams",
    "_MaskRotationParams",
    "_DissolutionRotationParams",
    "_RimColor",
)
SKY_SHADER = "XSkybox/XAtmosphere"
WIND_KEYWORD = "_VEGETATION_WIND"
SCENE_FLOATS = {
    "_BloomFactor": 0.0,
    "_EmissionBloomFactor": 0.0,
    "_EmissionIntensity": 0.0,
    "_SpecularIntensity": 1.0,
    "_CubemapIntensity": 1.0,
    "_AOScale": 1.0,
    "_BumpScale": 1.0,
    "_Cutoff": 0.5,
    "_BloomModIntensity": 1.0,
    "_Wind_WindFrequency": 0.0,
    "_Wind_BlendScalar": 0.0,
    "_Wind_DistortScalar": 0.0,
    "_ColorMask": 15.0,
    "_SnowIntensity": 0.0,
    "_SnowSmoothness": 1.0,
}
KEYWORD_FLOATS = {
    "_ThinFlimReflection": (
        "_ThinFlim_LightSpan",
        "_ThinFlim_LightOffset",
        "_ThinFlim_Saturation",
        "_ThinFlim_Birghness",
        "_ThinFlim_ValidRange",
    ),
    "_QUICK_SPECULAR": ("_SpecularRange",),
    "_XMIRROR_ON": ("_Mirror_Reflection", "_Mirror_Min_Reflection"),
}
BRACELET = "bracelet"
OUTLINE_SHADER = "XCharacter/Outline"
CLOTH_EFFECT_SHADER = "XCharacter/EffectCharacter"
FADING_KEYWORDS = {"_ALPHABLEND_ON", "_CHARACTER_DISSOLUTION", "_USE_UV_INTENSITY_MASK"}
SNOW_KEYWORDS = {"_XSNOW_MASK", "_XSNOW_NOISE"}
EMISSION_PICTURE = "_EmissionTex"
EMISSION_PICTURE_KEYWORD = "_EMISSION_ADVANTAGE"
SCENE_COLORS = ("_EmissionFlowSpeed", "_SnowMaskST", "_SnowWorldUvOffset", "_EmissionColor", "_SpecularColor", "_CubemapColor", "_BloomModColor", "_Wind_Dir")
INDEX_TYPES = {5121: "<u1", 5123: "<u2", 5125: "<u4"}
CHANNEL_KEYWORDS = {"_MUTLI_CHANEL_SKIN", "_MUTLI_CHANEL_SHADOW_COLOR"}
SECOND_UV_PICTURES = {"_MASK_UV2", "_ALBEDO_DETAIL"}
INNER_LAYER_KEYWORD = "_USE_PARALLAX"
INNER_LAYER_TEXTURE = "_ADDParallaxTex"
DETAIL_TEXTURES = ("_PBRMask", "_DetailMap")
GLASS_PANE_KEYWORD = "_XTRANSPARENT_PARALLAX"
GLOW_FLOW_KEYWORD = "_USE_EMISSION_FLOWING"
GLOW_FLOW_TEXTURE = "_EmissionFlowMap"
RIM_KEYWORDS = {"_RIM_LERP", "_RIM_LERP_WITH_ALPHA", "_RIM_MASK"}
SECOND_UV_KEYWORDS = {"_MASK_UV2", "_ALBEDO_DETAIL", *CHANNEL_KEYWORDS}
LAYER_SUFFIXES = ("OL", "SK")
SPARKLE_SHADER = "XCharacter/CharacterSparkle"
SCENE_UNLOCK_CONDITION = "11117"
MUSIC_BITRATE = "128k"
VOICE_BITRATE = "48k"
DEFAULT_POST_PROCESS = {
    "exposure": 13.0,
    "contrast": 1.8,
    "sceneFactor": 0.25,
    "bloomFactor": 1.0,
    "bloomThreshold": 0.3,
    "bloomScale": 1.0,
    "bloomWeights": [0.35, 0.35, 0.35, 0.5],
}
LAYER_KEYWORDS = {"_XT2M": 2, "_XT4M": 4}
LIT_PARTICLE = {"_DstBlend": 10.0, "_ColorMask": 14.0, "_EffectBrightness": 0.8}
SPECTRUM_SHADER = "XAudioSpectrum/Bars"
PLANET_SHADERS = ("XPlanet/XPlanet", "XPlanet/XPlanetAtmosphere")
RGBM = {"encoding": "rgbm", "scale": 34.493242, "exponent": 2.2}
GLTFPACK_FLAGS = ["-cc", "-km", "-ke"]
LOCAL_SCALING = 1
WIND_SWING = 0.9
SCENE_GEOMETRY_FLAGS = ["-vpf", "-vp", "16", "-vtf", "-vt", "16", "-vn", "10"]
CHARACTER_TEXTURE_LIMITS = ["-tl", "normal,attrib", "1024"]
CHARACTER_GEOMETRY_FLAGS = ["-noq", "-kn"]


def read_rows(path):
    with open(path, encoding="utf-8", newline="") as handle:
        return list(csv.DictReader(handle))


def tables_root(path):
    path = pathlib.Path(path)
    return path / "assets/temp/bytes" if (path / "assets").exists() else path


def gltfpack_command(explicit):
    if explicit:
        return [str(pathlib.Path(explicit).resolve())]
    found = shutil.which("gltfpack")
    if found:
        return [found]
    npx = shutil.which("npx")
    if npx is None:
        raise SystemExit("gltfpack not found: install it or pass --gltfpack")
    return [npx, "--yes", "gltfpack"]


def linear_rgba(color):
    return [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in color[:3]] + [color[3]]


class PackBuilder:
    def __init__(self, export_dir, staging, gltfpack, compress_textures, texture_size=None):
        self.export_dir = pathlib.Path(export_dir)
        self.staging = pathlib.Path(staging)
        self.gltfpack = gltfpack
        self.unfiltered = {}
        self.original_colors = {}
        self.compress_textures = compress_textures
        self.texture_size = texture_size
        source = next(self.export_dir.glob("*.gltf"), None)
        if source is None:
            raise SystemExit(f"No .gltf in {self.export_dir}")
        self.doc = json.loads(source.read_text(encoding="utf-8"))
        self.buffers = {}
        self.baked = bytearray()
        self.wind = []
        self.emitters = []
        self.turntable = {}
        self.clock_hands = {}
        self.modes = {}
        self.shadowmasks = {}
        self.world = {}
        for material in self.doc["materials"]:
            if material.get("extras", {}).get("shader") == UNBATCHED_EFFECT_SHADER:
                material["extras"]["shader"] = EFFECT_SHADER
        self.parents = {child: i for i, node in enumerate(self.doc["nodes"]) for child in node.get("children", [])}

    def run_gltfpack(self, source, output, flags):
        result = subprocess.run(
            [*self.gltfpack, "-i", str(source), "-o", str(output), *flags],
            capture_output=True,
            text=True,
        )
        if result.returncode != 0 or not output.exists():
            raise SystemExit(f"gltfpack failed:\n{result.stdout}\n{result.stderr}")

    def use_extension(self, name):
        used = self.doc.setdefault("extensionsUsed", [])
        if name not in used:
            used.append(name)

    def assign_material_textures(self):
        for material in self.doc.get("materials", []):
            textures = material.get("extras", {}).pop("textures", {})
            pbr = material.setdefault("pbrMetallicRoughness", {})
            if material.get("extras", {}).get("prop"):
                for slot in ("normalTexture", "occlusionTexture", "emissiveTexture"):
                    material.pop(slot, None)
                pbr.pop("metallicRoughnessTexture", None)
                pbr.get("baseColorTexture", {}).pop("extensions", None)
                material["extras"]["transforms"] = material["extras"].get("textureTransforms", {})
                continue
            if material.get("extras", {}).get("shader") == EFFECT_SHADER:
                self.assign_effect_textures(material, textures)
                continue
            if is_water(material):
                self.assign_water_textures(material, textures)
                continue
            if material.get("extras", {}).get("shader") in PLANET_SHADERS:
                self.assign_planet_textures(material, textures)
                continue
            if GLASS_PANE_KEYWORD in material.get("extras", {}).get("keywords", []):
                extras = material["extras"]
                pane = linear_rgba(extras["colors"].get("_TransparentParralaxColor", [1, 1, 1, 1]))
                blend = extras["floats"].get("_TransparentParralaxBlend", 0)
                tint = pbr.get("baseColorFactor", [1, 1, 1, 1])
                pbr["baseColorFactor"] = [a + (b - a) * blend for a, b in zip(tint, pane)]
            if LAYER_KEYWORDS.keys() & set(material.get("extras", {}).get("keywords", [])):
                self.assign_layer_textures(material, textures)
                continue
            mask = next((textures[k] for k in MASK_TEXTURES if k in textures), None)
            if mask is not None:
                pbr["metallicRoughnessTexture"] = {"index": mask}
                pbr["metallicFactor"] = 1
                pbr["roughnessFactor"] = 1
            self.assign_scene_metal(material)
            ramp = next((k for k in RAMP_TEXTURES if k in textures), None)
            if ramp is not None:
                material["emissiveTexture"] = {"index": textures[ramp]}
                material["emissiveFactor"] = [1, 1, 1]
                material["extras"]["ramp"] = ramp
            if EMISSION_PICTURE_KEYWORD in material["extras"].get("keywords", []) and EMISSION_PICTURE in textures:
                material["emissiveTexture"] = {"index": textures[EMISSION_PICTURE]}
                material["emissiveFactor"] = [1, 1, 1]
                material["extras"]["emissionPicture"] = True
            if "XCharacter/Character-" in material["extras"].get("shader", ""):
                self.assign_character_textures(material, textures, ramp)
            elif material["extras"].get("shader") == CLOTH_EFFECT_SHADER and (
                "_PBR" in material["extras"]["keywords"] or FADING_KEYWORDS <= set(material["extras"]["keywords"])
            ):
                if "baseColorTexture" not in pbr and "_Effect_MainTex" in textures:
                    pbr["baseColorTexture"] = {"index": textures["_Effect_MainTex"]}
                self.assign_character_textures(material, textures, ramp)
                if FADING_KEYWORDS <= set(material["extras"]["keywords"]):
                    material["alphaMode"] = "BLEND"
                    material.pop("alphaCutoff", None)
            elif material["extras"].get("shader") == SPARKLE_SHADER:
                material["alphaMode"] = "BLEND"
                pbr.get("baseColorTexture", {}).pop("extensions", None)
                material["extras"]["transforms"] = material["extras"]["textureTransforms"]

    def assign_character_textures(self, material, textures, ramp):
        detail = next((textures[k] for k in DETAIL_TEXTURES if k in textures), None)
        if detail is not None:
            material["occlusionTexture"] = {"index": detail}
        matcap = textures.get("_MatCapTex") if ramp != "_MatCapTex" else None
        reflection = textures.get("_CubeMap", matcap)
        if reflection is not None:
            material.setdefault("extensions", {})["KHR_materials_clearcoat"] = {
                "clearcoatFactor": 1,
                "clearcoatTexture": {"index": reflection},
            }
            self.use_extension("KHR_materials_clearcoat")
        self.assign_overlay(material, textures, matcap)
        if GLOW_FLOW_KEYWORD in material["extras"]["keywords"] and GLOW_FLOW_TEXTURE in textures:
            coat = material.setdefault("extensions", {}).setdefault("KHR_materials_clearcoat", {"clearcoatFactor": 1})
            coat["clearcoatRoughnessTexture"] = {"index": textures[GLOW_FLOW_TEXTURE]}
            coat["clearcoatRoughnessFactor"] = 1
            self.use_extension("KHR_materials_clearcoat")
            transform = material["extras"].get("textureTransforms", {}).get(GLOW_FLOW_TEXTURE)
            if transform:
                material["extras"]["transforms"] = {GLOW_FLOW_TEXTURE: transform}
            material["extras"]["scroll"] = {GLOW_FLOW_TEXTURE: material["extras"].get("glowFlow", [0, 0])}
        elif INNER_LAYER_KEYWORD in material["extras"]["keywords"] and INNER_LAYER_TEXTURE in textures:
            coat = material.setdefault("extensions", {}).setdefault("KHR_materials_clearcoat", {"clearcoatFactor": 1})
            coat["clearcoatRoughnessTexture"] = {"index": textures[INNER_LAYER_TEXTURE]}
            coat["clearcoatRoughnessFactor"] = 1
            self.use_extension("KHR_materials_clearcoat")
            material["extras"]["innerLayer"] = True
        if SECOND_UV_KEYWORDS & set(material["extras"]["keywords"]):
            material["pbrMetallicRoughness"]["baseColorTexture"]["texCoord"] = 0
            slot = material.get("emissiveTexture") or material["pbrMetallicRoughness"].get("metallicRoughnessTexture")
            if slot is None:
                slot = material.setdefault("occlusionTexture", dict(material["pbrMetallicRoughness"]["baseColorTexture"]))
            slot["texCoord"] = 1

    def assign_overlay(self, material, textures, matcap):
        if all(name in textures for name in DETAIL_TEXTURES) and "_ALBEDO_DETAIL" in material["extras"]["keywords"]:
            kind, index = "detail", textures["_DetailMap"]
        elif matcap is not None and "_CubeMap" in textures and "_USE_MATCAP" in material["extras"]["keywords"]:
            kind, index = "matcap", matcap
        else:
            return
        material.setdefault("extensions", {})["KHR_materials_sheen"] = {
            "sheenColorFactor": [1, 1, 1],
            "sheenColorTexture": {"index": index},
        }
        material["extras"]["overlay"] = kind
        self.use_extension("KHR_materials_sheen")

    def used_meshes(self):
        used = sorted({node["mesh"] for node in self.doc["nodes"] if "mesh" in node})
        return [self.doc["meshes"][index] for index in used]

    def assign_channels(self):
        for mesh in self.used_meshes():
            for primitive in mesh["primitives"]:
                attributes = dict(primitive["attributes"])
                channels = attributes.pop("TEXCOORD_2", None)
                third = attributes.pop("TEXCOORD_3", None)
                extras = self.doc["materials"][primitive["material"]]["extras"]
                keywords = extras.get("keywords", [])
                if CHANNEL_KEYWORDS & set(keywords):
                    count = self.doc["accessors"][attributes["POSITION"]]["count"]
                    values = np.zeros((count, 2)) if channels is None else self.read_floats(channels, 2)
                    if SECOND_UV_PICTURES & set(keywords):
                        original = attributes.get("COLOR_0")
                        color = np.ones((count, 4))
                        if "COLOR_0" in attributes:
                            color = self.read_floats(attributes["COLOR_0"], 4).copy()
                        color[:, 1:3] = (np.clip(np.ceil(values * 4) - 1, 0, 3) + 0.5) / 4
                        attributes["COLOR_0"] = self.append_floats(color)
                        self.original_colors[attributes["COLOR_0"]] = original
                        extras["channelsInColor"] = True
                    else:
                        attributes["TEXCOORD_1"] = channels if channels is not None else self.append_floats(values)
                if third is not None and "_CHARACTER_DISSOLUTION_UV3" in keywords:
                    attributes["TEXCOORD_1"] = third
                primitive["attributes"] = attributes

    def silhouettes(self):
        names = set()
        for node in self.doc["nodes"]:
            primitives = self.doc["meshes"][node["mesh"]]["primitives"] if "mesh" in node else []
            shaders = {self.doc["materials"][p["material"]]["extras"].get("shader") for p in primitives if "material" in p}
            if shaders == {OUTLINE_SHADER}:
                names.add(node["name"])
        return names

    def hide_nodes(self, names):
        for node in self.doc["nodes"]:
            if node["name"] in names:
                node.pop("mesh", None)
                node.pop("skin", None)
        for animation in self.doc.get("animations", []):
            animation["channels"] = [
                channel
                for channel in animation["channels"]
                if channel["target"]["path"] != "weights" or "mesh" in self.doc["nodes"][channel["target"]["node"]]
            ]

    def separate_parts(self, shown):
        separated = {}
        materials_by_animation = {}
        for node in self.doc["nodes"]:
            if node["name"] not in shown or "mesh" not in node:
                continue
            animations = shown[node["name"]]
            mesh = copy.deepcopy(self.doc["meshes"][node["mesh"]])
            for primitive in mesh["primitives"]:
                key = (primitive["material"], tuple(animations))
                if key not in separated:
                    material = copy.deepcopy(self.doc["materials"][primitive["material"]])
                    material["name"] = f"{material['name']}@{len(separated)}"
                    separated[key] = len(self.doc["materials"])
                    self.doc["materials"].append(material)
                    for animation in animations:
                        materials_by_animation.setdefault(animation, []).append(material["name"])
                primitive["material"] = separated[key]
            node["mesh"] = len(self.doc["meshes"])
            self.doc["meshes"].append(mesh)
        return [{"animation": a, "materials": names, "fade": []} for a, names in sorted(materials_by_animation.items())]

    def assign_effect_textures(self, material, textures):
        pbr = material["pbrMetallicRoughness"]
        pbr.get("baseColorTexture", {}).pop("extensions", None)
        for name, slot in EFFECT_SLOTS.items():
            if name in textures:
                (pbr if slot == "metallicRoughnessTexture" else material)[slot] = {"index": textures[name]}
        if "_SecondTex" in textures:
            material["emissiveFactor"] = [1, 1, 1]
        for owner in (pbr, material):
            for slot in ("baseColorTexture", *EFFECT_SLOTS.values()):
                if slot in owner:
                    owner[slot]["index"] = self.without_mipmaps(owner[slot]["index"])
        material["alphaMode"] = "BLEND"
        material["doubleSided"] = True

    def without_mipmaps(self, index):
        texture = self.doc["textures"][index]
        if texture.get("extras", {}).get("mipmapped", True):
            return index
        if index not in self.unfiltered:
            sampler = {**self.doc["samplers"][texture["sampler"]], "minFilter": LINEAR_FILTER}
            if sampler not in self.doc["samplers"]:
                self.doc["samplers"].append(sampler)
            self.doc["textures"].append({"source": texture["source"], "sampler": self.doc["samplers"].index(sampler)})
            self.unfiltered[index] = len(self.doc["textures"]) - 1
        return self.unfiltered[index]

    def assign_water_textures(self, material, textures):
        pbr = material["pbrMetallicRoughness"]
        for name, slot in RIPPLE_SLOTS.items():
            if name not in textures:
                continue
            source = self.image_uri(textures[name])
            target = f"{pathlib.Path(source).stem}_ripple.png"
            ripple_image(self.export_dir / source, self.export_dir / "textures" / target)
            (pbr if slot == "metallicRoughnessTexture" else material)[slot] = {"index": self.add_texture(target)}
        material["alphaMode"] = "BLEND"

    def assign_planet_textures(self, material, textures):
        pbr = material["pbrMetallicRoughness"]
        material.pop("normalTexture", None)
        if "_BaseTex" in textures:
            pbr["baseColorTexture"] = {"index": textures["_BaseTex"]}
        if "_CloudAndEmitTex" in textures:
            pbr["metallicRoughnessTexture"] = {"index": textures["_CloudAndEmitTex"]}
        if "_RampTex" in textures:
            material["occlusionTexture"] = {"index": textures["_RampTex"]}

    def assign_scene_metal(self, material):
        extras = material["extras"]
        keywords = extras.get("keywords", [])
        if "XScene/" not in extras.get("shader", "") or "_WORK_FLOW_PBR" not in keywords:
            return
        metal, rough = ("_MetallicMapScale", "_RoughnessMapScale") if "_MASK" in keywords else ("_Metallic", "_Roughness")
        floats = extras.get("floats", {})
        pbr = material["pbrMetallicRoughness"]
        pbr["metallicFactor"] = floats.get(metal, 1)
        pbr["roughnessFactor"] = floats.get(rough, 1)

    def assign_layer_textures(self, material, textures):
        pbr = material["pbrMetallicRoughness"]
        keywords = material["extras"]["keywords"]
        layers = max(count for keyword, count in LAYER_KEYWORDS.items() if keyword in keywords)
        material.pop("normalTexture", None)
        material["extras"]["layers"] = layers
        material["emissiveFactor"] = [1, 1, 1]
        pbr["roughnessFactor"] = 1
        slots = {"_Splat0": (pbr, "baseColorTexture"), "_Control": (pbr, "metallicRoughnessTexture"), "_Splat1": (material, "emissiveTexture")}
        if layers == 4:
            slots["_Splat2"] = (material, "normalTexture")
            coat = {"clearcoatFactor": 1, "clearcoatRoughnessFactor": 1}
            slots["_Splat3"] = (coat, "clearcoatTexture")
            material.setdefault("extensions", {})["KHR_materials_clearcoat"] = coat
            self.use_extension("KHR_materials_clearcoat")
        else:
            slots["_BumpSplat0"] = (material, "normalTexture")
        for name, (owner, slot) in slots.items():
            if name in textures:
                owner[slot] = {"index": textures[name]}
        if "_WORK_FLOW_PBR" in keywords and "_MaskMap" in textures:
            material["extras"]["layerMask"] = self.average_color(textures["_MaskMap"])

    def average_color(self, texture):
        uri = self.doc["images"][self.doc["textures"][texture]["source"]]["uri"]
        with Image.open(self.export_dir / uri) as image:
            pixels = np.asarray(image.convert("RGBA"), dtype=np.float32)
        return [round(float(value) / 255, 4) for value in pixels.reshape(-1, 4).mean(axis=0)]

    def collect_reflections(self):
        reflections = []
        for material in self.doc["materials"]:
            own = material["extras"].pop("ownReflection", None)
            if own is None:
                continue
            if own not in reflections:
                reflections.append(own)
                self.copy_image(own["image"], own["image"])
            material["extras"]["reflection"] = reflections.index(own)
        return reflections

    def add_texture(self, name):
        self.doc["images"].append({"uri": f"textures/{name}", "name": pathlib.Path(name).stem})
        self.doc["textures"].append({"source": len(self.doc["images"]) - 1, "sampler": 0})
        return len(self.doc["textures"]) - 1

    def mark_rims(self):
        primitives = [primitive for mesh in self.doc["meshes"] for primitive in mesh["primitives"]]
        flat = {p["material"] for p in primitives if "material" in p and "NORMAL" not in p["attributes"]}
        for index in {p["material"] for p in primitives if "material" in p} - flat:
            extras = self.doc["materials"][index]["extras"]
            if extras.get("shader") == EFFECT_SHADER and RIM_KEYWORDS & set(extras.get("keywords", [])):
                extras["rimmed"] = True

    def separate_color_and_data(self):
        color_sources = set()
        data_slots = []
        for material in self.doc.get("materials", []):
            pbr = material.get("pbrMetallicRoughness", {})
            extensions = material.get("extensions", {})
            coat = extensions.get("KHR_materials_clearcoat", {})
            sheen = extensions.get("KHR_materials_sheen", {})
            for owner, key in ((pbr, "baseColorTexture"), (material, "emissiveTexture"), (sheen, "sheenColorTexture")):
                if key in owner:
                    color_sources.add(self.doc["textures"][owner[key]["index"]]["source"])
            data = ((pbr, "metallicRoughnessTexture"), (material, "normalTexture"), (material, "occlusionTexture"))
            for owner, key in (*data, (coat, "clearcoatTexture"), (coat, "clearcoatRoughnessTexture")):
                if key in owner:
                    data_slots.append(owner[key])
        copies = {}
        for slot in data_slots:
            texture = self.doc["textures"][slot["index"]]
            if texture["source"] not in color_sources:
                continue
            if slot["index"] not in copies:
                image = dict(self.doc["images"][texture["source"]])
                image["name"] = f"{image.get('name', 'image')}#data"
                self.doc["images"].append(image)
                self.doc["textures"].append({**texture, "source": len(self.doc["images"]) - 1})
                copies[slot["index"]] = len(self.doc["textures"]) - 1
            slot["index"] = copies[slot["index"]]

    def world_matrix(self, index):
        if index not in self.world:
            local = node_matrix(self.doc["nodes"][index])
            parent = self.parents.get(index)
            self.world[index] = local if parent is None else self.world_matrix(parent) @ local
        return self.world[index]

    def active_states(self, index):
        states = set(range(MAX_STATES))
        while index is not None:
            extras = self.doc["nodes"][index].get("extras", {})
            active = extras.get("stateActive", [extras.get("active", True)] * MAX_STATES)
            states &= {state for state, shown in enumerate(active) if shown}
            index = self.parents.get(index)
        return states

    def is_active(self, index):
        return bool(self.active_states(index))

    def only_state(self, index):
        states = self.active_states(index)
        if len(states) == 1:
            return states.pop()
        groups = self.turntable.get("states", {})
        return groups.get(self.ancestor_in(index, groups))

    def is_supported(self, mesh):
        shaders = [self.doc["materials"][p["material"]].get("extras", {}).get("shader") for p in mesh["primitives"] if "material" in p]
        return not any(shader in UNSUPPORTED_SHADERS for shader in shaders)

    def bake_water(self, camera):
        surfaces = {}
        floors = {}
        solids = []
        for index, node in enumerate(self.doc["nodes"]):
            if "mesh" not in node or node.get("extras", {}).get("rendererEnabled") is False or not self.is_active(index):
                continue
            for primitive in self.doc["meshes"][node["mesh"]]["primitives"]:
                material = self.doc["materials"][primitive["material"]] if "material" in primitive else {}
                if is_water(material):
                    surfaces.setdefault(primitive["material"], []).append(self.world_triangles(index, primitive))
                elif material.get("alphaMode", "OPAQUE") == "OPAQUE" and material.get("extras", {}).get("shader") not in (EFFECT_SHADER, SKY_SHADER):
                    solids.append((index, primitive))
                if not is_water(material) and MIRROR_KEYWORD in material.get("extras", {}).get("keywords", []):
                    floors.setdefault(primitive["material"], []).append(self.world_triangles(index, primitive))
        plane = level_plane(camera, np.concatenate([part for parts in floors.values() for part in parts])) if floors else None
        if plane is not None:
            for source in floors:
                self.doc["materials"][source]["extras"]["mirrorPlane"] = plane
        if not surfaces:
            return
        ground = [self.world_triangles(index, primitive) for index, primitive in solids]
        for source, triangles in surfaces.items():
            material = self.doc["materials"][source]
            description, depth = describe_water(camera, np.concatenate(triangles), ground)
            if description is None:
                continue
            name = f"water_depth_{source}.png"
            depth.save(self.export_dir / "textures" / name)
            material["occlusionTexture"] = {"index": self.add_texture(name)}
            description["mirror"] = MIRROR_KEYWORD in material["extras"].get("keywords", [])
            material["extras"]["water"] = description

    def assign_clock(self, clock):
        nodes = self.doc["nodes"]
        for node in nodes:
            if node.get("name") in clock["hidden"]:
                node.setdefault("extras", {})["active"] = False
        hands = []
        for index, node in enumerate(nodes):
            rigid = node.get("extras", {}).get("rigid")
            hand = clock["hands"].get(rigid["bone"]) if rigid else None
            if hand is None or not self.ancestor_in(index, (clock["root"],)):
                continue
            bone = next(i for i, n in enumerate(nodes) if n.get("name") == rigid["bone"] and self.ancestor_in(i, (clock["root"],)))
            nodes[bone]["rotation"] = without_roll(nodes[bone].get("rotation", [0, 0, 0, 1]))
            self.world.clear()
            world = self.world_matrix(bone)
            self.clock_hands[index] = {"node": f"clock_{hand}", "hand": hand, **pivot(world)}
            hands.append((index, world @ np.array(rigid["bind"]).reshape(4, 4).T))
        self.world.update(hands)

    def world_triangles(self, index, primitive):
        positions = self.read_floats(primitive["attributes"]["POSITION"], 3)
        world = self.world_matrix(index)
        return (positions @ world[:3, :3].T + world[:3, 3])[self.read_indices(primitive["indices"])].reshape(-1, 3, 3)

    def assign_snow(self, states):
        masks = [state.get("snow", {}).pop("mask", None) for state in states]
        mask = next((m for m in masks if m is not None), None)
        for material in self.doc["materials"]:
            if mask is not None and SNOW_KEYWORDS & set(material.get("extras", {}).get("keywords", [])):
                material["emissiveTexture"] = {"index": mask}
                material["emissiveFactor"] = [1, 1, 1]
                material["extras"]["snow"] = True
                material["extras"].pop("emissionPicture", None)

    def ancestor_in(self, index, names):
        while index is not None:
            name = self.doc["nodes"][index].get("name")
            if name in names:
                return name
            index = self.parents.get(index)
        return None

    def add_turntable(self, nodes, members):
        roots = [i for i in range(len(nodes)) if not any(i in children for children in members.values())]
        pivots = {}
        for name, children in members.items():
            pivots[name] = len(nodes)
            roots.append(len(nodes))
            nodes.append({"name": name, "children": children})
        turning = {name: node for name, node in pivots.items() if name in self.turntable.get("pivots", {})}
        for turn, animation in enumerate(SWITCH_ANIMATIONS if turning else ()):
            samplers = []
            channels = []
            for name, node in turning.items():
                seconds, rotations = sample(self.turntable["pivots"][name], turn)
                times = self.append_floats(seconds[:, None])
                self.doc["accessors"][times].update(min=[float(seconds[0])], max=[float(seconds[-1])])
                channels.append({"sampler": len(samplers), "target": {"node": node, "path": "rotation"}})
                samplers.append({"input": times, "output": self.append_floats(rotations), "interpolation": "LINEAR"})
            self.doc["animations"].append({"name": animation, "samplers": samplers, "channels": channels})
        return roots

    def assign_modes(self, modes):
        self.modes = modes
        for node in self.doc["nodes"]:
            extras = node.setdefault("extras", {})
            if node["name"] in modes["states"]:
                extras["stateActive"] = [state == modes["states"][node["name"]] for state in range(MAX_STATES)]
            elif node["name"] in modes.get("hidden", ()):
                extras["active"] = False
                extras.pop("stateActive", None)

    def add_skin(self, baker, bones, nodes, joints, moving):
        for source in bones["joints"]:
            if source in joints:
                continue
            motions = baker.moving(source)
            if motions:
                translation, rotation, scale = (values[0].tolist() for values in baker.poses(motions[0], source))
                moving.append((len(nodes), source, motions))
            else:
                translation, rotation, scale = (values[0].tolist() for values in decompose(self.world_matrix(source)[None]))
            joints[source] = len(nodes)
            nodes.append({"name": f"joint{source}", "translation": translation, "rotation": rotation, "scale": scale})
        binds = self.append_floats(np.array(bones["binds"]))
        self.doc["accessors"][binds]["type"] = "MAT4"
        skins = self.doc.setdefault("skins", [])
        skins.append({"joints": [joints[source] for source in bones["joints"]], "inverseBindMatrices": binds})
        return len(skins) - 1

    def add_motions(self, baker, moving):
        tracks_by_node = {}
        for node, source, numbers in moving:
            rest = [self.doc["nodes"][node][path] for path in ("translation", "rotation", "scale")]
            poses = {number: baker.poses(number, source) for number in numbers}
            changing = [
                any(np.abs(pose[slot] - rest[slot]).max() > MOVED for pose in poses.values()) for slot in range(3)
            ]
            tracks_by_node[node] = (poses, changing)
        for number, motion in enumerate(baker.motions):
            tracks = [(node, *entry) for node, entry in tracks_by_node.items() if number in entry[0] and any(entry[1])]
            if not tracks:
                continue
            samplers = []
            channels = []
            times = self.append_floats(np.array(motion["times"])[:, None])
            self.doc["accessors"][times].update(min=[0.0], max=[motion["times"][-1]])
            for node, poses, changing in tracks:
                for path, values, changes in zip(("translation", "rotation", "scale"), poses[number], changing):
                    if not changes:
                        continue
                    channels.append({"sampler": len(samplers), "target": {"node": node, "path": path}})
                    samplers.append({"input": times, "output": self.append_floats(values), "interpolation": "LINEAR"})
            state = self.modes.get("motions", {}).get(motion["name"])
            name = f"motion{number}" if state is None else f"motion{number}@{state}"
            self.doc["animations"].append({"name": name, "samplers": samplers, "channels": channels})

    def flatten_scene(self):
        scene = self.doc["scenes"][0].pop("extras", {})
        sets = scene.get("lightmapSets", [])
        baker = MotionBaker(self.doc["nodes"], self.parents, node_matrix, scene.get("motions", []))
        self.doc["animations"] = []
        if len(sets) > MAX_LIGHTMAP_SETS:
            print(f"Only the first {MAX_LIGHTMAP_SETS} of {len(sets)} lightmap sets are packed", file=sys.stderr)
            sets = sets[:MAX_LIGHTMAP_SETS]
        materials = {}
        nodes = []
        meshes = []
        members = {}
        moving = []
        joints = {}
        unsupported = 0
        for index, node in enumerate(self.doc["nodes"]):
            extras = node.get("extras", {})
            if extras.get("rendererEnabled") is False or not self.is_active(index):
                continue
            if "emitter" in extras:
                nodes.append(self.bake_emitter(index, extras, materials, meshes))
            if "mesh" not in node:
                continue
            mesh = self.doc["meshes"][node["mesh"]]
            if not self.is_supported(mesh):
                unsupported += 1
                continue
            entries = {e["set"]: e for e in extras.get("lightmaps", []) if e["set"] < len(sets)}
            mesh = self.bake_mesh(index, mesh, sets, entries, self.fading(index, mesh, extras), materials)
            pivot = self.ancestor_in(index, self.turntable.get("pivots", {}))
            if pivot is not None:
                members.setdefault(pivot, []).append(len(nodes))
            hand = self.clock_hands.get(index)
            if hand:
                members.setdefault(hand["node"], []).append(len(nodes))
            motions = baker.moving(index) if pivot is None and not hand else []
            bones = extras.get("bones") if pivot is None and not hand else None
            weighted = all("JOINTS_0" in primitive["attributes"] for primitive in mesh["primitives"])
            if bones and weighted and any(baker.moving(joint) for joint in bones["joints"]):
                skin = self.add_skin(baker, bones, nodes, joints, moving)
                nodes.append({"name": f"skinned{index}", "mesh": len(meshes), "skin": skin})
            elif motions:
                translation, rotation, scale = (values[0].tolist() for values in baker.poses(motions[0], index))
                moving.append((len(nodes), index, motions))
                nodes.append({"name": f"moving{index}", "mesh": len(meshes), "translation": translation, "rotation": rotation, "scale": scale})
            else:
                nodes.append({"mesh": len(meshes), "matrix": self.world_matrix(index).T.flatten().tolist()})
            meshes.append(mesh)
        self.doc["nodes"] = nodes
        self.doc["meshes"] = meshes
        self.doc["scenes"][0]["nodes"] = self.add_turntable(nodes, members)
        self.add_motions(baker, moving)
        if not self.doc["animations"]:
            del self.doc["animations"]
        self.quantize_wind()
        for material in self.doc["materials"]:
            extras = material.setdefault("extras", {})
            floats = extras.pop("floats", {})
            colors = extras.pop("colors", {})
            transforms = extras.pop("textureTransforms", {})
            if extras.get("shader") == EFFECT_SHADER:
                extras["params"] = {k: floats[k] for k in EFFECT_FLOATS if k in floats}
                extras["params"].update({k: colors[k] for k in EFFECT_COLORS if k in colors})
                extras["transforms"] = transforms
                continue
            if is_water(material):
                extras["params"] = {k: floats[k] for k in WATER_FLOATS if k in floats}
                extras["params"].update({k: colors[k] for k in WATER_COLORS if k in colors})
                extras["transforms"] = {k: transforms[k] for k in RIPPLE_SLOTS if k in transforms}
                continue
            if extras.get("shader") in (*PLANET_SHADERS, SPECTRUM_SHADER):
                extras["params"] = {**floats, **colors}
                extras["transforms"] = transforms
                continue
            if "layers" in extras:
                extras["transforms"] = {k: v for k, v in transforms.items() if k.startswith("_Splat")}
            if extras.get("emissionPicture"):
                extras["transforms"] = {EMISSION_PICTURE: transforms.get(EMISSION_PICTURE, [1, 1, 0, 0])}
            extras["params"] = {k: floats.get(k, default) for k, default in SCENE_FLOATS.items()}
            for keyword, names in KEYWORD_FLOATS.items():
                if keyword in extras.get("keywords", []):
                    extras["params"].update({k: floats[k] for k in names if k in floats})
            if "layers" in extras and "_Color" in colors:
                extras["params"]["_Color"] = colors["_Color"]
            extras["params"].update({k: colors[k] for k in SCENE_COLORS if k in colors})
        print(f"{len(nodes)} object(s) packed, {unsupported} with unsupported effects skipped", file=sys.stderr)
        return len(sets)

    def mirror_planes(self):
        planes = []
        for material in self.doc["materials"]:
            extras = material.get("extras", {})
            water = extras.get("water", {})
            plane = extras.get("mirrorPlane") or (water.get("plane") if water.get("mirror") else None)
            if plane and plane not in planes:
                planes.append(plane)
        return planes

    def sway_reach(self, primitive, material):
        extras = material["extras"]
        limits = extras.get("windLimits")
        if limits is None or "COLOR_0" not in primitive["attributes"]:
            return None
        params = extras["params"]
        strength = max(params.get("_Wind_BlendScalar", 0.0), *extras.get("states", {}).get("_Wind_BlendScalar", [0.0]))
        x, _, z = params.get("_Wind_Dir", [0.0, 0.0, 0.0, 0.0])[:3]
        direction = np.array([-x, 0.0, z]) / max(np.hypot(x, z), 1e-6)
        color = self.read_floats(primitive["attributes"]["COLOR_0"], 4)
        return (color[:, 0] * color[:, 2] * limits[0] * limits[1] * strength * WIND_SWING)[:, None] * direction

    def drop_hidden(self, camera):
        parts = []
        for index in self.doc["scenes"][0]["nodes"]:
            node = self.doc["nodes"][index]
            if "mesh" not in node or "matrix" not in node:
                continue
            world = np.array(node["matrix"]).reshape(4, 4).T
            for primitive in self.doc["meshes"][node["mesh"]]["primitives"]:
                material = self.doc["materials"][primitive["material"]] if "material" in primitive else {}
                if "XScene/" in material.get("extras", {}).get("shader", "") and material.get("alphaMode") != "BLEND":
                    parts.append((node, primitive, material, world))
        if not parts:
            return
        columns = []
        for _, primitive, material, world in parts:
            corners = self.read_indices(primitive["indices"]).reshape(-1, 3)
            positions = self.read_floats(primitive["attributes"]["POSITION"], 3) @ world[:3, :3].T + world[:3, 3]
            sway = self.sway_reach(primitive, material)
            solid = sway is None and material.get("alphaMode", "OPAQUE") == "OPAQUE"
            flags = (material.get("doubleSided", False) or sway is not None, np.linalg.det(world[:3, :3]) < 0, solid, sway is not None)
            moved = np.zeros((len(corners), 3, 3)) if sway is None else sway[corners]
            columns.append((positions[corners], *(np.full(len(corners), flag) for flag in flags), moved))
        shown = visible(camera, *(np.concatenate(column) for column in zip(*columns)), self.mirror_planes())
        if shown is None:
            return
        start = 0
        for node, primitive, _, _ in parts:
            corners = self.read_indices(primitive["indices"]).reshape(-1, 3)
            kept = corners[shown[start : start + len(corners)]]
            start += len(corners)
            if len(kept):
                primitive["indices"] = self.append_indices(kept)
            else:
                self.doc["meshes"][node["mesh"]]["primitives"].remove(primitive)
        for node, _, _, _ in parts:
            if "mesh" in node and not self.doc["meshes"][node["mesh"]]["primitives"]:
                del node["mesh"]
        print(f"{shown.sum()} of {len(shown)} fixed triangles can be seen", file=sys.stderr)

    def fading(self, index, mesh, extras):
        state = self.only_state(index) if len(self.active_states(index)) == 1 else None
        if state is None:
            return extras
        materials = [self.doc["materials"][p["material"]]["extras"] for p in mesh["primitives"] if "material" in p]
        if all(material.get("shader") == SPECTRUM_SHADER for material in materials):
            return {**extras, "stateValues": {"_Color": [[1.0, 1.0, 1.0, float(s == state)] for s in range(MAX_STATES)]}}
        if any(material.get("shader") != EFFECT_SHADER for material in materials):
            print(f"{self.doc['nodes'][index]['name']} belongs to one state but cannot fade", file=sys.stderr)
            return extras
        default = materials[0].get("colors", {}).get("_TintColor", [1.0] * 4)
        tint = extras.get("stateValues", {}).get("_TintColor", [default] * MAX_STATES)[state]
        tints = [tint if s == state else [*tint[:3], 0.0] for s in range(MAX_STATES)]
        return {**extras, "stateValues": {**extras.get("stateValues", {}), "_TintColor": tints}}

    def bake_mesh(self, index, mesh, sets, entries, extras, materials):
        first = entries[min(entries)] if entries else None
        textures = tuple(sets[i]["lightmaps"][entries[i]["index"]] if i in entries else None for i in range(len(sets)))
        masks = tuple(sets[i]["shadowmasks"][entries[i]["index"]] if i in entries else None for i in range(len(sets)))
        relative = relative_transform(first, entries.get(1)) if entries else None
        mesh = copy.deepcopy(mesh)
        for primitive in mesh["primitives"]:
            if "material" not in primitive:
                continue
            attributes = primitive["attributes"]
            source = self.doc["materials"][primitive["material"]]
            lightmap = None
            if first is not None and "TEXCOORD_1" in attributes and "XScene/" in source["extras"].get("shader", ""):
                scale_x, scale_y, offset_x, offset_y = first["scaleOffset"]
                uv = self.read_floats(attributes["TEXCOORD_1"], 2) * (scale_x, scale_y) + (offset_x, offset_y)
                attributes["TEXCOORD_1"] = self.append_floats(uv)
                lightmap = (textures, masks, relative)
            is_effect = source["extras"].get("shader") == EFFECT_SHADER
            primitive["material"] = self.material_for(primitive["material"], lightmap, extras, materials)
            if is_effect:
                continue
            attributes.pop("COLOR_0", None)
            if WIND_KEYWORD in source["extras"].get("keywords", []):
                self.bake_wind(index, primitive, source["extras"]["floats"])
        return mesh

    def material_for(self, source, lightmap, extras, materials):
        is_effect = self.doc["materials"][source]["extras"].get("shader") == EFFECT_SHADER
        allowed = EFFECT_STATE_PROPERTIES if is_effect else STATE_PROPERTIES
        if is_water(self.doc["materials"][source]):
            allowed = {*WATER_FLOATS, *WATER_COLORS}
        states = {k: v for k, v in extras.get("stateValues", {}).items() if k in allowed}
        scroll = {}
        placed = {}
        if is_effect:
            for entry in extras.get("scripts", {}).get("XUvController", {}).get("Scrollers", []):
                scroll[entry["TextureName"]] = [entry["Speed"]["x"], entry["Speed"]["y"]]
                if entry.get("UseCustomScaleOffset"):
                    placed[entry["TextureName"]] = [entry["CustomScaleOffset"][axis] for axis in "xyzw"]
        key = (source, lightmap, json.dumps([states, scroll, placed], sort_keys=True))
        if key not in materials:
            materials[key] = self.variant_material(source, lightmap, states, len(materials))
            if scroll:
                self.doc["materials"][materials[key]]["extras"]["scroll"] = scroll
            if placed:
                copied = self.doc["materials"][materials[key]]["extras"]
                copied["textureTransforms"] = {**copied.get("textureTransforms", {}), **placed}
        return materials[key]

    def locally_scaled_matrix(self, index):
        turn = np.eye(3)
        node = index
        while node is not None:
            turn = node_matrix({"rotation": self.doc["nodes"][node].get("rotation", (0, 0, 0, 1))})[:3, :3] @ turn
            node = self.parents.get(node)
        world = np.eye(4)
        world[:3, :3] = turn * np.array(self.doc["nodes"][index].get("scale", (1, 1, 1)))
        world[:3, 3] = self.world_matrix(index)[:3, 3]
        return world

    def bake_emitter(self, index, extras, materials, meshes):
        emitter = dict(extras["emitter"])
        self.light_as_effect(self.doc["materials"][emitter["material"]])
        material = self.material_for(emitter["material"], None, extras, materials)
        mirror = np.diag([-1.0, 1.0, 1.0, 1.0])
        emitter["material"] = self.doc["materials"][material]["name"]
        world = self.locally_scaled_matrix(index) if emitter.get("scaling") == LOCAL_SCALING else self.world_matrix(index)
        state = self.only_state(index)
        if state is not None:
            emitter["state"] = state
        if state == 1 and self.ancestor_in(index, self.turntable.get("pivots", {})):
            world = np.diag([-1.0, 1.0, -1.0, 1.0]) @ world
        emitter["matrix"] = [round(v, 6) for v in (mirror @ world @ mirror).T.flatten().tolist()]
        self.emitters.append(emitter)
        meshes.append({"primitives": [self.hidden_triangle(material)]})
        return {"mesh": len(meshes) - 1}

    def anchor_emitters(self):
        anchored = [n for n in self.doc["nodes"] if "animation" in n.get("extras", {}).get("emitter", {})]
        materials = set()
        for number, node in enumerate(anchored):
            emitter = node["extras"].pop("emitter")
            node["name"] = f"emitter{number}"
            materials.add(emitter["material"])
            name = self.doc["materials"][emitter["material"]]["name"]
            self.emitters.append({**emitter, "material": name, "matrix": np.eye(4).flatten().tolist(), "node": node["name"]})
        if materials:
            self.doc["meshes"].append({"primitives": [self.hidden_triangle(material) for material in sorted(materials)]})
            self.doc["nodes"].append({"name": "emitters", "mesh": len(self.doc["meshes"]) - 1})
            self.doc["scenes"][0]["nodes"].append(len(self.doc["nodes"]) - 1)

    def hidden_triangle(self, material):
        corners = np.array([[0, HIDDEN_HEIGHT, 0], [0.01, HIDDEN_HEIGHT, 0], [0, HIDDEN_HEIGHT, 0.01]], dtype=np.float64)
        attributes = {
            "POSITION": self.append_floats(corners),
            "TEXCOORD_0": self.append_floats(corners[:, [0, 2]] * 100),
            "COLOR_0": self.append_floats(np.zeros((3, 4))),
        }
        self.doc["accessors"][attributes["POSITION"]].update(min=corners.min(0).tolist(), max=corners.max(0).tolist())
        return {"attributes": attributes, "material": material}

    def write_emitters(self, manifest):
        if self.emitters:
            manifest["effects"] = "effects.json"
            (self.staging / "effects.json").write_text(json.dumps(self.emitters, separators=(",", ":")), encoding="utf-8")

    def light_as_effect(self, material):
        extras = material["extras"]
        if "XCharacter/" not in extras.get("shader", ""):
            return
        extras.update(shader=EFFECT_SHADER, keywords=[], params={}, floats=LIT_PARTICLE, colors={})
        material["alphaMode"] = "BLEND"
        material["pbrMetallicRoughness"].pop("metallicRoughnessTexture", None)
        for slot in ("normalTexture", "occlusionTexture", "emissiveTexture", "extensions"):
            material.pop(slot, None)

    def bake_wind(self, index, primitive, floats):
        world = self.world_matrix(index)
        height = np.abs(self.read_floats(primitive["attributes"]["POSITION"], 3)[:, 1])
        variation = floats.get("_Wind_WorldPosVariation", 0.0)
        phase = ((world[2, 3] - world[0, 3]) * variation / (2 * np.pi)) % 1.0
        scale = float(np.cbrt(abs(np.linalg.det(world[:3, :3]))))
        self.wind.append((primitive, height, phase, scale))

    def quantize_wind(self):
        limits = {}
        for primitive, height, _, scale in self.wind:
            tallest, largest = limits.get(primitive["material"], (1e-6, 1e-6))
            limits[primitive["material"]] = (max(tallest, float(height.max())), max(largest, scale))
        for primitive, height, phase, scale in self.wind:
            tallest, largest = limits[primitive["material"]]
            color = np.stack([height / tallest, np.full_like(height, phase), np.full_like(height, scale / largest), np.ones_like(height)], axis=1)
            primitive["attributes"]["COLOR_0"] = self.append_floats(color)
        for material, (tallest, largest) in limits.items():
            self.doc["materials"][material]["extras"]["windLimits"] = [tallest, largest]

    def read_buffer(self, index):
        if index == len(self.doc["buffers"]):
            return bytes(self.baked)
        if index not in self.buffers:
            self.buffers[index] = (self.export_dir / self.doc["buffers"][index]["uri"]).read_bytes()
        return self.buffers[index]

    def read_floats(self, index, width):
        accessor = self.doc["accessors"][index]
        view = self.doc["bufferViews"][accessor["bufferView"]]
        if accessor["componentType"] != 5126 or view.get("byteStride", width * 4) != width * 4:
            raise SystemExit("Expected tightly packed floats")
        data = self.read_buffer(view["buffer"])
        offset = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
        values = np.frombuffer(data, dtype="<f4", count=accessor["count"] * width, offset=offset)
        return values.reshape(-1, width).astype(np.float64)

    def read_indices(self, index):
        accessor = self.doc["accessors"][index]
        view = self.doc["bufferViews"][accessor["bufferView"]]
        data = self.read_buffer(view["buffer"])
        offset = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
        return np.frombuffer(data, dtype=INDEX_TYPES[accessor["componentType"]], count=accessor["count"], offset=offset)

    def append_floats(self, values):
        data = values.astype("<f4").tobytes()
        self.doc["bufferViews"].append({"buffer": len(self.doc["buffers"]), "byteOffset": len(self.baked), "byteLength": len(data)})
        self.baked += data
        self.doc["accessors"].append(
            {
                "bufferView": len(self.doc["bufferViews"]) - 1,
                "componentType": 5126,
                "count": len(values),
                "type": f"VEC{values.shape[1]}" if values.shape[1] > 1 else "SCALAR",
            }
        )
        return len(self.doc["accessors"]) - 1

    def append_indices(self, corners):
        data = corners.astype("<u4").tobytes()
        self.doc["bufferViews"].append({"buffer": len(self.doc["buffers"]), "byteOffset": len(self.baked), "byteLength": len(data)})
        self.baked += data
        self.doc["accessors"].append(
            {"bufferView": len(self.doc["bufferViews"]) - 1, "componentType": 5125, "count": corners.size, "type": "SCALAR"}
        )
        return len(self.doc["accessors"]) - 1

    def variant_material(self, source, lightmap, states, variant):
        material = copy.deepcopy(self.doc["materials"][source])
        material["name"] = f"{material.get('name', 'material')}#{variant}"
        extras = material["extras"]
        if states:
            extras["states"] = states
        if lightmap:
            textures, masks, relative = lightmap
            extras["lightmapped"] = True
            extras["secondLightmapTransform"] = list(relative)
            if textures[0] is not None:
                material["occlusionTexture"] = {"index": textures[0], "texCoord": 1}
            coat = material.get("extensions", {}).get("KHR_materials_clearcoat", {"clearcoatFactor": 1, "clearcoatRoughnessFactor": 1})
            if len(textures) > 1 and textures[1] is not None:
                coat["clearcoatTexture"] = {"index": textures[1], "texCoord": 1}
            mask = self.shadowmask_texture(masks)
            if mask is not None:
                coat["clearcoatRoughnessTexture"] = {"index": mask, "texCoord": 1}
            if len(coat) > 2:
                self.use_extension("KHR_materials_clearcoat")
                material.setdefault("extensions", {})["KHR_materials_clearcoat"] = coat
        self.doc["materials"].append(material)
        return len(self.doc["materials"]) - 1

    def shadowmask_texture(self, masks):
        if masks in self.shadowmasks:
            return self.shadowmasks[masks]
        if masks[0] is None:
            return None
        images = [Image.open(self.export_dir / self.image_uri(m)).convert("RGB").getchannel(0) for m in masks if m is not None]
        first = images[0]
        second = images[1].resize(first.size) if len(images) > 1 else first
        name = f"shadowmask_{len(self.shadowmasks)}.png"
        Image.merge("RGB", (first, second, Image.new("L", first.size))).save(self.export_dir / "textures" / name)
        self.shadowmasks[masks] = self.add_texture(name)
        return self.shadowmasks[masks]

    def image_uri(self, texture):
        return self.doc["images"][self.doc["textures"][texture]["source"]]["uri"]

    def assign_sky(self, states):
        textures = [state.get("sky", {}).pop("texture", None) for state in states]
        for index, node in enumerate(self.doc["nodes"]):
            if "mesh" not in node or not self.is_active(index):
                continue
            for primitive in self.doc["meshes"][node["mesh"]]["primitives"]:
                material = self.doc["materials"][primitive["material"]]
                if material["extras"].get("shader") != SKY_SHADER:
                    continue
                if textures and textures[0] is not None:
                    material["pbrMetallicRoughness"]["baseColorTexture"] = {"index": textures[0]}
                    second = textures[1] if len(textures) > 1 and textures[1] is not None else textures[0]
                    material["emissiveTexture"] = {"index": second}
                    material["emissiveFactor"] = [1, 1, 1]
                return np.linalg.inv(self.world_matrix(index)).T.flatten().tolist()
        return None

    def copy_image(self, name, target):
        shutil.copyfile(self.export_dir / name, self.staging / target)
        return target

    def drop_unused(self):
        meshes = sorted({node["mesh"] for node in self.doc["nodes"] if "mesh" in node})
        self.doc["meshes"] = [self.doc["meshes"][index] for index in meshes]
        for node in self.doc["nodes"]:
            if "mesh" in node:
                node["mesh"] = meshes.index(node["mesh"])
        primitives = [primitive for mesh in self.doc["meshes"] for primitive in mesh["primitives"]]
        materials = sorted({primitive["material"] for primitive in primitives})
        self.doc["materials"] = [self.doc["materials"][index] for index in materials]
        for primitive in primitives:
            primitive["material"] = materials.index(primitive["material"])

    def add_layers(self):
        by_name = {m.get("name"): i for i, m in enumerate(self.doc.get("materials", []))}
        added = 0
        for mesh in self.used_meshes():
            for primitive in list(mesh["primitives"]):
                material = self.doc["materials"][primitive["material"]]
                attributes = dict(primitive["attributes"])
                if attributes.get("COLOR_0") in self.original_colors:
                    original = self.original_colors[attributes.pop("COLOR_0")]
                    if original is not None:
                        attributes["COLOR_0"] = original
                for suffix in LAYER_SUFFIXES:
                    layer = by_name.get(f"{material.get('name')}{suffix}")
                    if layer is not None:
                        mesh["primitives"].append({**primitive, "attributes": attributes, "material": layer})
                        self.cut_like(self.doc["materials"][layer], material)
                        added += 1
        return added

    def cut_like(self, layer, material):
        extras = material["extras"]
        picture = material["pbrMetallicRoughness"].get("baseColorTexture")
        if layer["extras"].get("shader") == OUTLINE_SHADER and "_ALPHACLIP" in extras.get("keywords", []) and picture:
            layer["pbrMetallicRoughness"]["baseColorTexture"] = dict(picture)
            layer["extras"]["cutout"] = extras["floats"].get("_Cutoff", 0.5)

    def texture_slots(self):
        for material in self.doc.get("materials", []):
            pbr = material.get("pbrMetallicRoughness", {})
            for owner, key in (
                (pbr, "baseColorTexture"),
                (pbr, "metallicRoughnessTexture"),
                (material, "normalTexture"),
                (material, "occlusionTexture"),
                (material, "emissiveTexture"),
                (material.get("extensions", {}).get("KHR_materials_clearcoat", {}), "clearcoatTexture"),
                (material.get("extensions", {}).get("KHR_materials_clearcoat", {}), "clearcoatRoughnessTexture"),
                (material.get("extensions", {}).get("KHR_materials_sheen", {}), "sheenColorTexture"),
            ):
                if key in owner:
                    yield owner[key]

    def prune_textures(self):
        slots = list(self.texture_slots())
        used = sorted({slot["index"] for slot in slots})
        texture_map = {old: new for new, old in enumerate(used)}
        images = []
        image_map = {}
        textures = []
        for old in used:
            texture = dict(self.doc["textures"][old])
            source = texture["source"]
            if source not in image_map:
                image_map[source] = len(images)
                images.append(self.doc["images"][source])
            texture["source"] = image_map[source]
            textures.append(texture)
        for slot in slots:
            slot["index"] = texture_map[slot["index"]]
        self.doc["textures"] = textures
        self.doc["images"] = images
        if not textures:
            self.doc.pop("textures", None)
            self.doc.pop("images", None)

    def pack_model(self, geometry_flags, texture_flags):
        poses = self.first_poses()
        self.prune_textures()
        flags = [*GLTFPACK_FLAGS, *geometry_flags]
        if self.compress_textures:
            flags += ["-tc", *texture_flags]
            if self.texture_size:
                flags += ["-tl", str(self.texture_size)]
        with tempfile.TemporaryDirectory(dir=self.export_dir) as temp:
            work = pathlib.Path(temp)
            for item in [*self.doc.get("images", []), *self.doc["buffers"]]:
                item["uri"] = f"../{item['uri']}"
            if self.baked:
                (work / "baked.bin").write_bytes(self.baked)
                self.doc["buffers"].append({"uri": "baked.bin", "byteLength": len(self.baked)})
            source = work / "model.gltf"
            source.write_text(json.dumps(self.doc), encoding="utf-8")
            self.run_gltfpack(source, self.staging / "model.glb", flags)
        hold_constant_tracks(self.staging / "model.glb", poses)
        return "model.glb"

    def first_poses(self):
        poses = {}
        for animation in self.doc.get("animations", []):
            for channel in animation["channels"]:
                path = channel["target"]["path"]
                width = {"translation": 3, "rotation": 4, "scale": 3}.get(path)
                if width:
                    node = self.doc["nodes"][channel["target"]["node"]].get("name")
                    output = animation["samplers"][channel["sampler"]]["output"]
                    poses[animation["name"], node, path] = self.read_floats(output, width)[0].tolist()
        return poses

    def thumbnail(self, image_path, width=640):
        if not image_path:
            return None
        image = Image.open(image_path).convert("RGBA")
        image = Image.alpha_composite(Image.new("RGBA", image.size, THUMB_BACKGROUND), image).convert("RGB")
        height = round(image.height * width / image.width)
        image.resize((width, height), Image.LANCZOS).save(self.staging / "thumb.webp", quality=88)
        return "thumb.webp"


def hold_constant_tracks(path, poses):
    data = path.read_bytes()
    size = struct.unpack_from("<I", data, 12)[0]
    doc = json.loads(data[20 : 20 + size])
    binary = bytearray(data[28 + size :][: doc["buffers"][0]["byteLength"]]) if doc.get("buffers") else bytearray()
    accessors = doc.get("accessors", [])

    def add(values, kind):
        binary.extend(bytes(-len(binary) % 4))
        packed = np.array(values, dtype=np.float32)
        doc["bufferViews"].append({"buffer": 0, "byteOffset": len(binary), "byteLength": packed.nbytes})
        binary.extend(packed.tobytes())
        accessors.append(
            {
                "bufferView": len(doc["bufferViews"]) - 1,
                "componentType": 5126,
                "count": len(values),
                "type": kind,
                "min": packed.reshape(len(values), -1).min(axis=0).tolist(),
                "max": packed.reshape(len(values), -1).max(axis=0).tolist(),
            }
        )
        return len(accessors) - 1

    held = 0
    for animation in doc.get("animations", []):
        moving = [s for s in animation["samplers"] if accessors[s["input"]]["count"] > 1]
        ends = [accessors[s["input"]]["max"][0] for s in moving if "max" in accessors[s["input"]]]
        times = None
        for channel in animation["channels"]:
            sampler = animation["samplers"][channel["sampler"]]
            if accessors[sampler["input"]]["count"] > 1:
                continue
            node = doc["nodes"][channel["target"]["node"]].get("name")
            pose = poses.get((animation["name"], node, channel["target"]["path"]))
            if pose is None:
                continue
            if times is None:
                times = add([0.0, max(ends, default=1.0)], "SCALAR")
            animation["samplers"].append(
                {"input": times, "output": add([pose, pose], f"VEC{len(pose)}"), "interpolation": "LINEAR"}
            )
            channel["sampler"] = len(animation["samplers"]) - 1
            held += 1
    if not held:
        return
    binary.extend(bytes(-len(binary) % 4))
    doc["buffers"][0]["byteLength"] = len(binary)
    text = json.dumps(doc, separators=(",", ":")).encode("utf-8")
    text += b" " * (-len(text) % 4)
    header = struct.pack("<4sII", b"glTF", 2, 28 + len(text) + len(binary))
    path.write_bytes(
        header + struct.pack("<I4s", len(text), b"JSON") + text + struct.pack("<I4s", len(binary), b"BIN\0") + binary
    )


def relative_transform(first, second):
    if second is None or second is first or second["scaleOffset"] == first["scaleOffset"]:
        return (1.0, 1.0, 0.0, 0.0)
    scale_x, scale_y, offset_x, offset_y = first["scaleOffset"]
    other = second["scaleOffset"]
    ratio_x = other[0] / scale_x
    ratio_y = other[1] / scale_y
    return (ratio_x, ratio_y, other[2] - offset_x * ratio_x, other[3] - offset_y * ratio_y)


def node_matrix(node):
    if "matrix" in node:
        return np.array(node["matrix"], dtype=np.float64).reshape(4, 4).T
    x, y, z, w = node.get("rotation", (0.0, 0.0, 0.0, 1.0))
    rotation = np.array(
        [
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
        ]
    )
    matrix = np.eye(4)
    matrix[:3, :3] = rotation * np.array(node.get("scale", (1.0, 1.0, 1.0)))
    matrix[:3, 3] = node.get("translation", (0.0, 0.0, 0.0))
    return matrix


def write_pack(staging, manifest, output):
    (staging / "manifest.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False), encoding="utf-8")
    output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(output, "w") as archive:
        for path in sorted(staging.rglob("*")):
            if path.is_file():
                compression = zipfile.ZIP_DEFLATED if path.suffix in (".json", ".png") else zipfile.ZIP_STORED
                archive.write(path, path.relative_to(staging).as_posix(), compress_type=compression)
    return output


def scene_metadata(tables, scene_id):
    tables = tables_root(tables)
    rows = {r["Id"]: r for r in read_rows(tables / "share/photomode/background.csv")}
    row = rows.get(str(scene_id))
    if row is None:
        raise SystemExit(f"Scene {scene_id} not in background.csv")
    states = [s for s in (row.get("SwitchDesc[0]"), row.get("SwitchDesc[1]")) if s]
    return {
        "name": row["Name"],
        "description": row.get("WorldDescription", ""),
        "states": states,
        "clock": row["Type"] == CLOCK_SCENE,
        "battery": row["Type"] == BATTERY_SCENE,
        "tags": [t for t in (row.get("Tag[0]"), row.get("Tag[1]")) if t],
    }


def camera_settings(builder, name):
    index = next((i for i, n in enumerate(builder.doc["nodes"]) if n.get("name") == name), None)
    if index is None:
        raise SystemExit(f"Camera node {name} not found")
    node = builder.doc["nodes"][index]
    world = builder.world_matrix(index)
    scripts = node.get("extras", {}).get("scripts", {})
    lens = scripts.get("CinemachineVirtualCamera", {}).get("m_Lens", {})
    gyro = scripts.get("XCameraGyroController", {})
    return {
        "position": world[:3, 3].tolist(),
        "forward": (world[:3, 2] / np.linalg.norm(world[:3, 2])).tolist(),
        "up": (world[:3, 1] / np.linalg.norm(world[:3, 1])).tolist(),
        "fov": lens.get("FieldOfView", 52.0),
        "near": lens.get("NearClipPlane", 0.3),
        "far": lens.get("FarClipPlane", 3000.0),
        "gyroVertical": gyro.get("VRotateRateScale", 0.0),
        "gyroHorizontal": gyro.get("HRotateRateScale", 0.0),
    }


def state_switch(tables, scene_id):
    folder = tables_root(tables) / "client/switchablescene"
    if not (folder / "switchablescenesettings.csv").exists():
        return None
    if not any(row["Id"] == str(scene_id) for row in read_rows(folder / "switchablescenesettings.csv")):
        return None
    config = {row["Id"]: row["Values[0]"] for row in read_rows(folder / "switchablesceneclientconfig.csv")}
    return {
        "tiltDegrees": float(config.get("EulerZKeep", 20)),
        "uprightLimitDegrees": float(config.get("EulerXLimit", 60)),
        "checkSeconds": float(config.get("GyroFrequency", 0.5)),
        "returnSeconds": float(config.get("CalmStormAutoReturnInterval", 60)),
        **STATE_TRANSITION,
    }


def clock_switch(tables):
    path = tables_root(tables) / "client/config/clientconfig.csv"
    config = {row["Key"]: row["Value"] for row in read_rows(path)} if path.exists() else {}
    hours = [int(config.get(key, default).split(":")[0]) for key, default in CLOCK_KEYS]
    return {"clock": {"dayHour": hours[0], "nightHour": hours[1]}, **STATE_TRANSITION}


def build_scene(args):
    meta = scene_metadata(args.tables, args.scene_id)
    with tempfile.TemporaryDirectory() as temp:
        staging = pathlib.Path(temp)
        builder = PackBuilder(args.export, staging, gltfpack_command(args.gltfpack), args.compress_textures, args.texture_size)
        builder.assign_material_textures()
        turntable = TURNTABLES.get(str(args.scene_id), {})
        builder.turntable = turntable
        if str(args.scene_id) in CLOCKS:
            builder.assign_clock(CLOCKS[str(args.scene_id)])
        modes = MODES.get(str(args.scene_id), {})
        if modes:
            builder.assign_modes(modes)
        builder.assign_snow(builder.doc["scenes"][0].get("extras", {}).get("states", []))
        builder.mark_rims()
        builder.separate_color_and_data()
        scene = builder.doc["scenes"][0].get("extras", {})
        settings = scene.get("states", [])[:MAX_STATES]
        if "names" in modes:
            settings = [copy.deepcopy(settings[0]) for _ in range(MAX_STATES)]
        post = {**DEFAULT_POST_PROCESS, **(scene.get("postProcess") or {}), "bloomThreshold": DEFAULT_POST_PROCESS["bloomThreshold"]}
        camera = camera_settings(builder, args.camera)
        dome = builder.assign_sky(settings)
        builder.bake_water(camera)
        set_count = builder.flatten_scene()
        if not args.keep_hidden:
            builder.drop_hidden(camera)
        reflections = builder.collect_reflections()
        model = builder.pack_model(SCENE_GEOMETRY_FLAGS, ["-tu", "normal,attrib"])
        thumb = builder.thumbnail(args.thumb)
        names = modes.get("names") or meta["states"] or turntable.get("names") or [meta["name"]]
        music = pack_music(args, staging)
        states = []
        for index in range(max(set_count, len(settings), 1)):
            state = {
                "id": f"state{index}",
                "name": names[index] if index < len(names) else f"State {index + 1}",
                "lightmapSet": index if index < set_count else None,
            }
            if index < len(settings):
                state["settings"] = settings[index]
                environment = settings[index].get("environment")
                if environment:
                    environment["image"] = builder.copy_image(environment["image"], environment["image"])
            states.append(state)
        switch = state_switch(args.tables, args.scene_id) if len(states) > 1 and "names" not in modes else None
        if len(states) > 1 and meta["clock"]:
            switch = clock_switch(args.tables)
        if len(states) > 1 and meta["battery"]:
            switch = {"battery": {"low": LOW_BATTERY}, **STATE_TRANSITION}
        if switch and "blendSeconds" in turntable:
            switch["blendSeconds"] = turntable["blendSeconds"]
        if post and post.get("lut"):
            post["lut"] = builder.copy_image(post["lut"], "lut.png")
        manifest = {
            "format": FORMAT_VERSION,
            "type": "scene",
            "id": str(args.scene_id),
            "name": meta["name"],
            "description": meta["description"],
            "model": model,
            "thumb": thumb,
            "camera": camera,
            "stage": json.loads(pathlib.Path(args.stage).read_text(encoding="utf-8")),
            "states": states,
            "stateSwitch": switch,
            "lightmaps": {**RGBM, "count": set_count},
            "skyFromWorld": dome,
            "postProcess": post,
            "clockHands": list(builder.clock_hands.values()),
            "reflections": reflections,
            "music": music,
        }
        builder.write_emitters(manifest)
        output = write_pack(staging, manifest, pathlib.Path(args.output) / f"scene-{args.scene_id}.grpack")
    return output, manifest


def scene_track(tables, scene_id):
    albums = tables / "share/musicplayer/musicplayeralbum.csv"
    if not albums.exists():
        return None
    unlocks = {
        row["Id"]
        for row in read_rows(tables / "share/condition/condition.csv")
        if row["Type"] == SCENE_UNLOCK_CONDITION and row["Params[0]"] == str(scene_id)
    }
    return next((row for row in read_rows(albums) if row["ConditionId"] in unlocks), None)


def pack_music(args, staging):
    tables = tables_root(args.tables)
    track = scene_track(tables, args.scene_id)
    if track is None:
        print("The tables link no music to this scene", file=sys.stderr)
        return None
    sheet, cue = cue_lookup(tables).get(track["CueId"], ("", ""))
    source = find_audio(args.audio, {"sheet": sheet, "cue": cue} if cue else None)
    if source is None:
        print(f"{track['Name']} is not packed: {cue}.wav from {sheet} was not found in --audio", file=sys.stderr)
        return None
    encode_audio(source, staging / "music.ogg", MUSIC_BITRATE)
    return {"file": "music.ogg", "name": track["Name"]}


def cue_lookup(tables):
    sheets = {}
    with open(tables / "share/audio/cuesheet.csv", encoding="utf-8", newline="") as handle:
        rows = csv.reader(handle)
        next(rows)
        for row in rows:
            if len(row) > 1:
                sheets[row[0]] = row[1]
    cues = {}
    with open(tables / "share/audio/cue.csv", encoding="utf-8", newline="") as handle:
        rows = csv.reader(handle)
        next(rows)
        for row in rows:
            if len(row) > 2:
                cues[row[0]] = (sheets.get(row[1], ""), row[2])
    return cues


def unity_euler(x, y, z):
    x, y, z = (np.radians(v) for v in (x, y, z))
    pitch = np.array([[1, 0, 0], [0, np.cos(x), -np.sin(x)], [0, np.sin(x), np.cos(x)]])
    yaw = np.array([[np.cos(y), 0, np.sin(y)], [0, 1, 0], [-np.sin(y), 0, np.cos(y)]])
    roll = np.array([[np.cos(z), -np.sin(z), 0], [np.sin(z), np.cos(z), 0], [0, 0, 1]])
    return yaw @ pitch @ roll


def row_vector(row, prefix, suffix=""):
    return [float(row.get(f"{prefix}{axis}{suffix}") or 0) for axis in "XYZ"]


def mirrored(vector):
    return [-float(vector[0]), float(vector[1]), float(vector[2])]


def camera_override(row):
    if row is None:
        return None
    slot = next((i for i in range(12) if row.get(f"CameraName[{i}]") == STAGE_CAMERA), None)
    if slot is None:
        return None
    suffix = f"[{slot}]"
    axes = unity_euler(*row_vector(row, "Rotation", suffix))
    camera = {
        "position": mirrored(row_vector(row, "Position", suffix)),
        "forward": mirrored(axes[:, 2]),
        "up": mirrored(axes[:, 1]),
    }
    fov = float(row.get(f"FieldOfView{suffix}") or 0)
    if fov > 0:
        camera["fov"] = fov
    return camera


def character_placements(tables, character_id, model):
    folder = tables_root(tables) / "client/ui"
    transforms = read_rows(folder / "uimodeltransform.csv")
    model_cameras = read_rows(folder / "uimodelcamera.csv")
    character_cameras = read_rows(folder / "uispecialmodelcamera.csv")
    placements = {}
    for orientation, screen in PLACEMENT_SCREENS.items():
        def on_screen(rows, column, value):
            return next((r for r in rows if r["UiName"] == screen and r[column].lower() == value.lower()), None)

        row = on_screen(transforms, "ModelName", model) or {}
        axes = unity_euler(*row_vector(row, "Rotation"))
        camera = camera_override(on_screen(character_cameras, "CharacterId", str(character_id)))
        placements[orientation] = {
            "position": mirrored(row_vector(row, "Position")),
            "forward": mirrored(axes[:, 2]),
            "up": mirrored(axes[:, 1]),
            "scale": float(row.get("ScaleX") or 0) or 1.0,
            "camera": camera or camera_override(on_screen(model_cameras, "ModelName", model)),
        }
    return placements


COATING_CONDITIONS = {"13119", "13120"}
TRIGGERS = {
    "1": "idle",
    "2": "affection",
    "101": "login",
    "102": "return",
    "111": "session",
    "120": "select",
    "10001": "tap",
    "10002": "shake",
}


def reaction_trigger(row):
    kind = TRIGGERS.get(row["ConditionId"])
    if kind is None:
        return None
    return {"type": kind, "value": int(row["ConditionParam"] or 0), "weight": int(row["Weight"] or 1)}


def hidden_nodes(tables, model, animations):
    table = tables_root(tables) / "client/ui/uimodelboneactive.csv"
    if not table.exists():
        return set(), {}
    hidden = {
        row["ActionId"]: {value for key, value in row.items() if key.startswith("HideNodes") and value}
        for row in read_rows(table)
        if row["ModelName"].lower() == model.lower() and row["ActionId"] in animations
    }
    always = set.intersection(*hidden.values()) if hidden else set()
    changing = set().union(*hidden.values()) - always
    shown = {name: [a for a in animations if name not in hidden.get(a, set())] for name in sorted(changing)}
    return always, shown


def unlocks(tables, condition_id, fashion_id):
    if condition_id in ("", "0"):
        return True, None
    rows = read_rows(tables / "share/condition/condition.csv")
    condition = next((r for r in rows if r["Id"] == condition_id), {})
    if condition.get("Type") not in COATING_CONDITIONS or condition.get("Params[0]") != str(fashion_id):
        return False, None
    return True, condition.get("Params[1]") or None


def character_metadata(tables, character_id, lang, fashion_id=None):
    tables = tables_root(tables)
    characters = {r["Id"]: r for r in read_rows(tables / "share/character/character.csv")}
    character = characters.get(str(character_id))
    if character is None:
        raise SystemExit(f"Character {character_id} not in character.csv")
    voices = {r["Id"]: r for r in read_rows(tables / "share/audio/cv.csv")}
    cues = cue_lookup(tables)
    column = LANGUAGE_COLUMNS[lang]
    reactions = []
    seen = {}
    for row in read_rows(tables / "client/signboard/signboardfeedback.csv"):
        if row["RoleId"] != str(character_id):
            continue
        unlocked, scene = unlocks(tables, row.get("UnlockCondition[0]") or "0", fashion_id)
        if not unlocked:
            continue
        key = (row["ActionId"], row["CvId"])
        trigger = reaction_trigger(row)
        if key in seen:
            if trigger:
                seen[key]["triggers"].append(trigger)
            continue
        voice = voices.get(row["CvId"], {})
        cue_id = voice.get(f"Cvs[{column}]") or ""
        sheet, cue_name = cues.get(cue_id, ("", ""))
        seen[key] = {
            "id": row["Id"],
            "showType": int(row["ShowType"] or 0),
            "animation": row["ActionId"] or None,
            "cue": row["CvId"] or None,
            "text": voice.get(f"CvContent[{column}]") or voice.get("CvContent[0]") or row.get("Content") or "",
            "triggers": [trigger] if trigger else [],
            "source": {"sheet": sheet, "cue": cue_name} if cue_name else None,
            **({"scene": scene} if scene else {}),
        }
        reactions.append(seen[key])
    name = character["LogName"] or character["Name"]
    fashions = {r["Id"]: r for r in read_rows(tables / "share/fashion/fashion.csv") if r["CharacterId"] == str(character_id)}
    coating = fashions.get(str(fashion_id))
    if fashion_id and coating is None:
        raise SystemExit(f"Coating {fashion_id} does not belong to character {character_id}")
    order = list(fashions).index(str(fashion_id)) if coating else 0
    return {"name": name, "coating": {"group": str(character_id), "name": coating["Name"], "order": order} if coating else None, "reactions": reactions}


def find_audio(audio_dir, source):
    if not audio_dir or not source:
        return None
    sheet = pathlib.PurePosixPath(source["sheet"].replace("\\", "/"))
    folder = pathlib.Path(audio_dir) / sheet.parent.name / sheet.stem
    candidate = folder / f"{source['cue']}.wav"
    if candidate.exists():
        return candidate
    matches = sorted(pathlib.Path(audio_dir).rglob(f"{sheet.stem}/{source['cue']}.wav"))
    return matches[0] if matches else None


def encode_audio(source, target, bitrate):
    target.parent.mkdir(parents=True, exist_ok=True)
    result = subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(source), "-c:a", "libopus", "-b:a", bitrate, str(target)],
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        raise SystemExit(f"ffmpeg failed on {source}: {result.stderr}")


def build_character(args):
    meta = character_metadata(args.tables, args.character_id, args.lang, args.fashion_id)
    pack_id = f"{args.character_id}-{args.fashion_id}" if args.fashion_id else str(args.character_id)
    with tempfile.TemporaryDirectory() as temp:
        staging = pathlib.Path(temp)
        builder = PackBuilder(args.export, staging, gltfpack_command(args.gltfpack), args.compress_textures, args.texture_size)
        exported = builder.doc["scenes"][0].get("extras", {})
        prefab = exported.get("source", "")
        placements = character_placements(args.tables, args.character_id, pathlib.PurePosixPath(prefab).stem)
        for node in builder.doc["nodes"]:
            if "emitter" in node.get("extras", {}):
                builder.light_as_effect(builder.doc["materials"][node["extras"]["emitter"]["material"]])
        builder.assign_material_textures()
        builder.mark_rims()
        builder.separate_color_and_data()
        animations = [a["name"] for a in builder.doc.get("animations", []) if a["name"] != BRACELET]
        always, shown = hidden_nodes(args.tables, pathlib.PurePosixPath(prefab).stem, animations)
        builder.hide_nodes(always | builder.silhouettes())
        parts = builder.separate_parts(shown)
        builder.assign_channels()
        layers = builder.add_layers()
        builder.anchor_emitters()
        builder.drop_unused()
        model = builder.pack_model(CHARACTER_GEOMETRY_FLAGS, ["-tu", *CHARACTER_TEXTURE_LIMITS])
        thumb = builder.thumbnail(args.thumb)

        reactions = []
        missing_voices = 0
        for reaction in meta["reactions"]:
            if reaction["animation"] and reaction["animation"] not in animations:
                reaction["animation"] = None
            source = find_audio(args.voices, reaction.pop("source"))
            if source is not None:
                target = f"voice/{args.lang}/{reaction['cue']}.ogg"
                if not (staging / target).exists():
                    encode_audio(source, staging / target, VOICE_BITRATE)
                reaction["voice"] = target
            else:
                reaction["voice"] = None
                missing_voices += 1 if reaction["cue"] else 0
            reactions.append(reaction)

        manifest = {
            "format": FORMAT_VERSION,
            "type": "character",
            "id": pack_id,
            "name": meta["name"],
            "coating": meta["coating"],
            "model": model,
            "thumb": thumb,
            "voiceLanguage": args.lang,
            "animations": {"idle": args.idle if args.idle in animations else (animations[0] if animations else None), "all": animations},
            "placements": placements,
            "reactions": reactions,
            "springs": exported.get("springs"),
            "props": [*(exported.get("props") or []), *parts],
        }
        builder.write_emitters(manifest)
        output = write_pack(staging, manifest, pathlib.Path(args.output) / f"character-{pack_id}.grpack")
    print(f"{layers} outline and sparkle primitive(s) added", file=sys.stderr)
    if missing_voices:
        print(f"{missing_voices} reaction(s) have no voice file", file=sys.stderr)
    return output, manifest


def main():
    parser = argparse.ArgumentParser(description="Build a .grpack asset pack from an exported glTF")
    sub = parser.add_subparsers(dest="kind", required=True)
    for kind in ("scene", "character"):
        command = sub.add_parser(kind)
        command.add_argument("--export", required=True, help="Directory written by export_scene.py or export_character.py")
        command.add_argument("--tables", required=True, help="Extracted game tables")
        command.add_argument("--output", required=True)
        command.add_argument("--thumb", help="Image to use as the pack thumbnail")
        command.add_argument("--gltfpack", help="Path to a gltfpack executable")
        command.add_argument("--texture-size", type=int, help="Largest texture edge in pixels, for devices short on memory")
        command.add_argument("--compress-textures", action="store_true", help="Encode textures as KTX2 (needs a native gltfpack)")
        if kind == "scene":
            command.add_argument("--scene-id", required=True)
            command.add_argument("--camera", default="CamFarMain")
            command.add_argument("--audio", help="Folder of extracted audio (holds <sheet>/<cue>.wav), for the scene's music")
            command.add_argument("--keep-hidden", action="store_true", help="Keep scenery that the camera can never see")
            command.add_argument("--stage", required=True, help="Stage file written by export_stage.py")
        else:
            command.add_argument("--character-id", required=True)
            command.add_argument("--fashion-id", help="Coating id from fashion.csv")
            command.add_argument("--voices", help="Folder of extracted voice lines (holds <lang>/<sheet>/<cue>.wav)")
            command.add_argument("--lang", default="ja", choices=sorted(LANGUAGE_COLUMNS))
            command.add_argument("--idle", default="StandAct0101")
    args = parser.parse_args()
    output, manifest = (build_scene if args.kind == "scene" else build_character)(args)
    summary = {k: v for k, v in manifest.items() if k in ("type", "id", "name", "model", "states", "animations")}
    summary["reactions"] = len(manifest.get("reactions", []))
    summary["pack"] = str(output)
    summary["bytes"] = output.stat().st_size
    print(json.dumps(summary, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
