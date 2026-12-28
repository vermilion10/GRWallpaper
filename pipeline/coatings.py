# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy", "Pillow", "UnityPy>=1.25"]
# ///
import argparse
import pathlib
import re

from build_pack import LANGUAGE_COLUMNS, character_metadata, read_rows
from game import Game, add_game_options, pack_options, report, run_script

SHOWCASE = "UiStand1"
WEAPON_HANDS = 2
NO_WEAPON = "commonempty"
PREFABS = "assets/product/role/charaterprefab"
ANIMATIONS = "assets/product/role/animation"


class Coatings:
    def __init__(self, args):
        self.args = args
        self.game = Game(args)
        tables = self.game.table_root
        if not (tables / "client/equip").exists():
            raise SystemExit(f"{tables} has no weapon tables. Run pipeline/prepare.py again")
        self.fashions = {r["Id"]: r for r in read_rows(tables / "share/fashion/fashion.csv")}
        self.models = {r["Id"]: r["ModelId"].lower() for r in read_rows(tables / "share/fight/npc/npcres.csv")}
        self.effects = read_rows(tables / "client/character/characteruieffect.csv")
        self.bracelets = {r["Id"]: r["EffectPath"].lower() for r in read_rows(tables / "share/fashion/fashionaureole.csv")}
        self.types = {r["Id"]: r["EquipType"] for r in read_rows(tables / "share/character/character.csv")}
        self.weapons = read_rows(tables / "share/equip/equip.csv")
        self.weapon_parts = {r["Id"]: r for r in read_rows(tables / "client/equip/equipres.csv")}
        self.weapon_types = {r["Id"]: r["EquipType"] for r in read_rows(tables / "share/weaponfashion/weaponfashion.csv")}
        self.weapon_coatings = read_rows(tables / "client/weaponfashion/weaponfashionres.csv")
        self.weapon_models = {r["Id"]: r for r in read_rows(tables / "client/equip/equipmodel.csv")}
        self.wielding = read_rows(tables / "client/equip/equipsignboard.csv")
        self.characters = {r["Id"]: r["LogName"] or r["Name"] for r in read_rows(tables / "share/character/character.csv")}

    def of_character(self, character_id):
        return [r["Id"] for r in self.fashions.values() if r["CharacterId"] == str(character_id)]

    def clip_folders(self, model):
        common = re.sub(r"md\d+$", "mdcommon", model)
        return [f"{ANIMATIONS}/{owner}/{owner}display/" for owner in (common, model)]

    def clip_bundles(self, folders):
        packed = {bundle for asset, bundle in self.game.shared.items() if asset.startswith(tuple(folders))}
        return packed | {name for name in self.game.names if name.startswith(tuple(folders))}

    def props(self, fashion_id):
        rows = [r for r in self.effects if r["FashionId"] == fashion_id]
        if not rows:
            siblings = self.of_character(self.fashions[fashion_id]["CharacterId"])
            rows = [r for r in self.effects if r["FashionId"] == siblings[0]]
        found = []
        for row in rows:
            path = row["EffectPath[0]"].lower()
            asset = path if path.startswith("assets/") else f"assets/{path}"
            bundle = self.game.bundle(asset)
            if bundle:
                node = f"@{row['EffectRootName']}" if row["EffectRootName"] else ""
                found.append((f"{row['ActionId'] or SHOWCASE}{node}={asset}", bundle))
        return found

    def bracelet(self, fashion):
        asset = self.bracelets.get(fashion["AureoleId"])
        bundle = self.game.bundle(asset) if asset else None
        return (f"{fashion['EffectRootName']}={asset}", bundle) if bundle and fashion["EffectRootName"] else None

    def weapon_of(self, fashion):
        character = fashion["CharacterId"]
        offer = fashion["SkipIdParams[0]"]
        for coating in self.weapon_coatings:
            offers = (coating["SkipIdParams[0]"], coating["SkipIdParams[1]"])
            if offer and offer in offers and self.weapon_types.get(coating["Id"]) == self.types[character]:
                return coating
        own = [r for r in self.weapons if r["RecommendCharacterId"] == character and r["Id"] in self.weapon_parts]
        return self.weapon_parts[max(own, key=lambda r: int(r["Star"]))["Id"]] if own else None

    def weapon(self, fashion):
        parts = self.weapon_of(fashion)
        if parts is None:
            return []
        shown = {
            row["ActionId"]: int(row["EquipModelIndex"])
            for row in self.wielding
            if row["CharacterId"] == fashion["CharacterId"] and row["FashionId"] in ("0", "", fashion["Id"]) and row["ActionId"]
        }
        found = []
        for number in range(WEAPON_HANDS):
            choices = self.weapon_models.get(parts[f"ModelTransId[{number}]"])
            if choices is None:
                continue
            for clip, version in shown.items():
                prefab = choices[f"ModelName[{version - 1}]"].lower()
                controller = choices[f"AnimController[{version - 1}]"].lower()
                bundle = self.game.bundle(prefab) if prefab and NO_WEAPON not in prefab else None
                if bundle is None:
                    continue
                pose = choices[f"UiAnimStateName[{version - 1}]"] if controller else ""
                target = f"{clip}@WeaponCase{number + 1}={prefab}"
                if pose:
                    found.append((f"{target}|{controller}|{pose}", {bundle, self.game.bundle(controller)} - {None}))
                else:
                    found.append((target, {bundle}))
        return found

    def build(self, fashion_id):
        fashion = self.fashions.get(fashion_id)
        if fashion is None:
            raise SystemExit(f"Coating {fashion_id} not in fashion.csv")
        model = self.models[fashion["ResourcesId"]]
        body = self.game.bundle(f"{PREFABS}/{model}.prefab")
        if body is None:
            raise SystemExit(f"No bundle holds {model}")
        folders = self.clip_folders(model)
        props = self.props(fashion_id)
        bracelet = self.bracelet(fashion)
        weapon = self.weapon(fashion)
        needed = [bundle for _, bundles in weapon for bundle in bundles]
        needed += [bundle for _, bundle in (*props, *([bracelet] if bracelet else []))]
        work = pathlib.Path(self.args.work)
        decrypted, exported = work / "decrypted" / fashion_id, work / "exported" / fashion_id
        self.game.decrypt({body, *self.clip_bundles(folders), *needed}, decrypted)

        command = [str(decrypted), f"/{model}.prefab"]
        for folder in folders:
            command += ["--clips", folder]
        for prop, _ in props:
            command += ["--effect", prop]
        if bracelet:
            command += ["--bracelet", bracelet[0]]
        for held, _ in weapon:
            command += ["--weapon", held]
        run_script("export_character.py", *command, "--skip-clips", "gacha", "--output", str(exported))

        character = fashion["CharacterId"]
        command = ["--export", str(exported), "--character-id", character, "--fashion-id", fashion_id, "--lang", self.args.lang]
        command += pack_options(self.game, self.args, fashion_id, fashion["BigIcon"])
        voices = self.voices(character, fashion_id)
        if voices:
            command += ["--voices", str(voices)]
        run_script("build_pack.py", "character", *command)
        report(self.args.output, f"character-{character}-{fashion_id}.grpack")

    def voices(self, character, fashion_id):
        if self.args.voices or self.args.no_audio:
            return self.args.voices
        reactions = character_metadata(self.game.tables, character, self.args.lang, fashion_id)["reactions"]
        return self.game.extract_audio([reaction["source"] for reaction in reactions])


