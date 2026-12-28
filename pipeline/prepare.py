# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy", "Pillow", "UnityPy>=1.25"]
# ///
import argparse
import json
import pathlib
import shutil
import subprocess

from game import DEFAULT_FOLDER, INDEX, NAMES, SETTINGS, TABLES, run

TABLE_BUNDLES = (
    "client/character",
    "client/config",
    "client/equip",
    "client/scenemodel",
    "client/signboard",
    "client/switchablescene",
    "client/ui",
    "client/weaponfashion",
    "share/audio",
    "share/character",
    "share/condition",
    "share/equip",
    "share/fashion",
    "share/fight/npc",
    "share/musicplayer",
    "share/photomode",
    "share/weaponfashion",
)


def executable(name, value, advice):
    found = shutil.which(value) if value else None
    if found is None:
        raise SystemExit(f"{name} not found{f' at {value}' if value else ''}. {advice}")
    return str(pathlib.Path(found).resolve())


def scan(command):
    if subprocess.run(command).returncode != 0:
        raise SystemExit(f"{' '.join(command[:2])} failed")


def main():
    parser = argparse.ArgumentParser(description="Read what the pack scripts need from an installed game")
    parser.add_argument("--asset-tool", required=True, help="Asset tool executable")
    parser.add_argument("--game-dir", required=True, help="Installed game folder")
    parser.add_argument("--gltfpack", default="gltfpack", help="Native gltfpack executable")
    parser.add_argument("--game", default=DEFAULT_FOLDER, help="Folder to write to")
    args = parser.parse_args()

    tool = executable("Asset tool", args.asset_tool, "Build it first and pass its executable with --asset-tool")
    gltfpack = executable("gltfpack", args.gltfpack, "Download a native build and pass it with --gltfpack")
    executable("ffmpeg", "ffmpeg", "Install it and make sure it is on PATH")
    game_dir = pathlib.Path(args.game_dir)
    if not game_dir.is_dir():
        raise SystemExit(f"{game_dir} is not a folder")

    folder = pathlib.Path(args.game)
    folder.mkdir(parents=True, exist_ok=True)
    names = folder / NAMES
    source = ["--primary", "local", "--game-dir", str(game_dir.resolve())]
    print("Reading bundle names", flush=True)
    scan([tool, "scan-names", *source, "--output", str(names)])
    print("Extracting tables", flush=True)
    tables = [f"assets/temp/bytes/{name}.ab" for name in TABLE_BUNDLES]
    run([tool, "extract", *tables, *source, "--names", str(names), "--output", str(folder / TABLES)])
    print("Indexing assets", flush=True)
    scan([tool, "scan-assets", "--all", *source, "--names", str(names), "--output", str(folder / INDEX)])
    settings = {"tool": tool, "gameDir": str(game_dir.resolve()), "gltfpack": gltfpack}
    (folder / SETTINGS).write_text(json.dumps(settings, indent=2), encoding="utf-8")
    print(f"Ready. The files are in {folder}")


if __name__ == "__main__":
    main()
