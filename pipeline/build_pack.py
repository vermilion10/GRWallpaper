# /// script
# requires-python = ">=3.11"
# dependencies = ["Pillow"]
# ///
import argparse
import csv
import json
import pathlib
import shutil
import subprocess
import sys
import tempfile
import zipfile

from PIL import Image

FORMAT_VERSION = 1
RGBM = {"encoding": "rgbm", "scale": 34.493242, "exponent": 2.2}
GLTFPACK_FLAGS = ["-cc", "-noq", "-kn", "-km", "-ke"]


def read_rows(path):
    with open(path, encoding="utf-8", newline="") as handle:
        return list(csv.DictReader(handle))


def tables_root(path):
    path = pathlib.Path(path)
    return path / "assets/temp/bytes" if (path / "assets").exists() else path


def gltfpack_command(explicit):
    if explicit:
        return [explicit]
    found = shutil.which("gltfpack")
    if found:
        return [found]
    npx = shutil.which("npx")
    if npx is None:
        raise SystemExit("gltfpack not found: install it or pass --gltfpack")
    return [npx, "--yes", "gltfpack"]


class PackBuilder:
    def __init__(self, export_dir, staging, gltfpack, compress_textures):
        self.export_dir = pathlib.Path(export_dir)
        self.staging = pathlib.Path(staging)
        self.gltfpack = gltfpack
        self.compress_textures = compress_textures
        source = next(self.export_dir.glob("*.gltf"), None)
        if source is None:
            raise SystemExit(f"No .gltf in {self.export_dir}")
        self.source = source
        self.doc = json.loads(source.read_text(encoding="utf-8"))
        self.copied = {}

    def image_uri(self, texture_index):
        texture = self.doc["textures"][texture_index]
        return self.doc["images"][texture["source"]]["uri"]

    def copy_texture(self, texture_index, folder):
        uri = self.image_uri(texture_index)
        if uri in self.copied:
            return self.copied[uri]
        target = f"{folder}/{pathlib.Path(uri).name}"
        destination = self.staging / target
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(self.export_dir / uri, destination)
        self.copied[uri] = target
        return target

    def detach_extra_textures(self):
        for material in self.doc.get("materials", []):
            textures = material.get("extras", {}).get("textures", {})
            for name, index in list(textures.items()):
                textures[name] = self.copy_texture(index, "textures")
        scene_extras = self.doc["scenes"][0].get("extras", {})
        lightmap_sets = []
        for lightmap_set in scene_extras.get("lightmapSets", []):
            lightmap_sets.append(
                {
                    "lightmaps": [self.copy_texture(i, "lightmaps") if i is not None else None for i in lightmap_set["lightmaps"]],
                    "shadowmasks": [self.copy_texture(i, "lightmaps") if i is not None else None for i in lightmap_set["shadowmasks"]],
                }
            )
        if lightmap_sets:
            scene_extras["lightmapSets"] = lightmap_sets
        self.prune_textures()
        return lightmap_sets

    def texture_slots(self):
        for material in self.doc.get("materials", []):
            pbr = material.get("pbrMetallicRoughness", {})
            for owner, key in (
                (pbr, "baseColorTexture"),
                (pbr, "metallicRoughnessTexture"),
                (material, "normalTexture"),
                (material, "occlusionTexture"),
                (material, "emissiveTexture"),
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

    def pack_model(self):
        flags = list(GLTFPACK_FLAGS)
        if self.compress_textures:
            flags.append("-tc")
        with tempfile.NamedTemporaryFile("w", suffix=".gltf", dir=self.export_dir, delete=False, encoding="utf-8") as handle:
            json.dump(self.doc, handle)
            temporary = pathlib.Path(handle.name)
        try:
            output = self.staging / "model.glb"
            result = subprocess.run(
                [*self.gltfpack, "-i", str(temporary), "-o", str(output), *flags],
                capture_output=True,
                text=True,
            )
            if result.returncode != 0 or not output.exists():
                raise SystemExit(f"gltfpack failed:\n{result.stdout}\n{result.stderr}")
        finally:
            temporary.unlink(missing_ok=True)
        return "model.glb"

    def thumbnail(self, image_path, width=640):
        if not image_path:
            return None
        image = Image.open(image_path).convert("RGB")
        height = round(image.height * width / image.width)
        image.resize((width, height), Image.LANCZOS).save(self.staging / "thumb.webp", quality=88)
        return "thumb.webp"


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
        "tags": [t for t in (row.get("Tag[0]"), row.get("Tag[1]")) if t],
    }