def main():
    parser = argparse.ArgumentParser(description="Build character packs for coatings straight from an installed game")
    parser.add_argument("ids", nargs="*", help="Coating ids, as shown by --list")
    parser.add_argument("--character-id", action="append", default=[], help="Build every coating of this character")
    parser.add_argument("--work", default="work/coatings", help="Folder for intermediate files")
    parser.add_argument("--voices", help="Folder of extracted voice lines, instead of extracting them")
    parser.add_argument("--lang", default="ja", choices=sorted(LANGUAGE_COLUMNS), help="Language of voice lines and subtitles")
    add_game_options(parser)
    args = parser.parse_args()

    coatings = Coatings(args)
    selected = list(args.ids)
    for character_id in args.character_id:
        found = coatings.of_character(character_id)
        if not found:
            raise SystemExit(f"Unknown character {character_id}. Run with --list to see the ids")
        selected += found
    unknown = [i for i in selected if i not in coatings.fashions]
    if unknown:
        raise SystemExit(f"Unknown coating {', '.join(unknown)}. Run with --character-id and --list to see the ids")
    if not selected:
        if not args.list:
            parser.error("give one or more coating ids, --character-id or --list")
        for character_id, name in coatings.characters.items():
            count = len(coatings.of_character(character_id))
            if count:
                print(f"{character_id}  {name:<32} {count} coating(s)")
    for fashion_id in selected:
        fashion = coatings.fashions[fashion_id]
        print(fashion_id, fashion["Name"], flush=True)
        if not args.list:
            coatings.build(fashion_id)


if __name__ == "__main__":
    main()
