import math

import numpy as np
import texture2ddecoder
from PIL import Image
from UnityPy.enums import TextureFormat
from UnityPy.helpers.ResourceReader import get_resource_data

SKY_WIDTH = 4096
SKY_LOWEST_PITCH = -20.0
ENVIRONMENT_FACE = 128
REFLECTION_LEVELS = 7
REFLECTION_WIDTH = 256
HDR_REFLECTION_STRENGTH = 0.75
SRGB_COLOR_SPACE = 1
ENVIRONMENT_LEVELS = 6
FACE_AXES = (
    ((1, 0, 0), (0, 0, -1), (0, -1, 0)),
    ((-1, 0, 0), (0, 0, 1), (0, -1, 0)),
    ((0, 1, 0), (1, 0, 0), (0, 0, 1)),
    ((0, -1, 0), (1, 0, 0), (0, 0, -1)),
    ((0, 0, 1), (1, 0, 0), (0, -1, 0)),
    ((0, 0, -1), (-1, 0, 0), (0, -1, 0)),
)


def rgba(color):
    return [round(color[k], 6) for k in "rgba"]


def light_direction(info, reference):
    zenith = math.radians(90.0 * info["XGlobalLightDirVertical"])
    azimuth = math.radians(360.0 * info["XGlobalLightDirHorizontal"]) + reference
    return [
        -math.sin(zenith) * math.cos(azimuth),
        math.cos(zenith),
        math.sin(zenith) * math.sin(azimuth),
    ]


def fog(info):
    distance = info["FogLinear"]
    height = info["FogLinearHeight"]
    return {
        "distance": {
            "color": rgba(distance["LinearFogColor"]),
            "start": distance["LinearFogStart"],
            "end": distance["LinearFogEnd"],
            "intensity": info["DistanceFogIntensity"] if info["Fog"] and info["DistanceFog"] else 0.0,
        },
        "height": {
            "color": rgba(height["LinearFogColor"]),
            "start": height["LinearFogStart"],
            "end": height["LinearFogEnd"],
            "intensity": info["HeightFogIntensity"] if info["Fog"] and info["HeightFog"] else 0.0,
            "distanceImpact": info["HeightFogDistanceImpact"],
        },
    }


def snow(info):
    settings = info.get("Snow", {})
    return {
        "intensity": settings.get("Intensity", 0.0) if settings.get("Enabled") else 0.0,
        "color": rgba(settings.get("Color", dict.fromkeys("rgba", 1.0))),
        "maskIntensity": settings.get("MaskIntensity", 0.0),
        "specularIntensity": settings.get("SpecularIntensity", 0.0),
    }


def lighting(info, azimuth_reference):
    pitch = math.radians(info["XGlobalXCharacterLightDir"])
    yaw = math.radians(info["XGlobalCharacterLightDir"])
    return {
        "direction": light_direction(info, azimuth_reference),
        "color": rgba(info["XGlobalLightColor"]),
        "intensity": info["XGlobalLightIntensity"],
        "ambientColor": rgba(info["XGlobalAmbientColor"]),
        "ambientIntensity": info["XGlobalAmbientIntensity"],
        "ambientBlend": info["XGlobalAmbientBlend"],
        "dynamicAmbientColor": rgba(info["XGlobalDynamicAmbientColor"]),
        "dynamicAmbientIntensity": info["XGlobalDynamicAmbientIntensity"],
        "specularColor": rgba(info["XGlobalSpecularColor"]),
        "specularIntensity": info["XGlobalSpecularIntensity"],
        "shadowColor": rgba(info["XShadowColor"]),
        "shadowStrength": info["XGlobalShadowAttenuation"],
        "lutRate": info["OverrideLutRate"],
        "character": {
            "direction": [
                math.sin(yaw) * math.cos(pitch),
                math.sin(pitch),
                -math.cos(yaw) * math.cos(pitch),
            ],
            "color": rgba(info["XGlobalCharacterLightColor"]),
            "intensity": info["XGlobalCharacterLightIntensity"],
            "ambientColor": rgba(info["XGlobalCharacterAmbientColor"]),
            "noShadowColor": rgba(info["XGlobalCharacterNoShadowColor"]),
            "firstShadowColor": rgba(info["XGlobalCharacterOneShadowColor"]),
            "secondShadowColor": rgba(info["XGlobalCharacterTwoShadowColor"]),
            "skinNoShadowColor": rgba(info["XGlobalCharacterSkinNoShadowColor"]),
            "skinFirstShadowColor": rgba(info["XGlobalCharacterSkinOneShadowColor"]),
            "skinSecondShadowColor": rgba(info["XGlobalCharacterSkinTwoShadowColor"]),
        },
    }


def night_sky(params):
    color = rgba(params["NightSkyColor"])
    linear = [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in color[:3]]
    return {"color": [*linear, color[3]], "fogIntensity": 0.0, "gradientBlend": 0.0}


