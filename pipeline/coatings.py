import argparse
import pathlib
import re
import subprocess
import sys

from build_pack import read_rows, tables_root

HERE = pathlib.Path(__file__).parent
SHOWCASE = "UiStand1"
PREFABS = "assets/product/role/charaterprefab"
ANIMATIONS = "assets/product/role/animation"


class Coatings:
    def __init__(self, args):
        self.args = args
        tables = tables_root(args.tables)
        self.fashions = {r["Id"]: r for r in read_rows(tables / "share/fashion/fashion.csv")}
        self.models = {r["Id"]: r["ModelId"].lower() for r in read_rows(tables / "share/fight/npc/npcres.csv")}
        self.effects = read_rows(tables / "client/character/characteruieffect.csv")
        self.bracelets = {r["Id"]: r["EffectPath"].lower() for r in read_rows(tables / "share/fashion/fashionaureole.csv")}
        self.names = set(pathlib.Path(args.names).read_text(encoding="utf-8").split("\n"))
        self.shared = {}
        for index in args.asset_index:
            lines = pathlib.Path(index).read_text(encoding="utf-8").splitlines()
            self.shared.update(line.split("\t")[:2] for line in lines if "\t" in line)

    def bundle(self, asset):
        own = f"{asset}.ab"
        return own if own in self.names else self.shared.get(asset)

    def of_character(self, character_id):
        return [r["Id"] for r in self.fashions.values() if r["CharacterId"] == str(character_id)]

    def clip_folders(self, model):
        common = re.sub(r"md\d+$", "mdcommon", model)
        return [f"{ANIMATIONS}/{owner}/{owner}display/" for owner in (common, model)]

    def clip_bundles(self, folders):
        packed = {bundle for asset, bundle in self.shared.items() if asset.startswith(tuple(folders))}
        return packed | {name for name in self.names if name.startswith(tuple(folders))}

    def props(self, fashion_id):
        rows = [r for r in self.effects if r["FashionId"] == fashion_id]
        if not rows:
            siblings = self.of_character(self.fashions[fashion_id]["CharacterId"])
            rows = [r for r in self.effects if r["FashionId"] == siblings[0]]
        found = []
        for row in rows:
            path = row["EffectPath[0]"].lower()
            asset = path if path.startswith("assets/") else f"assets/{path}"
            bundle = self.bundle(asset)
            if bundle:
                node = f"@{row['EffectRootName']}" if row["EffectRootName"] else ""
                found.append((f"{row['ActionId'] or SHOWCASE}{node}={asset}", bundle))
        return found

    def bracelet(self, fashion):
        asset = self.bracelets.get(fashion["AureoleId"])
        bundle = self.bundle(asset) if asset else None
        return (f"{fashion['EffectRootName']}={asset}", bundle) if bundle and fashion["EffectRootName"] else None

    def decrypt(self, bundles, folder):
        command = [self.args.pgrasset, "decrypt", *sorted(bundles), "--deps", "--primary", "local"]
        command += ["--game-dir", self.args.game_dir, "--names", str(self.args.names), "--output", str(folder.resolve())]
        run(command)

    def build(self, fashion_id):
        fashion = self.fashions.get(fashion_id)
        if fashion is None:
            raise SystemExit(f"Coating {fashion_id} not in fashion.csv")
        model = self.models[fashion["ResourcesId"]]
        body = self.bundle(f"{PREFABS}/{model}.prefab")
        if body is None:
            raise SystemExit(f"No bundle holds {model}")
        folders = self.clip_folders(model)
        props = self.props(fashion_id)
        bracelet = self.bracelet(fashion)
        needed = [bundle for _, bundle in (*props, *([bracelet] if bracelet else []))]
        work = pathlib.Path(self.args.work)
        decrypted, exported = work / "decrypted" / fashion_id, work / "exported" / fashion_id
        self.decrypt({body, *self.clip_bundles(folders), *needed}, decrypted)

        command = ["uv", "run", "-q", str(HERE / "export_character.py"), str(decrypted), f"/{model}.prefab"]
        for folder in folders:
            command += ["--clips", folder]
        for prop, _ in props:
            command += ["--effect", prop]
        if bracelet:
            command += ["--bracelet", bracelet[0]]
        run([*command, "--skip-clips", "gacha", "--output", str(exported)])

        command = ["uv", "run", "-q", str(HERE / "build_pack.py"), "character", "--export", str(exported)]
        command += ["--tables", self.args.tables, "--character-id", fashion["CharacterId"], "--fashion-id", fashion_id]
        command += ["--output", self.args.output, "--compress-textures"]
        for option in ("gltfpack", "voices", "lang", "texture-size", "thumb"):
            value = getattr(self.args, option.replace("-", "_"))
            if value:
                command += [f"--{option}", value.format(id=fashion_id)]
        run(command)


def run(command):
    result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if result.returncode != 0:
        raise SystemExit(f"{' '.join(command[:4])} failed\n{result.stdout[-1500:]}\n{result.stderr[-3000:]}")
    for line in result.stderr.splitlines():
        print(f"  {line}", file=sys.stderr)


def main():
    parser = argparse.ArgumentParser(description="Build character packs for coatings straight from an installed game")
    parser.add_argument("ids", nargs="*", help="Coating ids from fashion.csv")
    parser.add_argument("--character-id", action="append", default=[], help="Build every coating of this character")
    parser.add_argument("--list", action="store_true", help="Only list the selected coatings")
    parser.add_argument("--pgrasset", help="Path to the PgrAssets.Cli executable")
    parser.add_argument("--game-dir", help="Installed game directory")
    parser.add_argument("--tables", required=True, help="Extracted game tables")
    parser.add_argument("--names", required=True, type=pathlib.Path, help="Bundle name catalogue written by scan-names")
    parser.add_argument("--asset-index", action="append", default=[], help="Asset index written by scan-assets, repeatable")
    parser.add_argument("--work", default="work/coatings", help="Directory for intermediate files")
    parser.add_argument("--output", default="work/packs")
    parser.add_argument("--gltfpack")
    parser.add_argument("--voices")
    parser.add_argument("--lang")
    parser.add_argument("--texture-size", help="Largest texture edge in pixels, for devices short on memory")
    parser.add_argument("--thumb", help="Thumbnail path, with {id} in place of the coating id")
    args = parser.parse_args()

    coatings = Coatings(args)
    selected = list(args.ids)
    for character_id in args.character_id:
        selected += coatings.of_character(character_id)
    for fashion_id in selected:
        fashion = coatings.fashions[fashion_id]
        print(fashion_id, fashion["Name"], coatings.models[fashion["ResourcesId"]], flush=True)
        if not args.list:
            coatings.build(fashion_id)


if __name__ == "__main__":
    main()
