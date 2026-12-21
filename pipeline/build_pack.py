# /// script
# requires-python = ">=3.11"
# dependencies = ["Pillow"]
# ///
import argparse
import csv
import json
import pathlib
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

from PIL import Image

FORMAT_VERSION = 1
LANGUAGE_COLUMNS = {"ja": 0, "zh": 1, "ca": 2, "en": 3}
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
        return [str(pathlib.Path(explicit).resolve())]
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
        self.pending_ktx = {}

    def image_uri(self, texture_index):
        texture = self.doc["textures"][texture_index]
        return self.doc["images"][texture["source"]]["uri"]

    def copy_texture(self, texture_index, folder):
        uri = self.image_uri(texture_index)
        if uri in self.copied:
            return self.copied[uri]
        stem = pathlib.Path(uri).stem
        if self.compress_textures:
            target = f"{folder}/{stem}.ktx2"
            self.pending_ktx[target] = self.export_dir / uri
        else:
            target = f"{folder}/{pathlib.Path(uri).name}"
            destination = self.staging / target
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(self.export_dir / uri, destination)
        self.copied[uri] = target
        return target

    def encode_detached(self):
        if not self.pending_ktx:
            return
        with tempfile.TemporaryDirectory() as temp:
            work = pathlib.Path(temp)
            targets = sorted(self.pending_ktx)
            positions = struct.pack("<9f", 0, 0, 0, 1, 0, 0, 0, 1, 0)
            uvs = struct.pack("<6f", 0, 0, 1, 0, 0, 1)
            blob = positions + uvs
            doc = {
                "asset": {"version": "2.0"},
                "scene": 0,
                "scenes": [{"nodes": list(range(len(targets)))}],
                "nodes": [{"name": f"n{i}", "mesh": i} for i in range(len(targets))],
                "meshes": [
                    {"primitives": [{"attributes": {"POSITION": 0, "TEXCOORD_0": 1}, "material": i}]}
                    for i in range(len(targets))
                ],
                "materials": [
                    {"name": f"m{i}", "pbrMetallicRoughness": {"metallicRoughnessTexture": {"index": i}}}
                    for i in range(len(targets))
                ],
                "textures": [{"source": i} for i in range(len(targets))],
                "images": [],
                "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3", "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5126, "count": 3, "type": "VEC2"},
                ],
                "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": len(positions)},
                    {"buffer": 0, "byteOffset": len(positions), "byteLength": len(uvs)},
                ],
                "buffers": [{"uri": "aux.bin", "byteLength": len(blob)}],
            }
            for i, target in enumerate(targets):
                name = f"t{i}{self.pending_ktx[target].suffix}"
                shutil.copyfile(self.pending_ktx[target], work / name)
                doc["images"].append({"uri": name})
            (work / "aux.bin").write_bytes(blob)
            (work / "aux.gltf").write_text(json.dumps(doc), encoding="utf-8")
            output = work / "aux.glb"
            self.run_gltfpack(work / "aux.gltf", output, ["-noq", "-kn", "-km", "-tc", "-tu"])
            packed = read_glb(output)
            binary = packed["binary"]
            for material in packed["json"]["materials"]:
                index = int(material["name"][1:])
                texture = packed["json"]["textures"][material["pbrMetallicRoughness"]["metallicRoughnessTexture"]["index"]]
                source = texture.get("source")
                if source is None:
                    source = texture["extensions"]["KHR_texture_basisu"]["source"]
                view = packed["json"]["bufferViews"][packed["json"]["images"][source]["bufferView"]]
                start = view.get("byteOffset", 0)
                destination = self.staging / targets[index]
                destination.parent.mkdir(parents=True, exist_ok=True)
                destination.write_bytes(binary[start:start + view["byteLength"]])

    def run_gltfpack(self, source, output, flags):
        result = subprocess.run(
            [*self.gltfpack, "-i", str(source), "-o", str(output), *flags],
            capture_output=True,
            text=True,
        )
        if result.returncode != 0 or not output.exists():
            raise SystemExit(f"gltfpack failed:\n{result.stdout}\n{result.stderr}")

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
        self.encode_detached()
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

    def pack_model(self, texture_flags):
        flags = list(GLTFPACK_FLAGS)
        if self.compress_textures:
            flags += ["-tc", *texture_flags]
        with tempfile.NamedTemporaryFile("w", suffix=".gltf", dir=self.export_dir, delete=False, encoding="utf-8") as handle:
            json.dump(self.doc, handle)
            temporary = pathlib.Path(handle.name)
        try:
            self.run_gltfpack(temporary, self.staging / "model.glb", flags)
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


def read_glb(path):
    data = pathlib.Path(path).read_bytes()
    length = struct.unpack_from("<I", data, 12)[0]
    document = json.loads(data[20:20 + length])
    offset = 20 + length
    binary = b""
    if offset + 8 <= len(data):
        chunk_length = struct.unpack_from("<I", data, offset)[0]
        binary = data[offset + 8:offset + 8 + chunk_length]
    return {"json": document, "binary": binary}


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
        model = builder.pack_model(["-tu", "normal"])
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


def character_metadata(tables, character_id, lang):
    tables = tables_root(tables)
    characters = {r["Id"]: r for r in read_rows(tables / "share/character/character.csv")}
    character = characters.get(str(character_id))
    if character is None:
        raise SystemExit(f"Character {character_id} not in character.csv")
    voices = {r["Id"]: r for r in read_rows(tables / "share/audio/cv.csv")}
    cues = cue_lookup(tables)
    column = LANGUAGE_COLUMNS[lang]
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
        cue_id = voice.get(f"Cvs[{column}]") or ""
        sheet, cue_name = cues.get(cue_id, ("", ""))
        reactions.append(
            {
                "id": row["Id"],
                "showType": int(row["ShowType"] or 0),
                "animation": row["ActionId"] or None,
                "cue": row["CvId"] or None,
                "text": voice.get(f"CvContent[{column}]") or voice.get("CvContent[0]") or row.get("Content") or "",
                "source": {"sheet": sheet, "cue": cue_name} if cue_name else None,
            }
        )
    return {"name": character["LogName"] or character["Name"], "reactions": reactions}


def find_voice(voice_dir, source):
    if not voice_dir or not source:
        return None
    sheet = pathlib.PurePosixPath(source["sheet"].replace("\\", "/"))
    folder = pathlib.Path(voice_dir) / sheet.parent.name / sheet.stem
    candidate = folder / f"{source['cue']}.wav"
    if candidate.exists():
        return candidate
    matches = sorted(pathlib.Path(voice_dir).rglob(f"{sheet.stem}/{source['cue']}.wav"))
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
    meta = character_metadata(args.tables, args.character_id, args.lang)
    with tempfile.TemporaryDirectory() as temp:
        staging = pathlib.Path(temp)
        builder = PackBuilder(args.export, staging, gltfpack_command(args.gltfpack), args.compress_textures)
        builder.detach_extra_textures()
        animations = [a["name"] for a in builder.doc.get("animations", [])]
        model = builder.pack_model(["-tu"])
        thumb = builder.thumbnail(args.thumb)

        reactions = []
        missing_voices = 0
        for reaction in meta["reactions"]:
            if reaction["animation"] and reaction["animation"] not in animations:
                reaction["animation"] = None
            source = find_voice(args.voices, reaction.pop("source"))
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
            command.add_argument("--voices", help="Audio output directory of pgrasset extract (holds <lang>/<sheet>/<cue>.wav)")
            command.add_argument("--lang", default="ja", choices=sorted(LANGUAGE_COLUMNS))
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
