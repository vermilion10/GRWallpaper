import argparse
import ast
import math
import os
import sys

import bpy
from mathutils import Matrix, Vector

RGBM_SCALE = 34.493242
RGBM_EXPONENT = 2.2


def parse_args():
    argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    parser = argparse.ArgumentParser()
    parser.add_argument("gltf", type=os.path.abspath)
    parser.add_argument("output", type=os.path.abspath)
    parser.add_argument("--camera", default="CamFarMain")
    parser.add_argument("--set", type=int, default=0)
    parser.add_argument("--width", type=int, default=1600)
    parser.add_argument("--height", type=int, default=1000)
    parser.add_argument("--blend")
    return parser.parse_args(argv)


def reset_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def set_engine(scene):
    for engine in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE"):
        try:
            scene.render.engine = engine
            return
        except TypeError:
            continue


def plain_value(value):
    if hasattr(value, "to_dict"):
        return value.to_dict()
    if hasattr(value, "to_list"):
        return value.to_list()
    if isinstance(value, list):
        return [plain_value(v) for v in value]
    if isinstance(value, str):
        try:
            return ast.literal_eval(value)
        except (ValueError, SyntaxError):
            return value
    return value


def prop(obj, name):
    return plain_value(obj.get(name))


def node_of_type(nodes, kind):
    return next((n for n in nodes if n.type == kind), None)


def lightmap_entry(obj, set_index):
    entries = prop(obj, "lightmaps")
    if not entries:
        return None
    for entry in entries:
        if int(entry["set"]) == set_index:
            return entry
    return None


def build_lightmapped_material(source, lightmap_image, uv_name, variant):
    material = source.copy()
    material.name = f"{source.name}__lm{variant}"
    tree = material.node_tree
    nodes = tree.nodes
    links = tree.links
    bsdf = node_of_type(nodes, "BSDF_PRINCIPLED")
    output = node_of_type(nodes, "OUTPUT_MATERIAL")
    if bsdf is None or output is None:
        return material

    base_socket = bsdf.inputs["Base Color"]
    alpha_socket = bsdf.inputs["Alpha"]
    base_link = base_socket.links[0].from_socket if base_socket.links else None
    alpha_link = alpha_socket.links[0].from_socket if alpha_socket.links else None
    base_value = tuple(base_socket.default_value)

    uv = nodes.new("ShaderNodeUVMap")
    uv.uv_map = uv_name
    scale = nodes.new("ShaderNodeAttribute")
    scale.attribute_type = "OBJECT"
    scale.attribute_name = "lm_scale"
    offset = nodes.new("ShaderNodeAttribute")
    offset.attribute_type = "OBJECT"
    offset.attribute_name = "lm_offset"
    multiply = nodes.new("ShaderNodeVectorMath")
    multiply.operation = "MULTIPLY_ADD"
    links.new(uv.outputs["UV"], multiply.inputs[0])
    links.new(scale.outputs["Vector"], multiply.inputs[1])
    links.new(offset.outputs["Vector"], multiply.inputs[2])

    lightmap = nodes.new("ShaderNodeTexImage")
    lightmap.image = lightmap_image
    lightmap.interpolation = "Linear"
    links.new(multiply.outputs["Vector"], lightmap.inputs["Vector"])

    alpha_power = nodes.new("ShaderNodeMath")
    alpha_power.operation = "POWER"
    alpha_power.inputs[1].default_value = RGBM_EXPONENT
    links.new(lightmap.outputs["Alpha"], alpha_power.inputs[0])
    alpha_scale = nodes.new("ShaderNodeMath")
    alpha_scale.operation = "MULTIPLY"
    alpha_scale.inputs[1].default_value = RGBM_SCALE
    links.new(alpha_power.outputs[0], alpha_scale.inputs[0])

    decode = nodes.new("ShaderNodeMix")
    decode.data_type = "RGBA"
    decode.blend_type = "MULTIPLY"
    decode.inputs["Factor"].default_value = 1.0
    links.new(lightmap.outputs["Color"], decode.inputs["A"])
    links.new(alpha_scale.outputs[0], decode.inputs["B"])

    lit = nodes.new("ShaderNodeMix")
    lit.data_type = "RGBA"
    lit.blend_type = "MULTIPLY"
    lit.inputs["Factor"].default_value = 1.0
    if base_link is not None:
        links.new(base_link, lit.inputs["A"])
    else:
        lit.inputs["A"].default_value = base_value
    links.new(decode.outputs["Result"], lit.inputs["B"])

    emission = nodes.new("ShaderNodeEmission")
    links.new(lit.outputs["Result"], emission.inputs["Color"])
    shader = emission.outputs["Emission"]
    if alpha_link is not None:
        transparent = nodes.new("ShaderNodeBsdfTransparent")
        mix = nodes.new("ShaderNodeMixShader")
        links.new(alpha_link, mix.inputs["Fac"])
        links.new(transparent.outputs["BSDF"], mix.inputs[1])
        links.new(shader, mix.inputs[2])
        shader = mix.outputs["Shader"]
    links.new(shader, output.inputs["Surface"])
    return material