def sky(params):
    return {
        "color": rgba(params["CubemapColor"]),
        "fogColor": rgba(params["CubemapFogColor"]),
        "fogIntensity": params["CubemapFogIntensity"],
        "gradientBlend": params["CubemapBlendFactor"],
        "gradientColor": rgba(params["FogColor"]),
        "topColor": rgba(params["TopAmbientColor"]),
        "topBlend": params["TopAmbientColorBlend"],
        "fogginess": params["Fogginess"],
        "brightness": params["Brightness"],
        "contrast": params["Contrast"],
        "bloom": params["SkyboxBloom"],
    }


def azimuth_reference(info, light_forward):
    if light_forward is None:
        return 0.0
    toward_x, toward_z = -light_forward[0], -light_forward[2]
    actual = math.atan2(toward_z, -toward_x)
    return actual - math.radians(360.0 * info["XGlobalLightDirHorizontal"])


def image_data(texture):
    data = bytes(texture.image_data)
    if data:
        return data
    stream = texture.m_StreamData
    return bytes(get_resource_data(stream.path, texture.object_reader.assets_file, stream.offset, stream.size))


def encode_hdr_reflection(pixels):
    color = (pixels[:, :, :3] / 255.0) ** (1 / 2.2)
    strength = np.full(pixels.shape[:2] + (1,), HDR_REFLECTION_STRENGTH)
    return np.round(np.concatenate([color, strength], axis=2) * 255).astype(np.uint8)


