import math
import sys

from effects import evaluate_curve

COLLIDER_SCRIPT = "XDynamicBoneCollider"
CHAIN_SCRIPT = "XDynamicBone"


def distributed(value, curve, position):
    scale = evaluate_curve(curve, position) if curve.get("m_Curve") else 1.0
    return min(max(value * scale, 0.0), 1.0)


def describe_collider(name, data):
    center = data["Center"]
    return {
        "node": name,
        "center": [-center["x"], center["y"], center["z"]],
        "axis": data["XDirection"],
        "radius": data["Radius"],
        "height": data["Height"],
        "inside": data["XBound"] == 1,
    }


def chain_bones(nodes, root, excluded):
    bones = []

    def walk(index, parent, distance):
        bones.append((index, parent, distance))
        position = len(bones) - 1
        for child in nodes[index].get("children", []):
            if child not in excluded:
                walk(child, position, distance + math.hypot(*nodes[child].get("translation", [0, 0, 0])))

    walk(root, -1, 0.0)
    return bones


def describe_chain(nodes, root, excluded, data, settings, colliders):
    if data["EndLength"] or any(data["EndOffset"].values()):
        print(f"spring chain {nodes[root]['name']}: end offset is not supported", file=sys.stderr)
    if any(settings["Gravity"].values()) or any(settings["Force"].values()):
        print(f"spring chain {nodes[root]['name']}: gravity and force are not supported", file=sys.stderr)
    bones = chain_bones(nodes, root, excluded)
    total = max(distance for _, _, distance in bones) or 1.0
    result = []
    for index, parent, distance in bones:
        position = distance / total
        stiffness = distributed(settings["Stiffness"], settings["StiffnessDistribute"], position)
        result.append(
            {
                "node": nodes[index]["name"],
                "parent": parent,
                "damping": round(distributed(settings["Damping"], settings["DampingDistribute"], position), 5),
                "elasticity": round(distributed(settings["Elasticty"], settings["ElasticityDistribute"], position), 5),
                "stiffness": round(1.0 + (stiffness - 1.0) * settings["ConfigWeight"], 5),
                "radius": round(distributed(data["Radius"], data["RadiusDistribute"], position), 5),
            }
        )
    return {"bones": result, "colliders": colliders}
