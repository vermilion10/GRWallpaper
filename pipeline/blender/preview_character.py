import argparse
import math
import os
import sys

import bpy
from mathutils import Vector


def parse_args():
    argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    parser = argparse.ArgumentParser()
    parser.add_argument("gltf", type=os.path.abspath)
    parser.add_argument("output", type=os.path.abspath)
    parser.add_argument("--clip", default="UiStand1")
    parser.add_argument("--frame", type=int, default=1)
    parser.add_argument("--yaw", type=float, default=0.0)
    parser.add_argument("--width", type=int, default=900)
    parser.add_argument("--height", type=int, default=1600)
    return parser.parse_args(argv)


def set_engine(scene):
    for engine in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE"):
        try:
            scene.render.engine = engine
            return
        except TypeError:
            continue


def assign_clip(clip):
    assigned = 0
    for obj in bpy.data.objects:
        candidates = [obj]
        if obj.type == "MESH" and obj.data.shape_keys:
            candidates.append(obj.data.shape_keys)
        for owner in candidates:
            data = owner.animation_data
            if data is None:
                continue
            for track in list(data.nla_tracks):
                data.nla_tracks.remove(track)
            action = next((a for a in bpy.data.actions if a.name.startswith(clip) and owner_matches(a, owner)), None)
            if action is None:
                data.action = None
                continue
            data.action = action
            if hasattr(data, "action_slot") and getattr(action, "slots", None):
                slot = next((s for s in action.slots if s.target_id_type == owner.id_type), action.slots[0])
                data.action_slot = slot
            assigned += 1
    return assigned


def owner_matches(action, owner):
    slots = getattr(action, "slots", None)
    if slots:
        return any(s.target_id_type == owner.id_type for s in slots)
    return True


def flat_shading():
    for material in bpy.data.materials:
        if not material.use_nodes:
            continue
        nodes = material.node_tree.nodes
        links = material.node_tree.links
        bsdf = next((n for n in nodes if n.type == "BSDF_PRINCIPLED"), None)
        output = next((n for n in nodes if n.type == "OUTPUT_MATERIAL"), None)
        if bsdf is None or output is None:
            continue
        base = bsdf.inputs["Base Color"]
        emission = nodes.new("ShaderNodeEmission")
        if base.links:
            links.new(base.links[0].from_socket, emission.inputs["Color"])
        else:
            emission.inputs["Color"].default_value = base.default_value
        shader = emission.outputs["Emission"]
        alpha = bsdf.inputs["Alpha"]
        if alpha.links:
            mix = nodes.new("ShaderNodeMixShader")
            transparent = nodes.new("ShaderNodeBsdfTransparent")
            links.new(alpha.links[0].from_socket, mix.inputs["Fac"])
            links.new(transparent.outputs["BSDF"], mix.inputs[1])
            links.new(shader, mix.inputs[2])
            shader = mix.outputs["Shader"]
        links.new(shader, output.inputs["Surface"])


def frame_camera(scene, yaw, width, height):
    depsgraph = bpy.context.evaluated_depsgraph_get()
    points = []
    for obj in scene.objects:
        if obj.type != "MESH" or obj.hide_render:
            continue
        evaluated = obj.evaluated_get(depsgraph)
        mesh = evaluated.to_mesh()
        points.extend(evaluated.matrix_world @ v.co for v in mesh.vertices)
        evaluated.to_mesh_clear()
    low = Vector((min(p.x for p in points), min(p.y for p in points), min(p.z for p in points)))
    high = Vector((max(p.x for p in points), max(p.y for p in points), max(p.z for p in points)))
    center = (low + high) / 2
    size = high.z - low.z
    camera_data = bpy.data.cameras.new("PreviewCamera")
    camera_data.sensor_fit = "VERTICAL"
    camera_data.angle_y = math.radians(30)
    distance = size * 0.6 / math.tan(camera_data.angle_y / 2)
    angle = math.radians(yaw)
    offset = Vector((math.sin(angle) * distance, -math.cos(angle) * distance, 0))
    camera = bpy.data.objects.new("PreviewCamera", camera_data)
    scene.collection.objects.link(camera)
    camera.location = center + offset
    camera.rotation_euler = (-offset).to_track_quat("-Z", "Y").to_euler()
    scene.camera = camera
    scene.render.resolution_x = width
    scene.render.resolution_y = height
    return size


def main():
    args = parse_args()
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=args.gltf)
    scene = bpy.context.scene
    set_engine(scene)
    scene.view_settings.view_transform = "Standard"
    world = bpy.data.worlds.new("Backdrop")
    world.color = (0.18, 0.2, 0.24)
    scene.world = world
    assigned = assign_clip(args.clip)
    scene.frame_set(args.frame)
    flat_shading()
    size = frame_camera(scene, args.yaw, args.width, args.height)
    print(f"clip={args.clip} assigned={assigned} height={size:.3f}")
    scene.render.film_transparent = False
    scene.render.filepath = args.output
    bpy.ops.render.render(write_still=True)


main()