def decode_cubemap(texture, level):
    size = max(texture.m_Width >> level, 1)
    data = image_data(texture)
    face_bytes = len(data) // 6
    texture_format = TextureFormat(texture.m_TextureFormat)
    block = {TextureFormat.DXT1: 8, TextureFormat.DXT5: 16, TextureFormat.BC7: 16, TextureFormat.BC6H: 16}.get(texture_format)
    offset = 0
    for previous in range(level):
        edge = max(texture.m_Width >> previous, 1)
        offset += block * max((edge + 3) // 4, 1) ** 2 if block else edge * edge * 4
    faces = []
    for face in range(6):
        start = face * face_bytes + offset
        if texture_format == TextureFormat.DXT1:
            pixels = texture2ddecoder.decode_bc1(data[start:], size, size)
        elif texture_format == TextureFormat.DXT5:
            pixels = texture2ddecoder.decode_bc3(data[start:], size, size)
        elif texture_format == TextureFormat.BC7:
            pixels = texture2ddecoder.decode_bc7(data[start:], size, size)
        elif texture_format == TextureFormat.BC6H:
            pixels = texture2ddecoder.decode_bc6(data[start:], size, size)
        elif texture_format in (TextureFormat.ARGB32, TextureFormat.RGBA32):
            pixels = data[start:start + size * size * 4]
        else:
            raise ValueError(f"Unsupported cubemap format {texture_format}")
        array = np.frombuffer(pixels, dtype=np.uint8, count=size * size * 4).reshape(size, size, 4)
        if texture_format == TextureFormat.ARGB32:
            array = array[:, :, [1, 2, 3, 0]]
        elif block:
            array = array[:, :, [2, 1, 0, 3]]
        if texture_format == TextureFormat.BC6H:
            array = encode_hdr_reflection(array)
        faces.append(array)
    return np.stack(faces)


def sample_faces(faces, x, y, z):
    size = faces.shape[1]
    ax, ay, az = np.abs(x), np.abs(y), np.abs(z)
    major_x = (ax >= ay) & (ax >= az)
    major_y = ~major_x & (ay >= az)
    face = np.where(major_x, np.where(x > 0, 0, 1), np.where(major_y, np.where(y > 0, 2, 3), np.where(z > 0, 4, 5)))
    major = np.where(major_x, ax, np.where(major_y, ay, az))
    axes = np.array(FACE_AXES, dtype=np.float64)
    direction = np.stack([x, y, z], axis=-1)
    u = (np.sum(direction * axes[face, 1], axis=-1) / major + 1) * 0.5 * size - 0.5
    v = (np.sum(direction * axes[face, 2], axis=-1) / major + 1) * 0.5 * size - 0.5
    u0, v0 = np.floor(u).astype(int), np.floor(v).astype(int)
    fu, fv = (u - u0)[..., None], (v - v0)[..., None]
    result = np.zeros(x.shape + (4,))
    for du, dv, weight in ((0, 0, (1 - fu) * (1 - fv)), (1, 0, fu * (1 - fv)), (0, 1, (1 - fu) * fv), (1, 1, fu * fv)):
        result += weight * faces[face, np.clip(v0 + dv, 0, size - 1), np.clip(u0 + du, 0, size - 1)]
    return result


def sky_panorama(texture):
    faces = decode_cubemap(texture, 0)
    span = 90.0 - SKY_LOWEST_PITCH
    height = int(round(SKY_WIDTH * span / 360.0 / 4.0)) * 4
    azimuth = (np.arange(SKY_WIDTH) + 0.5) / SKY_WIDTH * 2 * np.pi - np.pi
    pitch = np.radians(90.0 - (np.arange(height) + 0.5) / height * span)
    image = np.zeros((height, SKY_WIDTH, 3), dtype=np.uint8)
    for row, angle in enumerate(pitch):
        gltf_x = np.sin(azimuth) * np.cos(angle)
        gltf_z = -np.cos(azimuth) * np.cos(angle)
        colors = sample_faces(faces, -gltf_x, np.full(SKY_WIDTH, np.sin(angle)), gltf_z)
        image[row] = np.clip(np.round(colors[:, :3]), 0, 255)
    return Image.fromarray(image, "RGB")


def reflection_atlas(texture):
    levels = min(texture.m_MipCount, REFLECTION_LEVELS)
    azimuth = (np.arange(REFLECTION_WIDTH) + 0.5) / REFLECTION_WIDTH * 2 * np.pi - np.pi
    pitch = np.pi / 2 - (np.arange(REFLECTION_WIDTH // 2) + 0.5) / REFLECTION_WIDTH * 2 * np.pi
    azimuth, pitch = np.meshgrid(azimuth, pitch)
    x, y, z = np.sin(azimuth) * np.cos(pitch), np.sin(pitch), -np.cos(azimuth) * np.cos(pitch)
    rows = []
    for level in range(REFLECTION_LEVELS):
        faces = decode_cubemap(texture, min(level, levels - 1)).astype(np.float64) / 255.0
        if texture.m_ColorSpace == SRGB_COLOR_SPACE:
            faces[..., :3] = np.where(faces[..., :3] <= 0.04045, faces[..., :3] / 12.92, ((faces[..., :3] + 0.055) / 1.055) ** 2.4)
        faces[..., :3] *= faces[..., 3:]
        light = np.clip(sample_faces(faces, -x, y, z)[..., :3], 0.0, 1.0)
        peak = np.maximum(light.max(axis=-1, keepdims=True), 1e-4)
        rows.append(np.sqrt(np.concatenate([light / peak, peak], axis=-1)))
    return Image.fromarray(np.round(np.concatenate(rows) * 255).astype(np.uint8), "RGBA")


def environment_atlas(texture):
    first = max(int(math.log2(texture.m_Width / ENVIRONMENT_FACE)), 0)
    size = texture.m_Width >> first
    rows = []
    for index in range(ENVIRONMENT_LEVELS):
        faces = decode_cubemap(texture, first + index)
        row = np.zeros((size >> index, size * 6, 4), dtype=np.uint8)
        for face in range(6):
            edge = size >> index
            row[:, face * edge:(face + 1) * edge] = faces[face]
        rows.append(row)
    levels = int(math.log2(texture.m_Width)) + 1
    return Image.fromarray(np.concatenate(rows), "RGBA"), {"size": size, "levels": ENVIRONMENT_LEVELS, "skipped": first, "sourceLevels": levels}


def post_process(profile):
    lut = profile["lutModel"]
    bloom = profile["bloomModel"]["m_Settings"]["bloom"]
    coefficients = bloom["BloomCombineCoeff"]
    return {
        "lutContribution": lut["m_Settings"]["lut"]["LutContribute"] if lut["m_Enabled"] else 0.0,
        "exposure": bloom["Exposure"],
        "contrast": bloom["Contrast"],
        "sceneFactor": bloom["BloomBlendFactor"]["x"],
        "bloomFactor": bloom["BloomBlendFactor"]["y"] if profile["bloomModel"]["m_Enabled"] else 0.0,
        "bloomThreshold": bloom["FilterThreshold"],
        "bloomScale": bloom["FilterScaler"],
        "bloomWeights": [coefficients[k] for k in "xyzw"],
    }


def state_groups(controller):
    references = {r["rid"]: r["data"] for r in controller.get("references", {}).get("RefIds", [])}
    groups = []
    for collection in controller["shaderCollections"]:
        for entry in collection["renderPropertys"]:
            values = {}
            for base in entry["displayPropertyBases"]:
                data = references.get(base["rid"])
                if not data:
                    continue
                if "startColor" in data:
                    values[data["PropertyName"]] = [rgba(data["startColor"]), rgba(data["endColor"])]
                elif "startVector" in data:
                    values[data["PropertyName"]] = [list(data["startVector"].values()), list(data["endVector"].values())]
                elif "startFloat" in data:
                    values[data["PropertyName"]] = [data["startFloat"], data["endFloat"]]
            groups.append((entry["Renderers"], values))
    return groups