def build_scene(args):
    meta = scene_metadata(args.tables, args.scene_id)
    with tempfile.TemporaryDirectory() as temp:
        staging = pathlib.Path(temp)
        builder = PackBuilder(args.export, staging, gltfpack_command(args.gltfpack), args.compress_textures)
        lightmap_sets = builder.detach_extra_textures()
        scene_extras = builder.doc["scenes"][0].get("extras", {})
        model = builder.pack_model()
        thumb = builder.thumbnail(args.thumb)

        state_names = meta["states"] or [meta["name"]]
        states = []
        for index, lightmap_set in enumerate(lightmap_sets or [None]):
            states.append(
                {
                    "id": f"state{index}",
                    "name": state_names[index] if index < len(state_names) else f"State {index + 1}",
                    "lightmapSet": index if lightmap_set else None,
                }
            )
        settings = scene_extras.get("sceneSettings", {})
        manifest = {
            "format": FORMAT_VERSION,
            "type": "scene",
            "id": str(args.scene_id),
            "name": meta["name"],
            "description": meta["description"],
            "model": model,
            "thumb": thumb,
            "camera": args.camera,
            "states": states,
            "stateSwitch": "gyro" if len(states) > 1 else None,
            "lightmaps": {**RGBM, "sets": lightmap_sets},
            "lighting": {
                "ambientColor": settings.get("XGlobalAmbientColor"),
                "ambientIntensity": settings.get("XGlobalAmbientIntensity"),
                "lightColor": settings.get("XGlobalLightColor"),
                "lightIntensity": settings.get("XGlobalLightIntensity"),
                "characterLightColor": settings.get("XGlobalCharacterLightColor"),
                "characterLightIntensity": settings.get("XGlobalCharacterLightIntensity"),
                "characterAmbientColor": settings.get("XGlobalCharacterAmbientColor"),
            },
            "bgm": None,
        }
        output = write_pack(staging, manifest, pathlib.Path(args.output) / f"scene-{args.scene_id}.grpack")
    return output, manifest


def character_metadata(tables, character_id):
    tables = tables_root(tables)
    characters = {r["Id"]: r for r in read_rows(tables / "share/character/character.csv")}
    character = characters.get(str(character_id))
    if character is None:
        raise SystemExit(f"Character {character_id} not in character.csv")
    voices = {r["Id"]: r for r in read_rows(tables / "share/audio/cv.csv")}
    reactions = []
    seen = set()
    for row in read_rows(tables / "client/signboard/signboardfeedback.csv"):
        if row["RoleId"] != str(character_id):
            continue
        key = (row["ActionId"], row["CvId"])
        if key in seen:
            continue
        seen.add(key)
        voice = voices.get(row["CvId"], {})
        reactions.append(
            {
                "id": row["Id"],
                "showType": int(row["ShowType"] or 0),
                "animation": row["ActionId"] or None,
                "cue": row["CvId"] or None,
                "text": voice.get("CvContent[0]") or row.get("Content") or "",
            }
        )
    return {"name": character["LogName"] or character["Name"], "reactions": reactions}


def find_voice(voice_dir, cue):
    if not voice_dir or not cue:
        return None
    matches = sorted(pathlib.Path(voice_dir).rglob(f"*{cue}*.wav"))
    return matches[0] if matches else None


def encode_voice(source, target):
    target.parent.mkdir(parents=True, exist_ok=True)
    result = subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(source), "-c:a", "libopus", "-b:a", "48k", str(target)],
        capture_output=True,
        text=True,
    )
    if result.returncode != 0:
        raise SystemExit(f"ffmpeg failed on {source}: {result.stderr}")


def build_character(args):
    meta = character_metadata(args.tables, args.character_id)
    with tempfile.TemporaryDirectory() as temp:
        staging = pathlib.Path(temp)
        builder = PackBuilder(args.export, staging, gltfpack_command(args.gltfpack), args.compress_textures)
        builder.detach_extra_textures()
        animations = [a["name"] for a in builder.doc.get("animations", [])]
        model = builder.pack_model()
        thumb = builder.thumbnail(args.thumb)

        reactions = []
        missing_voices = 0
        for reaction in meta["reactions"]:
            if reaction["animation"] and reaction["animation"] not in animations:
                reaction["animation"] = None
            source = find_voice(args.voices, reaction["cue"])
            if source is not None:
                target = f"voice/{args.lang}/{reaction['cue']}.ogg"
                if not (staging / target).exists():
                    encode_voice(source, staging / target)
                reaction["voice"] = target
            else:
                reaction["voice"] = None
                missing_voices += 1 if reaction["cue"] else 0
            reactions.append(reaction)

        manifest = {
            "format": FORMAT_VERSION,
            "type": "character",
            "id": str(args.character_id),
            "name": meta["name"],
            "model": model,
            "thumb": thumb,
            "voiceLanguage": args.lang,
            "animations": {"idle": args.idle if args.idle in animations else (animations[0] if animations else None), "all": animations},
            "reactions": reactions,
        }
        output = write_pack(staging, manifest, pathlib.Path(args.output) / f"character-{args.character_id}.grpack")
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
        command.add_argument("--compress-textures", action="store_true", help="Encode textures as KTX2 (needs a native gltfpack)")
        if kind == "scene":
            command.add_argument("--scene-id", required=True)
            command.add_argument("--camera", default="CamFarMain")
        else:
            command.add_argument("--character-id", required=True)
            command.add_argument("--voices", help="Directory of extracted voice .wav files")
            command.add_argument("--lang", default="ja")
            command.add_argument("--idle", default="UiStand1")
    args = parser.parse_args()
    output, manifest = (build_scene if args.kind == "scene" else build_character)(args)
    summary = {k: v for k, v in manifest.items() if k in ("type", "id", "name", "model", "states", "animations")}
    summary["reactions"] = len(manifest.get("reactions", []))
    summary["pack"] = str(output)
    summary["bytes"] = output.stat().st_size
    print(json.dumps(summary, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