def apply_lightmaps(scene, set_index):
    sets = scene.get("lightmapSets")
    if not sets:
        print("No lightmapSets on the scene")
        return 0
    lightmap_texture = sets[set_index]["lightmaps"]
    cache = {}
    applied = 0
    for obj in scene.objects:
        if obj.type != "MESH" or len(obj.data.uv_layers) < 2:
            continue
        entry = lightmap_entry(obj, set_index)
        if entry is None:
            continue
        image = bpy.data.images.get(f"lightmap_{set_index}_{int(entry['index'])}")
        if image is None:
            print("Lightmap image missing; was it loaded?")
            continue
        so = [float(v) for v in entry["scaleOffset"]]
        obj["lm_scale"] = (so[0], so[1], 0.0)
        obj["lm_offset"] = (so[2], so[3], 0.0)
        uv_name = obj.data.uv_layers[1].name
        for slot in obj.material_slots:
            if slot.material is None:
                continue
            key = (slot.material.name, image.name, uv_name)
            if key not in cache:
                cache[key] = build_lightmapped_material(slot.material, image, uv_name, len(cache))
            slot.link = "OBJECT"
            slot.material = cache[key]
        applied += 1
    return applied


def load_lightmap_images(scene, gltf_path, set_index):
    import json
    import pathlib

    doc = json.loads(pathlib.Path(gltf_path).read_text(encoding="utf-8"))
    base = pathlib.Path(gltf_path).parent
    sets = doc["scenes"][0]["extras"]["lightmapSets"]
    scene["lightmapSets"] = sets
    for index, texture in enumerate(sets[set_index]["lightmaps"]):
        uri = doc["images"][doc["textures"][texture]["source"]]["uri"]
        image = bpy.data.images.load(str(base / uri))
        image.name = f"lightmap_{set_index}_{index}"
        image.colorspace_settings.name = "Non-Color"
        image.alpha_mode = "CHANNEL_PACKED"


def hide_inactive(scene):
    hidden = 0
    for obj in scene.objects:
        if prop(obj, "active") is False or prop(obj, "rendererEnabled") is False or prop(obj, "particles"):
            for target in [obj, *obj.children_recursive]:
                target.hide_render = True
                target.hide_viewport = True
            hidden += 1
    return hidden


def place_camera(scene, name, width, height):
    anchor = bpy.data.objects.get(name)
    if anchor is None:
        candidates = [o for o in scene.objects if "CinemachineVirtualCamera" in (prop(o, "scripts") or {})]
        if not candidates:
            raise SystemExit("No camera anchor found")
        anchor = candidates[0]
    world = anchor.matrix_world
    forward = (world.to_3x3() @ Vector((0.0, -1.0, 0.0))).normalized()
    up = (world.to_3x3() @ Vector((0.0, 0.0, 1.0))).normalized()
    right = forward.cross(up).normalized()
    up = right.cross(forward).normalized()
    rotation = Matrix((right, up, -forward)).transposed()
    camera_data = bpy.data.cameras.new("PreviewCamera")
    lens = (prop(anchor, "scripts") or {}).get("CinemachineVirtualCamera", {}).get("m_Lens", {})
    camera_data.sensor_fit = "VERTICAL"
    camera_data.angle_y = math.radians(float(lens.get("FieldOfView", 52.0)))
    camera_data.clip_start = max(float(lens.get("NearClipPlane", 0.1)), 0.01)
    camera_data.clip_end = float(lens.get("FarClipPlane", 5000.0))
    camera = bpy.data.objects.new("PreviewCamera", camera_data)
    scene.collection.objects.link(camera)
    camera.matrix_world = Matrix.Translation(world.to_translation()) @ rotation.to_4x4()
    scene.camera = camera
    scene.render.resolution_x = width
    scene.render.resolution_y = height
    return anchor.name


def main():
    args = parse_args()
    reset_scene()
    bpy.ops.import_scene.gltf(filepath=args.gltf)
    scene = bpy.context.scene
    set_engine(scene)
    scene.view_settings.view_transform = "Standard"
    world = bpy.data.worlds.new("Black")
    world.color = (0.0, 0.0, 0.0)
    scene.world = world
    load_lightmap_images(scene, args.gltf, args.set)
    hidden = hide_inactive(scene)
    applied = apply_lightmaps(scene, args.set)
    anchor = place_camera(scene, args.camera, args.width, args.height)
    print(f"camera={anchor} lightmapped={applied} hidden={hidden}")
    if args.blend:
        bpy.ops.wm.save_as_mainfile(filepath=args.blend)
    scene.render.filepath = args.output
    bpy.ops.render.render(write_still=True)


main()
