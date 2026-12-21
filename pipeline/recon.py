import argparse
import csv
import json
import pathlib


def read_rows(path):
    with open(path, encoding="utf-8", newline="") as handle:
        return list(csv.DictReader(handle))


def read_scene_models(path):
    with open(path, encoding="utf-8", newline="") as handle:
        rows = csv.reader(handle)
        next(rows)
        return {row[0]: row[1] for row in rows if len(row) > 1}


def bundle_for(asset_path):
    return asset_path.lower() + ".ab"


def scenes(tables):
    models = read_scene_models(tables / "client/scenemodel/scenemodel.csv")
    result = []
    for row in read_rows(tables / "share/photomode/background.csv"):
        prefab = models.get(row["SceneModelId"], "")
        result.append(
            {
                "id": row["Id"],
                "name": row["Name"],
                "prefab": prefab,
                "bundle": bundle_for(prefab) if prefab else "",
                "states": [s for s in (row["SwitchDesc[0]"], row["SwitchDesc[1]"]) if s],
                "envMusic": row["IsEnvMusic"] == "True",
            }
        )
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("tables", type=pathlib.Path)
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()

    tables = args.tables / "assets/temp/bytes" if (args.tables / "assets").exists() else args.tables
    found = scenes(tables)

    if args.json:
        print(json.dumps(found, indent=2, ensure_ascii=False))
        return

    for scene in found:
        states = " / ".join(scene["states"]) or "-"
        print(f'{scene["id"]}  {scene["name"]:<28} {states:<20} {scene["bundle"]}')


if __name__ == "__main__":
    main()
