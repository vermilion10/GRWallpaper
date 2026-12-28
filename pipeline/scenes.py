# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy", "Pillow", "UnityPy>=1.25"]
# ///
import argparse
import pathlib

from build_pack import cue_lookup, read_rows, scene_track
from game import Game, add_game_options, pack_options, report, run_script
from recon import scenes

STAGE = "assets/product/ui/uimodel/uimain/uimodelphotograph.prefab"


def export_stage(game, work):
    stage = work / "stage.json"
    if not stage.exists():
        decrypted = work / "decrypted" / "stage"
        game.decrypt([f"{STAGE}.ab"], decrypted)
        run_script("export_stage.py", str(decrypted), STAGE, "--output", str(stage))
    return stage


def music(game, scene_id):
    track = scene_track(game.table_root, scene_id)
    sheet, cue = cue_lookup(game.table_root).get(track["CueId"], ("", "")) if track else ("", "")
    return ["--audio", str(game.extract_audio([{"sheet": sheet, "cue": cue}]))] if cue else []


def build(game, args, scene, picture):
    work = pathlib.Path(args.work)
    prefab = scene["prefab"].lower()
    bundle = game.bundle(prefab)
    if bundle is None:
        raise SystemExit(f"No bundle holds {prefab}")
    decrypted, exported = work / "decrypted" / scene["id"], work / "exported" / scene["id"]
    stage = export_stage(game, work)
    game.decrypt([bundle], decrypted)
    run_script("export_scene.py", str(decrypted), prefab, "--output", str(exported))
    command = ["--export", str(exported), "--scene-id", scene["id"], "--stage", str(stage)]
    command += pack_options(game, args, scene["id"], picture)
    if not args.no_audio:
        command += music(game, scene["id"])
    if args.keep_hidden:
        command += ["--keep-hidden"]
    run_script("build_pack.py", "scene", *command)
    report(args.output, f"scene-{scene['id']}.grpack")


def main():
    parser = argparse.ArgumentParser(description="Build scene packs straight from an installed game")
    parser.add_argument("ids", nargs="*", help="Scene ids, as shown by --list")
    parser.add_argument("--work", default="work/scenes", help="Folder for intermediate files")
    parser.add_argument("--keep-hidden", action="store_true", help="Keep scenery that the camera can never see")
    add_game_options(parser)
    args = parser.parse_args()

    game = Game(args)
    known = {scene["id"]: scene for scene in scenes(game.table_root) if scene["prefab"]}
    unknown = [i for i in args.ids if i not in known]
    if unknown:
        raise SystemExit(f"Unknown scene {', '.join(unknown)}. Run with --list to see the ids")
    if not args.ids and not args.list:
        parser.error("give one or more scene ids, or --list")
    pictures = {row["Id"]: row["IconPath"] for row in read_rows(game.table_root / "share/photomode/background.csv")}
    for scene_id in args.ids or known:
        print(scene_id, known[scene_id]["name"], flush=True)
        if not args.list:
            build(game, args, known[scene_id], pictures[scene_id])


if __name__ == "__main__":
    main()
