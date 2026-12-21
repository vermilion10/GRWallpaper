# /// script
# requires-python = ">=3.11"
# dependencies = ["UnityPy>=1.25", "numpy", "Pillow"]
# ///
import argparse
import json
import pathlib

import numpy as np

from export_scene import SceneExporter, load_environment, unity_to_gltf_position, unity_to_gltf_rotation


def rotation_matrix(rotation):
    x, y, z, w = rotation
    return np.array(
        [
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)],
        ]
    )


def find_node(exporter, reader, name):
    game_object = reader.read()
    transform = None
    for component in exporter.components(game_object):
        if component.type.name in ("Transform", "RectTransform"):
            transform = component.read()
    if game_object.m_Name == name:
        return game_object, transform
    for child in transform.m_Children:
        found = find_node(exporter, child.deref_parse_as_object().m_GameObject.deref(), name)
        if found:
            return found
    return None


def require_node(exporter, prefab, name):
    found = find_node(exporter, prefab, name)
    if found is None:
        raise SystemExit(f"Node {name} not found in the prefab")
    return found


def export_camera(exporter, prefab, name):
    game_object, transform = require_node(exporter, prefab, name)
    axes = rotation_matrix(unity_to_gltf_rotation(transform.m_LocalRotation))
    camera = {
        "position": unity_to_gltf_position(transform.m_LocalPosition),
        "forward": axes[:, 2].tolist(),
        "up": axes[:, 1].tolist(),
    }
    for component in exporter.components(game_object):
        if component.type.name != "MonoBehaviour":
            continue
        script, data = exporter.script_name(component)
        if script == "CinemachineVirtualCamera":
            camera["fov"] = data.m_Lens.FieldOfView
            camera["near"] = data.m_Lens.NearClipPlane
            camera["far"] = data.m_Lens.FarClipPlane
        elif script == "XCameraGyroController":
            camera["gyroVertical"] = data.VRotateRateScale
            camera["gyroHorizontal"] = data.HRotateRateScale
    return camera


def main():
    parser = argparse.ArgumentParser(description="Export the character camera and stand point of a UI model prefab")
    parser.add_argument("bundles", help="Folder of decrypted bundles")
    parser.add_argument("prefab", help="Part of the prefab path, e.g. uimodelphotograph.prefab")
    parser.add_argument("--output", required=True)
    parser.add_argument("--camera", default="CamNearMain")
    parser.add_argument("--model", default="UiModelParent")
    args = parser.parse_args()

    exporter = SceneExporter(load_environment(args.bundles), None)
    _, prefab = exporter.find_prefab(args.prefab.lower())
    _, stand = require_node(exporter, prefab, args.model)
    stage = {
        "camera": export_camera(exporter, prefab, args.camera),
        "position": unity_to_gltf_position(stand.m_LocalPosition),
        "rotation": unity_to_gltf_rotation(stand.m_LocalRotation),
    }
    output = pathlib.Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(stage, indent=2), encoding="utf-8")
    print(json.dumps(stage, indent=2))


if __name__ == "__main__":
    main()
